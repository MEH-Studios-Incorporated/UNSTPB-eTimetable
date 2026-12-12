# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# Builds the server from source and packages it, so any machine with Docker
# can build its own image, on x86 or ARM:
#   docker build -f server/Dockerfile --build-arg VERSION=1.2.3 .
# The context is the repository root. Only the server is built, which needs
# no Android SDK. The compile stage runs on the builder's own platform: the
# jars are the same on every architecture, so an ARM image is not compiled
# under emulation.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk AS build
ARG VERSION=0.0.0
WORKDIR /src
COPY . .
RUN ./gradlew --no-daemon --quiet -PappVersion="$VERSION" :server:installDist

FROM gcr.io/distroless/java21-debian12:nonroot
ARG VERSION=0.0.0
LABEL org.opencontainers.image.source="https://github.com/MEH-Studios-Incorporated/UNSTPB-eTimetable" \
      org.opencontainers.image.title="UNSTPB eTimetable server" \
      org.opencontainers.image.description="Server and dashboard for the FAIMA eTimetable apps" \
      org.opencontainers.image.vendor="Multimedia Entertainment Hub LLC" \
      org.opencontainers.image.version="$VERSION"
COPY --from=build /src/server/build/install/etimetable-server/lib /opt/etimetable/lib
ENV ETT_PORT=8080
EXPOSE 8080
# headless: event pictures are re-encoded with ImageIO, and there is no display
ENTRYPOINT ["java", "-Djava.awt.headless=true", "-cp", "/opt/etimetable/lib/*", "net.mehstudios.etimetable.server.ApplicationKt"]
