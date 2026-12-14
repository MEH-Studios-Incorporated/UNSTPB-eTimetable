# Agent access to the dashboard

Roadmap item B6. FAIMA can point an AI agent of its choice at the
dashboard: to draft an announcement from an email, check a new timetable
file, list the problems students reported, or read a poll's totals. The
code is in `server/.../agent/`; the token page is in
`server/.../admin/ApiTokenRoutes.kt`.

## How an agent connects

Three doors to the same tools, all on the server we already ship:

- An MCP server at `/mcp` (Streamable HTTP, JSON answers, no sessions).
  MCP (Model Context Protocol) is what most agents connect to: Claude
  Code, Cursor, VS Code, Gemini CLI, Codex and the open source ones. The
  agent gets the address and the header `Authorization: Bearer <token>`;
  the Tokenuri API page shows the exact command or settings.
- The same tools over plain HTTP: `POST /api/admin/v1/tools/<name>` with
  the arguments as a JSON object, `GET /api/admin/v1/tools` for the list.
  `/api/admin/v1/openapi.json` describes them, and needs no token.
- The timetable upload of before, `POST
  /api/admin/v1/semesters/<id>/timetable`, unchanged.

An MCP tool and its HTTP route run the same object (`AgentTool`), so the
two cannot drift apart. The server talks to nobody new: the agent
connects to the server, as a browser does. No outside service is added
(`AGENTS.md`, section 1).

Web chat apps (claude.ai, ChatGPT) add connectors through OAuth, which the
server does not offer yet; they can use it only through an agent that
runs on a computer. OAuth is the next step if FAIMA asks for it.

## Telling visiting agents

An agent that finds the server on its own (a person pastes the address,
a crawler follows a link) is told where to go instead of scraping:

- `/llms.txt` describes the site, the three doors and every tool, with
  the server's own address (`ETT_PUBLIC_URL`, or the address the request
  came to).
- `/robots.txt` points to it and keeps crawlers out of `/admin/`, `/api/`
  and `/mcp`.
- The public page and every dashboard page link it (`<link rel="help">`);
  the sign-in page says in words that agents use a token, not a login.
- A call without a token gets `401` with a message that names the token
  page and `/llms.txt`.

## Tokens and what they allow

An administrator makes a token on the dashboard's Tokenuri API page and
ticks what it may do. The token is shown once; the server keeps its
SHA-256. The form suggests an expiry 90 days ahead.

| Permission | Allows | Ticked by default |
| --- | --- | --- |
| `timetable:read` | Semesters, the calendar and the classes. | yes |
| `timetable:write` | Check and upload a semester's timetable. | no |
| `posts:draft` | Read announcements and events, write drafts of them. A draft reaches no student. | yes |
| `posts:publish` | Publish drafts, edit and delete published posts. Publishing notifies every student's phone. | no |
| `reports:read` | Timetable problem reports, without who sent them. | yes |
| `reports:write` | Close a report as fixed or dismissed. | no |
| `results:read` | Poll totals and form answers, without names. | yes |

Rules that hold for every token, in the code and checked by
`AgentApiTest`:

- No tool returns a student's name, email or phone number, the same line
  the support account has. Whatever an agent reads goes to the company
  that runs its model. Form answers come without names even for a form
  that is not anonymous; the dashboard still shows the names to staff.
  What students write themselves (a report's description, a form answer)
  is passed on as written, so it holds a name only if they typed one.
- No tool touches dashboard accounts, tokens, settings, students or the
  audit log.
- Every change is written to the audit log under "token API <name>".
  Drafts an agent saves show "token API <name>" as their author.
- At most 60 calls a minute per token (`429` after that), counted after
  the token is checked, so made-up tokens get no allowance of their own.
  A request body is at most 16 MB.

## Tools

| Tool | Permission | What it does |
| --- | --- | --- |
| `get_overview` | any | Today's date, the current semester, the token's permissions and tools. |
| `list_semesters` | `timetable:read` | Semesters with dates, breaks and number of classes. |
| `get_timetable` | `timetable:read` | Classes of a semester, filtered by group, professor, room, subject or day. |
| `preview_timetable` | `timetable:write` | The dry run of an upload: what changes and every error. |
| `upload_timetable` | `timetable:write` | Replaces the timetable when the file has no errors. |
| `list_announcements`, `list_events` | `posts:draft` | Published posts, with buttons, poll and form. |
| `list_drafts` | `posts:draft` | Drafts from the dashboard and from agents. |
| `draft_announcement`, `draft_event` | `posts:draft` | Save a draft with Markdown text, buttons, a poll and a form; an event can carry its cover picture as base64. |
| `publish_draft` | `posts:publish` | Publishes and notifies, as the dashboard's Publish button. |
| `update_post` | `posts:publish` | Edits the text fields of a published post; no notification. |
| `delete_post` | `posts:publish` | Deletes a post with its votes and answers. |
| `list_reports` | `reports:read` | Open or closed reports. |
| `resolve_report` | `reports:write` | Fixed or dismissed. |
| `get_results` | `results:read` | Poll totals and form answers of a post. |

Drafts go through the same checks as the dashboard's compose form
(`validateRichInput`, `EventDraft.parse`), so a draft an agent saves can
be published from the dashboard and the other way round. Galleries are
not in the tools yet: a person adds pictures in the dashboard.

A tool that fails answers with text the agent can act on ("There is no
group 9999Z in 2026-1. Groups: 1541E, 1542E."), in MCP as a result with
`isError`, over HTTP as the usual `ApiError` body with `400`, `403`, `404`
or `409`.

## Tested

- `AgentApiTest`: the token form, the MCP handshake and version choice,
  tools filtered by permission, every tool, that no answer carries a
  student's name, email or phone, the discovery files and the rate limit.
- By hand, 2026-12-14: a dev server and curl through `initialize`,
  `notifications/initialized`, `tools/list` and `tools/call`.
