#!/usr/bin/env bash
# Runs the communication service against a fake Mailgun and sends it Pub/Sub pushes the way
# the user-signed-up subscription does, checking the answers and the emails that come out.
#
#   ./check.sh record          Runs build/libs/communication-all.jar on GraalVM's JVM with the
#                              tracing agent, and writes what it records (reflection, JNI,
#                              resources) to src/main/resources/META-INF/native-image/
#                              io.writeopia/communication/. Run it after changing the service's
#                              dependencies, then rebuild the jar.
#   ./check.sh test <image>    Runs a built image (e.g. the native one) through the same checks.
#
# Needs Docker and, for record, ./gradlew :backend:micro:communication:buildFatJar first.
# Everything runs on a private Docker network: nothing reaches Mailgun or Google Cloud.
set -euo pipefail

MODE=${1:-}
SERVICE_DIR=$(cd "$(dirname "$0")/.." && pwd)
GRAALVM=ghcr.io/graalvm/native-image-community:21

case "$MODE" in
  record) [ -f "$SERVICE_DIR/build/libs/communication-all.jar" ] || { echo "Build the jar first: ./gradlew :backend:micro:communication:buildFatJar"; exit 1; } ;;
  test) [ -n "${2:-}" ] || { echo "usage: $0 test <image>"; exit 1; } ;;
  *) sed -n '2,14p' "$0"; exit 1 ;;
esac

# Names unique to this run, so runs side by side don't touch each other's containers. Inside
# the run's own network the containers keep fixed aliases (communication-check-mailgun, ...),
# which the configuration below uses. Cleanup removes only what this run created.
RUN_ID="$$-$RANDOM"
NET="communication-native-check-$RUN_ID"
APP="communication-check-app-$RUN_ID"
MAILGUN="communication-check-mailgun-$RUN_ID"
WORK=$(mktemp -d)
CREATED_CONTAINERS=()
NET_CREATED=false

cleanup() {
  if [ ${#CREATED_CONTAINERS[@]} -gt 0 ]; then
    docker rm -f "${CREATED_CONTAINERS[@]}" >/dev/null 2>&1 || true
  fi
  if [ "$NET_CREATED" = true ]; then docker network rm "$NET" >/dev/null 2>&1 || true; fi
  rm -rf "$WORK"
}
trap cleanup EXIT

# docker run -d for a container of this run: $1 is its alias in the network, the rest the
# usual docker run arguments.
start_container() {
  local alias=$1; shift
  local name="$alias-$RUN_ID"
  docker run -d --name "$name" --network "$NET" --network-alias "$alias" "$@" >/dev/null
  CREATED_CONTAINERS+=("$name")
}

# Writes the agent's file $1 to $2 sorted, so recordings diff cleanly. The agent only sees the
# native libraries of the machine it runs on (arm64 on a Mac), while CI builds for x86-64:
# each one recorded is kept for both architectures.
cat > "$WORK/normalize.py" <<'EOF'
import json, sys
config = json.load(open(sys.argv[1]))
includes = config.get("resources", {}).get("includes") if isinstance(config, dict) else None
if includes is not None:
    patterns = {i["pattern"] for i in includes}
    for p in list(patterns):
        for a, b in (("aarch_64", "x86_64"), ("x86_64", "aarch_64")):
            if "META-INF/native/" in p and a in p:
                patterns.add(p.replace(a, b))
    known = {i["pattern"]: i for i in includes}
    config["resources"]["includes"] = [known.get(p, {"pattern": p}) for p in sorted(patterns)]
json.dump(config, open(sys.argv[2], "w"), indent=2, sort_keys=True)
EOF

cd "$WORK"
mkdir -p out agent-out && chmod a+rwx out agent-out

# Fake Mailgun: stores each message's fields in out/mail-0001.txt, mail-0002.txt, ...
cat > mailgun.py <<'EOF'
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs
import itertools
count = itertools.count(1)
class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        form = parse_qs(self.rfile.read(int(self.headers.get("content-length", 0))).decode())
        with open("/out/mail-%04d.txt" % next(count), "w") as f:
            f.write("path: %s\nauth: %s\n" % (self.path, self.headers.get("authorization", "")))
            for key in ("from", "to", "subject", "text", "html"):
                f.write("%s: %s\n" % (key, form.get(key, [""])[0]))
        body = b'{"id":"<check@mailgun>","message":"Queued. Thank you."}'
        self.send_response(200)
        self.send_header("content-type", "application/json")
        self.send_header("content-length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
HTTPServer(("0.0.0.0", 8000), Handler).serve_forever()
EOF
chmod -R a+rX "$WORK"

cat > app.env <<'EOF'
PORT=8080
MAILGUN_API_KEY=check-key
MAILGUN_DOMAIN=mg.native-check.test
MAILGUN_FROM_EMAIL=noreply@native-check.test
MAILGUN_API_BASE_URL=http://communication-check-mailgun:8000
EOF

docker network create "$NET" >/dev/null
NET_CREATED=true
start_container communication-check-mailgun -v "$WORK:/h:ro" -v "$WORK/out:/out" \
  python:3.12-alpine python -I /h/mailgun.py

curl_net() { docker run --rm --network "$NET" -v "$WORK:/h:ro" curlimages/curl -s --connect-timeout 2 --max-time 10 "$@"; }

# --- The service
app_args=(--env-file "$WORK/app.env" -v "$WORK:/h")
if [ "$MODE" = record ]; then
  start_container communication-check-app "${app_args[@]}" -v "$SERVICE_DIR/build/libs:/app:ro" \
    --entrypoint java "$GRAALVM" \
    -agentlib:native-image-agent=config-output-dir=/h/agent-out -jar /app/communication-all.jar
else
  start_container communication-check-app "${app_args[@]}" "$2"
fi
# Up to about a minute for the service to answer /health; nothing can pass if it never does.
ready=false
for _ in $(seq 1 30); do
  if curl_net --max-time 2 -o /dev/null http://communication-check-app:8080/health; then ready=true; break; fi
  sleep 1
done
if [ "$ready" != true ]; then
  echo "FAIL  the service never answered /health"
  echo "--- service logs:"; docker logs "$APP" 2>&1 | tail -40
  exit 1
fi

# Body of a Pub/Sub push whose message data is $1.
push_body() {
  local data
  data=$(printf '%s' "$1" | base64 | tr -d '\n')
  printf '{"message":{"data":"%s","messageId":"1","publishTime":"2026-12-17T00:00:00Z"},"subscription":"projects/native-check/subscriptions/user-signed-up-communication-sub"}' "$data"
}
push_body '{"userId":"u1","email":"ada@example.com","name":"Ada <Lovelace>"}' > signed-up.json
push_body '{"userId":"u2"}' > malformed.json
push_body '{"userId":"u3","email":"grace@example.com","name":"Grace"}' > retried.json
push_body '{"itemType":"presentation","title":"Roadmap","email":"bob@example.com","sharedBy":"Ada <Lovelace>","url":"https://example.com/shared/presentation/1"}' > shared.json
chmod a+r ./*.json

# --- The pushes, with the answer each must give
cat > calls.sh <<'EOF'
A=communication-check-app:8080; R=/api/communication/internal/events/user-signed-up; fails=0
# Every request has timeouts: a service that stops answering fails the check, not hangs it.
check() {
  name=$1; want=$2; shift 2
  got=$(curl -s --connect-timeout 5 --max-time 30 -o /tmp/body -w '%{http_code}' "$@")
  if [ "$got" = "$want" ]; then echo "ok    $name ($got)"; else echo "FAIL  $name: got $got, want $want: $(head -c 300 /tmp/body)"; fails=1; fi
}
check "health" 200 http://$A/health
check "sign-up push" 200 -H 'content-type: application/json' --data-binary @/h/signed-up.json http://$A$R
check "item-shared push" 200 -H 'content-type: application/json' --data-binary @/h/shared.json http://$A/api/communication/internal/events/item-shared
check "push without an email (acked, dropped)" 200 -H 'content-type: application/json' --data-binary @/h/malformed.json http://$A$R
check "push that isn't JSON (acked, dropped)" 200 -H 'content-type: application/json' -d 'nope' http://$A$R
exit $fails
EOF
status=0
docker run --rm --network "$NET" -v "$WORK:/h:ro" --entrypoint sh curlimages/curl /h/calls.sh || status=$?

# The welcome email and the invitation reached Mailgun, once each, with the name escaped in the HTML.
mails=$(find out -name 'mail-*.txt' | wc -l | tr -d ' ')
if [ "$mails" = 2 ] \
  && grep -q '^to: ada@example.com$' out/mail-0001.txt \
  && grep -q '^subject: Welcome to Writeopia$' out/mail-0001.txt \
  && grep -q '^path: /v3/mg.native-check.test/messages$' out/mail-0001.txt \
  && grep -q 'Hi Ada &lt;Lovelace&gt;,' out/mail-0001.txt \
  && grep -q '^to: bob@example.com$' out/mail-0002.txt \
  && grep -q '^subject: Ada <Lovelace> shared a presentation with you$' out/mail-0002.txt \
  && grep -q '<p>Ada &lt;Lovelace&gt; shared this presentation' out/mail-0002.txt; then
  echo "ok    the welcome email and the invitation were sent"
else
  echo "FAIL  emails: $mails sent, want the welcome one and the invitation"; cat out/mail-* 2>/dev/null | head -20; status=1
fi

# Mailgun down: the push must answer 500, so Pub/Sub delivers it again.
docker rm -f "$MAILGUN" >/dev/null
got=$(curl_net --max-time 30 -o /dev/null -w '%{http_code}' -H 'content-type: application/json' \
  --data-binary @/h/retried.json http://communication-check-app:8080/api/communication/internal/events/user-signed-up || true)
if [ "$got" = 500 ]; then echo "ok    Mailgun down answers 500 (500)"; else echo "FAIL  Mailgun down: got $got, want 500"; status=1; fi

# --- The agent writes its files when the JVM exits
if [ "$MODE" = record ]; then
  docker stop -t 30 "$APP" >/dev/null
  if [ "$status" = 0 ]; then
    out="$SERVICE_DIR/src/main/resources/META-INF/native-image/io.writeopia/communication"
    mkdir -p "$out"
    for f in reflect jni resource proxy serialization; do
      python3 -I "$WORK/normalize.py" \
        "agent-out/$f-config.json" "$out/$f-config.json"
    done
    echo "Recorded to $out: rebuild the jar, then the native image."
  fi
fi

if [ "$status" != 0 ]; then
  echo "--- service logs:"; docker logs "$APP" 2>&1 | tail -40
fi
exit "$status"
