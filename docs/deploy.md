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
| Get it from | `etimetable-server-X.Y.Z.zip` (its `docker/` folder), or `deploy/` in the source | `etimetable-server-X.Y.Z.zip` on the release page |
| Database | started with it, in a container | the university's own, or one installed next to it |
| Settings | `deploy/.env` | `conf/etimetable.env` in the server's folder |
| Runs as | Docker restarts it | a systemd unit, a Windows scheduled task or a Windows service |
| Installer | `bin/install.sh --mode docker` | `bin/install.sh` (Linux), `bin\install.ps1` (Windows) |

The settings are the same in both, with the same names (`## Settings`
below); only the database address is given differently.

## The installer

The zip has an installer for each system. It asks for the address, the
proxy, the database and the first administrator, then sets everything up,
starts the server and waits until it answers. Every question is also an
option, so IT can script it, and a second run changes the settings: the old
settings file is kept next to the new one, with the date in its name.

Linux, as root, from the unpacked zip:

```sh
sudo etimetable-server-X.Y.Z/bin/install.sh                 # asks
sudo etimetable-server-X.Y.Z/bin/install.sh --help          # every option
sudo etimetable-server-X.Y.Z/bin/install.sh --yes --mode native \
  --address https://etimetable.faima.upb.ro --admin-email it@upb.ro \
  --java-home /usr/lib/jvm/temurin-21-jdk-amd64
sudo etimetable-server-X.Y.Z/bin/install.sh --dry-run       # shows, changes nothing
```

- `--mode native` installs to `/opt/etimetable-server`, creates the
  database in the PostgreSQL on the machine (or uses another one with
  `--database existing --db-url ...`), and adds a systemd service run by a
  new system user `etimetable`. `--install-packages` installs a missing
  Java 21 or PostgreSQL with apt or dnf.
- `--mode docker` writes `docker-compose.yml` and `.env` to `/opt/etimetable`
  and starts the published image with its own PostgreSQL container.

Windows, from an administrator PowerShell, without Docker:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File etimetable-server-X.Y.Z\bin\install.ps1
Get-Help .\etimetable-server-X.Y.Z\bin\install.ps1 -Detailed      # every parameter
```

It installs to `C:\eTimetable`, creates the database in a local PostgreSQL
(it asks for the password of the `postgres` user) or uses an existing one,
and starts the server with Windows. By default that is a scheduled task run
as SYSTEM, which needs nothing outside Windows. `-Service winsw -WinSW
path\to\WinSW.exe` makes it a real Windows service instead.

On both systems:

- The database password is a new random one unless given. The settings file
  can be read only by its owner (Linux) or by Administrators and SYSTEM
  (Windows).
- The first administrator gets a random password. It is shown once at the
  end, and removed from the settings file as soon as the account exists.
- A server already running from the install folder is stopped before its
  files are replaced.
- Updates are on unless `--updates off` (`-Updates off`); see "Updates"
  below.
- The service runs on the Java the installer found, recorded in the systemd
  unit or in `bin\service.bat`. `sudo` drops `JAVA_HOME`: pass `--java-home`
  if Java is not on root's PATH.

CI runs both installers for real on every pull request: Linux with a
systemd service and a new database, Linux with Docker, and Windows
PowerShell 5.1 with a scheduled task. Each of these, except Docker, also
runs a second time over the first install.

The sections below do the same by hand.

## With Docker, by hand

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

## Without Docker, by hand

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
| `ETT_PUBLIC_URL` | empty | The address the apps and people use, no path; the apps follow it when it changes, and `https://` makes the dashboard cookie Secure |
| `ETT_BEHIND_PROXY` | false | A reverse proxy forwards the requests: take the client's address from `X-Forwarded-For` |
| `ETT_HOST` | 0.0.0.0 | The address to listen on (with Docker: to publish the port on); 127.0.0.1 behind a proxy on the same machine |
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

## The server's address, HTTPS and a reverse proxy

We do not know yet how the university will name the server, so nothing in
the server or the apps assumes one address forever.

### The address

`ETT_PUBLIC_URL` is the address the apps use: `https://`, a name or an IP
address, an optional port, and no path (the server answers at the root of its
address; a proxy under `/etimetable` is refused at start). A name the
university controls, such as `https://etimetable.faima.upb.ro`, is better
than an IP address: it survives a move to another machine without anyone
noticing.

The apps are built with one address (`ETT_API_BASE_URL` in the release
workflow). They ask the server for `/api/v1/health` twice a day, and the
answer carries `ETT_PUBLIC_URL` and the installation's id, made once when the
database was created. When the address in the answer differs from the one
the app uses, the app checks that the new address answers over HTTPS with
the same id, and only then switches to it for good. It never follows a move
from `https://` to `http://`, and there is no link or setting that changes the
address, so nobody can send students to a server of their own. If the new
address stops answering and the old one still answers with the same id, the
app goes back. A new app release built with another address forgets the one
it learned.

### Moving the server

1. Set up the new address, pointing at the same server (or a copy of its
   database restored from a backup: the id travels with the database).
2. On the running server set `ETT_PUBLIC_URL` to the new address and
   restart it.
3. Keep the old address working for at least two weeks: every app that opens
   in that time moves over. Apps that stay closed longer move the next time
   the old address answers, or with the next app release.
4. Then set `ETT_API_BASE_URL` to the new address for the next release.

### HTTPS

The server speaks plain HTTP. Release builds of the apps talk only to an
`https://` address, so put a reverse proxy with a certificate in front of it.
An IP address can have a certificate too, but a name is far easier to get
one for. Examples are in `conf/proxy/` of the install without Docker (and
in `server/src/dist/conf/proxy/` in the repository):

| Proxy | File | Notes |
| --- | --- | --- |
| Caddy (Linux, Windows) | `Caddyfile` | Gets and renews the certificate itself |
| nginx (Linux) | `nginx.conf` | Certificate paths to fill in; 20 MB uploads |
| IIS (Windows Server) | `web.config` | Needs URL Rewrite and Application Request Routing, and two `appcmd` settings named in the file |

With any proxy, set:

- `ETT_BEHIND_PROXY=true`, so the server takes each client's address from
  the last `X-Forwarded-For` entry, which the proxy adds. Without it every
  request seems to come from the proxy. Never set it on a server that is
  reachable without the proxy, or a client could choose its own address.
- `ETT_HOST=127.0.0.1` when the proxy runs on the same machine, so only the
  proxy can reach the server. With Docker, `ETT_HOST` is the address the
  port is published on.
- The proxy must pass the original `Host` header: the dashboard refuses a
  form post unless its `Origin` (or `Referer`) names the host the browser
  asked for.

### Limits

Sign-up and login are limited to 10 requests a minute per client address.
Five wrong passwords or codes for one dashboard account within 15
minutes lock that account for 15 minutes; that lock is per account, so it
holds whatever the address.

## Updates

MEH decides when servers update; publishing a release is how it starts one.
The installers set up an hourly check (`--updates auto`, the default): the
systemd timer `etimetable-update` on Linux, the scheduled task
"eTimetable update" on Windows. It runs `bin/update.sh` or `bin\update.ps1`,
which:

1. Asks GitHub for the newest release of MEH-Studios-Incorporated/UNSTPB-eTimetable
   and stops if it is not newer than the installed one.
2. Checks that GitHub verified the signature on the release tag (MEH signs
   every tag), then downloads the source of that tag.
3. Backs up the database to `backups/` in the install folder (the newest
   five are kept, readable only by root or Administrators).
4. Builds the new version on this machine: the zip with Gradle (a JDK 21 is
   needed, not only a runtime), or the image with Docker. The running server
   keeps answering meanwhile.
5. Stops the server, puts the new version in place, and starts it. If it
   does not answer as the new version, the old files go back and the old
   version starts again. The old files of the last update stay in
   `previous/`.

Every update is in the dashboard's audit log, under "Sistem și
actualizări", written by the server when it starts as a new version
("Serverul a fost actualizat de la versiunea 0.4.0 la 0.4.1"). A failed
update is written there too, by the version that stayed. A version that
failed is not tried again every hour, only when a newer release comes out
or when someone runs the updater with `--version` (`-Version`).

The update reaches the servers within about an hour of the release, plus up
to 20 minutes of random delay, so they do not all download at once. Without
the internet, or to try a change, it can build from a source folder:

```sh
sudo /opt/etimetable-server/bin/update.sh --check              # installed and newest version
sudo /opt/etimetable-server/bin/update.sh                      # update now
sudo /opt/etimetable-server/bin/update.sh --source ~/etimetable --version 0.4.2
```

`--updates off` at install time leaves the check out; the university can
also stop the timer or the task. The update uses GitHub (api.github.com and
github.com) and, for the build, Gradle's and Maven's servers. The building
was measured on our development machine: 16 seconds without Docker with
Gradle's cache warm, 2 minutes 13 seconds for the image.

When a release changes the API so that older apps no longer work, it raises
`MIN_APP_VERSION` in the server (`ServerIdentity.kt`). The health answer
carries it as `minAppVersion`, and an older app then shows a bar asking the
student to update, with a button to the server's public page and its
download links. The timetable already on the phone stays.

## Backups

The updater backs up the database before every update. For regular backups:
all data is in PostgreSQL, event pictures included (a few hundred kilobytes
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
