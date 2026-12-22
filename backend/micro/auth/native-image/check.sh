#!/usr/bin/env bash
# Runs the auth service against a throwaway Postgres, a fake Mailgun and a fake Cloud Run
# metadata server, and goes through every flow: sign-up with the emailed code, password and
# cookie logins, token refresh, workspaces, password reset, Google and Apple sign-in, export and
# the account-deletion saga with the Apple token revoked. Then it starts the service once more on the Cloud SQL connector.
#
#   ./check.sh record          Runs build/libs/auth-all.jar on GraalVM's JVM with the tracing
#                              agent, and writes what it records (reflection, JNI, resources)
#                              to src/main/resources/META-INF/native-image/io.writeopia/auth/.
#                              Run it after changing auth's dependencies, then rebuild the jar.
#   ./check.sh test <image>    Runs a built image (e.g. the native one) through the same checks.
#
# Needs Docker and, for record, ./gradlew :backend:micro:auth:buildFatJar first. Throwaway keys
# only. Five calls leave the machine, to check the paths only Google and Apple can answer, each
# with nothing a real account could use: Google and Apple sign-in fetch their public sign-in
# keys, the Apple revocation sends a client secret signed by a key Apple doesn't know, the
# export calls the Cloud Run Admin API and the connector the Cloud SQL Admin API, both with a
# fake token, so Google refuses them.
set -euo pipefail

MODE=${1:-}
AUTH_DIR=$(cd "$(dirname "$0")/.." && pwd)
REPO_DIR=$(cd "$AUTH_DIR/../../.." && pwd)
GRAALVM=ghcr.io/graalvm/native-image-community:21

case "$MODE" in
  record) [ -f "$AUTH_DIR/build/libs/auth-all.jar" ] || { echo "Build the jar first: ./gradlew :backend:micro:auth:buildFatJar"; exit 1; } ;;
  test) [ -n "${2:-}" ] || { echo "usage: $0 test <image>"; exit 1; } ;;
  *) sed -n '2,18p' "$0"; exit 1 ;;
esac

# Names unique to this run, so runs side by side don't touch each other's containers. Inside
# the run's own network the containers keep fixed aliases (auth-check-db, ...), which the
# configuration below uses. Cleanup removes only what this run created.
RUN_ID="$$-$RANDOM"
NET="auth-native-check-$RUN_ID"
APP="auth-check-app-$RUN_ID"
DB="auth-check-db-$RUN_ID"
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

# --- Throwaway JWT keys (auth signs with the private one)
cd "$WORK"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt.key 2>/dev/null
openssl pkey -in jwt.key -pubout -out jwt.pub 2>/dev/null
# A Sign in with Apple key is a PKCS#8 P-256 key, like this one.
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out apple.p8 2>/dev/null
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
            for key in ("from", "to", "subject", "text"):
                f.write("%s: %s\n" % (key, form.get(key, [""])[0]))
        body = b'{"id":"<check@mailgun>","message":"Queued. Thank you."}'
        self.send_response(200)
        self.send_header("content-type", "application/json")
        self.send_header("content-length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
HTTPServer(("0.0.0.0", 8000), Handler).serve_forever()
EOF

# Fake metadata server, the way Cloud Run gives the service its identity: Google's client
# libraries find it through GCE_METADATA_HOST and get a (fake) token from it.
cat > metadata.py <<'EOF'
from http.server import BaseHTTPRequestHandler, HTTPServer
class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        path = self.path.split("?")[0]
        if path.endswith("/service-accounts/default/token"):
            body, kind = b'{"access_token":"fake","expires_in":3600,"token_type":"Bearer"}', "application/json"
        elif path.endswith("/project/project-id"):
            body, kind = b"native-check", "application/text"
        elif path.endswith("/service-accounts/default/email"):
            body, kind = b"auth@native-check.iam.gserviceaccount.com", "application/text"
        elif path in ("/", "/computeMetadata/v1", "/computeMetadata/v1/"):
            body, kind = b"", "application/text"
        else:
            body, kind = b"", None
        self.send_response(200 if kind else 404)
        self.send_header("Metadata-Flavor", "Google")
        self.send_header("content-type", kind or "text/plain")
        self.send_header("content-length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
HTTPServer(("0.0.0.0", 8000), Handler).serve_forever()
EOF
chmod -R a+rX "$WORK"

cat > app.env <<'EOF'
PORT=8080
DB_USER=postgres
DB_PASS=postgres
SERVICE_NAME=auth
MAILGUN_API_KEY=check-key
MAILGUN_DOMAIN=mg.native-check.test
MAILGUN_FROM_EMAIL=noreply@native-check.test
MAILGUN_API_BASE_URL=http://auth-check-mailgun:8000
GOOGLE_OAUTH_CLIENT_IDS=check-client.apps.googleusercontent.com
GOOGLE_OAUTH_CLIENT_SECRETS=check-client.apps.googleusercontent.com:check-secret
GCP_PROJECT=native-check
GCP_REGION=europe-west4
EXPORT_JOB_NAME=writeopia-export
GCE_METADATA_HOST=auth-check-metadata:8000
GCE_METADATA_IP=auth-check-metadata:8000
EOF

# --- Postgres with the schema of docker/postgres/init.sql, a fake Mailgun, a fake metadata server
docker network create "$NET" >/dev/null
NET_CREATED=true
start_container auth-check-db -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=writeopia \
  -v "$REPO_DIR/docker/postgres/init.sql:/docker-entrypoint-initdb.d/init.sql:ro" pgvector/pgvector:pg17
start_container auth-check-mailgun -v "$WORK:/h:ro" -v "$WORK/out:/out" \
  python:3.12-alpine python -I /h/mailgun.py
start_container auth-check-metadata -v "$WORK:/h:ro" python:3.12-alpine python -I /h/metadata.py

# init.sql runs on a server that only listens on its Unix socket: TCP answers once it's done.
for _ in $(seq 1 60); do
  docker exec "$DB" pg_isready -q -h 127.0.0.1 -U postgres -d writeopia 2>/dev/null && break
  sleep 1
done
docker exec "$DB" pg_isready -q -h 127.0.0.1 -U postgres -d writeopia \
  || { echo "FAIL  Postgres never got ready"; docker logs "$DB" 2>&1 | tail -20; exit 1; }

# An account made with Sign in with Apple, with the refresh token its deletion revokes: only
# Apple can make a real one.
docker exec "$DB" psql -q -U postgres -d writeopia -c "
  INSERT INTO user_entity (id, name, username, created_at, email, password, salt, status)
  VALUES ('apple-check-user', 'Apple Check', 'applecheck', 0, 'apple@native-check.test', 'x', 'x', 'ACTIVE');
  INSERT INTO external_identity (provider, subject, user_id, created_at, refresh_token, client_id)
  VALUES ('APPLE', 'apple-check-sub', 'apple-check-user', 0, 'check-refresh-token', 'io.writeopia.WriteopiaNative');" >/dev/null

curl_net() { docker run --rm --network "$NET" -v "$WORK:/h:ro" curlimages/curl -s --connect-timeout 2 --max-time 10 "$@"; }

# Starts the service as the container $APP. $1: the agent option for record mode (empty for
# test), $2: the JDBC URL, then extra docker run arguments.
start_app() {
  local agent=$1 jdbc=$2; shift 2
  local args=(--env-file "$WORK/app.env" -e "JDBC_URL=$jdbc"
    -e "JWT_PRIVATE_KEY=$(cat "$WORK/jwt.key")" -e "JWT_PUBLIC_KEY=$(cat "$WORK/jwt.pub")"
    -e "APPLE_KEY_ID=CHECK12345" -e "APPLE_PRIVATE_KEY=$(cat "$WORK/apple.p8")"
    -v "$WORK:/h" "$@")
  if [ "$MODE" = record ]; then
    start_container auth-check-app "${args[@]}" -v "$AUTH_DIR/build/libs:/app:ro" \
      --entrypoint java "$GRAALVM" "$agent" -jar /app/auth-all.jar
  else
    start_container auth-check-app "${args[@]}" "$IMAGE"
  fi
}
IMAGE=${2:-}

# The logs of the service may name a class the image lacks: on the JVM it would be there.
# Classes that are in no jar at all (optional providers like BouncyCastle, which Netty and the
# connector look for) are as absent on the JVM: native-image marks those, and they don't count.
native_errors() { grep -E "$NATIVE_ERRORS" | grep -v 'synthesized during native image building' || true; }
NATIVE_ERRORS='ClassNotFoundException|NoClassDefFoundError|MissingReflectionRegistration|MissingResourceRegistration|MissingJNIRegistration|UnsupportedFeatureError|NoSuchMethodException|NoSuchFieldException|ServiceConfigurationError'

# --- 1. The service on plain JDBC, through every flow
start_app -agentlib:native-image-agent=config-output-dir=/h/agent-out \
  "jdbc:postgresql://auth-check-db:5432/writeopia"
# Up to about a minute for the service to answer /health; nothing can pass if it never does.
ready=false
for _ in $(seq 1 30); do
  if curl_net --max-time 2 -o /dev/null http://auth-check-app:8080/health; then ready=true; break; fi
  sleep 1
done
if [ "$ready" != true ]; then
  echo "FAIL  the service never answered /health"
  echo "--- service logs:"; docker logs "$APP" 2>&1 | tail -40
  exit 1
fi

cat > calls.sh <<'EOF'
A=http://auth-check-app:8080; fails=0
EMAIL=check@native-check.test; USERNAME=nativecheck; PASSWORD='Check-password-1'; PASSWORD2='Check-password-2'; PASSWORD3='Check-password-3'
# Every request has timeouts: a service that stops answering fails the check, not hangs it.
req() { curl -s --connect-timeout 5 --max-time 30 "$@"; }
check() {
  name=$1; want=$2; shift 2
  got=$(req -D /tmp/headers -o /tmp/body -w '%{http_code}' "$@")
  if [ "$got" = "$want" ]; then echo "ok    $name ($got)"; else echo "FAIL  $name: got $got, want $want: $(head -c 300 /tmp/body)"; fails=1; fi
}
expect() { # $1: what, $2: a grep -E pattern the last body must match
  grep -qE "$2" /tmp/body && echo "ok    $1" || { echo "FAIL  $1: $(head -c 300 /tmp/body)"; fails=1; }
}
json() { sed -n "s/.*\"$1\" *: *\"\([^\"]*\)\".*/\1/p" /tmp/body | head -1; }
cookie() { sed -n "s/^[Ss]et-[Cc]ookie: $1=\([^;]*\).*/\1/p" /tmp/headers | tail -1; }
last_mail() { ls /h/out/mail-*.txt 2>/dev/null | sort | tail -1; }
mail_code() { # the 6-digit code in the last email, if it went to $1 with a subject matching $2
  m=$(last_mail); [ -n "$m" ] && grep -q "^to: $1" "$m" && grep -qE "^subject: .*$2" "$m" \
    && grep -oE '[0-9]{6}' "$m" | head -1
}
post() { url=$1; shift; check "$@" -H 'content-type: application/json' "$A$url"; }
push() { # a Pub/Sub push of {"userId": $2} to $1
  data=$(printf '{"userId":"%s"}' "$2" | base64 | tr -d '\n')
  check "push $1" 200 -H 'content-type: application/json' \
    -d "{\"message\":{\"data\":\"$data\",\"messageId\":\"1\"},\"subscription\":\"projects/native-check/subscriptions/x\"}" \
    "$A/api/auth/internal/events/$1"
}

check "health" 200 $A/health
check "api health" 200 $A/api/auth/health
check "version" 200 $A/api/auth/version
check "root" 200 $A/
check "CORS preflight" 200 -X OPTIONS -H 'Origin: https://app.writeopia.io' -H 'Access-Control-Request-Method: POST' $A/api/auth/login
check "JWKS" 200 $A/api/.well-known/jwks.json
expect "the JWKS has the RSA key" '"kty" *: *"RSA"'
check "legal document" 200 $A/api/auth/legal/terms
VERSION=$(json version)
check "desktop app version" 200 $A/api/auth/app/version
check "username available" 200 "$A/api/auth/username/available?username=$USERNAME"

# Sign-up: a code by email, then the account
post /api/auth/register/email/send "registration code" 200 -d "{\"email\":\"$EMAIL\"}"
CODE=$(mail_code "$EMAIL" "verification code")
[ -n "$CODE" ] && echo "ok    the code arrived at Mailgun" || { echo "FAIL  no code at Mailgun: $(cat "$(last_mail)" 2>/dev/null)"; fails=1; }
post /api/auth/register/email/verify "wrong code" 400 -d "{\"email\":\"$EMAIL\",\"code\":\"000000\"}"
post /api/auth/register/email/verify "code" 200 -d "{\"email\":\"$EMAIL\",\"code\":\"$CODE\"}"
post /api/auth/register "register" 201 -d "{\"name\":\"Native Check\",\"email\":\"$EMAIL\",\"username\":\"$USERNAME\",\"workspaceName\":\"Check space\",\"password\":\"$PASSWORD\",\"verificationCode\":\"$CODE\",\"acceptedLegalVersion\":\"$VERSION\"}"

# Logins and tokens
post /api/auth/login "login, wrong password" 401 -d "{\"identifier\":\"$EMAIL\",\"password\":\"nope\"}"
post /api/auth/login "login" 200 -d "{\"identifier\":\"$EMAIL\",\"password\":\"$PASSWORD\"}"
TOKEN=$(json accessToken); REFRESH=$(json refreshToken); USER_ID=$(json id)
USED_REFRESH=$REFRESH
post /api/auth/refresh "refresh" 200 -d "{\"refreshToken\":\"$REFRESH\"}"
CHILD_REFRESH=$(json refreshToken)
# A used token whose new one the app never got (its answer lost) is redeemed again...
post /api/auth/refresh "refresh with a used token, the new one unused" 200 -d "{\"refreshToken\":\"$USED_REFRESH\"}"
post /api/auth/refresh "refresh with the new token" 200 -d "{\"refreshToken\":\"$CHILD_REFRESH\"}"
TOKEN=$(json accessToken); REFRESH=$(json refreshToken)
# ...but no longer once the app has used the new one: that is a replay.
post /api/auth/refresh "refresh with a used token, the new one used" 401 -d "{\"refreshToken\":\"$USED_REFRESH\"}"
AUTH="X-Forwarded-Authorization: Bearer $TOKEN"
check "current user" 200 -H "$AUTH" $A/api/auth/user/current
expect "the current user is the new one" "\"$EMAIL\""
check "current user without a token" 401 $A/api/auth/user/current
check "subscription" 200 -H "$AUTH" $A/api/auth/subscription
check "username taken" 200 "$A/api/auth/username/available?username=$USERNAME"

# Web (cookie) login
post /api/auth/login/web "web login" 200 -d "{\"identifier\":\"$USERNAME\",\"password\":\"$PASSWORD\"}"
C_ACCESS=$(cookie writeopia_access); C_REFRESH=$(cookie writeopia_refresh)
[ -n "$C_ACCESS" ] && [ -n "$C_REFRESH" ] && echo "ok    web login sets the cookies" || { echo "FAIL  no auth cookies: $(cat /tmp/headers)"; fails=1; }
check "session status" 200 -b "writeopia_access=$C_ACCESS" $A/api/auth/session/status
check "web refresh" 200 -X POST -b "writeopia_refresh=$C_REFRESH" $A/api/auth/refresh/web
check "web logout" 200 -X POST -b "writeopia_access=$C_ACCESS;writeopia_refresh=$(cookie writeopia_refresh)" $A/api/auth/logout/web

# Workspaces and the export (a Cloud Run Job run, refused by Google for the fake token)
check "workspaces" 200 -H "$AUTH" $A/api/workspace/user
WORKSPACE=$(grep -oE '"id" *: *"[^"]*"' /tmp/body | head -1 | sed 's/.*"\([^"]*\)"$/\1/')
[ -n "$WORKSPACE" ] && echo "ok    the user has a workspace" || { echo "FAIL  no workspace: $(head -c 300 /tmp/body)"; fails=1; }
check "workspace users" 200 -H "$AUTH" "$A/api/workspace/$WORKSPACE/users"
check "workspace users, paginated" 200 -H "$AUTH" "$A/api/workspace/$WORKSPACE/users/paginated"
check "workspace users, search" 200 -H "$AUTH" "$A/api/workspace/$WORKSPACE/users/search?query=nat"
check "export" 500 -X POST -H "$AUTH" "$A/api/workspace/$WORKSPACE/export"

# Google sign-in: a token signed by no Google key. Google's keys are fetched to find that out;
# the logs (below) tell that apart from a download or TLS failure, which also answers 401.
GTOKEN="$(printf '{"alg":"RS256","kid":"native-check","typ":"JWT"}' | base64 | tr -d '=\n' | tr '+/' '-_').$(printf '{"sub":"1","aud":"check-client.apps.googleusercontent.com"}' | base64 | tr -d '=\n' | tr '+/' '-_').c2ln"
post /api/auth/login/google "Google sign-in, foreign token" 401 -d "{\"idToken\":\"$GTOKEN\"}"

# Apple sign-in, the same way: a token signed by no Apple key.
ATOKEN="$(printf '{"alg":"RS256","kid":"native-check","typ":"JWT"}' | base64 | tr -d '=\n' | tr '+/' '-_').$(printf '{"sub":"1","aud":"io.writeopia.WriteopiaNative"}' | base64 | tr -d '=\n' | tr '+/' '-_').c2ln"
post /api/auth/login/apple "Apple sign-in, foreign token" 401 -d "{\"identityToken\":\"$ATOKEN\",\"nonce\":\"n\"}"
# The relay of the Compose apps' Sign in with Apple: Apple's form post goes on to the desktop's
# loopback server with a 303, and a state naming no target of ours answers 400.
# Apple's page posts from its own origin, which the CORS plugin must not refuse.
check "Apple relay to the desktop" 303 -H 'content-type: application/x-www-form-urlencoded' \
  -H 'Origin: https://appleid.apple.com' \
  --data-urlencode 'state=d51234.AbCdEfGhIjKlMnOp' --data-urlencode 'code=c' --data-urlencode 'id_token=t' \
  --data-urlencode 'user={"name":{"firstName":"Ana","lastName":"Silva"}}' $A/api/auth/login/apple/callback
grep -qi '^location: http://127.0.0.1:51234/callback?.*name=Ana' /tmp/headers \
  && echo "ok    the relay redirects to the loopback server" \
  || { echo "FAIL  the relay redirects to the loopback server: $(grep -i '^location' /tmp/headers)"; fails=1; }
check "Apple relay, foreign state" 400 -H 'content-type: application/x-www-form-urlencoded' \
  --data-urlencode 'state=https://evil.example' --data-urlencode 'code=c' $A/api/auth/login/apple/callback
# Deleting the Apple account signs a client secret with the key and asks Apple to revoke the
# token; Apple refuses (the logs, below, tell). The gateway checked the bearer in production.
APPLE_AUTH="X-Forwarded-Authorization: Bearer $(printf '{"alg":"none"}' | base64 | tr -d '=\n' | tr '+/' '-_').$(printf '{"userId":"apple-check-user"}' | base64 | tr -d '=\n' | tr '+/' '-_').c2ln"
check "delete the Apple account" 202 -X DELETE -H "$APPLE_AUTH" $A/api/auth/account

# Password change while signed in
check "change password" 200 -X PUT -H "$AUTH" -H 'content-type: application/json' -d "{\"newPassword\":\"$PASSWORD2\"}" $A/api/auth/password/reset
post /api/auth/login "login, changed password" 200 -d "{\"identifier\":\"$EMAIL\",\"password\":\"$PASSWORD2\"}"

# Password reset by emailed code
post /api/auth/password/forgot "forgot password" 200 -d "{\"email\":\"$EMAIL\"}"
CODE=$(mail_code "$EMAIL" "password")
[ -n "$CODE" ] && echo "ok    the reset code arrived at Mailgun" || { echo "FAIL  no reset code at Mailgun: $(cat "$(last_mail)" 2>/dev/null)"; fails=1; }
post /api/auth/password/verify-code "reset code" 200 -d "{\"email\":\"$EMAIL\",\"code\":\"$CODE\"}"
post /api/auth/password/reset-with-code "reset password" 200 -d "{\"email\":\"$EMAIL\",\"code\":\"$CODE\",\"newPassword\":\"$PASSWORD3\"}"
post /api/auth/login "login, old password" 401 -d "{\"identifier\":\"$EMAIL\",\"password\":\"$PASSWORD2\"}"
post /api/auth/login "login, new password" 200 -d "{\"identifier\":\"$EMAIL\",\"password\":\"$PASSWORD3\"}"
REFRESH=$(json refreshToken)
post /api/auth/logout "logout" 200 -d "{\"refreshToken\":\"$REFRESH\"}"
check "logout everywhere" 200 -X POST -H "$AUTH" $A/api/auth/logout-all

# Account deletion: requested, every leg confirmed, then the goodbye email
check "delete account" 202 -X DELETE -H "$AUTH" $A/api/auth/account
post /api/auth/login "login while deleting" 403 -d "{\"identifier\":\"$EMAIL\",\"password\":\"$PASSWORD3\"}"
push workspaces-deleted "$USER_ID"
push media-deleted "$USER_ID"
push billing-cancelled "$USER_ID"
push account-deletion-finalized "$USER_ID"
m=$(last_mail)
grep -q "^subject: .*deleted" "$m" && echo "ok    the goodbye email went to Mailgun" || { echo "FAIL  no goodbye email: $(cat "$m")"; fails=1; }
post /api/auth/login "login after deletion" 401 -d "{\"identifier\":\"$EMAIL\",\"password\":\"$PASSWORD3\"}"
check "reconciliation" 200 -X POST $A/api/auth/internal/reconciliation/account-deletion
exit $fails
EOF
status=0
docker run --rm --network "$NET" -v "$WORK:/h:ro" --entrypoint sh curlimages/curl /h/calls.sh || status=$?

# What only the logs tell
logs=$(docker logs "$APP" 2>&1)
if grep -q 'UNAUTHENTICATED' <<<"$logs"; then
  echo "ok    export: the Cloud Run Admin API answered (refused the fake token)"
else
  echo "FAIL  export: the Cloud Run Admin API never answered"; status=1
fi
# jwks-rsa says "No key found in <url> with kid" only after downloading and parsing Google's keys
if grep -q 'Google login rejected:.*No key found in .* with kid native-check' <<<"$logs"; then
  echo "ok    Google sign-in: Google's keys were fetched and read (none signed the token)"
else
  echo "FAIL  Google sign-in: Google's keys were not fetched and read"
  grep 'Google login rejected' <<<"$logs" | head -3; status=1
fi
if grep -q 'Apple sign-in rejected:.*No key found in .* with kid native-check' <<<"$logs"; then
  echo "ok    Apple sign-in: Apple's keys were fetched and read (none signed the token)"
else
  echo "FAIL  Apple sign-in: Apple's keys were not fetched and read"
  grep 'Apple sign-in rejected' <<<"$logs" | head -3; status=1
fi
# Apple's answer to the request with the signed secret: "revoked" (Apple answers 200 even to a
# key it doesn't know) or "Apple revocation failed: <error>". Either way the key was read and
# the secret signed; "Could not reach Apple" or a missing key is a failure.
if grep -qE 'Apple token of user apple-check-user (revoked|not revoked: Apple revocation failed)' <<<"$logs"; then
  echo "ok    Apple revocation: the key was read, the secret signed and Apple answered"
else
  echo "FAIL  Apple revocation: no answer from Apple to a signed request"
  grep -E 'Apple token|APPLE_PRIVATE_KEY' <<<"$logs" | head -3; status=1
fi
if [ -n "$(native_errors <<<"$logs")" ]; then
  echo "FAIL  missing in the image:"; native_errors <<<"$logs" | sort -u | head -10; status=1
fi
if [ "$status" != 0 ]; then echo "--- service logs:"; tail -60 <<<"$logs"; fi

# The agent writes its files when the JVM exits
docker stop -t 30 "$APP" >/dev/null
docker rm "$APP" >/dev/null

# --- 2. The service on the Cloud SQL connector, the way Cloud Run starts it. It can't reach
# an instance (the Cloud SQL Admin API refuses the fake token), so it stops: this checks that
# the connector gets as far as asking Google.
start_app -agentlib:native-image-agent=config-merge-dir=/h/agent-out \
  "jdbc:postgresql:///writeopia?cloudSqlInstance=native-check:europe-west4:native-check&socketFactory=com.google.cloud.sql.postgres.SocketFactory"
for _ in $(seq 1 90); do
  [ "$(docker inspect -f '{{.State.Running}}' "$APP")" = true ] || break
  sleep 1
done
logs=$(docker logs "$APP" 2>&1)
# Google's 401 carries a WWW-Authenticate header the JDK's HTTP client fails to parse, so the
# refusal shows as "The Google Cloud SQL Admin API failed ... invalid start or end".
if grep -q 'Cloud SQL Admin API failed' <<<"$logs" \
  && ! grep -qE 'UnknownHostException|ConnectException|SSLHandshakeException' <<<"$logs"; then
  echo "ok    Cloud SQL connector: the Admin API answered (refused the fake token)"
else
  echo "FAIL  Cloud SQL connector: no answer from the Admin API"; status=1
fi
if [ -n "$(native_errors <<<"$logs")" ]; then
  echo "FAIL  missing in the image (connector):"; native_errors <<<"$logs" | sort -u | head -10; status=1
fi
if [ "$status" != 0 ]; then echo "--- connector logs:"; tail -40 <<<"$logs"; fi
docker stop -t 30 "$APP" >/dev/null 2>&1 || true

if [ "$MODE" = record ] && [ "$status" = 0 ]; then
  out="$AUTH_DIR/src/main/resources/META-INF/native-image/io.writeopia/auth"
  mkdir -p "$out"
  for f in reflect jni resource proxy serialization; do
    python3 -I "$WORK/normalize.py" \
      "agent-out/$f-config.json" "$out/$f-config.json"
  done
  echo "Recorded to $out: rebuild the jar, then the native image."
fi
exit "$status"
