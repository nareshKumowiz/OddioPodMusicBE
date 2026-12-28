#!/usr/bin/env bash
#
# Plays the mobile app setting up a new pod. Run it together with scripts/simulate-pod-setup.sh,
# which plays the pod, in a second terminal. Needs a running server with the "dev" profile.
#
#   1. sign up with a simulated Google sign-in      POST /api/v1/auth/login
#   2. get a claim token                            POST /api/v1/users/me/claim-tokens
#   3. send the Wi-Fi details and the claim token to the pod. The real app does this over BLE;
#      here it is a file, pod-sim/ble-message.json
#   4. wait until the pod is in the user's account  GET  /api/v1/users/me/devices
#
# Usage:  scripts/simulate-app-setup.sh [email] [name]     email: random (a new user) if left out
# Env:    WIFI_SSID, WIFI_PASSWORD (only passed on, never used to connect; do not use a real password),
#         BASE_URL (default https://localhost:8443), PKI_DIR (default ./dev-pki),
#         APP_DIR (default ./app-sim), OUT_DIR (default ./pod-sim), WAIT_SECONDS (default 300)
# Needs:  curl, openssl, jq.
set -euo pipefail

BASE_URL="${BASE_URL:-https://localhost:8443}"
export PKI_DIR="${PKI_DIR:-./dev-pki}"
APP_DIR="${APP_DIR:-./app-sim}"
OUT_DIR="${OUT_DIR:-./pod-sim}"
MESSAGE="$OUT_DIR/ble-message.json"
EMAIL="${1:-user-$(date +%s)-$RANDOM@example.com}"
NAME="${2:-App Tester}"
[ -f "$PKI_DIR/root.crt" ] || { echo "Missing $PKI_DIR/root.crt. Run scripts/dev-pki.sh first." >&2; exit 1; }

step() { printf '\n\033[1m[APP] %s\033[0m\n' "$*"; }

# call <expected status> <curl arguments>: sets BODY, stops the script on any other status.
call() {
  local expected=$1 response status; shift
  response=$(curl -sS --cacert "$PKI_DIR/root.crt" -H 'Content-Type: application/json' -w '\n%{http_code}' "$@") \
    || { echo "Cannot reach the server at $BASE_URL. Is it running?" >&2; exit 1; }
  status=${response##*$'\n'}; BODY=${response%$'\n'*}
  [ "$status" = "$expected" ] || { echo "HTTP $status. The server said:" >&2; echo "$BODY" >&2
    [ "$status" != 400 ] || echo "Is the server running with SPRING_PROFILES_ACTIVE=dev?" >&2; exit 1; }
}

step "1. Sign up $EMAIL with Google (simulated)"
ID_TOKEN=$("$(dirname "$0")/simulate-google-token.sh" "$EMAIL" "$NAME")
call 200 -X POST "$BASE_URL/api/v1/auth/login" -d "$(jq -n --arg t "$ID_TOKEN" '{provider: "GOOGLE", idToken: $t}')"
echo "$BODY" | jq '{userId, email, name, newUser}'
mkdir -p "$APP_DIR" "$OUT_DIR"
(umask 077; echo "$BODY" | jq .tokens > "$APP_DIR/session.json")
APP=(-H "Authorization: Bearer $(echo "$BODY" | jq -r .tokens.accessToken)")

call 200 "${APP[@]}" "$BASE_URL/api/v1/users/me/devices"
[ "$(echo "$BODY" | jq length)" = 0 ] || {
  echo "This user already has the pod $(echo "$BODY" | jq -r '.[0].deviceId'), and a user can have only one." >&2
  echo "Use another email, or none to get a new user." >&2; exit 1; }

step "2. Get a claim token"
call 201 -X POST "${APP[@]}" "$BASE_URL/api/v1/users/me/claim-tokens"
CLAIM=$BODY
echo "$CLAIM" | jq '.claimToken |= .[0:6] + "..."'

step "3. Send the Wi-Fi details and the claim token to the pod (BLE, simulated)"
# Written under another name first, so that a waiting pod never reads half a message.
(umask 077; echo "$CLAIM" | jq --arg s "${WIFI_SSID:-MyHomeWiFi}" --arg p "${WIFI_PASSWORD:-test-password}" \
  '{ssid: $s, password: $p, claimToken}' > "$MESSAGE.tmp")
mv "$MESSAGE.tmp" "$MESSAGE"
jq '.password = "***" | .claimToken |= .[0:6] + "..."' "$MESSAGE"

step "4. Wait for the pod to appear in the account"
echo "Now run scripts/simulate-pod-setup.sh in a second terminal, if it is not running yet."
END=$((SECONDS + ${WAIT_SECONDS:-300}))
while :; do
  call 200 "${APP[@]}" "$BASE_URL/api/v1/users/me/devices"
  [ "$(echo "$BODY" | jq length)" = 0 ] || break
  [ "$SECONDS" -lt "$END" ] || { echo "The pod did not appear in time. See the pod's terminal." >&2; exit 1; }
  sleep 2
done
echo "$BODY" | jq '.[0] | {deviceId, status, provisionedAt, lastSeenAt}'
step "Done. $EMAIL now has a pod."
