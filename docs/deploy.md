# Installing and running the server

The guide for the university's IT: installing the server, its settings,
updates, backups, and what to do when something goes wrong. The faculty's
staff have their own guide for the dashboard
([guides/administrare.md](guides/administrare.md)), and
[README.md](README.md) lists every guide.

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
until an admin publishes one; `docs/guides/administrare.md` explains how.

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
| `ETT_FALLBACK_URLS` | empty | Optional comma-separated secondary HTTPS addresses for the same server; apps fail over to them when the active address stops answering. Needs `ETT_PUBLIC_URL` |
| `ETT_BEHIND_PROXY` | false | A reverse proxy forwards the requests: take the client's address from `X-Forwarded-For` |
| `ETT_HOST` | 0.0.0.0 | The address to listen on (with Docker: to publish the port on); 127.0.0.1 behind a proxy on the same machine |
| `ETT_ADMIN_EMAIL`, `ETT_ADMIN_PASSWORD` | empty | First dashboard account, created only while there is none |
| `ETT_ANDROID_URL`, `ETT_IOS_URL` | empty | Download links on the public page at `/` (a store page or a hosted file); empty shows "în curând" |
| `ETT_FCM_SERVICE_ACCOUNT` | empty | Firebase service account key (JSON); empty turns push to Android off |
| `ETT_APNS_KEY`, `ETT_APNS_KEY_ID`, `ETT_APNS_TEAM_ID` | empty | An APNs key for iPhones, its id and the Apple team id; all three or none |
| `ETT_APNS_SANDBOX` | `false` | `true` only for apps installed from Xcode |
| `ETT_SMTP_HOST`, `ETT_SMTP_PORT`, `ETT_SMTP_USER`, `ETT_SMTP_PASSWORD`, `ETT_SMTP_FROM`, `ETT_SMTP_TLS` | empty (`starttls`, 587) | Optional outgoing SMTP server for student 6-digit password reset codes; empty disables email resets |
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

For iPhones it needs an APNs key from the Apple developer account the app is
published with: Certificates, Identifiers & Profiles, Keys, a new key with
"Apple Push Notifications service". Apple lets you download the file once.

```sh
echo "ETT_APNS_KEY='$(tr -d '\r\n' <AuthKey_ABC1234567.p8)'" >> deploy/.env
echo "ETT_APNS_KEY_ID=ABC1234567" >> deploy/.env
echo "ETT_APNS_TEAM_ID=TEAM123456" >> deploy/.env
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
app goes back. Secondary addresses listed in `ETT_FALLBACK_URLS` follow the
same check (`https://` and matching `serverId`): when a full sync fails,
the app tries each fallback immediately and retries once. The app moves
back to the main address at its next address check (every 12 hours) only
if `ETT_PUBLIC_URL` is set, so set it whenever you set `ETT_FALLBACK_URLS`. A new app release
built with another address forgets the one it learned.

## Student password reset email (SMTP)

Student self-service password resets are optional and on once `ETT_SMTP_HOST`
is set. `ETT_SMTP_FROM` may stay empty when `ETT_SMTP_USER` is an email
address, and `ETT_SMTP_USER` and `ETT_SMTP_PASSWORD` are set together or not
at all; otherwise the server refuses to start. When set, the server connects directly over SMTP
(`starttls` on 587 by default, `ssl` on 465 or `none` on 25) to send 6-digit
reset codes valid for 15 minutes, revoking existing student sessions once a
password is changed. An account gets at most 3 codes and 5 wrong codes an
hour; asking for a new code does not reset the count. With `starttls` and
`ssl` the server checks that the mail server's certificate is for
`ETT_SMTP_HOST`. When SMTP is not set,
the app shows a notice directing the student to the secretariat.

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

All data is in PostgreSQL, event pictures included (a few hundred kilobytes
each). The updater backs up the database before every update, to `backups/`
in the install folder; the newest five stay. Those are not enough on their
own: they are on the same machine and happen only when a release comes out.
Back up every night as well, and keep the copies on another machine:

```sh
# without Docker, as root (the installer's local database)
sudo -u postgres pg_dump etimetable | gzip > etimetable-$(date +%F).sql.gz
# with Docker
cd /opt/etimetable && docker compose exec -T db \
  sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' | gzip > etimetable-$(date +%F).sql.gz
```

On Windows, `pg_dump.exe -Fc -U postgres -f etimetable.dump etimetable`
from PostgreSQL's `bin` folder, as the updater does. A backup holds student
accounts (names, emails, phone numbers): store it as carefully as the
database itself.

## Restoring a backup

The database is replaced as a whole: stop the server, drop the database and
create it empty, load the backup, start the server. The server's id is in the
database, so the apps take the restored server for the same one. A backup
from an older version is fine: the server brings its tables up to date
when it starts, and writes the change of version in the audit log.

Linux, without Docker, with the installer's local database:

```sh
sudo systemctl stop etimetable
sudo -u postgres dropdb etimetable
sudo -u postgres createdb -O etimetable etimetable
sudo gunzip -c /opt/etimetable-server/backups/etimetable-0.4.0-20261212-101500.sql.gz |
  sudo -u postgres psql -q -v ON_ERROR_STOP=1 etimetable
sudo systemctl start etimetable
```

With Docker:

```sh
cd /opt/etimetable
docker compose stop server
docker compose exec -T db sh -c 'dropdb -U "$POSTGRES_USER" "$POSTGRES_DB" && createdb -U "$POSTGRES_USER" "$POSTGRES_DB"'
sudo gunzip -c backups/etimetable-0.4.0-20261212-101500.sql.gz |
  docker compose exec -T db sh -c 'psql -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" "$POSTGRES_DB"'
docker compose start server
```

Windows, from an administrator PowerShell, with the installer's scheduled
task and a local PostgreSQL (each PostgreSQL command asks for the password
of `postgres`):

```powershell
Stop-ScheduledTask -TaskName eTimetable
Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
  Where-Object { $_.CommandLine -like '*C:\eTimetable\lib\*' } |
  ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
$pg = 'C:\Program Files\PostgreSQL\17\bin'
& "$pg\dropdb.exe" -U postgres etimetable
& "$pg\createdb.exe" -U postgres -O etimetable etimetable
& "$pg\pg_restore.exe" -U postgres -d etimetable --exit-on-error C:\eTimetable\backups\etimetable-0.4.0-20261212-101500.dump
Start-ScheduledTask -TaskName eTimetable
```

The second command stops the Java process the task started, which
`Stop-ScheduledTask` leaves running. With the Windows service instead,
`Stop-Service etimetable` and `Start-Service etimetable`. CI runs all three
of these on every pull request, with the backups the updater made.

Then open `/api/v1/health`: `"status":"ok"` and the same `serverId` as
before.

## Day to day

| | Linux, without Docker | Docker (in `/opt/etimetable`) | Windows |
| --- | --- | --- | --- |
| Is it running | `systemctl status etimetable` | `docker compose ps` | `Get-ScheduledTask eTimetable` |
| Server log | `journalctl -u etimetable` | `docker compose logs server` | `C:\eTimetable\logs\server.log` |
| Update log | `journalctl -u etimetable-update` | `journalctl -u etimetable-update` | `C:\eTimetable\logs\update.log` |
| Restart | `systemctl restart etimetable` | `docker compose up -d` | run the installer again |
| Version | `bin/update.sh --check` | `bin/update.sh --check` | `bin\update.ps1 -Check` |

To change a setting, run the installer again with the new value (`--help`
lists them); it keeps the rest and the old file. By hand: edit
`conf/etimetable.env` or `.env`, then restart (with Docker, `up -d`, since a
restart alone keeps the old values).

The dashboard's "Server" page shows the same facts without a shell (see
"An account for IT" below). For monitoring, `GET /api/v1/health` answers 200 with `"status":"ok"` while
the server and its database work, and 503 with
`"status":"database_unavailable"` when the database does not answer. It
needs no account. The dashboard's audit log, category "Sistem și
actualizări", lists every version the server started as.

## Network

In: one port, 8080 unless `--port` (with a proxy on the same machine, only
the proxy's 443 needs to be open). Out:

| To | For | Without it |
| --- | --- | --- |
| `oauth2.googleapis.com`, `fcm.googleapis.com` | Push notifications, when `ETT_FCM_SERVICE_ACCOUNT` is set | No notifications; everything else works |
| `api.push.apple.com` (443) | Push notifications to iPhones, when `ETT_APNS_KEY` is set | No notifications on iPhones; everything else works |
| The mail server in `ETT_SMTP_HOST` | Password reset codes, when `ETT_SMTP_HOST` is set | Students reset their password at the secretariat |
| `api.github.com`, `github.com`, `codeload.github.com` | Finding and downloading a new release | No automatic updates |
| `services.gradle.org`, `plugins.gradle.org`, `repo.maven.apache.org`, `dl.google.com` | Building an update without Docker | The update fails and the old version keeps running |
| `ghcr.io`, Docker Hub | Pulling the image, and the base images for building one | No install or update with Docker |

The apps talk only to the server. The server sends nothing else anywhere:
no analytics and no reports to MEH.

## An account for IT

The dashboard has a role for the university's IT. An administrator creates
the account on the "Administratori" page with the role IT. It opens only the
"Server" page and the system part of the audit log: the running version and
the last updates, failed updates, the settings the server started with
(passwords and keys only as "set"), PostgreSQL's version and the database's
size, push, the machine (Java, memory, free disk) and the backups the
updater made. Nothing changes from there: settings change by running the
installer again. Administrators see the same page.

## Support access

The product ships with one built-in account that Multimedia Entertainment Hub
LLC uses to help when a deployment breaks: `support@mehstudios.net`, with the
role "Suport". It is on by default and shows on the "Administratori" page. The
dashboard cannot disable, delete or demote it, and it is not counted among the
university's own administrators.

It has the same reach as an administrator with one exception: the students'
personal data stays out of its reach. The "Studenți" page is closed to it, the
audit log hides the student entries, and problem reports show the problem and
the class without the student's name or email. Everything it does goes to the
audit log like any other account.

It signs in with a password Multimedia Entertainment Hub LLC holds. Only a
one-way Argon2id verifier of that password is in the source code, so the public
repository carries no usable secret, and the account rejects every sign-in
until we set the real password. The "Server" page has a "Diagnostic" download
(the server's state, the settings without passwords or keys, and the recent log
lines) to attach to a support request.

The server is built from public source on the university's own hardware, so the
account can be removed at the source level by a site that chooses to maintain
its own build; a standard install, which rebuilds from our releases on each
update, keeps it.

## Lost access to the dashboard

An administrator who forgot their password, or lost the phone with the
two-step codes, gets a new temporary password (or two-step sign-in turned
off) from another administrator, on the "Administratori" page. Keep at
least two administrator accounts for that reason. `ETT_ADMIN_EMAIL` and
`ETT_ADMIN_PASSWORD` create an account only while the database has none, so
they do not help once the server is in use.

When no administrator can sign in, give an account back from the server's
machine:

```sh
sudo /opt/etimetable-server/bin/reset-admin.sh it@upb.ro     # without Docker
sudo /opt/etimetable/bin/reset-admin.sh it@upb.ro            # with Docker
```

```powershell
C:\eTimetable\bin\service.bat --reset-admin it@upb.ro      # Windows, as administrator
```

The account becomes an active administrator with a new temporary password,
printed once, and without two-step sign-in; it is signed out everywhere, and
created if it did not exist. The dashboard asks for a new password at the
first sign-in. The audit log records it under "Sistem și actualizări". An
account locked by five wrong passwords stays locked for the rest of its 15
minutes. CI runs the command on all three installs and signs in with the
password it prints.

## Removing it

Take a last backup first: what is removed cannot come back.

- Linux, without Docker: `systemctl disable --now etimetable
  etimetable-update.timer`, delete `/etc/systemd/system/etimetable*.service`
  and `etimetable-update.timer`, `/opt/etimetable-server` and the user
  `etimetable` (`userdel etimetable`), then the database:
  `sudo -u postgres dropdb etimetable` and
  `sudo -u postgres dropuser etimetable`.
- Docker: `systemctl disable --now etimetable-update.timer` and the two
  unit files as above, then `cd /opt/etimetable && docker compose down -v`
  (`-v` deletes the database volume) and delete `/opt/etimetable`.
- Windows: `Unregister-ScheduledTask eTimetable` and
  `Unregister-ScheduledTask 'eTimetable update'` (or, for the service,
  `C:\eTimetable\service\etimetable-service.exe uninstall`), stop the Java
  process as in "Restoring a backup", delete `C:\eTimetable`, then drop the
  database and the user `etimetable` in PostgreSQL.

## When something goes wrong

| What you see | Why, and what to do |
| --- | --- |
| The installer says the server did not answer within 3 minutes | The last lines of the server log say why. Most often the database refused the password, or another program holds the port: run the installer again with `--port`. |
| Health answers 503, `database_unavailable` | PostgreSQL is down or refuses the server: `systemctl status postgresql`, or the `db` container with Docker. |
| The apps say they cannot reach the server, a browser can | The apps need `https://` and a valid certificate; check the proxy's certificate and that `ETT_PUBLIC_URL` is the address the apps use. |
| Signing in to the dashboard, or saving a form, ends on an empty 403 page | The proxy does not pass the original `Host` header ("HTTPS" above). |
| Everyone is limited after a few sign-ins | Behind a proxy without `ETT_BEHIND_PROXY=true`, all requests seem to come from the proxy and share one limit. |
| No push notifications | The log says at start whether push is on. Check the key and the clock (`timedatectl`). |
| An update failed | The audit log says at which step; the update log has the details. The old version keeps running, and that version is not tried again until a newer one comes out or someone runs the updater with `--version`. |
| The update log says `javac` is missing | Without Docker, updates build with a JDK 21; install `openjdk-21-jdk-headless` (Debian, Ubuntu) or `java-21-openjdk-devel` (Fedora, RHEL). |

For anything else, write to support@mehstudios.net with the version, the
last 100 lines of the server log and what was being done. Leave passwords
and the settings file out of the message.

## Releases and the image

Each release publishes the image as
`ghcr.io/meh-studios-incorporated/unstpb-etimetable-server` with the tags
`X.Y.Z`, `X.Y` and `latest`, for x86 and ARM, and attaches
`etimetable-server-X.Y.Z.zip` to the release page. A new package on GitHub
starts private, and a private image cannot be pulled without a GitHub
account: after the first release the maintainer opens the package's settings
and makes it public. The release workflow warns when it is not.
