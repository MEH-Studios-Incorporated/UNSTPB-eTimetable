eTimetable server, the install without Docker
Copyright (c) 2026 Multimedia Entertainment Hub LLC. All rights reserved.

Needs Java 21 and PostgreSQL 13 or newer, on Linux or Windows.

  bin/server, bin/server.bat   start the server
  lib/                         the server and its libraries
  conf/etimetable.env.example  copy to conf/etimetable.env and fill in
  conf/proxy/                  examples for an HTTPS proxy in front: Caddy,
                               nginx, IIS
  service/                     a systemd unit (Linux) and a WinSW service
                               definition (Windows)

The full guide, with the Docker install and the HTTPS proxy, is
docs/deploy.md in the repository:
https://github.com/MEH-Studios-Incorporated/UNSTPB-eTimetable/blob/main/docs/deploy.md
