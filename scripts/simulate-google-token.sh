#!/usr/bin/env bash
#
# Prints an ID token like the one the Google SDK gives the app, but signed with the local simulator
# key instead of Google's. Only a server running with the "dev" profile accepts it.
#
# Usage:  scripts/simulate-google-token.sh [email] [name]
# Env:    PKI_DIR (default ./dev-pki)
#         SUB             Google's permanent id for the person (default: made from the email, so the
#                         same email is always the same Google account)
#         AUD             our app's client id at Google (default oddiopod-simulator)
#         EXPIRES_IN      seconds, may be negative (default 3600)
#         EMAIL_VERIFIED  true or false (default true)
# Needs:  openssl, jq.
set -euo pipefail

PKI_DIR="${PKI_DIR:-./dev-pki}"
KEY="$PKI_DIR/google-simulator.key"
EMAIL="${1:-app-tester@example.com}"
NAME="${2:-App Tester}"
[ -f "$KEY" ] || { echo "Missing $KEY. Run scripts/dev-pki.sh first." >&2; exit 1; }

base64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

SUB="${SUB:-$(printf %s "$EMAIL" | openssl dgst -sha256 -r | tr -dc '0-9' | cut -c1-21)}"
NOW=$(date +%s)
HEADER=$(jq -cn '{alg: "RS256", kid: "google-simulator", typ: "JWT"}' | tr -d '\n' | base64url)
CLAIMS=$(jq -cn --arg sub "$SUB" --arg aud "${AUD:-oddiopod-simulator}" --arg email "$EMAIL" --arg name "$NAME" \
  --argjson verified "${EMAIL_VERIFIED:-true}" --argjson iat "$NOW" --argjson exp "$((NOW + ${EXPIRES_IN:-3600}))" \
  '{iss: "https://accounts.google.com", azp: $aud, aud: $aud, sub: $sub, email: $email,
    email_verified: $verified, name: $name, iat: $iat, exp: $exp}' | tr -d '\n' | base64url)
SIGNATURE=$(printf '%s.%s' "$HEADER" "$CLAIMS" | openssl dgst -sha256 -sign "$KEY" -binary | base64url)
printf '%s.%s.%s\n' "$HEADER" "$CLAIMS" "$SIGNATURE"
