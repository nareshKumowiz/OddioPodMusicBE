# OddioPod Music Server

A Spring Boot 4.2 (Java 17+) backend for OddioPod. It does two things:

- **Onboarding (Phase 1 and 2 of the device security design).** The mobile app signs a user up
  and gets a one-time claim token. The pod sends that token and a CSR to the server over mTLS,
  using the shared claim certificate, and gets back its own permanent client certificate.
- **Music downloads.** Provisioned pods download files with their own certificate, whole or in
  parts with HTTP range requests (including `multipart/byteranges`).

The server speaks HTTPS only, on port 8443, and needs a set of certificates to start. For
development, `scripts/dev-pki.sh` makes them.

## Run it

```bash
scripts/dev-pki.sh       # once: creates ./dev-pki (git-ignored)
./mvnw package
```

Then try the whole onboarding flow against the running server (needs `curl`, `openssl`, `jq`):

```bash
scripts/simulate-pod.sh
```

See [Onboarding: phase 1 and 2](#onboarding-phase-1-and-2) for what it does step by step.

Choose the music folder when you start the server. Use any one of these; the first one found wins:

```bash
# 1. Command line (overrides everything else)
java -jar target/music-server-0.0.1-SNAPSHOT.jar --music.storage.dir=/srv/oddiopod/music

# 2. Env variable
MUSIC_DIR=/srv/oddiopod/music java -jar target/music-server-0.0.1-SNAPSHOT.jar
#    (MUSIC_STORAGE_DIR=/srv/oddiopod/music also works)

# 3. Nothing set: ./music, relative to the folder you start the server from
```

The server **refuses to start** if the folder does not exist or cannot be read, or if the PKI
files are missing. The error message names the path it tried.

During development you can skip building the jar:

```bash
MUSIC_DIR=/path/to/music ./mvnw spring-boot:run
```

| Setting | Env variable | Default |
|---|---|---|
| `music.storage.dir` | `MUSIC_DIR` or `MUSIC_STORAGE_DIR` | `./music` |
| `music.storage.allowed-extensions` | `MUSIC_STORAGE_ALLOWED_EXTENSIONS` | `mp3,wav,flac,aac,m4a,ogg,opus` |
| `server.port` | `SERVER_PORT` | `8443` |
| `oddiopod.pki.dir` | `PKI_DIR` | `./dev-pki` |
| H2 database folder | `DATA_DIR` | `./data` |
| `oddiopod.claim.ttl` | `ODDIOPOD_CLAIM_TTL` | `24h` |
| `oddiopod.pki.device-cert-validity` | `ODDIOPOD_PKI_DEVICE_CERT_VALIDITY` | `365d` |
| `oddiopod.provision.requests-per-minute` | `ODDIOPOD_PROVISION_REQUESTS_PER_MINUTE` | `10` |
| `oddiopod.dev-api.enabled` | `ODDIOPOD_DEV_API_ENABLED` | `true` |

## Run it with Docker

You only need Git and Docker. Java and Maven are not needed: the image is built from this
repo on your machine, for your machine's CPU (Intel or Apple Silicon, Linux or Windows).
Inside the container the server reads music from `/music`, mounted read-only, and runs as a
non-root user.

**1. Install Git and Docker.** Skip this if `docker compose version` already works.
- Mac:
  ```bash
  brew install git colima docker docker-compose docker-buildx
  ```
  Then tell Docker where Homebrew put its plugins, and start Colima.
  If you already have a `~/.docker/config.json`, add the line to it by hand instead of
  overwriting it.
  ```bash
  mkdir -p ~/.docker && echo '{"cliPluginsExtraDirs": ["/opt/homebrew/lib/docker/cli-plugins"]}' > ~/.docker/config.json
  colima start
  ```
  Docker Desktop also works and needs none of this.
- Windows: Docker Desktop and Git for Windows.
- Linux: Docker Engine with the Compose plugin, and Git.

**2. Get the code.**

```bash
git clone https://github.com/nareshKumowiz/OddioPodMusicBE.git
cd OddioPodMusicBE
```

If the repo is private, ask to be added to it first.

**3. Only on a network that inspects TLS (Cloudflare WARP / Zero Trust):** put that network's CA
in `docker/certs/` before building, as [docker/certs/README.md](docker/certs/README.md)
explains. Without it the build fails with `PKIX path building failed`.

**4. Create the dev certificates** (once). They go in `dev-pki/`, which is git-ignored.

```bash
scripts/dev-pki.sh
```

To let a real ESP32 on your Wi-Fi connect, add your Mac's LAN IP to the server certificate:
`rm dev-pki/server.crt && SERVER_SANS="IP:192.168.1.20" scripts/dev-pki.sh`.

**5. Build and start the server with your music folder.** Replace `/path/to/your/music` with an
absolute path to a folder that has `.mp3`, `.wav`, `.flac` or similar files.

```bash
MUSIC_HOST_DIR=/path/to/your/music docker compose up --build -d
```

- The first build downloads Maven and Java images and takes a few minutes. Later builds are quick.
- Without `MUSIC_HOST_DIR`, it serves a `music/` folder in the repo folder. Create it and copy
  some files in. It is git-ignored.
- If port 8443 is taken, add `HOST_PORT=9443` before the command, and use 9443 in the URLs below.
- Users, claim tokens and devices are kept in the `oddiopod-data` Docker volume.
  `docker compose down -v` deletes them.
- On Windows (PowerShell), set the variables first:
  `$env:MUSIC_HOST_DIR="C:\Users\you\Music"; docker compose up --build -d`

**6. Check that it's running.**

```bash
docker compose ps
```

After about 30 seconds the status shows `(healthy)`.

**7. Use it.** Run the onboarding simulator, which signs up, provisions a fake pod and downloads
a file with the pod's certificate:

```bash
scripts/simulate-pod.sh
```

**8. Get the latest version.**

```bash
git pull
MUSIC_HOST_DIR=/path/to/your/music docker compose up --build -d
```

**9. Logs, stop, start.** Run these from the repo folder.

```bash
docker compose logs -f   # follow the logs
docker compose stop      # stop
docker compose start     # start again
docker compose down      # stop and remove the container
```

**Troubleshooting**

| Problem | Fix |
|---|---|
| `port is already allocated` | Another program is using that port. Use another one, e.g. `HOST_PORT=9090`. |
| The file list is empty | `MUSIC_HOST_DIR` is wrong or not absolute, or the folder has no supported audio files. |
| `Cannot connect to the Docker daemon` | Docker isn't running. Run `colima start` on Mac, or open Docker Desktop. |
| `docker: unknown command: docker compose` or `compose build requires buildx` | The Compose or Buildx plugin isn't found. On Mac, redo step 1. |
| `PKIX path building failed` during the build | See step 3. |
| `CA file ... is missing` in the logs | Run `scripts/dev-pki.sh` (step 4). |
| `curl: (60) SSL certificate problem` | Pass `--cacert dev-pki/root.crt`. |

### Settings inside the container

| Env variable | Default | Meaning |
|---|---|---|
| `MUSIC_DIR` | `/music` | music folder inside the container |
| `PKI_DIR` | `/pki` | PKI files (mount `dev-pki/` here) |
| `DATA_DIR` | `/data` | H2 database (a volume) |
| `SERVER_PORT` | `8443` | port inside the container |
| `JAVA_OPTS` | `-XX:MaxRAMPercentage=75` | JVM flags |

Compose tags the image `oddiopod/music-server:0.0.1`, so you can also run it without Compose.
Anything after the image name goes to Spring Boot:

```bash
docker run -d --name music-server -p 8443:8443 -v /path/to/your/music:/music:ro \
  -v "$PWD/dev-pki":/pki:ro -v oddiopod-data:/data \
  oddiopod/music-server:0.0.1 --logging.level.root=DEBUG
```

The container reports its health from `/actuator/health`; `docker ps` shows `(healthy)`.

## Onboarding: phase 1 and 2

The whole flow, from sign-up to the first music download:

```mermaid
sequenceDiagram
    autonumber
    participant App as Mobile app
    participant Server as Spring Boot server
    participant DB as Database (H2)
    participant Pod as Pod (ESP32)

    Note over App,Pod: Phase 1: sign-up and claim token
    App->>Server: POST /api/v1/auth/signup { email, name }
    Server->>DB: insert user, insert SHA-256(claimToken)<br/>status UNUSED, expires in 24 h
    Server-->>App: 201 { userId, claimToken, claimTokenExpiresAt }
    App->>Pod: BLE: { ssid, password, claimToken }

    Note over App,Pod: Phase 2: first-boot provisioning over mTLS
    Pod->>Pod: make P-256 key pair and CSR<br/>CN=esp32-(12 hex digits of the MAC)
    Pod->>Server: POST /api/v1/devices/provision (claim certificate)<br/>{ csrPem, claimToken }
    Server->>DB: check token, then in one transaction:<br/>save device ACTIVE, mark token CONSUMED
    Server-->>Pod: 201 { certificatePem, issuerChainPem, ... }
    Pod->>Pod: save key and certificate in certs_nvs

    Note over App,Pod: Normal mode
    Pod->>Server: GET /api/v1/files (its own certificate)
    Server->>DB: device ACTIVE and thumbprint matches? update last_seen_at
    Server-->>Pod: file list, then file parts (Range requests)
```

### Who can call what

The server asks for a client certificate but does not require one (`client-auth=want`), so the
mobile app can connect without one. Tomcat checks any certificate against `dev-pki/ca-chain.crt`;
Spring Security then gives it a role.

| Path | Needs |
|---|---|
| `POST /api/v1/auth/signup`, `POST /api/v1/users/{id}/claim-tokens`, `GET /api/v1/users/{id}/devices` | nothing (**dummy**, see below) |
| `POST /api/v1/devices/provision` | the claim certificate (`CN=fleet-claim-cert`): `ROLE_PROVISION` |
| `GET`/`HEAD /api/v1/files/**` | a device certificate whose SHA-256 thumbprint matches `devices.cert_thumbprint` and whose device is `ACTIVE`: `ROLE_DEVICE` |
| `/actuator/health`, `/actuator/info` | nothing |
| anything else | refused (`403`) |

A revoked device, an old certificate for a re-provisioned device, the claim certificate on the
files API, or no certificate at all all get `403`.

How a client certificate becomes a role (`DeviceAuthenticationService`):

```mermaid
flowchart TD
    A["Request arrives on port 8443"] --> B{"Client certificate<br/>presented?"}
    B -- no --> ANON["Anonymous: only open paths<br/>(sign-up, health); others 403"]
    B -- yes --> C{"Chains to dev-pki/ca-chain.crt?<br/>(checked by Tomcat)"}
    C -- no --> TLS["TLS handshake fails"]
    C -- yes --> D{"CN = fleet-claim-cert?"}
    D -- yes --> PROV["ROLE_PROVISION<br/>(only POST /devices/provision)"]
    D -- no --> E{"Device with this CN<br/>in the database?"}
    E -- no --> F403["403 Forbidden"]
    E -- yes --> G{"Status ACTIVE?"}
    G -- no --> F403
    G -- yes --> H{"Thumbprint = devices.cert_thumbprint?"}
    H -- no --> F403
    H -- yes --> DEV["ROLE_DEVICE<br/>update last_seen_at"]
    DEV --> FILES["Music API serves the request"]
```

### `POST /api/v1/auth/signup` (dummy)

```json
{ "email": "buyer@example.com", "name": "Buyer" }
```

`201`:

```json
{ "userId": "9c1f4272-…", "email": "buyer@example.com",
  "claimToken": "D2DBnh…43 chars", "claimTokenExpiresAt": "2026-12-22T11:57:10Z" }
```

The claim token is 32 random bytes in base64url. Only its SHA-256 hash is stored. It works once
and expires after `oddiopod.claim.ttl` (24 h). A used email gives `409`.

**This is a stand-in for real sign-up:** there is no password and no JWT, and anyone who knows a
user id can act as that user. Set `oddiopod.dev-api.enabled=false` to switch these endpoints off.

### `POST /api/v1/users/{userId}/claim-tokens` (dummy)

A fresh claim token for an existing user, for a second pod or after one expired.
`201 { "claimToken": "…", "expiresAt": "…" }`, or `404` for an unknown user.

### `GET /api/v1/users/{userId}/devices` (dummy)

The user's pods with their status, certificate serial, thumbprint, expiry, `provisionedAt` and
`lastSeenAt`. Lets the app (or you) check that provisioning worked.

### `POST /api/v1/devices/provision`

Over mTLS with the claim certificate.

```json
{ "csrPem": "-----BEGIN CERTIFICATE REQUEST-----\n…", "claimToken": "D2DBnh…" }
```

`201`:

```json
{ "deviceId": "esp32-a4cf1289b01c",
  "certificatePem": "-----BEGIN CERTIFICATE-----\n…",
  "issuerChainPem": "<intermediate CA><root CA>",
  "certSerialNumber": "d35fc03d…", "certThumbprint": "76b91f3c…",
  "certExpiresAt": "2027-12-21T11:57:55Z" }
```

What happens inside the request, in order. The first check that fails ends it:

```mermaid
flowchart TD
    R["POST /api/v1/devices/provision"] --> L{"Under the rate limit<br/>for this IP?"}
    L -- no --> E429["429 Too Many Requests<br/>+ Retry-After"]
    L -- yes --> C{"Claim certificate?<br/>(ROLE_PROVISION)"}
    C -- no --> E403["403 Forbidden"]
    C -- yes --> T{"Claim token exists,<br/>UNUSED, not expired?"}
    T -- no --> ET["403 Claim token rejected<br/>reason UNKNOWN / CONSUMED / EXPIRED"]
    T -- yes --> V{"CSR signature valid, key P-256,<br/>CN = esp32 + 12 hex digits?"}
    V -- no --> EV["400 Invalid CSR"]
    V -- yes --> D{"Device new or UNBOUND?"}
    D -- "no (ACTIVE / REVOKED)" --> ED["409 Device already registered"]
    D -- yes --> S["Sign certificate with the intermediate CA"]
    S --> W["Save device ACTIVE for the token's user<br/>mark token CONSUMED (one transaction)"]
    W --> OK["201 { deviceId, certificatePem, issuerChainPem, ... }"]
```

The server checks, in one transaction (if anything fails, nothing is saved and the token can
still be used):

1. The claim token exists, is `UNUSED` and has not expired.
2. The CSR is one PEM `CERTIFICATE REQUEST`, its signature is valid, and its key is ECDSA P-256.
3. Its subject has exactly one CN, `esp32-` + 12 lower-case hex digits.
4. No device with that id exists, or it exists as `UNBOUND`.

It then signs a certificate with the intermediate CA (`CN=<deviceId>`, client auth only, valid
`oddiopod.pki.device-cert-validity`, random 128-bit serial), stores the device as `ACTIVE` and
owned by the token's user, and marks the token `CONSUMED`.

| Problem | Response |
|---|---|
| no claim certificate | `403` |
| token unknown / used / expired | `403` problem+json, `reason`: `UNKNOWN` / `CONSUMED` / `EXPIRED` |
| bad CSR, wrong key type or CN | `400` problem+json |
| device already `ACTIVE` or `REVOKED` | `409` problem+json |
| more than `oddiopod.provision.requests-per-minute` from one IP | `429` with `Retry-After` |

### Dev PKI

`scripts/dev-pki.sh` writes these to `dev-pki/`. Existing files are kept, so it is safe to run
again.

| File | What it is |
|---|---|
| `root.crt` / `root.key` | Root CA, ECDSA P-384, 20 years. The pod pins `root.crt`. |
| `intermediate.crt` / `.key` | Device CA, P-256, `pathlen:0`. Signs pod certificates. |
| `ca-chain.crt` | intermediate + root: client certificates must chain to these |
| `server.crt` / `.key` | The server's TLS certificate (`localhost`, `127.0.0.1`, `host.docker.internal`, plus `SERVER_SANS`) |
| `claim.crt` / `.key` | The shared claim certificate for the firmware |

These are for development only. In production the root key is made and kept offline, and the
intermediate key lives in AWS KMS (the `CertificateAuthority` interface is where a KMS signer
plugs in).

### Database

H2 in a file (`./data/oddiopod.mv.db`, or `/data` in Docker). Flyway creates the tables from
`src/main/resources/db/migration`: `users`, `claim_tokens` and `devices`, as in section 7.3 of
the design. To use PostgreSQL, set `SPRING_DATASOURCE_URL`, `_USERNAME` and `_PASSWORD` and add
the PostgreSQL driver.

### Not built yet

- Real sign-up and login for the app (JWT).
- A `manufactured_devices` allowlist. Until then, anything holding the claim certificate and a
  valid token can claim any `esp32-…` id that is not taken yet.
- Certificate renewal, unbind (`X-Device-Action: RESET_PROVISIONING`), heartbeats and offline
  alerts.

## Music API

All music endpoints need a device certificate (`ROLE_DEVICE`). In the `curl` examples below,
`$POD` is a folder from `scripts/simulate-pod.sh`, for example `pod-sim/esp32-a4cf1289b01c`:

```bash
alias podcurl='curl --cacert dev-pki/root.crt --cert $POD/device.crt --key $POD/device.key'
```

### `GET /api/v1/files`: list the music files

```json
[{"name":"demo-track.mp3","sizeBytes":1048576,"contentType":"audio/mpeg",
  "lastModified":"2026-12-14T04:19:17.31Z",
  "downloadUrl":"https://localhost:8443/api/v1/files/demo-track.mp3"}]
```

### `GET /api/v1/files/{fileName}`: download a file

| Request | Response |
|---|---|
| no `Range` header | `200`, whole file |
| `Range: bytes=0-4095` | `206`, that part only, with `Content-Range: bytes 0-4095/<size>` |
| `Range: bytes=-1000` | `206`, the last 1000 bytes |
| `Range: bytes=0-99,500-599` | `206`, `multipart/byteranges` body, one part per range |
| range past the end of the file | `416`, empty body, `Content-Range: bytes */<size>` |
| `If-Range` that no longer matches | `200`, whole file (the file changed, so start again) |
| `If-None-Match: "<etag>"` that matches | `304`, no body |
| `HEAD` | same headers, no body |
| file missing | `404` problem+json |
| name with `/`, `..`, or a non-music extension | `400` problem+json |

Every download response includes:

- `X-File-SHA256`: SHA-256 of the **whole** file. Check it after joining the parts.
- `ETag`: the same hash in quotes. Send it back as `If-Range` when resuming a download.
- `Accept-Ranges: bytes`, `Content-Disposition: attachment; filename=...`, and `Last-Modified`.

Examples:

```bash
podcurl -O https://localhost:8443/api/v1/files/demo-track.mp3          # whole file
podcurl -H 'Range: bytes=0-4095' https://localhost:8443/api/v1/files/demo-track.mp3 -o part0
podcurl -C - -O https://localhost:8443/api/v1/files/demo-track.mp3     # resume a broken download
```

### Downloading on the ESP32 in 4 KB chunks

1. `HEAD /api/v1/files/{name}` returns `Content-Length`, `ETag` and `X-File-SHA256`.
2. Loop `GET` with `Range: bytes=<off>-<off+4095>` and `If-Range: <etag>`, writing each chunk
   straight to flash and feeding it into a running SHA-256.
3. If a response comes back `200` instead of `206`, the file changed on the server, so start
   over.
4. At the end, compare your hash with `X-File-SHA256` before using the file.

## Safety

- Only plain file names directly inside the music folder are served. `..`, `/`, `\` and NUL
  are refused.
- Symlinks inside the folder are followed only if they point to a file that is also inside
  the folder.
- Only the allowed extensions are listed or served.
- The SHA-256 of each file is cached and recomputed only when the file's size or modified time
  changes.

- Downloads need an `ACTIVE` device certificate (see [Who can call what](#who-can-call-what)).
- The dummy user endpoints have no login. Don't expose this server publicly with
  `oddiopod.dev-api.enabled=true`.

## Tests

```bash
./mvnw test
```

44 tests. 29 cover whole, single-range, suffix-range and multi-range downloads, 416,
`If-Range`, `304`, `HEAD`, unusual file names, path traversal, symlink escapes, and startup checks
on the music folder. 15 cover onboarding: sign-up and claim tokens, provisioning (token used
twice, expired or unknown, bad or forged CSRs, wrong key types and CNs, active, revoked and
unbound devices), which certificate gets which role, the rate limit, and switching off the dummy
endpoints. The tests make their own throwaway PKI; they don't need `dev-pki/`.

### Behind a TLS-inspecting proxy (Cloudflare WARP / Zero Trust)

If `./mvnw` fails with `PKIX path building failed`, Java does not trust your company's proxy CA.
Make a trust store that includes it, without changing the JDK:

```bash
security find-certificate -c "Gateway CA - Cloudflare" -p /Library/Keychains/System.keychain > gateway-ca.pem
cp "$(/usr/libexec/java_home)/lib/security/cacerts" truststore.p12 && chmod u+w truststore.p12
keytool -importcert -noprompt -alias gateway -file gateway-ca.pem -keystore truststore.p12 -storepass changeit
export MAVEN_OPTS="-Djavax.net.ssl.trustStore=$PWD/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit"
```
