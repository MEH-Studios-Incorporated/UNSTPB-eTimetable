#!/usr/bin/env bash
# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# Lets IT back into the dashboard when no administrator can sign in: the
# account EMAIL becomes an active administrator with a new temporary password
# (shown once) and without two-step sign-in. A missing account is created.
# The dashboard's audit log records it. Works with Docker and without.
set -euo pipefail

die() { echo "reset-admin.sh: $*" >&2; exit 1; }

case "${1:-}" in
-h | --help) echo "Usage: sudo bin/reset-admin.sh EMAIL"; exit 0 ;;
"" | -*) die "usage: sudo bin/reset-admin.sh EMAIL" ;;
esac
[ $# -eq 1 ] || die "usage: sudo bin/reset-admin.sh EMAIL"
email=$1
dir=$(cd "$(dirname "$0")/.." && pwd)

if [ -f "$dir/docker-compose.yml" ]; then
	cd "$dir"
	exec docker compose run --rm --no-deps server --reset-admin "$email"
elif [ -f "$dir/conf/etimetable.env" ]; then
	# the Java the service runs on, as the updater finds it
	java_home=$(sed -n 's/^Environment=JAVA_HOME=//p' /etc/systemd/system/etimetable.service 2>/dev/null || true)
	java_home=${java_home:-${JAVA_HOME:-}}
	[ -r "$dir/conf/etimetable.env" ] || die "cannot read $dir/conf/etimetable.env: run it with sudo"
	cd "$dir"
	JAVA_HOME=$java_home exec bin/server --reset-admin "$email"
else
	die "no install in $dir (no docker-compose.yml, no conf/etimetable.env)"
fi
