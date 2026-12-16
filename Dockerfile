# syntax=docker/dockerfile:1.7
#
# OddioPod music server image.
#
#   docker build -t oddiopod/music-server:0.0.1 .
#   docker run -p 8080:8080 -v /path/to/music:/music:ro oddiopod/music-server:0.0.1
#
# The server reads music from /music inside the container. Mount your folder there, or set
# MUSIC_DIR / pass --music.storage.dir=<path> to use a different path.

# ---- Build stage: compile and package the jar -------------------------------------------
# Runs on the builder's own platform: the jar is the same for every CPU, so multi-platform
# builds (linux/amd64 + linux/arm64) compile it once, without emulation.
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# Optional extra CA certificates for networks that inspect TLS (for example Cloudflare Zero
# Trust / WARP). Put *.crt files (PEM format) in docker/certs/ and Maven will trust them while it
# downloads dependencies. Used only in this build stage, never copied into the final image.
COPY docker/certs/ /tmp/extra-certs/
RUN set -eu; \
    for cert in /tmp/extra-certs/*.crt; do \
      [ -f "$cert" ] || continue; \
      echo "Trusting extra CA: $cert"; \
      keytool -importcert -noprompt -cacerts -storepass changeit -alias "extra-$(basename "$cert")" -file "$cert"; \
    done

# Dependencies first, so source-only changes reuse this layer.
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline

COPY src/ src/
# Tests run with ./mvnw test on a developer machine; skip them here to keep image builds quick.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests \
 && cp target/music-server-*.jar /workspace/app.jar

# ---- Runtime stage: JRE only -----------------------------------------------------------
FROM eclipse-temurin:17-jre

LABEL org.opencontainers.image.title="oddiopod-music-server" \
      org.opencontainers.image.description="Serves music files with HTTP range / multipart byteranges downloads" \
      org.opencontainers.image.version="0.0.1"

# Run as a non-root user. /music exists in the image, so the server still starts (with an empty
# list) when no folder is mounted.
RUN groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app \
 && mkdir -p /music \
 && chown app:app /music

WORKDIR /app
COPY --from=build /workspace/app.jar /app/app.jar

ENV MUSIC_DIR=/music \
    SERVER_PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"

EXPOSE 8080
VOLUME ["/music"]
USER app

HEALTHCHECK --interval=30s --timeout=3s --start-period=30s --retries=3 \
  CMD curl -fsS "http://localhost:${SERVER_PORT}/actuator/health" > /dev/null || exit 1

# Arguments after the image name are passed to Spring Boot, for example
#   docker run ... oddiopod/music-server:0.0.1 --music.storage.dir=/data/songs
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar \"$@\"", "--"]
