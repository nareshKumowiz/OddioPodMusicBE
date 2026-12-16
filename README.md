# OddioPod Music Server

A Spring Boot 4.2 (Java 17+) service that serves music files from a folder on the server.
Files can be downloaded whole or in parts with HTTP range requests, including
`multipart/byteranges` when several parts are asked for at once.

## Run it

```bash
./mvnw package
```

Choose the music folder when you start the server. Use any one of these; the first one found wins:

```bash
# 1. Command line (overrides everything else)
java -jar target/music-server-0.0.1-SNAPSHOT.jar --music.storage.dir=/srv/oddiopod/music

# 2. Env variable
MUSIC_DIR=/srv/oddiopod/music java -jar target/music-server-0.0.1-SNAPSHOT.jar
#    (MUSIC_STORAGE_DIR=/srv/oddiopod/music also works)

# 3. Nothing set: ./music, relative to the folder you start the server from
```

The server **refuses to start** if the folder does not exist or cannot be read, and the
error message names the path it tried.

During development you can skip building the jar:

```bash
MUSIC_DIR=/path/to/music ./mvnw spring-boot:run
```

| Setting | Env variable | Default |
|---|---|---|
| `music.storage.dir` | `MUSIC_DIR` or `MUSIC_STORAGE_DIR` | `./music` |
| `music.storage.allowed-extensions` | `MUSIC_STORAGE_ALLOWED_EXTENSIONS` | `mp3,wav,flac,aac,m4a,ogg,opus` |
| `server.port` | `SERVER_PORT` | `8080` |

## Run it with Docker

The image works on Intel and Apple Silicon Macs, Linux and Windows (`linux/amd64` and
`linux/arm64`). Inside the container the server reads music from `/music`, so mount your
folder there. It runs as a non-root user, and the mount can be read-only.

### If someone sent you the image file (`.tar.gz`)

You only need Docker. Java and Maven are not needed.

**1. Install Docker.** Skip this if `docker version` already works.
- Mac: `brew install colima docker`, then `colima start`. Docker Desktop also works.
- Windows: Docker Desktop.
- Linux: Docker Engine.

**2. Load the image from the file.**

```bash
docker load -i oddiopod-music-server-0.0.1.tar.gz
```

This prints `Loaded image: oddiopod/music-server:0.0.1`. Check it with
`docker image ls oddiopod/music-server`.

**3. Start the server with your music folder.** Replace `/path/to/your/music` with an absolute
path to a folder that has `.mp3`, `.wav`, `.flac` or similar files.

```bash
docker run -d --name music-server -p 8080:8080 \
  -v /path/to/your/music:/music:ro oddiopod/music-server:0.0.1
```

- If port 8080 is taken, use `-p 9090:8080`, and use 9090 in the URLs below.
- On Windows (PowerShell), the folder looks like `-v C:\Users\you\Music:/music:ro`.

**4. Check that it's running.**

```bash
docker ps --filter name=music-server
```

After about 30 seconds the status shows `(healthy)`.

**5. Use it.**

```bash
# List the files (or open the URL in a browser)
curl http://localhost:8080/api/v1/files

# Download a whole file
curl -O http://localhost:8080/api/v1/files/song.mp3

# Download one part of a file
curl -H "Range: bytes=0-4095" http://localhost:8080/api/v1/files/song.mp3 -o part.bin
```

**6. Logs, stop, start, remove.**

```bash
docker logs -f music-server   # follow the logs
docker stop music-server      # stop
docker start music-server     # start again
docker rm -f music-server     # remove the container
```

**Troubleshooting**

| Problem | Fix |
|---|---|
| `port is already allocated` | Another program is using that port. Use another one, e.g. `-p 9090:8080`. |
| The file list is empty | The `-v` path is wrong or not absolute, or the folder has no supported audio files. |
| `Cannot connect to the Docker daemon` | Docker isn't running. Run `colima start` on Mac, or open Docker Desktop. |

### If you have the source code

```bash
docker compose up --build -d                               # serves ./music on port 8080
MUSIC_HOST_DIR=~/Music HOST_PORT=9090 docker compose up -d # another folder or port
docker compose logs -f                                     # follow the logs
docker compose down                                        # stop it
```

### Settings inside the container

| Env variable | Default | Meaning |
|---|---|---|
| `MUSIC_DIR` | `/music` | music folder inside the container |
| `SERVER_PORT` | `8080` | port inside the container |
| `JAVA_OPTS` | `-XX:MaxRAMPercentage=75` | JVM flags |

Anything after the image name goes to Spring Boot, for example
`docker run ... oddiopod/music-server:0.0.1 --logging.level.root=DEBUG`.

The container reports its health from `/actuator/health`; `docker ps` shows `(healthy)`.

### Building the image file to share

```bash
docker buildx build --platform linux/amd64,linux/arm64 \
  -t oddiopod/music-server:0.0.1 -t oddiopod/music-server:latest --load .
mkdir -p dist && docker save oddiopod/music-server:0.0.1 | gzip > dist/oddiopod-music-server-0.0.1.tar.gz
```

On a network that inspects TLS (Cloudflare WARP), the build needs that network's CA in
`docker/certs/`. See [docker/certs/README.md](docker/certs/README.md).

## API

### `GET /api/v1/files`: list the music files

```json
[{"name":"demo-track.mp3","sizeBytes":1048576,"contentType":"audio/mpeg",
  "lastModified":"2026-12-14T04:19:17.31Z",
  "downloadUrl":"http://localhost:8080/api/v1/files/demo-track.mp3"}]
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
curl -O http://localhost:8080/api/v1/files/demo-track.mp3              # whole file
curl -H 'Range: bytes=0-4095' http://localhost:8080/api/v1/files/demo-track.mp3 -o part0
curl -C - -O http://localhost:8080/api/v1/files/demo-track.mp3         # resume a broken download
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

**Not included yet:** authentication. In the Phase 2 design these endpoints sit behind mTLS
with `ROLE_DEVICE` (see section 4 of the architecture doc). Don't expose this server publicly
until that is in place.

## Tests

```bash
./mvnw test
```

29 tests cover whole, single-range, suffix-range and multi-range downloads, 416, `If-Range`,
`304`, `HEAD`, unusual file names, path traversal, symlink escapes, and startup checks on the
music folder.

### Behind a TLS-inspecting proxy (Cloudflare WARP / Zero Trust)

If `./mvnw` fails with `PKIX path building failed`, Java does not trust your company's proxy CA.
Make a trust store that includes it, without changing the JDK:

```bash
security find-certificate -c "Gateway CA - Cloudflare" -p /Library/Keychains/System.keychain > gateway-ca.pem
cp "$(/usr/libexec/java_home)/lib/security/cacerts" truststore.p12 && chmod u+w truststore.p12
keytool -importcert -noprompt -alias gateway -file gateway-ca.pem -keystore truststore.p12 -storepass changeit
export MAVEN_OPTS="-Djavax.net.ssl.trustStore=$PWD/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit"
```
