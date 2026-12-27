# Roadmap

What is still to do, written down on 12 December 2026 from the maintainer's
list. Items are taken one at a time, each in its own pull request; the
status column says where each one stands. When an item is done, move it to
the end with its pull request number, and keep the decisions it took in the
doc it belongs to (`docs/deploy.md`, `docs/architecture.md` and so on).

## A. Deployment

| # | Item | Where it stands |
| --- | --- | --- |
| A1 | Decide how the backend is packaged: container, repository, or something else. | Decided: two installs from every release, because we do not know yet whether the university runs Linux or Windows, with or without Docker. With Docker (the image, x86 and ARM, or built on the machine from the release's source) and without Docker (`etimetable-server-X.Y.Z.zip`, Java 21 and PostgreSQL, settings in `conf/etimetable.env`, a systemd unit and a Windows service definition). Both build again from source on the machine itself, with no Android SDK, which the remote upgrades (A4) rely on. CI starts both, the zip on Linux and on Windows. See `docs/deploy.md`. |
| A2 | Package the backend fully, with the connection points set up, so the university can put it behind a domain or an IP address and the apps know where to find it. | Done (#44): the server tells the apps its address (`ETT_PUBLIC_URL`) and its permanent id, and the apps follow it to a new address only over HTTPS and only to the same server; there is no link or setting that changes it. Behind a proxy `ETT_BEHIND_PROXY` and `ETT_HOST`, with example configurations for Caddy, nginx and IIS. Still open: the address itself, which the university chooses, and the iOS app, which does not call the server yet. See `docs/deploy.md`, "The server's address". |
| A3 | An installer for the university's IT: technical, with many options, that does the configuration. | Done (#45): `bin/install.sh` (Linux, with or without Docker) and `bin\install.ps1` (Windows) in the zip. They ask or take options, create the database and the first administrator, install a service and check that the server answers. CI runs them on every pull request. See `docs/deploy.md`, "The installer". |
| A4 | A way to update both the apps and the backend remotely when a fix is needed. MEH runs the upgrades; each install builds the new version from source on its own system. | Done (#46). MEH controls updates (decided by the maintainer on 2026-12-12): publishing a release is the start. Every install checks our GitHub releases each hour, checks the tag's signature, backs up the database, builds from source and switches, going back to the old version if the new one does not answer. Each update, or failed update, is in the audit log. The server tells older apps to update (`minAppVersion`). It does not need A7: nothing reaches into the university's network. See `docs/deploy.md`, "Updates". |
| A5 | Full documentation, technical and non-technical, kept separate. | Done (#47): the guides for people without technical knowledge are in `docs/guides/` (students in Romanian and English, the dashboard for staff, an overview for the faculty's management, all but the English student guide in Romanian); the technical ones stay in `docs/`, with `deploy.md` as the one guide for IT (now also restoring a backup, the network, lost access, removing it, troubleshooting). `docs/README.md` lists them all, and `AGENTS.md` says which guide a change updates. CI runs the restore steps the IT guide gives. |
| A6 | Account types: is there a role for system administrators or IT, besides faculty staff, with a page for the server's settings? | Done (#48). The role IT opens only the dashboard's Server page and the system part of the log, nothing of the faculty's or the students' data (decided by the maintainer on 2026-12-12). The Server page shows the version, updates, the settings (secrets only as set), the database, push, the machine and the backups; settings still change only through the installer, so the settings file stays the one source. `bin/reset-admin.sh` (and `service.bat --reset-admin` on Windows) gives IT a way back in when no administrator can sign in. |
| A7 | Support access for Multimedia Entertainment Hub LLC, so we can help when something breaks on the university's server. | Done (#51). Support access that Multimedia Entertainment Hub LLC operates, not the university (decided by the maintainer on 2026-12-12, reversing the earlier plan and amending `AGENTS.md`, section 1). A built-in account, on by default, shown on the Administratori page and documented in `docs/deploy.md`, that the dashboard cannot disable, delete or demote. It has full control of the server except the students' personal data: the Studenți page is closed to it, the audit log hides student entries, and problem reports show the problem without the student's name or email. It signs in with a password MSINC holds; only a one-way Argon2id verifier ships in the source, and the account rejects every login until the maintainer sets the real password (`bin/server --hash-password`). Every action it takes is in the audit log. Because the university runs the server from public source on its own hardware, it can still remove the account at the server level. The Server page also offers a diagnostics download (state, settings without secrets, recent log) for support and IT. |

Account types: students (the apps); dashboard administrators (everything,
including accounts and the log); dashboard editors (timetable, announcements,
events, problem reports); dashboard IT (the server's state and the system
log); dashboard support, the account Multimedia Entertainment Hub LLC
operates (everything an administrator can except the students' personal
data). Server settings live in the settings file the installer writes; the
dashboard shows them and changes only whether two-step sign-in is required
for everyone.

## B. The apps and the dashboard

| # | Item | Where it stands |
| --- | --- | --- |
| B1 | A full QA pass of every page and function, in depth: bugs, failure points, and UI that is hard to understand and can be made easier. Nothing skipped. | In progress: the Android app on an emulator, first round on 12 December 2026. Done: "Delete account" in the Android app's profile and at `/sterge-contul` on the server (Google Play requires both). Fixed so far: the offline bar over the status bar, the weekday capital mid-sentence, no message when the server is down, Back on the group page, the table layout with a large font, the dashboard's week on a weekend. Since then (#58): optional password reset by email (`ETT_SMTP_*`) and a tablet layout (600 dp and wider). Open findings and what is still to test are listed below. |
| B2 | Research features that can be added without crowding the app's main job, the timetable. | Researched on 13 December 2026 in `feature-research.md`. Suggested, in order: alerts when a student's own class changes, optional class reminders, the exam schedule, one-off cancellations, and a page with the year's weeks and breaks. Open: the maintainer's and FAIMA's choice, and four questions for FAIMA listed there. |
| B3 | Much better Events and Announcements, with more for the faculty to add: pictures, text, links, buttons, forms, polls. | Done on Android and the dashboard (#58): up to 8 pictures per post, buttons, polls (students see totals only when staff allow it) and one-time forms, optionally anonymous, with a results table and CSV export; the support account sees only counts. iOS waits for the app. |
| B4 | A dashboard that staff without technical knowledge can use for the timetable and events, after the same kind of QA as B1. | Partly there: the fixes in #55 and #58 (plainer import wording, the bulk-edit preview, break dates checked, renamed groups shown by their current code). Still open: a review by someone without technical knowledge. |
| B5 | Failure-test how the app fetches data from the server, and plan ahead: backups, more than one source or address. | Done (#56, #58): the sync fetches each part on its own, and when every part fails the app tries the server's other addresses (`ETT_FALLBACK_URLS`, sent as `fallbackAddresses` in `/api/v1/health`), only over HTTPS and only to the same server. The maintainer chose this option on 2026-12-13. |
| B6 | Let an AI agent of FAIMA's choice work with the dashboard. | Done (#60): tokens with permissions, an MCP server at `/mcp` and the same tools over HTTP, `/llms.txt` for visiting agents (`agent-api.md`). Open: OAuth, so web chat apps (claude.ai, ChatGPT) can connect directly; pictures in agent drafts. |

## B1 findings

From the first round, Android emulator (API 37, 1080 x 2400), Romanian
and English, light and dark, against the development server's seed data.

Closed in #58:

- Student self-service password reset via optional SMTP (`ETT_SMTP_*`) with
  a 6-digit code flow and a secretariat fallback notice when disabled. The
  maintainer approved the mail server as an outside connection on
  2026-12-13 (`AGENTS.md`, section 1).
- Tablet layout for screens >= 600 dp: left `NavigationRail`, timetable up
  to 1200 dp wide, two-column master-detail on Subjects, Professors,
  Announcements and Events.

Fixed in the third round: the About page (terms of use, report a problem,
open source licenses), a web page to delete an account, the English tab
label ("News"), the sign-up hint for empty fields, a professor's next slot
on a free day, "Fără internet" in the Romanian offline bar, the Erasmus
picker's subject names staying at the top, the widget's dated day and
name, "Sală stabilită" for a first room, the onboarding chips' style and
the width on a tablet.

Tested and working in the second round: announcement Markdown, the
change tags, the timetable report form (it reaches the dashboard), the
list and table layouts, a font scale of 1.3 (after the fix below) and the
home screen widget.

Push, tested with a Firebase project for development: an announcement
reaches the phone in the background (Markdown stripped from the text),
tapping it opens the announcement and reading it removes the
notification; with the app open the bar shows instead of a notification;
an event arrives on its own channel and opens the event, with its
picture, Markdown and link.

Also tested: animations turned off (everything works and nothing moves),
the public page on a phone (the week is right, the download buttons say
"în curând" without `ETT_ANDROID_URL` and `ETT_IOS_URL`), a tablet
(1600 x 2560 at 320 dpi).

Still to test: iOS on a phone. CI tests it on a simulator. The dashboard's QA is B4.

## Done

- A1, packaging: #42.
- A2, the server's address and the proxy settings: #44. The address
  itself waits for the university.
- A3, the installers: #45.
- A4, updates: #46.
- A5, documentation: #47.
- A6, the IT role, the Server page and the reset from the machine: #48.
- A7, the support account we operate: #51.
- B2, feature research: #57.
- B3, rich announcements and events: #58.
- B5, sync failure tests and fallback addresses: #56, #58.
- B6, agent access to the dashboard: #60.

## B4 findings

First round, 2026-12-13: every dashboard page (123 of them, crawled with
the administrator's session) answers 200 with no leaked `null` or error
text, and 26 of them were looked at in Firefox at 1440 px. The import
wizard was run end to end with the exported CSV (no changes found, as it
should), the forms were sent bad dates, times, groups, weeks and links
(each answers with a message saying what is wrong), and two-step sign-in
was turned on and off, with a wrong code, a backup code and a reused one.

Fixed in this round and the B4 pass:

- The dashboard saved a semester of any length; it now refuses one over a
  year. The development seed keeps its 17 months. Calendar break validation
  also refuses breaks where `end < start`.
- Eight search boxes and the timetable file input had no label for screen
  readers; filter dropdowns and import controls were labelled.
- The Students page counted an Erasmus student's picks as "ore".
- An activity's Grupe field and the subject, bulk-edit and schedule views
  showed old codes for renamed groups, half-groups and series; they now
  show the current code and suggest groups as you type.
- The development server left out the support account and showed push as
  off even when it was on.
- Sessions and sign-ins format IPv6 loopback (`::1`) and compress IPv6
  addresses per RFC 5952 without DNS lookups.
- Import step 1/2, bulk edit previews (before -> after diff table) and
  closed report redirects were clarified for non-technical staff.
