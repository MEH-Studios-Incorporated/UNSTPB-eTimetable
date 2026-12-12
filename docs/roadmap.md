# Roadmap

What is still to do, written down on 12 December 2026 from the maintainer's
list. Items are taken one at a time, each in its own pull request; the
status column says where each one stands. When an item is done, move it to
the end with its pull request number, and keep the decisions it took in the
doc it belongs to (`docs/deploy.md`, `docs/architecture.md` and so on).

## A. Deployment

| # | Item | Where it stands |
| --- | --- | --- |
| A1 | Decide how the backend is packaged: container, repository, or something else. | Started. The server is one Docker image plus PostgreSQL, started with `deploy/docker-compose.yml`. No release has been made yet, so the image the compose file names (`ghcr.io/meh-studios-incorporated/unstpb-etimetable-server:latest`) does not exist and a fresh install has to build it. |
| A2 | Package the backend fully, with the connection points set up, so the university can put it behind a domain or an IP address and the apps know where to find it. | Not started. The apps get the server's address at build time (`-PapiBaseUrl`), so a change of address means a new app release. |
| A3 | An installer for the university's IT: technical, with many options, that does the configuration. | Not started. Today the setup is copying `deploy/.env.example` and editing it by hand. |
| A4 | A way to update both the apps and the backend remotely when a fix is needed. | Not started. The server updates with `docker compose pull`; the apps only through the stores, and an old app cannot be told to update. |
| A5 | Full documentation, technical and non-technical, kept separate. | Partly there: `docs/deploy.md` (technical, English) and `docs/admin.md` (dashboard guide, Romanian). Nothing yet for students or for the university's IT as one guide. |
| A6 | Account types: is there a role for system administrators or IT, besides faculty staff, with a page for the server's settings? | Answered below; the missing role and page become work. |
| A7 | Support access for MEH, so we can help when something breaks on the university's server. | Not started. It has to be visible and under the university's control: an account their administrators create and can switch off, recorded in the log, never a hidden way in. |

Account types today (A6): students (the apps); dashboard administrators
(everything, including accounts and the log); dashboard editors
(timetable, announcements, events, problem reports). There is no role for
the university's IT. Server settings exist only as environment variables in
`deploy/.env`; the only setting the dashboard can change is whether two-step
sign-in is required for everyone. There is no page that shows the server's
state (version, database, push, backups, disk).

## B. The apps and the dashboard

| # | Item | Where it stands |
| --- | --- | --- |
| B1 | A full QA pass of every page and function, in depth: bugs, failure points, and UI that is hard to understand and can be made easier. Nothing skipped. | Not started. |
| B2 | Research features that can be added without crowding the app's main job, the timetable. | Not started. |
| B3 | Much better Events and Announcements, with more for the faculty to add: pictures, text, links, buttons, forms, polls. | Partly there: one picture per event, Markdown text, one link, drafts and a live preview. No galleries, buttons, forms or polls. |
| B4 | A dashboard that staff without technical knowledge can use for the timetable and events, after the same kind of QA as B1. | Partly there: the import wizard, the week grid editor and the compose pages. Needs a review with a non-technical eye. |
| B5 | Failure-test how the app fetches data from the server, and plan ahead: backups, more than one source or address. | Not started. The app keeps an offline copy after the first sync; it knows one server address. |

## Done

Nothing from this list yet.
