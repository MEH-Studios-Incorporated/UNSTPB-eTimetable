# When the server fails

How the app fetches data when the network or the server misbehaves, what
was tested (roadmap item B5, December 2026), and the options for a second
address or a second source. The sync itself is described in
`architecture.md`, "Sync and offline use".

## What the app does

A sync has four parts, each tried on its own: the timetable, the
announcements, the events and the student's profile. A part that fails
leaves its offline copy as it was; the other parts go on. Before December
2026 the first failure stopped the whole sync, so a broken announcements
page also held back the events and the profile, and a timetable an older
app cannot read (see below) would have held back the announcement asking
students to update.

The bar under the status bar then says one of three things:

- no connection on the phone: "Fără internet. Datele sunt din ...";
- online, but no part came through: "Serverul nu răspunde. Datele sunt
  din ...";
- online, and some parts came through: "Nu s-au actualizat: anunțurile.
  Trage în jos pentru a încerca din nou.", naming the parts that failed.

A part counts as failed when the request fails, times out (30 s for the
whole request, 10 s to connect) or the answer is not what the app expects.
A refusal from the server (a 4xx on the profile, such as a clash with a
changed timetable) is not a failure: the change stays marked as unsent, as
before, and a 401 signs the phone out. The background sync (WorkManager,
every 6 hours) retries a sync with any failed part, with WorkManager's
backoff.

## How it was tested

`tools/fault-proxy.py` sits between the app and the development server and
breaks chosen paths on demand:

```
ETT_PORT=8081 tools/dev-server.sh
tools/fault-proxy.py
curl 'localhost:8080/_fault?path=/api/v1/announcements&mode=500'
```

The debug app reaches `127.0.0.1:8080` through `adb reverse`, so it talks
to the proxy without any change. The modes are in the script's header.

Results on the Android emulator (API 37), signed in, with a timetable
already on the phone. In every case the timetable on the phone stayed and
the app kept working.

| Fault | Parts that failed | Bar |
| --- | --- | --- |
| Whole API closes the connection | all | Serverul nu răspunde |
| Whole API answers 503 (an update switching versions) | all | Serverul nu răspunde |
| Whole API answers a Wi-Fi login page (200, HTML) | all | Serverul nu răspunde |
| Whole API answers 200 with text that is not JSON | all | Serverul nu răspunde |
| Announcements answer 500 | announcements | names the announcements; a new event still arrived |
| Events answer 500 | events | names the events |
| Timetable answers 200 with text that is not JSON | timetable | names the timetable |
| Timetable takes 40 s | timetable, after 30 s | names the timetable |
| Profile answers 500 | profile | names the profile |
| Profile answers 409 | none (a refusal) | none |
| Health check closed (the address check) | none | none |

Two of these were wrong before the fix and are what the change is about:
the announcements case (the events and the profile were never fetched) and
the profile answering 500 (counted as a refusal, so no bar). A 500 from
the events page was also hidden, as if the server were older than events;
only a 404 means that now.

`shared/src/jvmTest/.../sync/FailureModesTest.kt` covers what the emulator
cannot show easily: a download cut off halfway, a server that ignores
paging (the announcements stop at 100), a 503 that must not wipe the
stored announcements, a redirect to another host (Ktor drops the session
token on the way) and a class type the app does not know.

Size: a timetable of 1,540 activities (the seed repeated 110 times) is
398 KB of JSON before gzip, which the server applies. Even uncompressed,
the 30 s limit gives up only below about 110 kbit/s.

## Things to know

- A new value in one of the model's enums (`ActivityType`, `Parity`,
  `StudyLevel`) makes the whole timetable unreadable for older apps: they
  keep their last copy and show "Nu s-au actualizat: orarul". The release
  that adds one has to raise `MIN_APP_VERSION` (`AGENTS.md`, section 8), so
  older apps ask students to update. The announcements still arrive.
- An empty announcements list from the server is an answer, not a failure:
  the app drops the announcements it had, as it does for ones deleted on
  the dashboard. A server reinstalled empty at the same address therefore
  clears them, signs everyone out (their sessions are gone) and shows "no
  semester" only to phones with no timetable; phones that have one keep
  it. Restoring from a backup (`deploy.md`, "Restoring a backup") avoids
  all of this.
- The app does not check the server's id on every sync, only when it
  follows the server to a new address (A2). A redirect is followed for
  reads, without the session token when the host changes, and never from
  HTTPS to HTTP.

## A second address or a second source

What exists: the server keeps its data in PostgreSQL, backed up before
every update and, as `deploy.md` asks, every night to another machine.
Each phone keeps its own copy of the timetable and the announcements, so
an outage of a few days costs students only the changes made in that time.
The app follows the server to one new address (A2).

What is missing is a way to reach the data while the one server is down.
The options, smallest first. None of them is built; each needs the
maintainer's decision, and the first two change the sync format.

1. More than one address for the same server. The university gives the
   server a second name (another domain, or the faculty's own subdomain),
   the server lists it in its health answer next to `address`, and the app
   tries the next one when the first does not answer, with the same rules
   as A2: HTTPS only, and only when the answer carries the same server id.
   It helps when a domain or a proxy fails, not when the server itself
   does. Small: a setting, one field, and the address logic the app
   already has.
2. A read-only copy of the timetable somewhere else the university runs,
   such as the faculty's website. The server would publish the dataset
   there after every change, signed with a key only the server has, and
   the app would read it, check the signature, and use it when the server
   does not answer. Students would get timetable changes during an outage;
   accounts, Erasmus picks and reports would still wait for the server.
   Medium: a signing key in the install, an upload the university has to
   allow, and the check in the app.
3. A second server that copies the first (PostgreSQL replication). This is
   the university's to run and changes nothing in the app if both answer
   at one address behind their proxy; `deploy.md` could describe it. It is
   the only option that keeps sign-in and profile changes working.

A copy hosted by Multimedia Entertainment Hub LLC is not on the list: the
server is a product we ship, not a service we run (`AGENTS.md`, section
1).

We would start with the first, since it costs little and covers the most
common failure we can foresee (the university's domain or proxy), and
leave the third to the university's IT.
