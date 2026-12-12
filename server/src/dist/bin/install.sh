#!/usr/bin/env bash
# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# Installs and configures the eTimetable server on Linux, with Docker or
# without, from the unpacked release zip. Asks for what it needs; every answer
# can also be given as an option, and --yes takes the defaults for the rest.
# Run it again to change the settings: the old settings file is kept beside
# the new one. bin/install.sh --help lists the options.
set -euo pipefail

HERE=$(cd "$(dirname "$0")/.." && pwd)
# from the server's jar, so a renamed folder does not matter
RELEASE_VERSION=$(find "$HERE/lib" -maxdepth 1 -name 'server-*.jar' 2>/dev/null | sed 's/.*server-\(.*\)\.jar/\1/' | head -1)
[ -n "$RELEASE_VERSION" ] || { echo "install.sh: no lib/server-*.jar next to bin/; run it from the unpacked release zip" >&2; exit 1; }

MODE=""
DIR=""
ADDRESS=""
PORT=8080
HOST=""
BEHIND_PROXY=""
DATABASE=""
DB_URL=""
DB_NAME=etimetable
DB_USER=etimetable
DB_PASSWORD=""
ADMIN_EMAIL=""
ANDROID_URL=""
IOS_URL=""
FCM_KEY=""
SERVICE=""
IMAGE=""
VERSION=""
JAVA_HOME_DIR=${JAVA_HOME:-}
INSTALL_PACKAGES=no
ASSUME_YES=no
DRY_RUN=no
UPGRADE=no
UPDATES=""

usage() {
	cat <<EOF
Usage: sudo bin/install.sh [options]

Installs eTimetable $RELEASE_VERSION. Without options it asks for everything.

  --mode native|docker      Without Docker (Java 21 and PostgreSQL on this
                            machine) or with Docker (the published image and
                            PostgreSQL in containers). Default: docker if
                            Docker Compose is installed, otherwise native.
  --dir PATH                Where to install. Default: /opt/etimetable-server
                            (native), /opt/etimetable (docker).
  --address URL             The address students and the apps use, for
                            example https://etimetable.faima.upb.ro. No path.
  --port N                  The port the server listens on. Default: 8080.
  --behind-proxy yes|no     A reverse proxy with HTTPS forwards the requests.
                            Default: yes for an https:// address.
  --host ADDRESS            The address to listen on. Default: 127.0.0.1
                            behind a proxy, 0.0.0.0 otherwise.
  --database local|existing Native only: create a database in the PostgreSQL
                            on this machine, or use one that exists.
                            Default: local.
  --db-url JDBC_URL         With --database existing: for example
                            jdbc:postgresql://db.upb.ro:5432/etimetable
  --db-name NAME            Database name. Default: etimetable.
  --db-user NAME            Database user. Default: etimetable.
  --db-password PASSWORD    Default: a new random password (local, docker).
  --admin-email EMAIL       The first dashboard account. Its password is
                            made here, shown once at the end, and removed
                            from the settings file once the account exists.
  --android-url URL         Where the public page sends students for the
  --ios-url URL             apps; empty shows "în curând".
  --fcm-key FILE            A Firebase service account key (JSON) for push
                            notifications; none turns push off.
  --service systemd|none    Native only: install a systemd service that
                            starts with the machine. Default: systemd.
  --java-home PATH          Native only: the Java 21 the server runs on.
                            Default: JAVA_HOME, or the java on the PATH.
                            sudo drops JAVA_HOME: pass it here.
  --image IMAGE             Docker only: run another image, for example one
                            built on this machine.
  --version X.Y.Z           Docker only: the version to pull. Default:
                            $RELEASE_VERSION.
  --updates auto|off        Check every hour for a release MEH has published
                            and update to it (bin/update.sh, run by the
                            systemd timer etimetable-update). Default: auto.
  --install-packages        Install a JDK 21, PostgreSQL or curl with apt or
                            dnf when they are missing, instead of stopping.
  --yes                     Do not ask; use the options and the defaults.
  --dry-run                 Show what would be done, change nothing.
  --upgrade                 Put this release in place of an install without
                            Docker in --dir, keeping its settings, and put the
                            old files back if it does not answer. bin/update.sh
                            runs this; nothing is asked.
  --help                    This text.
EOF
}

say() { printf '%s\n' "$*"; }
step() { printf '\n== %s\n' "$*"; }
die() {
	printf 'install.sh: %s\n' "$*" >&2
	exit 1
}

need_value() { [ $# -ge 2 ] && [ -n "$2" ] || die "$1 needs a value"; }

while [ $# -gt 0 ]; do
	case "$1" in
	--mode) need_value "$@"; MODE=$2; shift 2 ;;
	--dir) need_value "$@"; DIR=$2; shift 2 ;;
	--address) need_value "$@"; ADDRESS=$2; shift 2 ;;
	--port) need_value "$@"; PORT=$2; shift 2 ;;
	--host) need_value "$@"; HOST=$2; shift 2 ;;
	--behind-proxy) need_value "$@"; BEHIND_PROXY=$2; shift 2 ;;
	--database) need_value "$@"; DATABASE=$2; shift 2 ;;
	--db-url) need_value "$@"; DB_URL=$2; shift 2 ;;
	--db-name) need_value "$@"; DB_NAME=$2; shift 2 ;;
	--db-user) need_value "$@"; DB_USER=$2; shift 2 ;;
	--db-password) need_value "$@"; DB_PASSWORD=$2; shift 2 ;;
	--admin-email) need_value "$@"; ADMIN_EMAIL=$2; shift 2 ;;
	--android-url) need_value "$@"; ANDROID_URL=$2; shift 2 ;;
	--ios-url) need_value "$@"; IOS_URL=$2; shift 2 ;;
	--fcm-key) need_value "$@"; FCM_KEY=$2; shift 2 ;;
	--service) need_value "$@"; SERVICE=$2; shift 2 ;;
	--image) need_value "$@"; IMAGE=$2; shift 2 ;;
	--version) need_value "$@"; VERSION=$2; shift 2 ;;
	--java-home) need_value "$@"; JAVA_HOME_DIR=$2; shift 2 ;;
	--install-packages) INSTALL_PACKAGES=yes; shift ;;
	--updates) need_value "$@"; UPDATES=$2; shift 2 ;;
	--upgrade) UPGRADE=yes; shift ;;
	--yes) ASSUME_YES=yes; shift ;;
	--dry-run) DRY_RUN=yes; shift ;;
	--help | -h) usage; exit 0 ;;
	*) die "unknown option $1 (see --help)" ;;
	esac
done

# ask VAR "question" default: keeps a value given as an option, asks otherwise
ask() {
	local var=$1 question=$2 default=${3:-} answer
	[ -n "${!var}" ] && return
	if [ "$ASSUME_YES" = yes ] || [ ! -t 0 ]; then
		printf -v "$var" '%s' "$default"
		return
	fi
	if [ -n "$default" ]; then
		read -r -p "$question [$default]: " answer
	else
		read -r -p "$question: " answer
	fi
	printf -v "$var" '%s' "${answer:-$default}"
}

yes_no() {
	case "$1" in
	y | yes | Y | YES | da | true | 1) echo yes ;;
	n | no | N | NO | nu | false | 0) echo no ;;
	*) die "answer yes or no, not \"$1\"" ;;
	esac
}

# run a command, or only show it with --dry-run
run() {
	if [ "$DRY_RUN" = yes ]; then
		printf '  would run: %s\n' "$*"
	else
		"$@"
	fi
}

random_secret() { od -An -tx1 -N"$1" /dev/urandom | tr -d ' \n'; }

has() { command -v "$1" >/dev/null 2>&1; }

install_package() {
	local apt_name=$1 dnf_name=$2
	[ "$INSTALL_PACKAGES" = yes ] || return 1
	if has apt-get; then
		run apt-get update -q && run env DEBIAN_FRONTEND=noninteractive apt-get install -y -q "$apt_name"
	elif has dnf; then
		run dnf install -y -q "$dnf_name"
	else
		die "neither apt-get nor dnf found; install $apt_name yourself"
	fi
}

valid_address() {
	[[ "$1" =~ ^https?://[A-Za-z0-9.-]+(:[0-9]+)?/?$ || "$1" =~ ^https?://\[[0-9A-Fa-f:.]+\](:[0-9]+)?/?$ ]]
}

# settings values are written in single quotes, so they must not contain one
check_value() {
	case "$2" in *"'"* | *$'\n'*) die "$1 must not contain a quote or a line break" ;; esac
}

# health_ok [VERSION]: waits up to 3 minutes for the server to answer, as VERSION if given
health_ok() {
	local want=${1:-} url="http://127.0.0.1:$PORT/api/v1/health" i answer
	[ "$HOST" = 0.0.0.0 ] || [ "$HOST" = 127.0.0.1 ] || url="http://$HOST:$PORT/api/v1/health"
	[ "$DRY_RUN" = yes ] && { say "  would wait for $url"; return 0; }
	for i in $(seq 1 90); do
		if has curl; then answer=$(curl -sf "$url" 2>/dev/null || true); else answer=$(wget -qO- "$url" 2>/dev/null || true); fi
		if [[ "$answer" == *'"status":"ok"'* ]] && { [ -z "$want" ] || [[ "$answer" == *"\"version\":\"$want\""* ]]; }; then
			say "  $url answers${want:+ as $want}"
			return 0
		fi
		sleep 2
		[ $((i % 10)) -eq 0 ] && say "  still starting..."
		# a server that already stopped will not answer: no need to wait the 3 minutes
		if [ "${MODE:-}" = native ] && [ "$i" -ge 5 ]; then
			if [ "${SERVICE:-}" = systemd ]; then
				[ "$(systemctl show -p NRestarts --value etimetable 2>/dev/null || echo 0)" -lt 2 ] || { say "  the service keeps stopping"; return 1; }
			elif ! pgrep -f -- "$DIR/lib/" >/dev/null 2>&1; then
				say "  the server stopped; see $DIR/server.log"
				return 1
			fi
		fi
	done
	return 1
}

wait_for_health() {
	health_ok "${1:-}" || die "the server did not answer at port $PORT within 3 minutes; see the log (journalctl -u etimetable, or docker compose logs)"
}

# new jars under a running server can crash it
stop_server() {
	if [ "$SERVICE" = systemd ] && systemctl is-active -q etimetable 2>/dev/null; then
		run systemctl stop etimetable
		say "  stopped the running service"
	elif pgrep -f -- "$DIR/lib/" >/dev/null 2>&1; then
		run pkill -f -- "$DIR/lib/"
		[ "$DRY_RUN" = yes ] || sleep 3
		say "  stopped the server running from $DIR"
	fi
}

start_server() {
	if [ "$SERVICE" = systemd ]; then
		run systemctl restart etimetable
	elif [ "$DRY_RUN" = no ]; then
		# detached from this script's output, or whatever reads it would wait for the server
		(cd "$DIR" && JAVA_HOME=$JAVA_HOME_DIR exec nohup bin/server) >"$DIR/server.log" 2>&1 </dev/null &
	fi
}

# a value from the settings file, without its quotes
setting() { sed -n "s/^$1=//p" "$DIR/conf/etimetable.env" | tail -1 | tr -d "'\""; }

RELEASE_ITEMS=(bin lib service README.txt)

upgrade_native() {
	[ -n "$DIR" ] || die "--upgrade needs --dir"
	MODE=native
	[ -f "$DIR/conf/etimetable.env" ] || die "--upgrade needs an install without Docker in $DIR"
	PORT=$(setting ETT_PORT)
	PORT=${PORT:-8080}
	HOST=$(setting ETT_HOST)
	HOST=${HOST:-0.0.0.0}
	if grep -qs "WorkingDirectory=$DIR\$" /etc/systemd/system/etimetable.service; then SERVICE=systemd; else SERVICE=none; fi
	[ "$SERVICE" = none ] || [ "$DRY_RUN" = yes ] || [ "$(id -u)" -eq 0 ] || die "run it as root"
	[ -n "$JAVA_HOME_DIR" ] || JAVA_HOME_DIR=$(sed -n 's/^Environment=JAVA_HOME=//p' /etc/systemd/system/etimetable.service 2>/dev/null || true)
	local old item
	old=$(find "$DIR/lib" -maxdepth 1 -name 'server-*.jar' | sed 's/.*server-\(.*\)\.jar/\1/' | head -1)

	step "Upgrade from ${old:-?} to $RELEASE_VERSION"
	stop_server
	# moved, not overwritten: the running bin/update.sh keeps reading its old file
	run rm -rf "$DIR/previous"
	run mkdir -p "$DIR/previous"
	for item in "${RELEASE_ITEMS[@]}"; do
		[ ! -e "$DIR/$item" ] || run mv "$DIR/$item" "$DIR/previous/"
	done
	run cp -R "$HERE/bin" "$HERE/lib" "$HERE/service" "$HERE/README.txt" "$DIR/"
	run cp -R "$HERE/conf/etimetable.env.example" "$HERE/conf/proxy" "$DIR/conf/"
	if [ "$SERVICE" = systemd ]; then
		for item in "${RELEASE_ITEMS[@]}" conf; do run chown -R etimetable: "$DIR/$item"; done
	fi
	start_server
	if health_ok "$RELEASE_VERSION"; then
		say "  $RELEASE_VERSION is running; the old files are in $DIR/previous"
		return 0
	fi
	say "  $RELEASE_VERSION did not answer; putting ${old:-the old version} back"
	stop_server
	for item in "${RELEASE_ITEMS[@]}"; do
		run rm -rf "${DIR:?}/$item"
		[ ! -e "$DIR/previous/$item" ] || run mv "$DIR/previous/$item" "$DIR/"
	done
	start_server
	health_ok "$old" || say "  the old version does not answer either: see journalctl -u etimetable or $DIR/server.log"
	return 1
}

install_updates() {
	step "Updates"
	if [ "$UPDATES" = off ]; then
		say "  automatic updates off: $DIR/bin/update.sh updates by hand"
		return
	fi
	if [ "$DRY_RUN" = no ] && [ "$(id -u)" -ne 0 ]; then
		say "  not root, so no automatic updates: run sudo $DIR/bin/update.sh by hand"
		return
	fi
	has systemctl || { say "  no systemd, so no automatic updates: run $DIR/bin/update.sh from cron"; return; }
	local service="# Written by bin/install.sh; see docs/deploy.md, \"Updates\"
[Unit]
Description=eTimetable update to MEH's newest release
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
ExecStart=$DIR/bin/update.sh --dir $DIR" timer="# Written by bin/install.sh
[Unit]
Description=eTimetable update check, every hour

[Timer]
OnCalendar=hourly
RandomizedDelaySec=20min
Persistent=true

[Install]
WantedBy=timers.target"
	if [ "$DRY_RUN" = yes ]; then
		say "  would add the systemd timer etimetable-update, every hour"
		return
	fi
	printf '%s\n' "$service" >/etc/systemd/system/etimetable-update.service
	printf '%s\n' "$timer" >/etc/systemd/system/etimetable-update.timer
	systemctl daemon-reload
	systemctl enable -q --now etimetable-update.timer
	say "  every hour, timer etimetable-update; log: journalctl -u etimetable-update"
}

if [ "$UPGRADE" = yes ]; then
	upgrade_native
	exit
fi

## The questions

say "eTimetable $RELEASE_VERSION installer"

if docker compose version >/dev/null 2>&1; then default_mode=docker; else default_mode=native; fi
ask MODE "Install with Docker or without (docker/native)" "$default_mode"
case "$MODE" in native | docker) ;; *) die "--mode is native or docker, not \"$MODE\"" ;; esac

if [ "$MODE" = native ]; then default_dir=/opt/etimetable-server; else default_dir=/opt/etimetable; fi
ask DIR "Install folder" "$default_dir"
case "$DIR" in /*) ;; *) DIR="$PWD/$DIR" ;; esac

ask ADDRESS "Address students will use, for example https://etimetable.faima.upb.ro (empty: decide later)" ""
ADDRESS=${ADDRESS%/}
if [ -n "$ADDRESS" ]; then
	valid_address "$ADDRESS" || die "the address must look like https://etimetable.faima.upb.ro, with no path: \"$ADDRESS\""
fi

[[ "$PORT" =~ ^[0-9]+$ ]] && [ "$PORT" -ge 1 ] && [ "$PORT" -le 65535 ] || die "--port must be a number from 1 to 65535"

case "$ADDRESS" in https://*) default_proxy=yes ;; *) default_proxy=no ;; esac
ask BEHIND_PROXY "Is there an HTTPS reverse proxy in front of it (yes/no)" "$default_proxy"
BEHIND_PROXY=$(yes_no "$BEHIND_PROXY")
if [ "$BEHIND_PROXY" = yes ]; then default_host=127.0.0.1; else default_host=0.0.0.0; fi
ask HOST "Listen on which address (127.0.0.1: only a proxy on this machine)" "$default_host"

if [ "$MODE" = native ]; then
	ask DATABASE "PostgreSQL: create a database on this machine, or use one that exists (local/existing)" local
	case "$DATABASE" in
	local) ;;
	existing)
		ask DB_URL "JDBC address of the database, for example jdbc:postgresql://db.upb.ro:5432/etimetable" ""
		[ -n "$DB_URL" ] || die "--db-url is needed with --database existing"
		ask DB_USER "Database user" etimetable
		ask DB_PASSWORD "Database password" ""
		[ -n "$DB_PASSWORD" ] || die "--db-password is needed with --database existing"
		;;
	*) die "--database is local or existing, not \"$DATABASE\"" ;;
	esac
	ask SERVICE "Start it with the machine as a systemd service (systemd/none)" systemd
	case "$SERVICE" in systemd | none) ;; *) die "--service is systemd or none, not \"$SERVICE\"" ;; esac
fi
if [ "$DRY_RUN" = no ] && [ "$(id -u)" -ne 0 ] && [ "$MODE" = native ] && { [ "$SERVICE" = systemd ] || [ "$DATABASE" = local ]; }; then
	die "run it as root (sudo bin/install.sh): a systemd service and a local database need it"
fi
[[ "$DB_NAME" =~ ^[a-z_][a-z0-9_]*$ ]] || die "--db-name may only have lowercase letters, digits and _"
[[ "$DB_USER" =~ ^[a-z_][a-z0-9_]*$ ]] || die "--db-user may only have lowercase letters, digits and _"
[ -n "$DB_PASSWORD" ] || DB_PASSWORD=$(random_secret 18)

ask ADMIN_EMAIL "Email of the first dashboard administrator (empty: none, if this database already has one)" ""
ADMIN_PASSWORD=""
[ -z "$ADMIN_EMAIL" ] || ADMIN_PASSWORD=$(random_secret 12)

ask ANDROID_URL "Android download link for the public page (empty: \"în curând\")" ""
ask IOS_URL "iOS download link for the public page (empty: \"în curând\")" ""
ask FCM_KEY "Firebase service account key file for push notifications (empty: push off)" ""
FCM_JSON=""
if [ -n "$FCM_KEY" ]; then
	[ -r "$FCM_KEY" ] || die "cannot read the key file $FCM_KEY"
	# the key's JSON on one line; its private key has escaped \n, never real line breaks
	FCM_JSON=$(tr -d '\r\n' <"$FCM_KEY")
	case "$FCM_JSON" in *'"type": "service_account"'* | *'"type":"service_account"'*) ;; *) die "$FCM_KEY is not a Firebase service account key" ;; esac
fi

ask UPDATES "Update automatically when MEH publishes a release (auto/off)" auto
case "$UPDATES" in auto | off) ;; *) die "--updates is auto or off, not \"$UPDATES\"" ;; esac

for v in ADDRESS HOST DB_URL DB_PASSWORD ADMIN_EMAIL ANDROID_URL IOS_URL FCM_JSON; do check_value "$v" "${!v}"; done

## What both installs share

# writes the settings to $1, keeping an existing file as $1.<date>
write_settings() {
	local file=$1 contents=$2
	if [ "$DRY_RUN" = yes ]; then
		say "  would write $file:"
		printf '%s\n' "$contents" | sed -e 's/^/    /' -e "s/PASSWORD='[^']*'/PASSWORD='(hidden)'/" -e "s/ACCOUNT='.\+'/ACCOUNT='(the key)'/"
		return
	fi
	if [ -e "$file" ]; then
		local kept
		kept="$file.$(date +%Y%m%d-%H%M%S)"
		cp -p "$file" "$kept"
		say "  kept the old settings as $kept"
	fi
	(umask 077 && printf '%s\n' "$contents" >"$file")
}

# the admin password is only needed until the account exists
forget_admin_password() {
	local file=$1
	[ -n "$ADMIN_PASSWORD" ] || return 0
	run sed -i "s/^ETT_ADMIN_PASSWORD=.*/ETT_ADMIN_PASSWORD=/" "$file"
}

has curl || has wget || install_package curl curl || die "curl or wget is needed to check the server (or use --install-packages)"

settings_common() {
	cat <<EOF
ETT_PUBLIC_URL='$ADDRESS'
ETT_BEHIND_PROXY=$([ "$BEHIND_PROXY" = yes ] && echo true || echo false)
ETT_ADMIN_EMAIL='$ADMIN_EMAIL'
ETT_ADMIN_PASSWORD='$ADMIN_PASSWORD'
ETT_ANDROID_URL='$ANDROID_URL'
ETT_IOS_URL='$IOS_URL'
ETT_FCM_SERVICE_ACCOUNT='$FCM_JSON'
EOF
}

## Without Docker

install_native() {
	step "Java 21"
	# the service runs as another user, without this shell's PATH: pin the Java found here
	find_java_home() {
		local java
		if [ -n "$JAVA_HOME_DIR" ]; then
			[ -x "$JAVA_HOME_DIR/bin/java" ] || die "no bin/java in --java-home $JAVA_HOME_DIR"
		elif java=$(command -v java); then
			java=$(readlink -f "$java")
			JAVA_HOME_DIR=$(dirname "$(dirname "$java")")
		fi
	}
	java_version() { [ -n "$JAVA_HOME_DIR" ] && "$JAVA_HOME_DIR/bin/java" -version 2>&1 | head -1 || true; }
	find_java_home
	if ! [[ "$(java_version)" =~ version\ \"(2[1-9]|[3-9][0-9]) ]]; then
		JAVA_HOME_DIR=""
		install_package openjdk-21-jdk-headless java-21-openjdk-devel ||
			die "a JDK 21 or newer is needed: apt install openjdk-21-jdk-headless, or dnf install java-21-openjdk-devel, or point --java-home at one (or use --install-packages)"
		find_java_home
		[[ "$(java_version)" =~ version\ \"(2[1-9]|[3-9][0-9]) ]] || [ "$DRY_RUN" = yes ] || die "Java 21 was installed but is not the default java; pass --java-home"
	fi
	say "  found: $(java_version), in $JAVA_HOME_DIR"
	# updates build from source: they need the compiler, not only the runtime
	if [ "$UPDATES" = auto ] && [ "$DRY_RUN" = no ] && [ ! -x "$JAVA_HOME_DIR/bin/javac" ]; then
		say "  warning: this is a runtime without javac; updates need a JDK (openjdk-21-jdk-headless)"
	fi

	step "Database"
	if [ "$DATABASE" = local ]; then
		if ! has psql; then
			install_package postgresql postgresql-server ||
				die "PostgreSQL is not installed: apt install postgresql, or dnf install postgresql-server (or use --install-packages)"
			has postgresql-setup && run postgresql-setup --initdb || true
			has systemctl && run systemctl enable --now postgresql || true
		fi
		DB_URL="jdbc:postgresql://localhost:5432/$DB_NAME"
		if [ "$DRY_RUN" = yes ]; then
			say "  would create (or update) the role $DB_USER and the database $DB_NAME"
		else
			# the names were checked above, and the password has no quote
			if [ "$(runuser -u postgres -- psql -tAc "SELECT 1 FROM pg_roles WHERE rolname = '$DB_USER'")" = 1 ]; then
				runuser -u postgres -- psql -q -v ON_ERROR_STOP=1 -c "ALTER ROLE $DB_USER LOGIN PASSWORD '$DB_PASSWORD'" >/dev/null
			else
				runuser -u postgres -- psql -q -v ON_ERROR_STOP=1 -c "CREATE ROLE $DB_USER LOGIN PASSWORD '$DB_PASSWORD'" >/dev/null
			fi
			if [ "$(runuser -u postgres -- psql -tAc "SELECT 1 FROM pg_database WHERE datname = '$DB_NAME'")" != 1 ]; then
				runuser -u postgres -- createdb -O "$DB_USER" "$DB_NAME"
			fi
			say "  database $DB_NAME, owned by $DB_USER, on this machine"
		fi
	else
		say "  using $DB_URL as $DB_USER"
	fi

	step "Files"
	stop_server
	if [ "$HERE" != "$DIR" ]; then
		run mkdir -p "$DIR"
		# conf/etimetable.env and old copies of it stay; everything else is this release
		run cp -R "$HERE/bin" "$HERE/lib" "$HERE/service" "$HERE/README.txt" "$DIR/"
		run mkdir -p "$DIR/conf"
		run cp -R "$HERE/conf/etimetable.env.example" "$HERE/conf/proxy" "$DIR/conf/"
		# a reinstall over an older release must not keep its jars
		if [ "$DRY_RUN" = no ]; then
			for jar in "$DIR"/lib/*.jar; do
				[ -e "$HERE/lib/$(basename "$jar")" ] || rm -f "$jar"
			done
		fi
		say "  copied to $DIR"
	else
		say "  installing in place, in $DIR"
	fi

	step "Settings"
	write_settings "$DIR/conf/etimetable.env" "# Written by bin/install.sh on $(date '+%Y-%m-%d %H:%M'). See conf/etimetable.env.example.
ETT_PORT=$PORT
ETT_HOST='$HOST'
ETT_DB_URL='$DB_URL'
ETT_DB_USER='$DB_USER'
ETT_DB_PASSWORD='$DB_PASSWORD'
$(settings_common)"
	say "  $DIR/conf/etimetable.env (readable by its owner only)"

	if [ "$SERVICE" = systemd ]; then
		step "Service"
		if ! id etimetable >/dev/null 2>&1; then
			run useradd --system --home-dir "$DIR" --shell /usr/sbin/nologin etimetable
		fi
		run chown -R etimetable: "$DIR"
		local unit="# Written by $DIR/bin/install.sh; see $DIR/service/etimetable.service
[Unit]
Description=eTimetable server
After=network-online.target postgresql.service
Wants=network-online.target

[Service]
User=etimetable
Environment=JAVA_HOME=$JAVA_HOME_DIR
WorkingDirectory=$DIR
ExecStart=$DIR/bin/server
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target"
		if [ "$DRY_RUN" = yes ]; then
			say "  would write /etc/systemd/system/etimetable.service and enable it"
		else
			printf '%s\n' "$unit" >/etc/systemd/system/etimetable.service
			systemctl daemon-reload
			systemctl enable -q etimetable
			systemctl restart etimetable
		fi
		say "  etimetable.service, enabled at boot; logs: journalctl -u etimetable"
		step "Start"
		wait_for_health "$RELEASE_VERSION"
		forget_admin_password "$DIR/conf/etimetable.env"
	else
		step "Start"
		say "  no service: start it with $DIR/bin/server"
		if [ "$DRY_RUN" = no ]; then
			start_server
			wait_for_health "$RELEASE_VERSION"
			forget_admin_password "$DIR/conf/etimetable.env"
			say "  running in the background for now; log in $DIR/server.log"
		fi
	fi
	install_updates
}

## With Docker

install_docker() {
	step "Docker"
	docker compose version >/dev/null 2>&1 || die "Docker with the compose plugin is needed: https://docs.docker.com/engine/install/"
	say "  found: $(docker compose version)"
	[ -n "$VERSION" ] || VERSION=$RELEASE_VERSION

	step "Files"
	run mkdir -p "$DIR"
	# the build section points at the source tree, which is not here
	if [ "$DRY_RUN" = yes ]; then
		say "  would write $DIR/docker-compose.yml"
	else
		awk '/^    build:/ { skip = 1; next } skip && /^    [a-z_]+:/ { skip = 0 } !skip' \
			"$HERE/docker/docker-compose.yml" >"$DIR/docker-compose.yml"
	fi
	run cp -R "$HERE/conf/proxy" "$DIR/"
	run mkdir -p "$DIR/bin"
	run cp "$HERE/bin/update.sh" "$HERE/bin/reset-admin.sh" "$DIR/bin/"
	say "  $DIR/docker-compose.yml"

	step "Settings"
	write_settings "$DIR/.env" "# Written by install.sh on $(date '+%Y-%m-%d %H:%M'). See the comments in deploy/.env.example.
ETT_PUBLIC_PORT=$PORT
ETT_HOST='$HOST'
ETT_VERSION='$VERSION'
ETT_IMAGE='$IMAGE'
ETT_DB_NAME='$DB_NAME'
ETT_DB_USER='$DB_USER'
ETT_DB_PASSWORD='$DB_PASSWORD'
$(settings_common)"
	say "  $DIR/.env (readable by its owner only)"

	step "Start"
	if [ -z "$IMAGE" ]; then
		run docker compose -f "$DIR/docker-compose.yml" pull -q server
	fi
	run docker compose -f "$DIR/docker-compose.yml" up -d --no-build
	wait_for_health "$VERSION"
	forget_admin_password "$DIR/.env"
	say "  logs: docker compose -f $DIR/docker-compose.yml logs -f server"
	install_updates
}

if [ "$MODE" = native ]; then install_native; else install_docker; fi

step "Done"
say "  Public page:  ${ADDRESS:-http://<this machine>:$PORT}/"
say "  Dashboard:    ${ADDRESS:-http://<this machine>:$PORT}/admin"
if [ -n "$ADMIN_EMAIL" ]; then
	[ "$DRY_RUN" = no ] || ADMIN_PASSWORD="(made when it runs for real)"
	say "  Sign in as $ADMIN_EMAIL with the password $ADMIN_PASSWORD"
	say "  It is shown only now; choose your own in Contul meu. If the database"
	say "  already had an administrator, no account was made and it does nothing."
fi
if [ -z "$ADDRESS" ]; then
	say "  No address yet: set ETT_PUBLIC_URL when the university has chosen one,"
	say "  so the apps can follow the server if it ever moves (docs/deploy.md)."
fi
if [ "$BEHIND_PROXY" = yes ]; then
	if [ "$MODE" = native ]; then examples=$DIR/conf/proxy; else examples=$DIR/proxy; fi
	say "  Point the HTTPS proxy at http://127.0.0.1:$PORT; examples in $examples."
fi
