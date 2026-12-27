# UNSTPB eTimetable

A timetable app for students of FAIMA (the Faculty of Entrepreneurship,
Business Engineering and Management) at the National University of Science
and Technology POLITEHNICA Bucharest. It shows your classes, where each
professor is and the faculty's announcements, on Android and iOS, and keeps
working offline once the timetable has synced.

Developed and owned by Multimedia Entertainment Hub LLC, on commission from
FAIMA, UNSTPB.

Status: early development. The Android app shows a student's timetable from a
running server, with its subjects, professors, the faculty's events, a home
screen widget and push notifications for new announcements and events. The
iOS app does the same on CI's simulator and has not run on an iPhone yet.

## What it does

- National students pick their group once and get the timetable the faculty
  publishes for it.
- Erasmus students build their own timetable from the subjects in their
  learning agreement, across specializations and years. The app refuses a
  slot that overlaps one already picked.
- Every subject has a page with all its course and lab slots, rooms and
  professors, so you can go to another group's lab or recover a missed one.
- A professor timetable: what each professor teaches, where and when, and
  their office hours.
- Faculty announcements and events with push notifications, photo
  galleries, buttons, polls and forms, published from the dashboard.
- In-browser schedule search and bulk room, professor and time changes,
  with a preview before saving. Android has a professor directory and
  announcement search.
- Report an incorrect class from its details. The secretariat reviews the
  report in the dashboard and can correct the class or dismiss the report.
- Home screen widgets with today's classes and the next one.
- Native apps: Jetpack Compose on Android, SwiftUI on iOS, with the
  timetable logic shared in Kotlin.

## Screens

The Android app on FAIMA's timetable, in the light and the dark theme. The
events are samples.

<p>
<img src="design/screenshots/today-light.webp" width="190" alt="A day of group 1521A on the timeline: German, statistics and communication seminars with their rooms">
<img src="design/screenshots/week-dark.webp" width="190" alt="The week as a table of times and days, in the dark theme">
<img src="design/screenshots/events-light.webp" width="190" alt="The Events tab: cards with a picture, the title and the day, time and place">
<img src="design/screenshots/event-dark.webp" width="190" alt="An event's page in the dark theme: the picture fades into the page under the title">
</p>

The approved designs we started from, ten screens including the widgets and
the sign-in and About pages, are in [design/mockups](design/mockups). The
colours, type and logo rules are in [docs/design.md](docs/design.md).

## Why we are making it

FAIMA asked us, the developers at Multimedia Entertainment Hub, for a
timetable app. The prototype we were shown had the right screens, but it was
a web page and looked generated.

We want an app that opens instantly, works in a lecture hall with no signal,
and looks like something the faculty would put its name on.

## What works

- The Android app: sign-in, choosing a group or Erasmus slots (clashes are
  refused on the spot), today and week views with the next class and the
  current time, class details, the subjects with every slot (add another
  group's lab once or for the semester), professors, announcements, events
  with their pictures, polls and forms, and the profile, with three
  timetable layouts and a home screen widget in three sizes. Tablets get a
  side rail and two columns. A forgotten password can be reset with a code
  sent by email when the server has a mail server set. It keeps working
  offline and updates itself every few hours. New
  announcements arrive as notifications once the build has a Firebase project
  (see [CONTRIBUTING.md](CONTRIBUTING.md)).
- The server stores semesters, announcements and student accounts in
  PostgreSQL and serves them over its API, with Erasmus overlaps checked on
  the server too. It sends each new announcement to the registered Android
  phones through Firebase Cloud Messaging, and to iPhones through Apple's
  push service once it has a key for each. It installs on Linux or Windows,
  with Docker or without, and updates itself when we publish a release.
- The faculty's dashboard at `/admin`, in Romanian or English: semesters
  and their holidays, the timetable imported from one spreadsheet (and
  exported back to it), announcements and events with their pictures, polls
  and forms, timetable problem reports, and dashboard accounts with
  two-step sign-in and a log of every change. An AI agent can work with it
  through MCP at `/mcp`, with a token that cannot see student data
  (`docs/agent-api.md`).
- The shared Kotlin code computes timetables, week numbers and clashes, and
  keeps an offline copy on the phone.
- The iOS app has the same screens as the Android one, in SwiftUI, with its
  own widget and push notifications. CI runs it on a simulator against a
  development server on every pull request. It has not run on an iPhone
  yet. On an iPad it is the phone's layout, 600 points wide.

Everything else is still to come. The requirements are in
[docs/brief.md](docs/brief.md) and the planned design in
[docs/architecture.md](docs/architecture.md), including the questions that
are still open.

## Install

The apps are not available yet. Test builds will appear on the releases
page first, then in Google Play and the App Store. How to use them is in the
student guide, in [Romanian](docs/guides/studenti.md) and
[English](docs/guides/students.md).

The server is for the university's IT: the release zip has an installer for
Linux (with or without Docker) and one for Windows. See
[docs/deploy.md](docs/deploy.md). Every guide, for students, staff, IT and
developers, is listed in [docs/README.md](docs/README.md).

## How it works

A Kotlin Multiplatform module holds the data model, the sync and the
schedule logic (overlap checks, week parity, "what is next"), with a local
SQLite database so everything works offline. The Android app and widget are
written with Jetpack Compose and Glance, the iOS app and widget with SwiftUI
and WidgetKit, and both call the shared module directly. A Kotlin server, which
the university installs and runs itself (with Docker or without), serves the timetable,
holds student accounts, sends push notifications and has the dashboard where
the faculty enters each semester's timetable. Details in
[docs/architecture.md](docs/architecture.md).

## Roadmap

What is left to do, and where each item stands, is in
[docs/roadmap.md](docs/roadmap.md).

## Contributing

Collaborators work on branches in this repository, everyone else through a
fork. [CONTRIBUTING.md](CONTRIBUTING.md) has the build steps and the pull
request flow, and [AGENTS.md](AGENTS.md) the rules every change follows.

## License

Copyright (c) 2026 Multimedia Entertainment Hub LLC. All rights reserved.
The source is public so it can be read and reviewed, but you may not copy,
change, redistribute or publish the app or its code without written
permission from MEH. See [LICENSE](LICENSE).

The UNSTPB and FAIMA names and logos belong to the university.
