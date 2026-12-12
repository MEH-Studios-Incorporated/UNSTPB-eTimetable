# Deploying the server

The server and its dashboard need one machine with PostgreSQL. We do not yet
know how the university runs its servers (Linux or Windows, with Docker or
without, how it names them), so every release can be installed in two ways,
and both can build the server again from source on that machine when it is
upgraded.

| | With Docker | Without Docker |
| --- | --- | --- |
| Runs on | Linux, or any machine with Docker | Linux or Windows |
| Needs | Docker with Compose | Java 21 (a JDK, to also build from source) and PostgreSQL 13 or newer |
| Get it from | the release's source archive (it holds `deploy/`) | `etimetable-server-X.Y.Z.zip` on the release page |
| Database | started with it, in a container | the university's own, or one installed next to it |
| Settings | `deploy/.env` | `conf/etimetable.env` in the server's folder |
| Runs as | Docker restarts it | a systemd unit or a Windows service (both included) |

The settings are the same in both, with the same names (`## Settings`
below); only the database address is given differently.

## With Docker

```sh
cp deploy/.env.example deploy/.env    # set ETT_DB_PASSWORD to a long random value
docker compose -f deploy/docker-compose.yml up -d
curl http://localhost:8080/api/v1/health
```

This pulls the published image for x86 or ARM. To build the image on this
machine from the source instead, add `--build`: only Docker is needed, and
`ETT_VERSION` in `.env` names the version it is labelled with. The build
compiles only the server and needs no Android SDK. On our development
machine the first build took 201 seconds, most of it downloading libraries.

## Without Docker

1. Install Java 21 (for example Eclipse Temurin 21) and PostgreSQL 13 or
   newer. Create a database and a user that owns it:
   `CREATE USER etimetable PASSWORD '...'; CREATE DATABASE etimetable OWNER etimetable;`
2. Unpack `etimetable-server-X.Y.Z.zip`, for example to
   `/opt/etimetable-server` or `C:\etimetable-server`.
3. Copy `conf/etimetable.env.example` to `conf/etimetable.env` and fill it
   in. `ETT_DB_URL` points at the database, for example
   `jdbc:postgresql://localhost:5432/etimetable`.
4. Start it with `bin/server` (Linux) or `bin\server.bat` (Windows) and open
   `http://localhost:8080/api/v1/health`. The first line of the log says
   which settings file it read.
5. Run it as a service:
   - Linux: `service/etimetable.service` is a systemd unit for
     `/opt/etimetable-server` and the user `etimetable`; the file says how
     to install it.
   - Windows: `service/etimetable-service.xml` is a definition for WinSW,
     a small program that runs any command as a Windows service; the file
     says where to put WinSW and how to install it.

Settings can also come from environment variables, which win over the file,
and `ETT_CONFIG_FILE` names a settings file somewhere else. To build this
bundle from source on the machine itself, with a JDK 21:
`./gradlew :server:distZip` (or `gradlew.bat` on Windows); the zip appears in
`server/build/distributions/`. No Android SDK is needed.

## First start

The server creates and migrates its tables on every start. Set
`ETT_ADMIN_EMAIL` and `ETT_ADMIN_PASSWORD` for the first start: that account
signs in at `/admin`, changes its password and adds the other accounts.
A password shorter than 12 characters works for that first sign-in, but the
dashboard then asks for a new one before anything else.
The address itself (`/`) is a public page for students: what the app does,
the download links from `ETT_ANDROID_URL` and `ETT_IOS_URL`, the current
teaching week and a link to the dashboard.
Without a current semester, `GET /api/v1/dataset` answers 404 `no_semester`
until an admin publishes one; `docs/admin.md` explains how.

## Settings

Every setting is listed in `deploy/.env.example` (with Docker) and in
`conf/etimetable.env.example` (without). With Docker the compose file builds
the database address from `ETT_DB_NAME`; without it, `ETT_DB_URL` gives it,
and `ETT_PORT` is the port the server listens on.

| Variable | Default | Meaning |
| --- | --- | --- |
| `ETT_PUBLIC_PORT` | 8080 | Port on the host |
| `ETT_DB_NAME`, `ETT_DB_USER` | etimetable | PostgreSQL database and user |
| `ETT_DB_PASSWORD` | none, required | PostgreSQL password |
| `ETT_PUBLIC_URL` | empty | The address people use; `https://` makes the dashboard cookie Secure |
| `ETT_ADMIN_EMAIL`, `ETT_ADMIN_PASSWORD` | empty | First dashboard account, created only while there is none |
| `ETT_ANDROID_URL`, `ETT_IOS_URL` | empty | Download links on the public page at `/` (a store page or a hosted file); empty shows "în curând" |
| `ETT_FCM_SERVICE_ACCOUNT` | empty | Firebase service account key (JSON); empty turns push off |
| `ETT_VERSION` | the latest release | With Docker: the version to pull, or to label a build from source with |
| `ETT_IMAGE` | the published image | With Docker: a different image to run |
| `ETT_DB_URL` | none, required without Docker | Without Docker: the JDBC address of the database |
| `ETT_PORT` | 8080 | Without Docker: the port the server listens on |
| `ETT_CONFIG_FILE` | `conf/etimetable.env` | Without Docker: a settings file somewhere else |

## Push notifications

The server sends new announcements to Android phones through the Firebase
project the Android app is published with. In the Firebase console, open
Project settings, Service accounts, and generate a new private key. Put the
downloaded file on one line into `deploy/.env`:

```sh
echo "ETT_FCM_SERVICE_ACCOUNT='$(jq -c . service-account.json)'" >> deploy/.env
```

The log says at start whether push is on and for which project. The key
lets anyone send messages to the app's users: keep it out of version
control and delete the downloaded file once it is in `.env`.

The host's clock must be synchronized (`timedatectl set-ntp true`). Google
refuses the server's sign-in when the clock is more than a few minutes off,
and no notification goes out. The dashboard says so when an announcement is
published on such a server.

## HTTPS and reverse proxies

The server speaks plain HTTP on port 8080. Put it behind the university's
HTTPS reverse proxy; the apps only talk to an `https://` address in
release builds.

The dashboard refuses a form post unless its `Origin` (or `Referer`) names
the host the browser asked for, so the proxy must pass the original `Host`
header (`proxy_set_header Host $host;` in nginx). Five wrong passwords or
codes for one dashboard account within 15 minutes lock that account for 15
minutes; the lock is per account, not per address, for the reason below.

Sign-up and login are limited to 10 requests a minute per client address.
Behind a reverse proxy every request arrives from the proxy's address, so
the limit applies to all students together. Until the server reads the
forwarded address, raise the limit or rate-limit at the proxy instead.

## Backups

All data is in PostgreSQL, event pictures included (a few hundred kilobytes
each). With Docker it lives in the `db-data` volume, and a nightly
`docker compose exec db pg_dump -U etimetable etimetable > backup.sql` is
enough. Without Docker, back up the database the same way with the
university's own `pg_dump`. A semester can also be published again from its
CSV.

## Releases and the image

Each release publishes the image as
`ghcr.io/meh-studios-incorporated/unstpb-etimetable-server` with the tags
`X.Y.Z`, `X.Y` and `latest`, for x86 and ARM, and attaches
`etimetable-server-X.Y.Z.zip` to the release page. A new package on GitHub
starts private, and a private image cannot be pulled without a GitHub
account: after the first release the maintainer opens the package's settings
and makes it public. The release workflow warns when it is not.
