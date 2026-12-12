#!/usr/bin/env bash
# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# Updates an eTimetable install (with Docker or without) to the newest release
# MEH has published. The installer runs it every hour (systemd timer
# etimetable-update). It builds the new version from source on this machine,
# backs up the database, switches, and goes back to the old version if the new
# one does not answer. Every update, and every failed one, is in the
# dashboard's audit log. bin/update.sh --help lists the options.
set -euo pipefail

REPO=MEH-Studios-Incorporated/UNSTPB-eTimetable

usage() {
	cat <<EOF
Usage: sudo bin/update.sh [options]

  --dir PATH         The install to update. Default: the one this script is in.
  --check            Only say which version is installed and which is newest.
  --version X.Y.Z    Update to this release instead of the newest. With
                     --force also to an older one.
  --source PATH      Build from this source tree instead of downloading the
                     release (no signature check; for tests and machines
                     without internet).
  --repo OWNER/NAME  The GitHub repository releases come from. Default:
                     $REPO.
  --no-backup        Do not back up the database first.
  --force            Update even to the same or an older version.
  --help             This text.
EOF
}

say() { printf '%s\n' "$*"; }
die() {
	printf 'update.sh: %s\n' "$*" >&2
	exit 1
}
has() { command -v "$1" >/dev/null 2>&1; }

# a value from a settings file, without its quotes
setting() {
	local value
	value=$(sed -n "s/^$2=//p" "$1" | tail -1)
	value=${value#\'}
	value=${value%\'}
	value=${value#\"}
	printf '%s' "${value%\"}"
}

# sets a value in a settings file, adding the line if it is not there
set_setting() {
	if grep -q "^$2=" "$1"; then
		sed -i "s|^$2=.*|$2='$3'|" "$1"
	else
		printf "%s='%s'\n" "$2" "$3" >>"$1"
	fi
}

newer() { [ "$(printf '%s\n%s\n' "$1" "$2" | sort -V | tail -1)" = "$1" ] && [ "$1" != "$2" ]; }

fetch() { curl -fsSL --retry 3 -H 'Accept: application/vnd.github+json' "$1"; }

# the version answering at $1/api/v1/health, empty if none
answering() {
	local answer
	answer=$(curl -sf --max-time 5 "$1/api/v1/health" 2>/dev/null || true)
	[[ "$answer" == *'"status":"ok"'* ]] || return 0
	sed -n 's/.*"version":"\([^"]*\)".*/\1/p' <<<"$answer"
}

wait_for_version() {
	local url=$1 want=$2 i container
	for i in $(seq 1 90); do
		[ "$(answering "$url")" = "$want" ] && return 0
		sleep 2
		# a container that keeps restarting will not answer: no need to wait the 3 minutes
		if [ "$mode" = docker ] && [ "$i" -ge 5 ]; then
			container=$(docker compose -f "$dir/docker-compose.yml" ps -aq server 2>/dev/null || true)
			[ -z "$container" ] || [ "$(docker inspect -f '{{.RestartCount}}' "$container" 2>/dev/null || echo 0)" -lt 2 ] || return 1
		fi
	done
	return 1
}

# writes a failed update to the audit log through the version that stayed, then stops
failed() {
	touch "$dir/updates/failed-$version"
	if [ "$mode" = native ]; then
		(cd "$dir" && JAVA_HOME=$java_home bin/server --update-failed "$version" "$installed" "$1") >/dev/null 2>&1 9>&- || true
	else
		docker compose -f "$dir/docker-compose.yml" run --rm --no-deps server --update-failed "$version" "$installed" "$1" >/dev/null 2>&1 || true
	fi
	die "update to $version failed: $2"
}

main() {
	local dir="" check=no version="" source="" backup=yes force=no asked=no java_home=""
	while [ $# -gt 0 ]; do
		case "$1" in
		--dir) dir=${2:?--dir needs a value}; shift 2 ;;
		--check) check=yes; shift ;;
		--version) version=${2:?--version needs a value}; asked=yes; shift 2 ;;
		--source) source=${2:?--source needs a value}; shift 2 ;;
		--repo) REPO=${2:?--repo needs a value}; shift 2 ;;
		--no-backup) backup=no; shift ;;
		--force) force=yes; shift ;;
		--help | -h) usage; exit 0 ;;
		*) die "unknown option $1 (see --help)" ;;
		esac
	done
	[ -n "$dir" ] || dir=$(cd "$(dirname "$0")/.." && pwd)
	has curl || die "curl is needed"

	local mode installed url settings
	if [ -f "$dir/docker-compose.yml" ]; then
		mode=docker
		settings=$dir/.env
		installed=$(setting "$settings" ETT_VERSION)
		url="http://$(setting "$settings" ETT_HOST | sed 's/^0\.0\.0\.0$/127.0.0.1/;s/^$/127.0.0.1/'):$(setting "$settings" ETT_PUBLIC_PORT)"
	elif [ -f "$dir/conf/etimetable.env" ]; then
		mode=native
		settings=$dir/conf/etimetable.env
		installed=$(find "$dir/lib" -maxdepth 1 -name 'server-*.jar' | sed 's/.*server-\(.*\)\.jar/\1/' | head -1)
		url="http://$(setting "$settings" ETT_HOST | sed 's/^0\.0\.0\.0$/127.0.0.1/;s/^$/127.0.0.1/'):$(setting "$settings" ETT_PORT)"
	else
		die "no install in $dir (no docker-compose.yml, no conf/etimetable.env)"
	fi
	[ -n "$installed" ] || die "cannot tell which version is installed in $dir"

	if [ -z "$version" ] && [ -z "$source" ]; then
		version=$(fetch "https://api.github.com/repos/$REPO/releases/latest" |
			sed -n 's/^ *"tag_name": *"v\([^"]*\)".*/\1/p' | head -1) || true
		[ -n "$version" ] || die "could not read the newest release of $REPO"
	fi
	[ -n "$version" ] || die "--source needs --version, the version to build"
	[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "not a version: $version"

	say "Installed: $installed ($mode, $dir). Newest: $version."
	[ "$check" = no ] || exit 0
	if [ "$force" = no ] && ! newer "$version" "$installed"; then
		say "Nothing to do."
		exit 0
	fi
	# a version that failed here is not tried every hour; a newer release or --version is
	if [ -e "$dir/updates/failed-$version" ] && [ "$asked" = no ] && [ "$force" = no ]; then
		say "$version failed here before; waiting for a newer release (or use --version $version)."
		exit 0
	fi
	# a systemd service is stopped and started, which needs root
	if [ "$mode" = native ] && [ "$(id -u)" -ne 0 ] && grep -qs "WorkingDirectory=$dir\$" /etc/systemd/system/etimetable.service; then
		die "run it as root"
	fi

	mkdir -p "$dir/updates"
	# fd 9 holds the lock; whatever starts a server closes it (9>&-), or the server would keep it
	exec 9>"$dir/updates/.lock"
	flock -n 9 || die "another update is running"

	local work="$dir/updates/$version"
	rm -rf "$work"
	mkdir -p "$work/source"

	say "== Source of $version"
	if [ -n "$source" ]; then
		tar -C "$source" --exclude=./.git --exclude=.gradle --exclude=./build --exclude='./*/build' --exclude=node_modules -cf - . |
			tar -C "$work/source" -xf -
		say "  copied from $source"
	else
		# release tags are signed (AGENTS.md section 8); GitHub checks the signature
		local ref tag_sha
		ref=$(fetch "https://api.github.com/repos/$REPO/git/ref/tags/v$version")
		[[ "$ref" == *'"type": "tag"'* || "$ref" == *'"type":"tag"'* ]] || die "v$version is not a signed tag"
		tag_sha=$(sed -n 's/^ *"sha": *"\([0-9a-f]*\)".*/\1/p' <<<"$ref" | tail -1)
		local tag
		tag=$(fetch "https://api.github.com/repos/$REPO/git/tags/$tag_sha" | tr -d ' \n')
		[[ "$tag" == *'"verification":{"verified":true'* ]] ||
			die "GitHub does not show a verified signature on v$version; not updating"
		fetch "https://github.com/$REPO/archive/refs/tags/v$version.tar.gz" |
			tar -C "$work/source" -xz --strip-components=1
		say "  v$version, signature verified by GitHub"
	fi

	if [ "$backup" = yes ]; then
		say "== Database backup"
		mkdir -p "$dir/backups"
		local file
		file="$dir/backups/etimetable-$installed-$(date +%Y%m%d-%H%M%S).sql.gz"
		(
			umask 077
			if [ "$mode" = docker ]; then
				docker compose -f "$dir/docker-compose.yml" exec -T db \
					sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' | gzip >"$file"
			else
				has pg_dump || die "pg_dump is needed for the backup (or use --no-backup)"
				local jdbc
				jdbc=$(setting "$settings" ETT_DB_URL)
				local hostport=${jdbc#jdbc:postgresql://}
				local db=${hostport#*/}
				hostport=${hostport%%/*}
				PGPASSWORD=$(setting "$settings" ETT_DB_PASSWORD) pg_dump -h "${hostport%%:*}" \
					-p "$([[ "$hostport" == *:* ]] && echo "${hostport##*:}" || echo 5432)" \
					-U "$(setting "$settings" ETT_DB_USER)" "${db%%\?*}" | gzip >"$file"
			fi
		)
		say "  $file"
		# the newest five stay
		find "$dir/backups" -name 'etimetable-*.sql.gz' -printf '%T@ %p\n' | sort -rn | tail -n +6 | cut -d' ' -f2- | xargs -r rm -f
	fi

	say "== Build"
	if [ "$mode" = native ]; then
		java_home=$(sed -n 's/^Environment=JAVA_HOME=//p' /etc/systemd/system/etimetable.service 2>/dev/null || true)
		java_home=${java_home:-${JAVA_HOME:-}}
		[ -n "$java_home" ] && [ -x "$java_home/bin/javac" ] ||
			die "building needs a JDK 21 (javac) in ${java_home:-JAVA_HOME}; install openjdk-21-jdk-headless"
		(cd "$work/source" && JAVA_HOME=$java_home ./gradlew --no-daemon -q -PappVersion="$version" :server:distZip) ||
			failed build "the build failed"
		(cd "$work" && unzip -q "source/server/build/distributions/etimetable-server-$version.zip")
		say "  built etimetable-server-$version.zip"

		say "== Switch"
		"$work/etimetable-server-$version/bin/install.sh" --upgrade --dir "$dir" --java-home "$java_home" 9>&- ||
			failed start "the new version did not answer and the old one was put back"
	else
		docker build -q -f "$work/source/server/Dockerfile" --build-arg VERSION="$version" \
			-t "etimetable-server:$version" "$work/source" >/dev/null ||
			failed build "the build failed"
		say "  built the image etimetable-server:$version"

		say "== Switch"
		rm -rf "$dir/previous"
		mkdir -p "$dir/previous"
		cp -p "$dir/.env" "$dir/docker-compose.yml" "$dir/previous/"
		awk '/^    build:/ { skip = 1; next } skip && /^    [a-z_]+:/ { skip = 0 } !skip' \
			"$work/source/deploy/docker-compose.yml" >"$dir/docker-compose.yml"
		set_setting "$dir/.env" ETT_VERSION "$version"
		set_setting "$dir/.env" ETT_IMAGE "etimetable-server:$version"
		docker compose -f "$dir/docker-compose.yml" up -d --no-build --remove-orphans
		if ! wait_for_version "$url" "$version"; then
			docker compose -f "$dir/docker-compose.yml" logs --tail 30 server || true
			cp -p "$dir/previous/.env" "$dir/previous/docker-compose.yml" "$dir/"
			docker compose -f "$dir/docker-compose.yml" up -d --no-build --remove-orphans
			wait_for_version "$url" "$installed" || true
			failed start "the new version did not answer and the old one was put back"
		fi
	fi

	# the updater and the reset of the new release, for the next time
	if [ "$mode" = docker ]; then
		mkdir -p "$dir/bin"
		local script
		for script in update.sh reset-admin.sh; do
			cp "$work/source/server/src/dist/bin/$script" "$dir/bin/$script.new"
			chmod +x "$dir/bin/$script.new"
			mv "$dir/bin/$script.new" "$dir/bin/$script"
		done
	fi
	rm -rf "$work"
	say "Updated from $installed to $version."
}

# parsed whole before it runs: the update replaces this file
main "$@"
exit
