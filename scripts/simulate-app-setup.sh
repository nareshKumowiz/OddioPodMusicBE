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
# Every API call is printed with its request and response. Tokens are secrets, so they are shortened.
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

# show <body>: prints it, with the tokens shortened.
show() {
  [ -n "$1" ] || { echo "(empty)"; return; }
  jq 'walk(if type == "object" then with_entries(
        if (.key | test("Token$")) then .value |= .[0:6] + "..." else . end)
      else . end)' <<< "$1" 2>/dev/null || echo "$1"
}

# show_request <method> <path> <Authorization header, as printed> <JSON body or "">
show_request() {
  printf '\n--> REQUEST   %s %s\n' "$1" "$BASE_URL$2"
  echo "    Authorization: $3"
  [ -z "$4" ] || show "$4"
}

# send <method> <path> <JSON body or ""> [curl arguments]: sets STATUS and BODY, prints nothing.
send() {
  local method=$1 path=$2 request=$3 response; shift 3
  [ -z "$request" ] || set -- "$@" -H 'Content-Type: application/json' -d @-
  response=$(printf '%s' "$request" \
    | curl -sS --cacert "$PKI_DIR/root.crt" -w '\n%{http_code}' -X "$method" "$@" "$BASE_URL$path") \
    || { echo "Cannot reach the server at $BASE_URL. Is it running?" >&2; exit 1; }
  STATUS=${response##*$'\n'}; BODY=${response%$'\n'*}
}

# show_response <expected status>: prints STATUS and BODY, and stops the script on any other status.
show_response() {
  printf '\n<-- RESPONSE  HTTP %s\n' "$STATUS"
  show "$BODY"
  [ "$STATUS" = "$1" ] || { echo "Expected HTTP $1, so the set-up stops here." >&2
    [ "$STATUS" != 400 ] || echo "Is the server running with SPRING_PROFILES_ACTIVE=dev?" >&2; exit 1; }
}

step "1. Sign up $EMAIL with Google (simulated)"
ID_TOKEN=$("$(dirname "$0")/simulate-google-token.sh" "$EMAIL" "$NAME")
REQUEST=$(jq -n --arg t "$ID_TOKEN" '{provider: "GOOGLE", idToken: $t}')
show_request POST /api/v1/auth/login "none" "$REQUEST"
send POST /api/v1/auth/login "$REQUEST"
show_response 200
mkdir -p "$APP_DIR" "$OUT_DIR"
(umask 077; echo "$BODY" | jq .tokens > "$APP_DIR/session.json")
ACCESS_TOKEN=$(echo "$BODY" | jq -r .tokens.accessToken)
APP=(-H "Authorization: Bearer $ACCESS_TOKEN")
APP_SHOWN="Bearer ${ACCESS_TOKEN:0:6}... (the access token from the sign-up)"

echo; echo "Check that this user has no pod yet:"
show_request GET /api/v1/users/me/devices "$APP_SHOWN" ""
send GET /api/v1/users/me/devices "" "${APP[@]}"
show_response 200
[ "$(echo "$BODY" | jq length)" = 0 ] || {
  echo "This user already has the pod $(echo "$BODY" | jq -r '.[0].deviceId'), and a user can have only one." >&2
  echo "Use another email, or none to get a new user." >&2; exit 1; }

step "2. Get a claim token"
show_request POST /api/v1/users/me/claim-tokens "$APP_SHOWN" ""
send POST /api/v1/users/me/claim-tokens "" "${APP[@]}"
show_response 201
CLAIM=$BODY

step "3. Send the Wi-Fi details and the claim token to the pod (BLE, simulated)"
# Written under another name first, so that a waiting pod never reads half a message.
(umask 077; echo "$CLAIM" | jq --arg s "${WIFI_SSID:-MyHomeWiFi}" --arg p "${WIFI_PASSWORD:-test-password}" \
  '{ssid: $s, password: $p, claimToken}' > "$MESSAGE.tmp")
mv "$MESSAGE.tmp" "$MESSAGE"
jq '.password = "***" | .claimToken |= .[0:6] + "..."' "$MESSAGE"

step "4. Wait for the pod to appear in the account"
echo "Now run scripts/simulate-pod-setup.sh in a second terminal, if it is not running yet."
show_request GET /api/v1/users/me/devices "$APP_SHOWN" ""
echo "(sent every 2 seconds until the pod appears; only the last response is shown)"
END=$((SECONDS + ${WAIT_SECONDS:-300}))
while :; do
  send GET /api/v1/users/me/devices "" "${APP[@]}"
  { [ "$STATUS" = 200 ] && [ "$(echo "$BODY" | jq length)" = 0 ]; } || break
  [ "$SECONDS" -lt "$END" ] || { echo "The pod did not appear in time. See the pod's terminal." >&2; exit 1; }
  sleep 2
done
show_response 200
step "Done. $EMAIL now has a pod."
