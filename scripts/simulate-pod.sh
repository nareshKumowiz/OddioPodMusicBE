#!/usr/bin/env bash
#
# Plays the mobile app and a pod through onboarding phases 1 and 2, against a running server with
# the "dev" profile:
#
#   Phase 1  app:  POST /api/v1/auth/login with a simulated Google sign-in -> access token
#            app:  POST /api/v1/users/me/claim-tokens       -> claimToken
#   Phase 2  pod:  make a P-256 key and CSR (CN=esp32-<mac>)
#            pod:  POST /api/v1/devices/provision with the claim cert -> permanent certificate
#   After    pod:  GET  /api/v1/files with its own certificate, download a file in 4 KB parts,
#                  check the SHA-256; then show that the claim token cannot be used again.
#
# Usage:  scripts/simulate-pod.sh [mac]      mac: 12 hex digits, random if left out
# Env:    BASE_URL (default https://localhost:8443), PKI_DIR (default ./dev-pki),
#         OUT_DIR (default ./pod-sim), EMAIL (default random)
# Needs:  curl, openssl, jq.
set -euo pipefail

BASE_URL="${BASE_URL:-https://localhost:8443}"
export PKI_DIR="${PKI_DIR:-./dev-pki}"
MAC="$(echo "${1:-$(openssl rand -hex 6)}" | tr -d ':-' | tr 'A-F' 'a-f')"
DEVICE_ID="esp32-$MAC"
POD="${OUT_DIR:-./pod-sim}/$DEVICE_ID"
EMAIL="${EMAIL:-pod-tester-$(date +%s)-$RANDOM@example.com}"

[[ "$MAC" =~ ^[0-9a-f]{12}$ ]] || { echo "MAC must be 12 hex digits, got '$MAC'" >&2; exit 1; }
for f in root.crt claim.crt claim.key; do
  [ -f "$PKI_DIR/$f" ] || { echo "Missing $PKI_DIR/$f. Run scripts/dev-pki.sh first." >&2; exit 1; }
done
mkdir -p "$POD"

# The pod pins the root CA and never skips server certificate checks.
api() { curl -sS --cacert "$PKI_DIR/root.crt" "$@"; }
step() { printf '\n\033[1m== %s\033[0m\n' "$*"; }

step "Phase 1: app signs in $EMAIL with Google (simulated)"
ID_TOKEN=$("$(dirname "$0")/simulate-google-token.sh" "$EMAIL" "Pod Tester")
LOGIN=$(api --fail-with-body -X POST "$BASE_URL/api/v1/auth/login" -H 'Content-Type: application/json' \
  -d "$(jq -n --arg t "$ID_TOKEN" '{provider: "GOOGLE", idToken: $t}')") \
  || { echo "$LOGIN" >&2; echo "Is the server running with SPRING_PROFILES_ACTIVE=dev?" >&2; exit 1; }
echo "$LOGIN" | jq '{userId, email, newUser}'
APP=(-H "Authorization: Bearer $(echo "$LOGIN" | jq -r .tokens.accessToken)")

step "Phase 1: app gets a claim token"
CLAIM=$(api -f -X POST "${APP[@]}" "$BASE_URL/api/v1/users/me/claim-tokens")
echo "$CLAIM" | jq '.claimToken |= .[0:6] + "..."'
CLAIM_TOKEN=$(echo "$CLAIM" | jq -r .claimToken)
echo "(The app would now send {ssid, password, claimToken} to the pod over BLE.)"

step "Phase 2: pod $DEVICE_ID makes its key pair and CSR"
openssl ecparam -name prime256v1 -genkey -noout -out "$POD/device.key"
openssl req -new -key "$POD/device.key" -subj "/CN=$DEVICE_ID" -out "$POD/device.csr" \
  -config <(printf '[req]\ndistinguished_name=dn\n[dn]\n')
openssl req -in "$POD/device.csr" -noout -subject

step "Phase 2: pod calls /devices/provision with the claim certificate"
REQUEST=$(jq -n --rawfile csr "$POD/device.csr" --arg t "$CLAIM_TOKEN" '{csrPem: $csr, claimToken: $t}')
RESPONSE=$(api -w '\n%{http_code}' -X POST "$BASE_URL/api/v1/devices/provision" \
  --cert "$PKI_DIR/claim.crt" --key "$PKI_DIR/claim.key" -H 'Content-Type: application/json' -d "$REQUEST")
STATUS=$(echo "$RESPONSE" | tail -n1); BODY=$(echo "$RESPONSE" | sed '$d')
echo "HTTP $STATUS"
[ "$STATUS" = 201 ] || { echo "$BODY" | jq . >&2 || echo "$BODY" >&2; exit 1; }
echo "$BODY" | jq '{deviceId, certSerialNumber, certThumbprint, certExpiresAt}'
echo "$BODY" | jq -r .certificatePem > "$POD/device.crt"
echo "$BODY" | jq -r .issuerChainPem > "$POD/issuer-chain.crt"
openssl x509 -in "$POD/device.crt" -noout -subject -issuer -enddate
echo "(The pod saves device.key and device.crt in certs_nvs and reconnects with them.)"

step "App checks the user's devices"
api -f "${APP[@]}" "$BASE_URL/api/v1/users/me/devices" | jq .

step "Normal mode: pod lists files with its own certificate"
DEV=(--cert "$POD/device.crt" --key "$POD/device.key")
FILES=$(api -f "${DEV[@]}" "$BASE_URL/api/v1/files")
echo "$FILES" | jq .
NAME=$(echo "$FILES" | jq -r '.[0].name // empty')
if [ -n "$NAME" ]; then
  step "Pod downloads '$NAME' in 4 KB parts and checks the SHA-256"
  URL="$BASE_URL/api/v1/files/$(jq -rn --arg n "$NAME" '$n|@uri')"
  HEADERS=$(api -f "${DEV[@]}" -I "$URL")
  SIZE=$(echo "$HEADERS" | tr -d '\r' | awk -F': ' 'tolower($1)=="content-length"{print $2}')
  EXPECTED=$(echo "$HEADERS" | tr -d '\r' | awk -F': ' 'tolower($1)=="x-file-sha256"{print $2}')
  : > "$POD/download.bin"
  for ((start = 0; start < SIZE; start += 4096)); do
    api -f "${DEV[@]}" -H "Range: bytes=$start-$((start + 4095))" "$URL" >> "$POD/download.bin"
  done
  ACTUAL=$(openssl dgst -sha256 -r "$POD/download.bin" | cut -d' ' -f1)
  echo "size $SIZE bytes, $(( (SIZE + 4095) / 4096 )) parts"
  echo "expected $EXPECTED"
  echo "actual   $ACTUAL"
  [ "$EXPECTED" = "$ACTUAL" ] && echo "SHA-256 OK" || { echo "SHA-256 MISMATCH" >&2; exit 1; }
else
  echo "(No music files on the server, so nothing to download.)"
fi

step "Checks that should fail"
code() { api -o /dev/null -w '%{http_code}' "$@"; }
echo "reuse the claim token:           HTTP $(code -X POST "$BASE_URL/api/v1/devices/provision" \
  --cert "$PKI_DIR/claim.crt" --key "$PKI_DIR/claim.key" -H 'Content-Type: application/json' -d "$REQUEST") (expect 403)"
echo "files with the claim certificate: HTTP $(code --cert "$PKI_DIR/claim.crt" --key "$PKI_DIR/claim.key" "$BASE_URL/api/v1/files") (expect 403)"
echo "files with no certificate:        HTTP $(code "$BASE_URL/api/v1/files") (expect 403)"

step "Done. Pod files are in $POD"
