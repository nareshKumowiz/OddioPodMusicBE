#!/usr/bin/env bash
#
# Plays a new pod being set up. Run it together with scripts/simulate-app-setup.sh, which plays the
# mobile app, in a second terminal. Either one can be started first.
#
#   1. wait for the app's message with the Wi-Fi details and the claim token (BLE, here a file)
#   2. join the Wi-Fi (simulated: only checks that the server can be reached)
#   3. make a P-256 key pair and a CSR. The private key never leaves the pod
#   4. provision with the shared claim certificate   POST /api/v1/devices/provision
#   5. save and check the pod's own certificate
#   6. list the music files with that certificate    GET  /api/v1/files
#
# Every API call is printed with its request and response. The claim token (a secret) and the
# certificates are shortened; the full CSR and certificates are in the pod's folder.
#
# Usage:  scripts/simulate-pod-setup.sh [mac]      mac: 12 hex digits, random if left out
# Env:    BASE_URL (default https://localhost:8443), PKI_DIR (default ./dev-pki),
#         OUT_DIR (default ./pod-sim), WAIT_SECONDS (default 300)
# Needs:  curl, openssl, jq.
set -euo pipefail

BASE_URL="${BASE_URL:-https://localhost:8443}"
PKI_DIR="${PKI_DIR:-./dev-pki}"
OUT_DIR="${OUT_DIR:-./pod-sim}"
MESSAGE="$OUT_DIR/ble-message.json"
MAC="$(echo "${1:-$(openssl rand -hex 6)}" | tr -d ':-' | tr 'A-F' 'a-f')"
DEVICE_ID="esp32-$MAC"
POD="$OUT_DIR/$DEVICE_ID"

[[ "$MAC" =~ ^[0-9a-f]{12}$ ]] || { echo "MAC must be 12 hex digits, got '$MAC'" >&2; exit 1; }
# What the real pod has in its firmware from the factory.
for f in root.crt claim.crt claim.key; do
  [ -f "$PKI_DIR/$f" ] || { echo "Missing $PKI_DIR/$f. Run scripts/dev-pki.sh first." >&2; exit 1; }
done

# The pod pins the root CA and never skips server certificate checks.
api() { curl -sS --cacert "$PKI_DIR/root.crt" "$@"; }
step() { printf '\n\033[1m[POD] %s\033[0m\n' "$*"; }

# show <body>: prints it, with the claim token and certificates shortened.
show() {
  [ -n "$1" ] || { echo "(empty)"; return; }
  jq 'if type == "object" and has("claimToken") then .claimToken |= .[0:6] + "..." else . end
    | walk(if type == "string" and startswith("-----BEGIN") then .[0:60] + "... (\(length) characters)" else . end)' \
    <<< "$1" 2>/dev/null || echo "$1"
}

# call <method> <path> <client certificate, in words> <JSON body or ""> [curl arguments]
# Makes one API call and prints its request and response. Sets STATUS and BODY.
call() {
  local method=$1 path=$2 certificate=$3 request=$4 response; shift 4
  printf '\n--> REQUEST   %s %s\n' "$method" "$BASE_URL$path"
  echo "    Client certificate: $certificate"
  if [ -n "$request" ]; then
    show "$request"
    set -- "$@" -H 'Content-Type: application/json' -d @-
  fi
  response=$(printf '%s' "$request" | api -w '\n%{http_code}' -X "$method" "$@" "$BASE_URL$path") \
    || { echo "Cannot reach the server at $BASE_URL. Is it running?" >&2; exit 1; }
  STATUS=${response##*$'\n'}; BODY=${response%$'\n'*}
  printf '\n<-- RESPONSE  HTTP %s\n' "$STATUS"
  show "$BODY"
}

step "1. $DEVICE_ID waits for the app's message (BLE, simulated)"
[ -f "$MESSAGE" ] || echo "Run scripts/simulate-app-setup.sh in another terminal, if it is not running yet."
END=$((SECONDS + ${WAIT_SECONDS:-300}))
until [ -f "$MESSAGE" ]; do
  [ "$SECONDS" -lt "$END" ] || { echo "No message from the app." >&2; exit 1; }
  sleep 1
done
CLAIM_TOKEN=$(jq -r .claimToken "$MESSAGE")
echo "Got the Wi-Fi details and claim token ${CLAIM_TOKEN:0:6}..."

step "2. Join the Wi-Fi '$(jq -r .ssid "$MESSAGE")' (simulated) and check that the server can be reached"
call GET /actuator/health "none" "" -m 10
[ "$STATUS" = 200 ] || { echo "The server is running but not healthy." >&2; exit 1; }

step "3. Make a key pair and a CSR"
mkdir -p "$POD"
(umask 077; openssl ecparam -name prime256v1 -genkey -noout -out "$POD/device.key")
openssl req -new -key "$POD/device.key" -subj "/CN=$DEVICE_ID" -out "$POD/device.csr" \
  -config <(printf '[req]\ndistinguished_name=dn\n[dn]\n')
openssl req -in "$POD/device.csr" -noout -subject

step "4. Call the provisioning API with the shared claim certificate and the claim token"
REQUEST=$(jq -n --rawfile csr "$POD/device.csr" --arg t "$CLAIM_TOKEN" '{csrPem: $csr, claimToken: $t}')
call POST /api/v1/devices/provision "claim.crt (CN=fleet-claim-cert, the same in every pod)" "$REQUEST" \
  --cert "$PKI_DIR/claim.crt" --key "$PKI_DIR/claim.key"
# The message is no longer useful once the server has accepted or refused its claim token.
case "$STATUS" in 201 | 400 | 403 | 409) rm -f "$MESSAGE" ;; esac
[ "$STATUS" = 201 ] || {
  echo "Not provisioned. To try again, run scripts/simulate-app-setup.sh for a new claim token, then this script." >&2
  [ "$STATUS" != 409 ] || echo "If the pod id is taken, use another MAC, or none to get a random one." >&2
  exit 1; }

step "5. Save the certificates and check them"
echo "$BODY" | jq -r .certificatePem > "$POD/device.crt"
echo "$BODY" | jq -r .issuerChainPem > "$POD/issuer-chain.crt"
openssl verify -CAfile "$PKI_DIR/root.crt" -untrusted "$POD/issuer-chain.crt" "$POD/device.crt"

step "6. List the music files with the pod's own certificate"
call GET /api/v1/files "device.crt (CN=$DEVICE_ID, this pod's own)" "" \
  --cert "$POD/device.crt" --key "$POD/device.key"
[ "$STATUS" = 200 ] || { echo "The server refused the pod's certificate." >&2; exit 1; }
[ "$(echo "$BODY" | jq length)" != 0 ] || echo "(no music files on the server)"

step "Done. The pod's key and certificates are in $POD"
