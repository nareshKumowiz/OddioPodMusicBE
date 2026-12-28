#!/usr/bin/env bash
#
# Plays the mobile app signing in with Google, against a running server with the "dev" profile:
#
#   1. Google SDK:  gives the app an ID token              (scripts/simulate-google-token.sh)
#   2. app:         POST /api/v1/auth/login                 -> access token and refresh token
#   3. app:         POST /api/v1/users/me/claim-tokens      with the access token
#   4. app:         GET  /api/v1/users/me/devices           with the access token
#   5. app:         POST /api/v1/auth/refresh               -> new access token and refresh token
#   6. app:         sign in again (same user), then POST /api/v1/auth/logout
#   7. checks that should fail: forged, expired and foreign tokens, no token, used-up session
#
# Usage:  scripts/simulate-app.sh [email] [name]     email: random if left out
# Env:    BASE_URL (default https://localhost:8443), PKI_DIR (default ./dev-pki),
#         OUT_DIR (default ./app-sim): the session is saved there, to try other calls by hand
# Needs:  curl, openssl, jq.
set -euo pipefail

BASE_URL="${BASE_URL:-https://localhost:8443}"
export PKI_DIR="${PKI_DIR:-./dev-pki}"
OUT_DIR="${OUT_DIR:-./app-sim}"
EMAIL="${1:-app-tester-$(date +%s)-$RANDOM@example.com}"
NAME="${2:-App Tester}"
GOOGLE="$(dirname "$0")/simulate-google-token.sh"
[ -f "$PKI_DIR/root.crt" ] || { echo "Missing $PKI_DIR/root.crt. Run scripts/dev-pki.sh first." >&2; exit 1; }

FAILED=0
step() { printf '\n\033[1m== %s\033[0m\n' "$*"; }
api() { curl -sS --cacert "$PKI_DIR/root.crt" -H 'Content-Type: application/json' "$@"; }

# call <expected status> <curl arguments>: sets BODY, stops the script on any other status.
call() {
  local expected=$1 response status; shift
  response=$(api -w '\n%{http_code}' "$@"); status=${response##*$'\n'}; BODY=${response%$'\n'*}
  echo "HTTP $status"
  [ "$status" = "$expected" ] || { echo "Expected HTTP $expected. The server said:" >&2; echo "$BODY" >&2; exit 1; }
}
# refused <what> <expected status> <curl arguments>
refused() {
  local what=$1 expected=$2 status; shift 2
  status=$(api -o /dev/null -w '%{http_code}' "$@")
  [ "$status" = "$expected" ] && echo "OK    $what: HTTP $status" \
    || { echo "WRONG $what: HTTP $status, expected $expected"; FAILED=1; }
}
login() { jq -n --arg t "$1" '{provider: "GOOGLE", idToken: $t}'; }
with_refresh() { jq -n --arg t "$1" '{refreshToken: $t}'; }
short='walk(if type == "object" then with_entries(if .key | test("Token$") then .value |= .[0:12] + "..." else . end) else . end)'

step "Google SDK gives the app an ID token for $EMAIL"
ID_TOKEN=$("$GOOGLE" "$EMAIL" "$NAME")
echo "${ID_TOKEN:0:40}... (simulated)"

step "App signs in to our server with it"
call 200 -X POST "$BASE_URL/api/v1/auth/login" -d "$(login "$ID_TOKEN")"
LOGIN=$BODY
echo "$LOGIN" | jq "$short"
ACCESS=$(echo "$LOGIN" | jq -r .tokens.accessToken); REFRESH=$(echo "$LOGIN" | jq -r .tokens.refreshToken)
USER_ID=$(echo "$LOGIN" | jq -r .userId)

step "App asks for a claim token, with its access token"
call 201 -X POST "$BASE_URL/api/v1/users/me/claim-tokens" -H "Authorization: Bearer $ACCESS"
echo "$BODY" | jq '.claimToken |= .[0:12] + "..."'

step "App lists the user's pods"
call 200 "$BASE_URL/api/v1/users/me/devices" -H "Authorization: Bearer $ACCESS"
echo "$BODY" | jq -c .

step "Access token expired: app gets a new one with its refresh token"
call 200 -X POST "$BASE_URL/api/v1/auth/refresh" -d "$(with_refresh "$REFRESH")"
SESSION=$BODY
echo "$SESSION" | jq "$short"
ACCESS=$(echo "$SESSION" | jq -r .accessToken)
call 200 "$BASE_URL/api/v1/users/me/devices" -H "Authorization: Bearer $ACCESS"

step "Same Google account signs in again: same user, not a new one"
call 200 -X POST "$BASE_URL/api/v1/auth/login" -d "$(login "$("$GOOGLE" "$EMAIL" "$NAME")")"
echo "$BODY" | jq -c '{userId, newUser}'
[ "$(echo "$BODY" | jq -r '.userId + " " + (.newUser | tostring)')" = "$USER_ID false" ] \
  || { echo "WRONG expected user $USER_ID and newUser false"; FAILED=1; }
SECOND_REFRESH=$(echo "$BODY" | jq -r .tokens.refreshToken)

step "App logs that second session out"
call 204 -X POST "$BASE_URL/api/v1/auth/logout" -d "$(with_refresh "$SECOND_REFRESH")"

step "Checks that should fail"
IFS=. read -r H C S <<< "$ID_TOKEN"
OTHER=$("$GOOGLE" "someone-else@example.com"); OTHER_CLAIMS=$(echo "$OTHER" | cut -d. -f2)
refused "ID token changed to another person " 401 -X POST "$BASE_URL/api/v1/auth/login" -d "$(login "$H.$OTHER_CLAIMS.$S")"
refused "expired ID token                   " 401 -X POST "$BASE_URL/api/v1/auth/login" -d "$(login "$(EXPIRES_IN=-3600 "$GOOGLE" "$EMAIL")")"
refused "ID token made for another app      " 401 -X POST "$BASE_URL/api/v1/auth/login" -d "$(login "$(AUD=another-app "$GOOGLE" "$EMAIL")")"
refused "claim token without an access token" 401 -X POST "$BASE_URL/api/v1/users/me/claim-tokens"
refused "Google ID token as access token    " 401 "$BASE_URL/api/v1/users/me/devices" -H "Authorization: Bearer $ID_TOKEN"
refused "refresh after logout               " 401 -X POST "$BASE_URL/api/v1/auth/refresh" -d "$(with_refresh "$SECOND_REFRESH")"
refused "music files with an access token   " 403 "$BASE_URL/api/v1/files" -H "Authorization: Bearer $ACCESS"
[ "$FAILED" = 0 ] || { echo "Some checks went wrong." >&2; exit 1; }

mkdir -p "$OUT_DIR"
(umask 077; echo "$SESSION" > "$OUT_DIR/session.json")
step "Done. $EMAIL is still signed in; the tokens are in $OUT_DIR/session.json"
