# Documentation

The guides in `guides/` are for people who use eTimetable and need no
technical knowledge. The rest of `docs/` is technical: for the university's
IT, and for us, the developers.

## Guides

| For | Guide | Language |
| --- | --- | --- |
| Students | [guides/studenti.md](guides/studenti.md), [guides/students.md](guides/students.md) | Romanian, English (for Erasmus students) |
| Faculty staff using the dashboard | [guides/administrare.md](guides/administrare.md) | Romanian |
| The faculty's and the university's management | [guides/prezentare.md](guides/prezentare.md): what the system is, who does what, where the data is | Romanian |

## Technical

| For | Document |
| --- | --- |
| The university's IT | [deploy.md](deploy.md): installing, settings, the address and HTTPS, updates, backups and restoring, the network, troubleshooting |
| Developers | [brief.md](brief.md) (what the app must do), [architecture.md](architecture.md), [data-model.md](data-model.md) (including the API), [screens.md](screens.md), [design.md](design.md), [sync-failures.md](sync-failures.md) (what the app does when the server fails), [roadmap.md](roadmap.md), [feature-research.md](feature-research.md) (features to add next), [agent-api.md](agent-api.md) (AI agents and the dashboard) |
| Contributors | [../CONTRIBUTING.md](../CONTRIBUTING.md) (building and pull requests), [../AGENTS.md](../AGENTS.md) (the rules every change follows) |

A change that users would notice updates the guide it touches in the same
pull request: the app's screens in both student guides, the dashboard in
`guides/administrare.md`, installing and running the server in `deploy.md`.
