eTimetable server, the install without Docker
Copyright (c) 2026 Multimedia Entertainment Hub LLC. All rights reserved.

Needs Java 21 and PostgreSQL 13 or newer, on Linux or Windows.

  bin/install.sh               the installer for Linux, with or without
                               Docker: sudo bin/install.sh (--help)
  bin/install.ps1              the installer for Windows, from an
                               administrator prompt: powershell
                               -ExecutionPolicy Bypass -File bin\install.ps1
  bin/update.sh, update.ps1    update to MEH's newest release; the
                               installers run them every hour
  bin/reset-admin.sh EMAIL     back into the dashboard when no administrator
                               can sign in; on Windows:
                               bin\service.bat --reset-admin EMAIL
  bin/server, bin/server.bat   start the server
  lib/                         the server and its libraries
  conf/etimetable.env.example  copy to conf/etimetable.env and fill in
  conf/proxy/                  examples for an HTTPS proxy in front: Caddy,
                               nginx, IIS
  service/                     a systemd unit (Linux) and a WinSW service
                               definition (Windows), for an install by hand
  docker/                      the Docker Compose files the installer uses

The full guide, with the Docker install and the HTTPS proxy, is
docs/deploy.md in the repository:
https://github.com/MEH-Studios-Incorporated/UNSTPB-eTimetable/blob/main/docs/deploy.md
