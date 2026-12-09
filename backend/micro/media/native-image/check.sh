#!/usr/bin/env bash
# Runs the media service against local emulators (fake-gcs-server for Cloud Storage, the
# Pub/Sub emulator, a fake OAuth token endpoint) and calls every route, checking the answers.
#
#   ./check.sh record          Runs build/libs/media-all.jar on GraalVM's JVM with the tracing
#                              agent, and writes what it records (reflection, JNI, resources)
#                              to src/main/resources/META-INF/native-image/io.writeopia/media/.
#                              Run it after changing media's dependencies, then rebuild the jar.
#   ./check.sh test <image>    Runs a built image (e.g. the native one) through the same checks.
#
# Needs Docker and, for record, ./gradlew :backend:micro:media:buildFatJar first. Everything
# runs on a private Docker network, with throwaway keys: nothing reaches Google Cloud.
set -euo pipefail

MODE=${1:-}
MEDIA_DIR=$(cd "$(dirname "$0")/.." && pwd)
GRAALVM=ghcr.io/graalvm/native-image-community:21

case "$MODE" in
  record) [ -f "$MEDIA_DIR/build/libs/media-all.jar" ] || { echo "Build the jar first: ./gradlew :backend:micro:media:buildFatJar"; exit 1; } ;;
  test) [ -n "${2:-}" ] || { echo "usage: $0 test <image>"; exit 1; } ;;
  *) sed -n '2,13p' "$0"; exit 1 ;;
esac

# Names unique to this run, so runs side by side don't touch each other's containers. Inside
# the run's own network the containers keep fixed aliases (media-check-gcs, ...), which the
# configuration below uses. Cleanup removes only what this run created.
RUN_ID="$$-$RANDOM"
NET="media-native-check-$RUN_ID"
APP="media-check-app-$RUN_ID"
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

# --- Throwaway keys: one signs the test access token, the other is a fake service account
# whose key signs the image URLs (on Cloud Run the service's identity signs them).
cd "$WORK"
b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
openssl genrsa -out jwt.key 2048 2>/dev/null
openssl rsa -in jwt.key -pubout -out jwt.pub 2>/dev/null
now=$(date +%s)
header=$(printf '{"alg":"RS256","typ":"JWT"}' | b64url)
payload=$(printf '{"iss":"writeopia","aud":"writeopia-app","userId":"check-user","type":"access","iat":%d,"exp":%d}' "$now" $((now + 3600)) | b64url)
signature=$(printf '%s.%s' "$header" "$payload" | openssl dgst -sha256 -sign jwt.key | b64url)
echo "$header.$payload.$signature" > token.txt

openssl genrsa 2048 2>/dev/null | openssl pkcs8 -topk8 -nocrypt -out sa.pem
python3 -I - <<'EOF'
import json
json.dump({
    "type": "service_account", "project_id": "native-check", "private_key_id": "k1",
    "private_key": open("sa.pem").read(), "client_id": "1",
    "client_email": "media@native-check.iam.gserviceaccount.com",
    "token_uri": "http://media-check-token:8000/token",
}, open("sa.json", "w"))
EOF

cat > token_server.py <<'EOF'
# Answers any POST with an OAuth token, like oauth2.googleapis.com/token would.
from http.server import BaseHTTPRequestHandler, HTTPServer
class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        self.rfile.read(int(self.headers.get("content-length", 0)))
        body = b'{"access_token":"fake","expires_in":3600,"token_type":"Bearer"}'
        self.send_response(200)
        self.send_header("content-type", "application/json")
        self.send_header("content-length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
HTTPServer(("0.0.0.0", 8000), Handler).serve_forever()
EOF

mkdir -p gcs/media-check/uploads/deleted-user
echo old > gcs/media-check/uploads/deleted-user/a.png
echo old > gcs/media-check/uploads/deleted-user/b.png
printf 'not really a png' > test.png
chmod -R a+rX "$WORK"

cat > app.env <<'EOF'
PORT=8080
IMAGES_BUCKET_NAME=media-check
GCP_PROJECT=native-check
GOOGLE_CLOUD_PROJECT=native-check
STORAGE_EMULATOR_HOST=http://media-check-gcs:4443
PUBSUB_EMULATOR_HOST=media-check-pubsub:8085
GOOGLE_APPLICATION_CREDENTIALS=/h/sa.json
EOF

# --- Emulators
docker network create "$NET" >/dev/null
NET_CREATED=true
start_container media-check-gcs -v "$WORK/gcs:/data" \
  fsouza/fake-gcs-server -scheme http -port 4443 -public-host media-check-gcs:4443
start_container media-check-pubsub \
  gcr.io/google.com/cloudsdktool/google-cloud-cli:emulators \
  gcloud beta emulators pubsub start --host-port=0.0.0.0:8085 --project=native-check
start_container media-check-token -v "$WORK:/h:ro" \
  python:3.12-alpine python -I /h/token_server.py

curl_net() { docker run --rm --network "$NET" -v "$WORK:/h:ro" curlimages/curl -s --connect-timeout 2 --max-time 10 "$@"; }
for _ in $(seq 1 60); do curl_net -o /dev/null http://media-check-pubsub:8085 && break; sleep 1; done
curl_net -o /dev/null -X PUT http://media-check-pubsub:8085/v1/projects/native-check/topics/account-deletion-media-completed
curl_net -o /dev/null -X PUT -H 'content-type: application/json' \
  -d '{"topic":"projects/native-check/topics/account-deletion-media-completed"}' \
  http://media-check-pubsub:8085/v1/projects/native-check/subscriptions/check

# --- The service
app_args=(--env-file "$WORK/app.env" -e "JWT_PUBLIC_KEY=$(cat "$WORK/jwt.pub")" -v "$WORK:/h")
if [ "$MODE" = record ]; then
  mkdir -p agent-out && chmod a+rwx agent-out
  start_container media-check-app "${app_args[@]}" -v "$MEDIA_DIR/build/libs:/app:ro" \
    --entrypoint java "$GRAALVM" \
    -agentlib:native-image-agent=config-output-dir=/h/agent-out -jar /app/media-all.jar
else
  start_container media-check-app "${app_args[@]}" "$2"
fi
# Up to about a minute for the service to answer /health; nothing can pass if it never does.
ready=false
for _ in $(seq 1 30); do
  if curl_net --max-time 2 -o /dev/null http://media-check-app:8080/health; then ready=true; break; fi
  sleep 1
done
if [ "$ready" != true ]; then
  echo "FAIL  the service never answered /health"
  echo "--- service logs:"; docker logs "$APP" 2>&1 | tail -40
  exit 1
fi

# --- Every route, with the answer each must give
cat > calls.sh <<'EOF'
A=media-check-app:8080; T=$(cat /h/token.txt); fails=0
# Every request has timeouts: a service that stops answering fails the check, not hangs it.
req() { curl -s --connect-timeout 5 --max-time 30 "$@"; }
check() {
  name=$1; want=$2; shift 2
  got=$(req -o /tmp/body -w '%{http_code}' "$@")
  if [ "$got" = "$want" ]; then echo "ok    $name ($got)"; else echo "FAIL  $name: got $got, want $want: $(head -c 300 /tmp/body)"; fails=1; fi
}
check "health" 200 http://$A/health
check "api health" 200 http://$A/api/media/health
check "root" 200 http://$A/
check "CORS preflight" 200 -X OPTIONS -H 'Origin: https://app.writeopia.io' -H 'Access-Control-Request-Method: POST' http://$A/api/media/upload
check "upload without a token" 401 -F file=@/h/test.png http://$A/api/media/upload
check "upload with a malformed token" 401 -H 'Authorization: Bearer abc.def.ghi' -F file=@/h/test.png http://$A/api/media/upload
check "upload, Authorization header" 201 -H "Authorization: Bearer $T" -F 'file=@/h/test.png;type=image/png' http://$A/api/media/upload
grep -q 'GoogleAccessId=' /tmp/body && echo "ok    the upload answers a signed URL" || { echo "FAIL  no signed URL: $(cat /tmp/body)"; fails=1; }
check "upload, X-Forwarded-Authorization (API Gateway)" 201 -H "X-Forwarded-Authorization: Bearer $T" -F 'file=@/h/test.png;type=image/png' http://$A/api/media/upload
check "upload, access cookie (web app)" 201 -b "writeopia_access=$T" -F 'file=@/h/test.png;type=image/png' http://$A/api/media/upload
data=$(printf '{"userId":"deleted-user"}' | base64 | tr -d '\n')
check "account-deletion push" 200 -H 'content-type: application/json' \
  -d "{\"message\":{\"data\":\"$data\",\"messageId\":\"1\"},\"subscription\":\"projects/native-check/subscriptions/x\"}" \
  http://$A/api/media/internal/events/account-deletion-requested
# Prints how many objects are under the prefix $1, or "error: ..." when the listing fails or
# isn't an object listing (an error body has no "name" either, so it would read as empty).
count_objects() {
  code=$(req -o /tmp/list -w '%{http_code}' "http://media-check-gcs:4443/storage/v1/b/media-check/o?prefix=$1")
  if [ "$code" != 200 ] || ! grep -q '"kind": *"storage#objects"' /tmp/list; then
    echo "error: listing answered $code: $(head -c 200 /tmp/list)"
    return
  fi
  grep -o '"name"' /tmp/list | wc -l | tr -d ' '
}
left=$(count_objects uploads/deleted-user/)
[ "$left" = 0 ] && echo "ok    the deleted user's media is gone" || { echo "FAIL  deleted user's media: $left objects left"; fails=1; }
stored=$(count_objects uploads/check-user/)
[ "$stored" = 3 ] && echo "ok    the 3 uploads are stored" || { echo "FAIL  uploads stored: $stored, want 3"; fails=1; }
req -X POST -H 'content-type: application/json' -d '{"maxMessages":10}' \
  http://media-check-pubsub:8085/v1/projects/native-check/subscriptions/check:pull | grep -q "$data" \
  && echo "ok    media-completed published to Pub/Sub" || { echo "FAIL  nothing published to Pub/Sub"; fails=1; }
exit $fails
EOF
status=0
docker run --rm --network "$NET" -v "$WORK:/h:ro" --entrypoint sh curlimages/curl /h/calls.sh || status=$?

# --- The agent writes its files when the JVM exits
if [ "$MODE" = record ]; then
  docker stop -t 30 "$APP" >/dev/null
  if [ "$status" = 0 ]; then
    out="$MEDIA_DIR/src/main/resources/META-INF/native-image/io.writeopia/media"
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
