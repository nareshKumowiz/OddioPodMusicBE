#!/usr/bin/env bash
#
# Creates a DEV-ONLY PKI for testing OddioPod onboarding (design doc sections 2 and 7):
#
#   root.crt / root.key                  Root CA, ECDSA P-384, 20 years. Pin root.crt in the pod.
#   intermediate.crt / intermediate.key  Device CA, ECDSA P-256, pathlen:0. Signs pod certificates.
#   ca-chain.crt                         intermediate + root: the server trusts client certs from these.
#   server.crt / server.key              TLS certificate of the backend, signed by the root.
#   claim.crt / claim.key                Shared claim certificate (CN=fleet-claim-cert) for the firmware.
#   jwt.secret                           Signs the access tokens of app users.
#   google-simulator.key / -jwks.json    Signs simulated Google sign-ins; accepted by the dev profile only.
#
# Usage:  scripts/dev-pki.sh [output-dir]          (default: ./dev-pki)
#   Extra names for the server certificate, e.g. the Mac's LAN IP so a real ESP32 can connect:
#   SERVER_SANS="IP:192.168.1.20,DNS:my-mac.local" scripts/dev-pki.sh
#
# Existing files are kept. Delete server.crt to re-issue it with new names; delete the whole folder
# to start over (pods provisioned with the old CA then stop working).
#
# Never use these keys in production: the root key must be created and kept offline, and the
# intermediate key should live in AWS KMS.
set -euo pipefail

OUT="${1:-./dev-pki}"
CLAIM_CN="${CLAIM_CN:-fleet-claim-cert}"
mkdir -p "$OUT"
cd "$OUT"
umask 077

ec_key() { # file curve
  [ -f "$1" ] && return
  openssl ecparam -name "$2" -genkey -noout | openssl pkcs8 -topk8 -nocrypt -out "$1"
}

sign() { # csr out ca-cert ca-key days extfile section
  openssl x509 -req -in "$1" -out "$2" -CA "$3" -CAkey "$4" -days "$5" -sha256 \
    -set_serial "0x$(openssl rand -hex 16)" -extfile "$6" -extensions "$7" 2>/dev/null
}

SANS="DNS:localhost,IP:127.0.0.1,DNS:host.docker.internal${SERVER_SANS:+,$SERVER_SANS}"
cat > ext.cnf <<CNF
[req]
distinguished_name = dn

[dn]

[root]
basicConstraints = critical, CA:true
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash

[intermediate]
basicConstraints = critical, CA:true, pathlen:0
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid

[server]
basicConstraints = critical, CA:false
keyUsage = critical, digitalSignature
extendedKeyUsage = serverAuth
subjectAltName = $SANS
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid

[claim]
basicConstraints = critical, CA:false
keyUsage = critical, digitalSignature
extendedKeyUsage = clientAuth
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid
CNF

if [ ! -f root.crt ]; then
  echo "Creating root CA"
  ec_key root.key secp384r1
  openssl req -new -x509 -config ext.cnf -extensions root -key root.key -out root.crt -days 7300 -sha384 \
    -subj "/O=OddioPod DEV/CN=OddioPod DEV Root CA"
fi

if [ ! -f intermediate.crt ]; then
  echo "Creating intermediate (device) CA"
  ec_key intermediate.key prime256v1
  openssl req -new -config ext.cnf -key intermediate.key -subj "/O=OddioPod DEV/CN=OddioPod DEV Device CA" | \
    sign /dev/stdin intermediate.crt root.crt root.key 3650 ext.cnf intermediate
fi

if [ ! -f server.crt ]; then
  echo "Creating server certificate for $SANS"
  ec_key server.key prime256v1
  openssl req -new -config ext.cnf -key server.key -subj "/O=OddioPod DEV/CN=localhost" | \
    sign /dev/stdin server.crt root.crt root.key 825 ext.cnf server
fi

if [ ! -f claim.crt ]; then
  echo "Creating claim certificate CN=$CLAIM_CN"
  ec_key claim.key prime256v1
  openssl req -new -config ext.cnf -key claim.key -subj "/O=OddioPod DEV/CN=$CLAIM_CN" | \
    sign /dev/stdin claim.crt intermediate.crt intermediate.key 1825 ext.cnf claim
fi

# Not certificates, but also secrets that every developer needs their own copy of.
if [ ! -f jwt.secret ]; then
  echo "Creating the secret that signs app access tokens"
  openssl rand -base64 48 > jwt.secret
fi

if [ ! -f google-simulator.key ]; then
  echo "Creating the key that signs simulated Google sign-ins (dev profile only)"
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out google-simulator.key 2>/dev/null
  rm -f google-simulator-jwks.json
fi

if [ ! -f google-simulator-jwks.json ]; then
  # The public half, in the format in which Google publishes its keys.
  N=$(openssl rsa -in google-simulator.key -noout -modulus | cut -d= -f2 | xxd -r -p | openssl base64 -A | tr '+/' '-_' | tr -d '=')
  printf '{"keys":[{"kty":"RSA","use":"sig","alg":"RS256","kid":"google-simulator","n":"%s","e":"AQAB"}]}\n' "$N" \
    > google-simulator-jwks.json
fi

cat intermediate.crt root.crt > ca-chain.crt
rm -f ext.cnf
# Readable by the non-root user in the Docker image (dev keys only).
chmod 644 ./*.crt server.key intermediate.key jwt.secret google-simulator-jwks.json
chmod 600 root.key claim.key google-simulator.key 2>/dev/null || true

openssl verify -CAfile root.crt intermediate.crt server.crt >/dev/null
openssl verify -CAfile ca-chain.crt claim.crt >/dev/null
echo "Dev PKI ready in $(pwd)"
