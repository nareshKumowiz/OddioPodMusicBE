# OddioPod Music Server

A Spring Boot 4.2 (Java 17+) backend for OddioPod. It does three things:

- **App sign-in.** The mobile app signs users in with Google or Apple and
  gets access and refresh tokens from this server.
- **Onboarding (Phase 1 and 2 of the device security design).** The signed-in app gets a one-time
  claim token and hands it to the pod. The pod sends that token and a CSR to the server over mTLS,
  using the shared claim certificate, and gets back its own permanent client certificate.
- **Music downloads.** Provisioned pods download files with their own certificate, whole or in
  parts with HTTP range requests (including `multipart/byteranges`).

The server speaks HTTPS only, on port 8443, and needs a set of certificates to start. For
development, `scripts/dev-pki.sh` makes them. See
[Certificates](#certificates-how-they-are-made-and-used) for how they work.

## Run it

```bash
scripts/dev-pki.sh                 # once: creates ./dev-pki (git-ignored)
docker compose up -d postgres      # PostgreSQL on localhost:5432
./mvnw clean package -DskipTests
SPRING_PROFILES_ACTIVE=dev java -jar target/music-server-0.0.1-SNAPSHOT.jar
```

The `dev` profile makes the server accept simulated Google sign-ins, which the scripts below need.
**Never use it on a server that others can reach.**

Then try it against the running server (needs `curl`, `openssl`, `jq`):

```bash
scripts/simulate-app.sh    # plays the mobile app: Google sign-in, access and refresh tokens, logout
scripts/simulate-pod.sh    # plays the app and a pod: sign-in, provisioning, music download
```

To follow the set-up of a pod from both sides, run these two in separate terminals instead:

```bash
scripts/simulate-app-setup.sh    # terminal 1, the app: sign-up, claim token, Wi-Fi details to the pod
scripts/simulate-pod-setup.sh    # terminal 2, the pod: joins the Wi-Fi, provisions itself, lists files
```

See [App sign-in](#app-sign-in) and [Onboarding: phase 1 and 2](#onboarding-phase-1-and-2) for what
they do step by step.

Choose the music folder when you start the server. Use any one of these; the first one found wins:

```bash
# 1. Command line (overrides everything else)
java -jar target/music-server-0.0.1-SNAPSHOT.jar --music.storage.dir=/srv/oddiopod/music

# 2. Env variable
MUSIC_DIR=/srv/oddiopod/music java -jar target/music-server-0.0.1-SNAPSHOT.jar
#    (MUSIC_STORAGE_DIR=/srv/oddiopod/music also works)

# 3. Nothing set: ./music, relative to the folder you start the server from
```

The server **refuses to start** if the folder does not exist or cannot be read, if the PKI
files or `jwt.secret` are missing, or if it cannot reach the database.

During development you can skip building the jar:

```bash
SPRING_PROFILES_ACTIVE=dev MUSIC_DIR=/path/to/music ./mvnw spring-boot:run
```

| Setting | Env variable | Default |
|---|---|---|
| `music.storage.dir` | `MUSIC_DIR` or `MUSIC_STORAGE_DIR` | `./music` |
| `music.storage.allowed-extensions` | `MUSIC_STORAGE_ALLOWED_EXTENSIONS` | `mp3,wav,flac,aac,m4a,ogg,opus` |
| `server.port` | `SERVER_PORT` | `8443` |
| `oddiopod.pki.dir` | `PKI_DIR` | `./dev-pki` |
| PostgreSQL host, port, database | `DB_HOST`, `DB_PORT`, `DB_NAME` | `localhost`, `5432`, `oddiopod` |
| PostgreSQL user, password | `DB_USER`, `DB_PASSWORD` | `oddiopod`, `oddiopod` (development only) |
| `oddiopod.claim.ttl` | `ODDIOPOD_CLAIM_TTL` | `30m` |
| `oddiopod.pki.device-cert-validity` | `ODDIOPOD_PKI_DEVICE_CERT_VALIDITY` | `365d` |
| `oddiopod.provision.requests-per-minute` | `ODDIOPOD_PROVISION_REQUESTS_PER_MINUTE` | `10` |
| Our app's client ids at each provider, separated by commas | `GOOGLE_CLIENT_IDS`, `APPLE_CLIENT_IDS` | none: the provider is off |
| `oddiopod.auth.jwt-secret-file` | `JWT_SECRET_FILE` | `jwt.secret` in the PKI folder |
| `oddiopod.auth.access-token-ttl` | `ODDIOPOD_AUTH_ACCESS_TOKEN_TTL` | `15m` |
| `oddiopod.auth.refresh-token-ttl` | `ODDIOPOD_AUTH_REFRESH_TOKEN_TTL` | `30d` since last use |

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
- This also starts PostgreSQL. If port 5432 is taken, add `DB_PORT=5433`.
- Compose uses the `dev` profile, which accepts simulated Google sign-ins. On a server that others can
  reach, switch it off with `SPRING_PROFILES_ACTIVE=` in front of the command.
- Users, claim tokens, devices and certificates are kept in the `oddiopod-postgres` Docker volume.
  `docker compose down -v` deletes them.
- On Windows (PowerShell), set the variables first:
  `$env:MUSIC_HOST_DIR="C:\Users\you\Music"; docker compose up --build -d`

**6. Check that it's running.**

```bash
docker compose ps
```

After about 30 seconds the status shows `(healthy)`.

**7. Use it.** Run the onboarding simulator, which signs in, provisions a fake pod and downloads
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
| `CA file ... is missing` or `Access token secret ... is missing` in the logs | Run `scripts/dev-pki.sh` (step 4). It adds what is missing and keeps the rest. |
| `Sign-in with GOOGLE is not set up on this server` | Start the server with `SPRING_PROFILES_ACTIVE=dev`, or set `GOOGLE_CLIENT_IDS`. |
| `curl: (60) SSL certificate problem` | Pass `--cacert dev-pki/root.crt`. |

### Settings inside the container

| Env variable | Default | Meaning |
|---|---|---|
| `MUSIC_DIR` | `/music` | music folder inside the container |
| `PKI_DIR` | `/pki` | PKI files (mount `dev-pki/` here) |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | see [Run it](#run-it) | PostgreSQL connection (Compose sets the host and password) |
| `SPRING_PROFILES_ACTIVE` | none; `dev` in Compose | `dev` accepts simulated Google sign-ins |
| `GOOGLE_CLIENT_IDS`, `APPLE_CLIENT_IDS` | none | switch a sign-in provider on |
| `SERVER_PORT` | `8443` | port inside the container |
| `JAVA_OPTS` | `-XX:MaxRAMPercentage=75` | JVM flags |

Compose tags the image `oddiopod/music-server:0.0.1`, so you can also run it without Compose, with a
PostgreSQL of your own.
Anything after the image name goes to Spring Boot:

```bash
docker run -d --name music-server -p 8443:8443 -v /path/to/your/music:/music:ro \
  -v "$PWD/dev-pki":/pki:ro -e DB_HOST=db.example.com -e DB_PASSWORD=secret \
  -e GOOGLE_CLIENT_IDS=1234.apps.googleusercontent.com \
  oddiopod/music-server:0.0.1 --logging.level.root=DEBUG
```

The container reports its health from `/actuator/health`; `docker ps` shows `(healthy)`.

## API reference

Base URL: `https://localhost:8443`. Request bodies are JSON and need `Content-Type: application/json`.
Each link leads to the full request and response.

| API | Called by | Needs | Request body | Success |
|---|---|---|---|---|
| [`POST /api/v1/auth/login`](#post-apiv1authlogin) | app | nothing | `provider`, `idToken`, `name` (optional) | `200` user and tokens |
| [`POST /api/v1/auth/refresh`](#post-apiv1authrefresh) | app | nothing | `refreshToken` | `200` new tokens |
| [`POST /api/v1/auth/logout`](#post-apiv1authlogout) | app | nothing | `refreshToken` | `204` no body |
| [`POST /api/v1/users/me/claim-tokens`](#post-apiv1usersmeclaim-tokens) | app | access token | none | `201` claim token |
| [`GET /api/v1/users/me/devices`](#get-apiv1usersmedevices) | app | access token | none | `200` list of pods |
| [`POST /api/v1/devices/provision`](#post-apiv1devicesprovision) | pod | claim certificate | `csrPem`, `claimToken` | `201` the pod's certificate |
| [`GET /api/v1/files`](#get-apiv1files-list-the-music-files) | pod | its own certificate | none | `200` list of files |
| [`GET /api/v1/files/{fileName}`](#get-apiv1filesfilename-download-a-file) | pod | its own certificate | none | `200` or `206` file content |
| [`GET /actuator/health`, `/actuator/info`](#get-actuatorhealth-and-get-actuatorinfo) | monitoring | nothing | none | `200` |

All times are UTC in ISO 8601 format. In the examples, `…` marks a shortened value.

### Error responses

Most errors are `application/problem+json`. `title` and `detail` say what went wrong; a rejected claim
token also has a `reason`:

```json
{
  "title": "Claim token rejected",
  "status": 403,
  "detail": "Claim token has already been used.",
  "reason": "CONSUMED"
}
```

A missing or too long field, or JSON that cannot be read, gives `400` with the title `Bad Request`. A body
that is not sent as JSON gives `415` with the title `Unsupported Media Type`.

Requests refused by the access rules look different, so check the status code first:

| Status | When | Body |
|---|---|---|
| `401` | `/api/v1/users/**` without a valid access token | Empty. The reason is in the `WWW-Authenticate` header |
| `403` | Certificate missing, refused or of the wrong kind, or an unknown path | Empty, or `{ "timestamp": "…", "status": 403, "error": "Forbidden", "path": "/api/v1/files" }` |

### `GET /actuator/health` and `GET /actuator/info`

Need nothing. `/actuator/health` answers `200` while the server is healthy, and `503` with another `status`
if not:

```json
{
  "groups": ["liveness", "readiness"],
  "status": "UP"
}
```

`/actuator/info` answers `200` with `{}`, because no info is set up yet.

## App sign-in

There are no passwords. The app uses the Google or Apple SDK, which gives it an **ID token**:
a statement signed by that provider saying who the person is. The app sends it to this server, which
checks it and answers with its own tokens. Sign-up and sign-in are the same call; the account is
created the first time.

```mermaid
sequenceDiagram
    autonumber
    participant App as Mobile app
    participant G as Google
    participant Server as Spring Boot server
    participant DB as Database

    App->>G: Google SDK: "Sign in with Google"
    G-->>App: ID token (signed by Google)
    App->>Server: POST /api/v1/auth/login { provider, idToken }
    Server->>G: get Google's public keys (cached)
    Server->>Server: check signature, issuer, client id, expiry
    Server->>DB: find the user by Google's id for them,<br/>or create one with role USER
    Server-->>App: 200 { userId, newUser, tokens }

    Note over App,Server: Every later call
    App->>Server: Authorization: Bearer (access token)
    Server->>DB: read users.role
    Server-->>App: answer, or 401 once the token has expired

    Note over App,Server: After a 401
    App->>Server: POST /api/v1/auth/refresh { refreshToken }
    Server-->>App: 200, a new access token and a new refresh token
```

| Token | Made by | Valid for | Used for |
|---|---|---|---|
| ID token | Google or Apple | about an hour | Only the login call |
| Access token | this server (JWT signed with `jwt.secret`) | 15 minutes | `Authorization: Bearer …` on every user API call |
| Refresh token | this server (random; only its hash is stored) | 30 days since last use | Getting the next access token |
| Claim token | this server (random; only its hash is stored) | 30 minutes, one use | Handed to a pod; see [Onboarding](#onboarding-phase-1-and-2) |

### `POST /api/v1/auth/login`

Signs a user in, and up the first time. Needs no access token.

**Request**

```json
{
  "provider": "GOOGLE",
  "idToken": "eyJhbGciOi…",
  "name": "Asha"
}
```

| Field | Required | Meaning |
|---|---|---|
| `provider` | yes | `GOOGLE` or `APPLE` |
| `idToken` | yes | The ID token from the provider's SDK, at most 8192 characters |
| `name` | no | At most 120 characters. Used only for a new user whose ID token has no name: Apple gives the name to the app only, and only the first time |

**Response `200`**

```json
{
  "userId": "6791c3df-3749-44a3-b148-e05d36800585",
  "email": "asha@example.com",
  "name": "Asha",
  "newUser": true,
  "tokens": {
    "accessToken": "eyJhbGciOi…",
    "accessTokenExpiresAt": "2026-12-29T09:02:18Z",
    "refreshToken": "swLfcvpcy6XJTM5O…",
    "refreshTokenExpiresAt": "2027-01-28T08:47:18.384052Z"
  }
}
```

`newUser` is `true` only when this call created the account. `email` and `name` can be `null`.

| Status | `title` | When |
|---|---|---|
| `400` | `Bad Request` | A field is missing or too long, or `provider` is not one of the two |
| `400` | `Sign-in provider not available` | The provider has no client id on this server |
| `401` | `Sign-in failed` | The ID token is forged, expired, or made for another app |
| `409` | `Email already registered` | Another account already has this email |
| `503` | `Sign-in provider unavailable` | The provider's public keys cannot be downloaded |

- **A user is recognised by the provider's permanent id (`sub`), not by email**, because emails change.
- **Only an email that the provider has verified is saved.** Otherwise `email` is `null`.
- **Accounts are not joined by email.** Someone who signed up with Google and later uses Apple with the
  same email gets `409`, and should use Google again.

### `POST /api/v1/auth/refresh`

Gets a new access token when the old one has expired. Needs no access token.

**Request**

```json
{
  "refreshToken": "swLfcvpcy6XJTM5O…"
}
```

**Response `200`**

```json
{
  "accessToken": "eyJhbGciOi…",
  "accessTokenExpiresAt": "2026-12-29T09:02:19Z",
  "refreshToken": "DiuhwxXlLKcHw7pw…",
  "refreshTokenExpiresAt": "2027-01-28T08:47:19.022920Z"
}
```

| Status | `title` | When |
|---|---|---|
| `400` | `Bad Request` | `refreshToken` is missing or too long |
| `401` | `Refresh token rejected` | It is unknown, expired, logged out or used again too late. The user must sign in again |

**The app must save the new refresh token**: each one is replaced when it is used.

- If the reply gets lost, or the app sends two requests at once, the old token still works for 60
  seconds.
- After that, using it again means that someone else may have a copy. That session is ended and the
  user has to sign in again. Their other phones are not affected.

### `POST /api/v1/auth/logout`

Ends the session that the refresh token belongs to. Needs no access token.

**Request**

```json
{
  "refreshToken": "DiuhwxXlLKcHw7pw…"
}
```

**Response `204`**, without a body, also if the token is unknown. A missing `refreshToken` gives `400`.

An access token that is already out still works until it expires (15 minutes at most), so the app should
delete it.

### `POST /api/v1/users/me/claim-tokens`

Makes a one-time claim token for the signed-in user, to hand to a pod.

**Request:** no body, only the access token:

```http
Authorization: Bearer eyJhbGciOi…
```

**Response `201`**

```json
{
  "claimToken": "hDMO8xkvyVv1A4mx…",
  "expiresAt": "2026-12-29T09:17:19.441831Z"
}
```

`401` without a body means that the access token is missing, not valid or expired.

The token is 32 random bytes in base64url (43 characters). Only its SHA-256 hash is stored. It works once
and expires after `oddiopod.claim.ttl` (30 minutes), so the app should ask for it during setup, once the
user has entered the Wi-Fi password.

### `GET /api/v1/users/me/devices`

Lists the signed-in user's pods.

**Request:** no body, only the access token:

```http
Authorization: Bearer eyJhbGciOi…
```

**Response `200`**, or `[]` for a user without a pod:

```json
[
  {
    "deviceId": "esp32-a4cf1289b01c",
    "status": "ACTIVE",
    "certSerialNumber": "8b795ef72e616cca38ea2b473166281a",
    "certThumbprint": "b71807bae3c26803…",
    "certExpiresAt": "2027-12-29T08:47:20Z",
    "provisionedAt": "2026-12-29T08:47:20.157716Z",
    "lastSeenAt": "2026-12-29T08:47:20.754707Z"
  }
]
```

`lastSeenAt` is `null` until the pod has used its own certificate, and is updated at most once a minute.
`401` without a body means that the access token is missing, not valid or expired.

### Trying it without the app

`scripts/simulate-app.sh [email]` plays the app. In place of the Google SDK it uses
`scripts/simulate-google-token.sh`, which signs an ID token like Google's with a key from
`scripts/dev-pki.sh`. A server with the `dev` profile accepts that key as well as Google's own;
everything after that check is the same code as for a real sign-in. The session is saved in
`app-sim/session.json` (git-ignored), to try other calls by hand:

```bash
curl --cacert dev-pki/root.crt https://localhost:8443/api/v1/users/me/devices \
  -H "Authorization: Bearer $(jq -r .accessToken app-sim/session.json)"
```

The same email is always the same simulated person.

### Connecting the real app

| Provider | What to do | State |
|---|---|---|
| Google | Create an OAuth client in Google Cloud. Set `GOOGLE_CLIENT_IDS` to the client id in the ID token's `aud` claim | Tested with simulated sign-ins; downloading Google's keys works. Not tried with a real Google account |
| Apple | Set `APPLE_CLIENT_IDS` to the app's bundle id | Same code, tested with simulated tokens only |

### Where it is in the code

| Class or file (`auth/`) | Its job |
|---|---|
| `AuthController` | The login, refresh and logout endpoints |
| `IdTokenVerifier` | Checks a provider's ID token. Google and Apple share this code and differ only in settings |
| `SocialAccountService` | Finds or creates the user |
| `SessionService` | Refresh tokens: replace, detect reuse, end a session |
| `AccessTokenService` | Makes and checks access tokens, and reads the user's role |
| `account/UserController` | The endpoints under `/api/v1/users/me` |
| `security/SecurityConfig` | Access tokens for the user API, certificates for pods |

## Onboarding: phase 1 and 2

The whole flow, from a signed-in user to the first music download:

```mermaid
sequenceDiagram
    autonumber
    participant App as Mobile app
    participant Server as Spring Boot server
    participant DB as Database (PostgreSQL)
    participant Pod as Pod (ESP32)

    Note over App,Pod: Phase 1: sign-in (see App sign-in) and claim token
    App->>Server: POST /api/v1/users/me/claim-tokens (access token)
    Server->>DB: insert SHA-256(claimToken) for this user<br/>status UNUSED, expires in 30 min
    Server-->>App: 201 { claimToken, expiresAt }
    App->>Pod: BLE: { ssid, password, claimToken }

    Note over App,Pod: Phase 2: first-boot provisioning over mTLS
    Pod->>Pod: make P-256 key pair and CSR<br/>CN=esp32-(12 hex digits of the MAC)
    Pod->>Server: POST /api/v1/devices/provision (claim certificate)<br/>{ csrPem, claimToken }
    Server->>DB: check token, then in one transaction:<br/>save device ACTIVE, add certificate to history,<br/>bind device to user, mark token CONSUMED
    Server-->>Pod: 201 { certificatePem, issuerChainPem, ... }
    Pod->>Pod: save key and certificate in certs_nvs

    Note over App,Pod: Normal mode
    Pod->>Server: GET /api/v1/files (its own certificate)
    Server->>DB: device ACTIVE and thumbprint matches? update last_seen_at
    Server-->>Pod: file list, then file parts (Range requests)
```

### Trying the set-up from both sides

`scripts/simulate-app-setup.sh` plays the app and `scripts/simulate-pod-setup.sh` plays the pod. Run each
in its own terminal, in any order; the one that starts first waits for the other.

| | App | Pod |
|---|---|---|
| 1 | Signs a new user up with a simulated Google sign-in | Waits for the app's message |
| 2 | Gets a claim token | |
| 3 | Sends the Wi-Fi details and the claim token to the pod | Joins the Wi-Fi |
| 4 | Waits for the pod to appear in the user's account | Makes its key and CSR, and calls `/devices/provision` |
| 5 | Shows the pod as `ACTIVE` | Saves its certificate and lists the music files with it |

Both scripts print every API call with its request and response, with the tokens shortened.

BLE and Wi-Fi are only simulated: the message is the file `pod-sim/ble-message.json`, and joining the
Wi-Fi only checks that the server can be reached. The pod deletes the message once the server has accepted
or refused the claim token. Each run makes a new user and a new pod, unless you pass an email to the app
script or a MAC address to the pod script.

### Who can call what

Pods prove who they are with a client certificate, the app with an access token. The server asks for
a client certificate but does not require one (`client-auth=want`), so the app can connect without
one. Tomcat checks any certificate against `dev-pki/ca-chain.crt`;
Spring Security then gives it a role.

| Path | Needs |
|---|---|
| `POST /api/v1/auth/login`, `/refresh`, `/logout` | nothing: the ID token or refresh token is in the request |
| `/api/v1/users/me/**` | an access token: `ROLE_USER`. Without a valid one: `401` |
| `POST /api/v1/devices/provision` | the claim certificate (`CN=fleet-claim-cert`): `ROLE_PROVISION` |
| `GET`/`HEAD /api/v1/files/**` | a device certificate whose SHA-256 thumbprint matches `devices.active_cert_thumbprint` and whose device is `ACTIVE`: `ROLE_DEVICE` |
| `/actuator/health`, `/actuator/info` | nothing |
| anything else | refused (`403`) |

A revoked device, an old certificate for a re-provisioned device, the claim certificate on the
files API, or no certificate at all all get `403`.

How a client certificate becomes a role (`DeviceAuthenticationService`):

```mermaid
flowchart TD
    A["Request arrives on port 8443"] --> B{"Client certificate<br/>presented?"}
    B -- no --> ANON["Anonymous: only open paths<br/>(login, health) or the<br/>user API with an access token"]
    B -- yes --> C{"Chains to dev-pki/ca-chain.crt?<br/>(checked by Tomcat)"}
    C -- no --> TLS["TLS handshake fails"]
    C -- yes --> D{"CN = fleet-claim-cert?"}
    D -- yes --> PROV["ROLE_PROVISION<br/>(only POST /devices/provision)"]
    D -- no --> E{"Device with this CN<br/>in the database?"}
    E -- no --> F403["403 Forbidden"]
    E -- yes --> G{"Status ACTIVE?"}
    G -- no --> F403
    G -- yes --> H{"Thumbprint = devices.active_cert_thumbprint?"}
    H -- no --> F403
    H -- yes --> DEV["Role from devices.role: ROLE_DEVICE<br/>update last_seen_at"]
    DEV --> FILES["Music API serves the request"]
```

### `POST /api/v1/devices/provision`

Gives a new pod its own certificate. The pod connects over mTLS with the claim certificate (`claim.crt` and
`claim.key`).

**Request**

```json
{
  "csrPem": "-----BEGIN CERTIFICATE REQUEST-----\nMIHX…\n-----END CERTIFICATE REQUEST-----\n",
  "claimToken": "hDMO8xkvyVv1A4mx…"
}
```

| Field | Required | Meaning |
|---|---|---|
| `csrPem` | yes | The CSR in PEM format, at most 8192 characters, with line breaks written as `\n`. ECDSA P-256 key, subject `CN=esp32-<12 lower-case hex digits of the MAC>` |
| `claimToken` | yes | The unused claim token that the app sent to the pod |

**Response `201`**

```json
{
  "deviceId": "esp32-a4cf1289b01c",
  "certificatePem": "-----BEGIN CERTIFICATE-----\nMIIC…\n-----END CERTIFICATE-----\n",
  "issuerChainPem": "-----BEGIN CERTIFICATE-----\nMIIB…\n-----END CERTIFICATE-----\n…",
  "certSerialNumber": "8b795ef72e616cca38ea2b473166281a",
  "certThumbprint": "b71807bae3c26803…",
  "certExpiresAt": "2027-12-29T08:47:20Z"
}
```

| Field | Meaning |
|---|---|
| `deviceId` | The pod's id, equal to the CN in the CSR |
| `certificatePem` | The pod's own certificate. It must save this with its private key |
| `issuerChainPem` | The intermediate CA certificate, then the root CA certificate |
| `certSerialNumber`, `certThumbprint` | The certificate's serial number and SHA-256, in lower-case hex |
| `certExpiresAt` | When the certificate stops working |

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
    D -- yes --> O{"User has no other<br/>active device?"}
    O -- no --> EO["409 User already has a device"]
    O -- yes --> S["Sign certificate with the intermediate CA"]
    S --> W["Save device ACTIVE + certificate history<br/>bind device to the token's user<br/>mark token CONSUMED (one transaction)"]
    W --> OK["201 { deviceId, certificatePem, issuerChainPem, ... }"]
```

The server checks, in one transaction (if anything fails, nothing is saved and the token can
still be used):

1. The claim token exists, is `UNUSED` and has not expired.
2. The CSR is one PEM `CERTIFICATE REQUEST`, its signature is valid, and its key is ECDSA P-256.
3. Its subject has exactly one CN, `esp32-` + 12 lower-case hex digits.
4. No device with that id exists, or it exists as `UNBOUND`.
5. The user has no other active device (the database design allows one per user for now).

It then signs a certificate with the intermediate CA (`CN=<deviceId>`, client auth only, valid
`oddiopod.pki.device-cert-validity`, random 128-bit serial), stores the device as `ACTIVE`,
adds the certificate to `device_certificates`, binds the device to the token's user in
`user_devices`, and marks the token `CONSUMED`.

| Status | `title` | When |
|---|---|---|
| `400` | `Bad Request` | `csrPem` or `claimToken` is missing or too long |
| `400` | `Invalid CSR` | The CSR cannot be read, its signature is wrong, or it has the wrong key type or CN |
| `403` | none, see [Error responses](#error-responses) | The claim certificate is missing |
| `403` | `Claim token rejected` | `reason` is `UNKNOWN`, `CONSUMED` (already used) or `EXPIRED` |
| `409` | `Device already registered` | The pod is already `ACTIVE`, or `REVOKED` |
| `409` | `User already has a device` | The user already has another active pod |
| `409` | `Conflict` | Another request registered the same pod or user at the same moment |
| `429` | `Too Many Requests` | More than `oddiopod.provision.requests-per-minute` from one IP. `Retry-After` gives the seconds to wait |

### Certificates: how they are made and used

The server and the pods prove who they are to each other with certificates (mutual TLS, or
mTLS), so no password or API key is stored on a pod. There are five kinds. The first four are
made once by a script; the server makes the fifth, one for each pod.

```mermaid
flowchart TD
    ROOT["Root CA<br/>root.crt / root.key"]
    INT["Intermediate (device) CA<br/>intermediate.crt / intermediate.key"]
    SRV["Server certificate<br/>server.crt / server.key"]
    CLAIM["Claim certificate, shared by all pods<br/>claim.crt / claim.key"]
    DEV["Device certificate, one per pod<br/>CN=esp32-(MAC)"]
    ROOT -- "signs (dev-pki.sh)" --> INT
    ROOT -- "signs (dev-pki.sh)" --> SRV
    INT -- "signs (dev-pki.sh)" --> CLAIM
    INT -- "signs (the server, while provisioning)" --> DEV
```

| Certificate | Proves | Key | Valid for |
|---|---|---|---|
| Root CA | Everything below it can be trusted | ECDSA P-384 | 20 years |
| Intermediate CA | A client certificate was issued by us. Cannot create further CAs (`pathlen:0`) | ECDSA P-256 | 10 years |
| Server | "I am the OddioPod server", for the host names and IPs listed in it | ECDSA P-256 | 825 days |
| Claim | "I am running OddioPod firmware". Only good for asking for a device certificate | ECDSA P-256 | 5 years |
| Device | "I am pod `esp32-a4cf1289b01c`" | ECDSA P-256 | 365 days (`oddiopod.pki.device-cert-validity`) |

#### Step 1: create the CAs, server and claim certificates (once)

```bash
scripts/dev-pki.sh
```

The script uses `openssl` and, for each certificate in the table except the device one, makes a
private key and has the certificate signed by the CA above it (the root signs itself). It then
checks that they all chain together. The files go to `dev-pki/`:

| File | Used by | For |
|---|---|---|
| `root.crt` | pod firmware, `curl --cacert`; server | Checking the server's certificate. The server also returns it to pods in `issuerChainPem`. |
| `root.key` | only `dev-pki.sh` | Signing the intermediate and server certificates |
| `intermediate.crt`, `intermediate.key` | server | Signing device certificates |
| `ca-chain.crt` | server | Intermediate + root. A client certificate must chain to these. |
| `server.crt`, `server.key` | server | HTTPS on port 8443 |
| `claim.crt`, `claim.key` | pod firmware | Calling `/devices/provision` |
| `jwt.secret` | server | Not a certificate: signs the access tokens of app users |
| `google-simulator.key`, `google-simulator-jwks.json` | scripts; server with the `dev` profile | Not certificates: signing and checking simulated Google sign-ins |

The server finds them through `PKI_DIR` (default `./dev-pki`, `/pki` in Docker) and does not
start if one it needs is missing.

#### Step 2: the server issues a device certificate (once per pod)

1. The pod makes its own P-256 key pair. **The private key never leaves the pod.**
2. It makes a CSR (certificate signing request): its public key and the name
   `CN=esp32-<12 lower-case hex digits of the MAC>`, signed with its private key.
3. It calls `POST /api/v1/devices/provision` with the claim certificate, sending the CSR and the
   claim token that the app gave it.
4. `DeviceCsr` checks the CSR. Its signature proves that the pod holds the matching private key.
5. `LocalCertificateAuthority` builds the certificate with BouncyCastle and signs it with
   `intermediate.key`. From the CSR it takes only the CN and the public key; everything else is
   set by the server: a random serial number, the dates (starting 5 minutes in the past, to allow
   for clock differences), and "client authentication only, not a CA".
6. `ProvisioningService` saves the serial number, expiry date and **thumbprint** (the SHA-256 of the
   certificate) in `devices` and `device_certificates`. The certificate itself is not stored.
7. The pod saves the returned `certificatePem` next to its private key and uses that pair from
   then on, instead of the claim certificate.

#### Step 3: every request after that

1. **The pod checks the server:** `server.crt` must chain to the `root.crt` in its firmware and
   contain the host name or IP it connected to.
2. **Tomcat checks the pod:** its certificate must chain to `ca-chain.crt` and not be expired, and
   the pod must prove that it holds the private key. Otherwise the TLS connection fails.
3. **`DeviceAuthenticationService` checks the database:** the device must be `ACTIVE` and the
   thumbprint must match `devices.active_cert_thumbprint`. Otherwise the answer is `403`.

Because of the third check, a pod can be blocked at once by changing its status in the database.
There is no certificate revocation list to publish.

For the code behind these steps, see
[Certificate implementation in the backend](#certificate-implementation-in-the-backend).

#### Look at a certificate yourself

`$POD` is a folder made by `scripts/simulate-pod.sh`, for example `pod-sim/esp32-a4cf1289b01c`:

```bash
openssl x509 -in $POD/device.crt -noout -text                       # everything in it
openssl verify -CAfile dev-pki/ca-chain.crt $POD/device.crt         # was it issued by our CA?
openssl x509 -in $POD/device.crt -outform DER | openssl dgst -sha256   # thumbprint, as in the database
```

#### Changing or replacing certificates

- **`dev-pki.sh` keeps files that exist**, so it is safe to run again.
- **New host name or IP for the server:** delete only `server.crt`, run
  `SERVER_SANS="IP:192.168.1.20" scripts/dev-pki.sh`, and restart the server. Pods are not affected.
- **Start over:** delete the whole `dev-pki/` folder, run the script and restart the server. Every
  pod then needs the new `root.crt`, `claim.crt` and `claim.key`, and must be provisioned again.
- **Each developer has their own CA.** A pod provisioned against one machine's `dev-pki/` is not
  accepted by a server using another one.

#### Keep the keys safe

- `dev-pki/` and `pod-sim/` are git-ignored. Never commit a `.key` file.
- These files are for development only. In production the root key is made and kept offline, and
  the intermediate key is planned to live in AWS KMS, behind the same `CertificateAuthority`
  interface. That is not built yet.
- The claim key is the same in every pod, so assume that it can leak. On its own it only reaches
  `/devices/provision`, which also needs an unused claim token.

### Certificate implementation in the backend

The section above explains what the certificates are for. This one walks through the Java code, in
the order it runs: startup, then a request arriving, then a device certificate being issued. Class
names are relative to `com.oddiopod.music`.

```mermaid
flowchart TD
    REQ["HTTPS request"] --> TC["Tomcat: TLS handshake<br/>client certificate checked against ca-chain.crt"]
    TC --> RL["ProvisionRateLimitFilter<br/>(only POST /devices/provision)"]
    RL --> SEC["Spring Security x509 filter<br/>takes the CN from the certificate"]
    SEC --> DAS["DeviceAuthenticationService<br/>CN + thumbprint + status to role"]
    DAS --> RULES["SecurityConfig<br/>is this role allowed on this path?"]
    RULES -- ROLE_DEVICE --> FILES["Music API"]
    RULES -- ROLE_PROVISION --> PC["ProvisioningController"]
    PC --> PS["ProvisioningService<br/>(one transaction)"]
    PS --> CTS["ClaimTokenService<br/>check, later consume"]
    PS --> CSR["DeviceCsr.parse<br/>check the CSR"]
    PS --> CA["CertificateAuthority<br/>sign the certificate"]
    PS --> DB["devices, device_certificates,<br/>user_devices"]
```

| Class or file | Its job |
|---|---|
| `application.properties` | File paths, HTTPS, `client-auth=want` |
| `pki/PkiProperties` | The `oddiopod.pki.*` settings as a typed object |
| `pki/Certificates` | Helpers: read and write PEM, compute thumbprints, get the CN |
| `pki/DeviceCsr` | Reads and checks a pod's CSR |
| `pki/CertificateAuthority` | Interface: "sign a certificate for this device" |
| `pki/LocalCertificateAuthority` | Implements it with `intermediate.key` from disk |
| `pki/IssuedCertificate` | The result: certificate, serial number, thumbprint |
| `device/ProvisioningController`, `device/ProvisioningService` | The endpoint, and the provisioning steps |
| `device/DeviceCertificate` | One row of certificate history |
| `security/ProvisionRateLimitFilter` | Limits provisioning requests per IP |
| `security/DeviceAuthenticationService` | Turns a client certificate into a role |
| `security/SecurityConfig` | Which role may call which path |

#### 1. Startup: loading the keys and certificates

Two parts of the server load files from `PKI_DIR`, for different purposes:

| Loaded by | Files | Used for |
|---|---|---|
| Spring Boot's SSL bundle `server`, used by Tomcat | `server.crt`, `server.key` (keystore), `ca-chain.crt` (truststore) | HTTPS, and checking client certificates |
| `LocalCertificateAuthority` | `intermediate.crt`, `intermediate.key`, `root.crt` | Signing device certificates |

`LocalCertificateAuthority` checks in its constructor that its files are readable. If not, the
server stops with `CA file ... is missing or unreadable`, so the problem shows at startup and not
when the first pod tries to provision. It reads the files once: after replacing them, restart the
server. On success it logs which CA signs and for how many days.

#### 2. TLS: `client-auth=want`

```properties
server.ssl.bundle=server
server.ssl.client-auth=want
```

`want` means that Tomcat asks for a client certificate but accepts a connection without one. The
mobile app has no certificate and uses the same port as the pods, so `need` would lock it out.

If a client does send a certificate, Tomcat checks that it chains to `ca-chain.crt`, that it has not
expired, and that the client holds its private key. If a check fails, the connection fails and no
Java code of ours runs. Everything after this point can therefore trust that the certificate was
signed by our CA.

#### 3. From certificate to role: `DeviceAuthenticationService`

Spring Security's x509 filter takes the CN from the certificate and calls `loadUserDetails`, which
decides in this order:

1. The CN is `fleet-claim-cert`: `ROLE_PROVISION`, without a database lookup.
2. No device with this CN in `devices`: refused.
3. The device's status is not `ACTIVE`: refused.
4. The SHA-256 thumbprint of the certificate is not `devices.active_cert_thumbprint`: refused.
5. Otherwise: the role in `devices.role`, which is `DEVICE` for every pod and becomes
   `ROLE_DEVICE`. `last_seen_at` is also updated, at most once every 60 seconds so that
   downloading a file in many small parts does not write to the database each time.

Why compare the thumbprint when the CA signature is already checked? A pod that is provisioned again
gets a new certificate with the same CN. The old one is still correctly signed and not expired;
only the thumbprint shows that it is no longer the current one.

The claim certificate is recognised by its CN alone. That is safe because only our CA can sign a
certificate Tomcat accepts, and the CSR check (part 5) never lets a pod get that CN.

A refused certificate does not end the request. It continues as an anonymous one, which part 4
then answers with `403` on protected paths. The reason is only in the server log
(`Refused device ...`), not in the response.

#### 4. Which role may do what: `SecurityConfig`

- `POST /api/v1/devices/provision` needs `ROLE_PROVISION`; `/api/v1/files/**` needs `ROLE_DEVICE`.
  The two roles don't overlap: a claim certificate cannot download, and a device certificate cannot
  provision. All roles are listed under [Roles](#roles).
- The user API needs `ROLE_USER`, which comes from an access token (see [App sign-in](#app-sign-in)).
  Access tokens are ignored on all other paths.
- The health, info, login, refresh and logout endpoints are open. Everything else is `denyAll()`, so a new endpoint
  stays closed until someone adds a rule for it.
- **Sessions are off (`STATELESS`).** Part 3 runs again for every request, so a status change in the
  database applies from the pod's next request, even on a connection that is already open.
- CSRF protection is off, because there are no cookies or browser sessions to protect.
- `ProvisionRateLimitFilter` runs before Spring Security, so a flood of provisioning requests is
  cut off before it reaches the database. It counts per IP and per clock minute, in memory: the
  counts reset on restart and are not shared between servers.

#### 5. Checking the CSR: `DeviceCsr.parse`

A CSR comes from outside, so nothing in it is trusted until these checks pass. Each failure throws
`InvalidCsrException`, which becomes `400 Invalid CSR`.

| Check | Why |
|---|---|
| Exactly one PEM `CERTIFICATE REQUEST` (`csrPem` is at most 8192 characters) | Refuses other PEM types, extra content and oversized input |
| The key is ECDSA on curve P-256 | One known, strong key type that the ESP32 supports |
| The CSR's signature matches its public key | Proves that the sender holds the private key, so nobody can get a certificate for someone else's public key |
| Exactly one CN, matching `esp32-[0-9a-f]{12}` | The CN becomes the device id. This also prevents a CSR from asking for `fleet-claim-cert` |

The result holds only the device id and the public key. Anything else the CSR asks for, such as
extensions or "make me a CA", is dropped here.

#### 6. Signing: `LocalCertificateAuthority.issueDeviceCertificate`

It builds an X.509 v3 certificate with BouncyCastle (`bcpkix-jdk18on`) and signs it with the
intermediate CA's key:

| Field | Value | Why |
|---|---|---|
| Subject | `CN=<deviceId>` | Read back in part 3 to find the device |
| Issuer | The intermediate CA's name | Lets a verifier build the chain |
| Public key | From the CSR | The private key stays on the pod |
| Serial number | 128 random bits | Unique and impossible to guess |
| Valid from | 5 minutes ago | A pod whose clock is slightly behind can use it at once |
| Valid until | Now + `oddiopod.pki.device-cert-validity` (365 days) | |
| Basic constraints (critical) | Not a CA | The pod cannot sign other certificates |
| Key usage (critical) | Digital signature | All that a TLS client with an EC key needs |
| Extended key usage | Client authentication | Cannot be used to pose as a server |
| Subject and authority key identifiers | Hashes of the pod's and the CA's public keys | Help tools match a certificate to its issuer |
| Signature | SHA-256 with ECDSA (SHA-256 with RSA if the CA key is RSA) | |

The thumbprint is then computed by `Certificates.thumbprint`: SHA-256 over the certificate's binary
(DER) form, as 64 lower-case hex characters. Part 3 uses the same method, so the two always compare
like with like.

#### 7. Saving it: `ProvisioningService.provision`

The order of the steps in the method:

1. Check the claim token (`ClaimTokenService.check`), without using it up.
2. Check the CSR (part 5).
3. Refuse if the device is already `ACTIVE` or `REVOKED`.
4. If the pod was `UNBOUND`, close its previous ownership and mark its previous certificate as no
   longer current, with reason `REPROVISIONED`.
5. Refuse if the user already has an active pod.
6. Sign the certificate (part 6).
7. Save the rows below, and mark the token `CONSUMED`.

| Table | What is saved |
|---|---|
| `devices` | Status `ACTIVE`, and the current certificate's serial number, thumbprint and expiry date. Part 3 reads this row. |
| `device_certificates` | One row for every certificate ever issued. A unique index allows one current certificate per device. |
| `user_devices` | Which user owns the pod |

Neither the certificate nor any private key is stored. If a pod loses its certificate, it needs a
new one.

**All or nothing.** The method is `@Transactional`, so if a step fails, none of these rows change and
the token can be used again. The exception is an expired token: `check` runs in its own transaction, so
that marking it `EXPIRED` is kept although the request fails.

**Two requests at the same time.** The token is used up by a single `UPDATE ... WHERE status = UNUSED`,
so only one of two requests with the same token can succeed; the other is rolled back. Two requests for
the same new device are stopped by the primary key and get `409`.

The response contains the new certificate, and `issuerChainPem` with the intermediate and root
certificates, in that order.

#### 8. Errors

`web/ApiExceptionHandler` turns exceptions into `application/problem+json`:

| Where it fails | Response |
|---|---|
| TLS handshake (part 2) | No HTTP response; the connection fails |
| Rate limit (part 4) | `429` with `Retry-After` |
| Certificate missing, refused or with the wrong role (parts 3 and 4) | `403` |
| `ClaimTokenRejectedException` | `403` with a `reason` |
| `InvalidCsrException` | `400` |
| `DeviceAlreadyRegisteredException`, `UserAlreadyHasDeviceException`, or a database conflict | `409` |

#### 9. Moving the signing key to AWS KMS later

`ProvisioningService` knows only the `CertificateAuthority` interface:

```java
public interface CertificateAuthority {
	IssuedCertificate issueDeviceCertificate(String deviceId, PublicKey publicKey);
	List<X509Certificate> issuerChain();
}
```

A KMS version would be a second class that implements it and replaces `LocalCertificateAuthority`.
It would build the same certificate but ask KMS for the signature, so `intermediate.key` would no
longer be on the server. Provisioning, the database and the security code would not change.

#### 10. How it is tested

- **`OnboardingFlowTests`** covers the issued certificate's contents, bad and forged CSRs, wrong
  roles, a certificate with the right CN but the wrong thumbprint, revoked devices, and old
  certificates after provisioning again. `support/TestPki` makes a throwaway CA for it.
- **`ProductionSettingsTests`** covers the rate limit.
- These tests use MockMvc, which passes the certificate straight to Spring Security. **They do not test
  the TLS handshake (part 2).** `scripts/simulate-pod.sh` does, against a running server.

#### 11. Current limits

- **No renewal.** After 365 days a pod's certificate expires and Tomcat refuses it. The pod
  cannot simply provision again, because its status is still `ACTIVE`: someone must first set it to
  `UNBOUND`.
- **No endpoint to revoke or unbind.** For now it is done in the database, for example:
  ```sql
  UPDATE devices SET status = 'REVOKED' WHERE device_id = 'esp32-a4cf1289b01c';
  ```
  This blocks the pod from its next request. It does not fill in `revoked_at` in
  `device_certificates`.
- **The intermediate key is a plain file** on the server. Use this for development only.
- **No check that a device id is genuine.** See [Not built yet](#not-built-yet).

### Database

PostgreSQL 15 or newer. Flyway creates the tables on startup from
`src/main/resources/db/migration`. They follow the Phase 2 database design (V2.0), limited to what
the server uses today, plus `roles`, `user_identities` and
`refresh_tokens`, which the design does not have:

| Table | Holds |
|---|---|
| `roles` | the roles a user or a pod can have |
| `users` | app users, each with a role |
| `user_identities` | which Google or Apple account belongs to which user |
| `refresh_tokens` | SHA-256 hash, expiry and session of each refresh token |
| `claim_tokens` | SHA-256 hash, status and expiry of each token, and the pod that used it |
| `devices` | each pod's status, role, its current certificate, and when it was last seen |
| `device_certificates` | every certificate issued; at most one per pod is current |
| `user_devices` | who owns which pod, now and in the past; one active pod per user and one active user per pod |

To look inside the Compose database:

```bash
docker compose exec postgres psql -U oddiopod -d oddiopod
```

In the design, `claim_tokens.device_id` is required and points to the `manufactured_devices`
allowlist. That is not built yet, so here it is empty until a pod uses the token.

**Never edit a migration that has been committed.** Flyway notices the change and the server does not
start. Add the next `V<number>__<name>.sql` instead.

#### Roles

| Role | Who has it | Where it comes from | What it can call today |
|---|---|---|---|
| `USER` | mobile app users | `users.role`, set at first sign-in | `/api/v1/users/me/**` |
| `ADMIN` | nobody yet | `users.role` | Nothing yet |
| `DEVICE` | provisioned pods | `devices.role`, set when provisioning | `/api/v1/files/**` |
| `PROVISION` | pods that are not provisioned yet | the claim certificate, not a database row | `POST /api/v1/devices/provision` |

The table lists the roles and stops an unknown one from being assigned. Which role may call which path
is decided in `SecurityConfig`. To add a role:

1. Insert it into `roles` in a new migration.
2. Add it to `security/Roles.java`.
3. Add a rule for it in `SecurityConfig`. Without one, the role gives no access.

`user_devices.role` (`OWNER` / `MEMBER`) is something else: a user's relationship to one pod.

### Not built yet

- App: joining a Google and an Apple account of the same person, deleting an account, a rate limit on
  sign-in, and any API for `ADMIN`.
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

**Request:** no body, only the pod's own certificate.

**Response `200`**, or `[]` if there are no music files:

```json
[
  {
    "name": "demo-track.mp3",
    "sizeBytes": 5000,
    "contentType": "audio/mpeg",
    "lastModified": "2026-12-28T11:26:50.251605405Z",
    "downloadUrl": "https://localhost:8443/api/v1/files/demo-track.mp3"
  }
]
```

Without a valid device certificate: `403`, see [Error responses](#error-responses).

### `GET /api/v1/files/{fileName}`: download a file

**Request:** no body, only the pod's own certificate. To get a part of the file, add a `Range` header:

```http
GET /api/v1/files/demo-track.mp3
Range: bytes=0-4095
```

**Response:** the content of the file, not JSON. For the request above:

```http
HTTP/1.1 206
Content-Type: audio/mpeg
Content-Length: 4096
Content-Range: bytes 0-4095/5000
Accept-Ranges: bytes
ETag: "001b2ea8b89c4b23…"
X-File-SHA256: 001b2ea8b89c4b23…
Last-Modified: Mon, 28 Dec 2026 11:26:50 GMT
Content-Disposition: attachment; filename="demo-track.mp3"; filename*=UTF-8''demo-track.mp3

<4096 bytes of the file>
```

Without `Range` the status is `200`, `Content-Length` is the size of the whole file, and there is no
`Content-Range`. All cases:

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
| file missing | `404` problem+json, title `Music file not found` |
| non-music extension | `400` problem+json, title `Invalid file name` |
| name with an encoded `/` or `\` | `400`, an HTML page from Tomcat |
| no valid device certificate | `403`, see [Error responses](#error-responses) |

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
- The user API needs an access token, and the user is always taken from it, never from the request.
- Don't expose this server publicly with the `dev` profile: it accepts simulated sign-ins. Keep
  `jwt.secret` private: anyone who has it can make access tokens for any user.

## Tests

```bash
./mvnw test
```

Docker must be running: the tests start a throwaway PostgreSQL with Testcontainers.
With Colima, Testcontainers also needs to know where Docker is:

```bash
export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock
```

61 tests:

- **29 for music:** whole, single-range, suffix-range and multi-range downloads, 416, `If-Range`, `304`,
  `HEAD`, unusual file names, path traversal, symlink escapes, and startup checks on the music folder.
- **16 for onboarding:** claim tokens, provisioning (token used twice, expired or unknown, bad or forged
  CSRs, wrong key types and CNs, active, revoked and unbound devices, one device per user), which
  certificate gets which role, stored roles, and the rate limit.
- **16 for app sign-in:** new and returning users, forged, expired and foreign ID tokens, simultaneous
  first sign-ins, emails used by another provider, access tokens, refresh token replacement and reuse,
  logout, and downloading a provider's keys.

The tests make their own throwaway certificates and keys; they don't need `dev-pki/`, and they never
call Google or Apple.

### Behind a TLS-inspecting proxy (Cloudflare WARP / Zero Trust)

If `./mvnw` fails with `PKIX path building failed`, Java does not trust your company's proxy CA.
Make a trust store that includes it, without changing the JDK:

```bash
security find-certificate -c "Gateway CA - Cloudflare" -p /Library/Keychains/System.keychain > gateway-ca.pem
cp "$(/usr/libexec/java_home)/lib/security/cacerts" truststore.p12 && chmod u+w truststore.p12
keytool -importcert -noprompt -alias gateway -file gateway-ca.pem -keystore truststore.p12 -storepass changeit
export MAVEN_OPTS="-Djavax.net.ssl.trustStore=$PWD/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit"
```
