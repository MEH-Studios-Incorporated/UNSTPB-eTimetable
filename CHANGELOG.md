# Changelog

Each section is also the text of the matching GitHub release.

## Unreleased

### Added

- The faculty can connect an AI agent to the dashboard. An administrator
  makes a token on the API tokens page and ticks what it may do: read the
  timetable, check and upload a new one, write drafts of announcements
  and events, publish, read and close timetable problem reports, read
  poll and form results. Agents connect over MCP at `/mcp` (Claude Code,
  Cursor, VS Code, Gemini CLI and others) or over plain HTTP, described
  in `/api/admin/v1/openapi.json`. No token can see students' names,
  emails or phone numbers, and everything a token changes is in the
  audit log under its name. `/llms.txt` tells visiting agents how to
  connect instead of scraping the dashboard.
- Announcements can carry up to 8 pictures and events a cover picture and
  8 more (shown full screen on Android), action buttons, a poll and a form. Students can change their
  vote while a poll is open; staff see only the totals, and students see
  them only when staff turn that on. A form is answered once, and the app
  keeps a draft of the answers on the phone until it is sent. Staff see
  the answers in a table and can download them as CSV, with each
  student's name and email unless the form is anonymous; a form that has
  answers stays anonymous. The support account sees only how many
  answered. Compose pages have a Markdown toolbar and a preview of the
  post on a phone.
- A server can list more addresses for itself in `ETT_FALLBACK_URLS`. When
  a whole sync fails, the Android app tries them, over HTTPS only and only
  if the address answers as the same server, and goes back to the main
  address (`ETT_PUBLIC_URL`, which must be set) at its next address check.
- Students can reset a forgotten password with a 6-digit code sent by
  email, when the server has a mail server set (`ETT_SMTP_*` in
  `deploy/.env.example`). An account gets at most 3 codes and 5 wrong
  tries an hour. Without a mail server the app sends students to the
  secretariat, as before.
- On tablets (600 dp and wider) the Android app has a navigation rail, a
  wider timetable, and the list next to the open item for subjects,
  professors, announcements and events.
- The dashboard, the public page and `/sterge-contul` switch between
  Romanian and English; the choice is kept in a cookie. Audit entries stay
  in Romanian. The app's first-run screen has a language switch too.
- Password fields on the web have a button that shows the password.
- Announcement pictures are downloaded during the sync, so they show
  offline too. Compose pages take several photos at once and can remove
  or reorder them before publishing.
- A page on the server for deleting an account without the app, at
  `/sterge-contul`, linked from the public page's privacy note and footer.
  It asks for the account's email and password; Google Play needs this
  address for the app's listing.
- About the app has the terms of use, "Raportează o problemă" (an email
  to support with the app and phone details filled in) and the open
  source licenses of every library in the app, with the full Apache 2.0
  and font license texts.
- A built-in support account that Multimedia Entertainment Hub LLC uses to
  help when a server breaks. It is on by default, shows on the Administratori
  page, and cannot be disabled, deleted or changed from the dashboard. It can
  do everything an administrator can except see the students' personal data:
  the Students page is closed to it, the log hides student entries, and
  problem reports drop the student's name and email. Everything it does is in
  the log. The Server page gains a diagnostics download (the server's state,
  the settings without secrets, and recent log lines).
- "Delete account" at the bottom of the profile in the Android app. It
  asks once more, then deletes the account on the faculty's server, with
  the picked classes and the timetable reports, and signs the phone out.
  Until now only the secretariat could delete an account. The privacy note
  in About says where to find it.
- A dashboard role for the university's IT. An IT account sees only the new
  Server page and the system part of the log: the version and its updates,
  the settings the server runs with (passwords and keys hidden), the
  database, push, the machine and the backups. Administrators see the page
  too.
- When nobody can sign in to the dashboard as an administrator, IT can give
  an account back from the server's machine with `bin/reset-admin.sh EMAIL`
  (Windows: `bin\service.bat --reset-admin EMAIL`). It is written to the
  log.
- Guides for everyone who uses eTimetable, listed in `docs/README.md`: for
  students in Romanian and English, for the faculty's staff on the
  dashboard (now also the Students page), and a short overview for the
  faculty's management. The guide for the university's IT now also covers
  restoring a backup, the network the server needs, lost access to the
  dashboard, removing the server and what to do when something goes wrong.
- The server updates itself when Multimedia Entertainment Hub LLC publishes a
  release. Every hour it
  checks for a new version, backs up the database, builds the new version
  from source on its own machine and switches to it. If the new version
  does not start, the old one comes back. Every update, and every failed
  one, shows in the dashboard's history under "Sistem și actualizări".
- When a server needs a newer app, the app shows a bar asking the student
  to update, with a button to the download page. The timetable already on
  the phone stays.
- Installers for the server, in the release zip: `bin/install.sh` for
  Linux (with or without Docker) and `bin\install.ps1` for Windows. They
  ask for the address, the proxy, the database and the first administrator,
  or take everything as options, then create the database, install a
  service that starts with the machine and check that the server answers.
  Running one again changes the settings and keeps the old ones.
- The server can move to a new address without a new app release. The
  apps ask the server where it is twice a day and follow it, over HTTPS
  only and only to an address that answers as the same server, so a move
  cannot send students anywhere else.
- Settings for running the server behind the university's HTTPS proxy:
  `ETT_BEHIND_PROXY` reads each client's address from the proxy, and
  `ETT_HOST` lets only the proxy connect. Example configurations for Caddy,
  nginx and IIS come with the install without Docker.
- The server can be installed without Docker, on Linux or Windows: each
  release has `etimetable-server-X.Y.Z.zip`, which needs Java 21 and
  PostgreSQL and reads its settings from `conf/etimetable.env`, with a
  systemd unit and a Windows service definition included. With Docker, the
  image now exists for x86 and ARM servers and can also be built on the
  server itself from the release's source with `docker compose up --build`.

- Groups and half-groups are managed in the dashboard without importing the
  timetable again: "Adaugă o grupă" on the semester page, and on each
  group's page renaming it, adding and deleting half-groups and deleting the
  group. Codes that already exist, also in other letter case, are refused;
  a group or half-group with classes of its own, or chosen by a student, is
  not deleted.
- In the week view of Gestionare orar, clicking an empty hour opens a new
  class there: the day, the hour, two hours of length and the group, room
  or professor being viewed are filled in, and the panel lists the rooms
  and professors already busy at that hour.
- Saving a class that meets at the same time as another class of its room,
  its professor or its students names each clash and asks for a
  confirmation before saving. Classes with a clash are outlined in red on
  the week grid, and the header counts them.
- Clicking a class or an empty hour in the week view opens its panel
  without loading the page again; the address still changes, so Back and
  links to a class work as before.

- The Android app tells you when the faculty changes one of your classes:
  a yellow tag on the class ("Sală schimbată, era BN 024", "Oră schimbată,
  era 10:00 - 12:00", "Profesor schimbat", "Nou în orarul tău") in the day
  and week views and on the class's page, and a yellow line on the days a
  removed class would have met. A tag stays for 7 days or until the class
  has met once since the change.
- On today's timetable the class on now shows how long it has left ("1 h
  36 rămase"), with the next class on a line under it.
- Pull down on the timetable, the announcements or the events to sync.
- Announcements are grouped by day ("Azi", "Ieri", "Luni, 9 noiembrie"),
  and the Announcements tab shows how many are unread.
- The Events tab says how many events are coming and when the app last
  synced ("2 urmează · actualizat azi la 10:20").
- Drafts for new announcements and events: "Salvează ciorna" on the compose
  page keeps the form as it is (a title or a text is enough; an event keeps
  its picture too) and returns to the same page. Announcements and Events
  get a "Ciorne" tab with every draft, who wrote it and when it last
  changed, with Continuă and Șterge, so a colleague can finish a draft.
  Publishing from a draft deletes it. Drafts never reach the apps.
- Administrators can require two-step sign-in for every dashboard account.
  An account without it goes straight to its setup after the password and
  cannot open anything else until it is done. Only an administrator who
  uses it can turn this on.
- The timetable import reads Excel files (.xlsx) as well as CSV: the
  first sheet, with times and dates as they show in Excel. Programs that
  send the timetable with a token can send either too.

- A "Săptămână" view in Gestionare orar: the week of a group, half-group,
  room or professor on an hour grid, each class a block in its subject's
  colour with its type, room and time. Classes at the same time sit side by
  side, and Toate / Impare / Pare fades the classes of the other weeks.
  Clicking a class opens its form beside the grid with any clash in the
  same room, with the same professor or the same students; saving returns
  to the same week with the class still selected.
- The group, room and professor pages show their week on the same hour
  grid instead of five lists, with office hours as grey blocks.

- The timetable import in the dashboard goes in four steps: upload the
  CSV, check the columns (found by name, in Romanian too, with a list to
  fix any that were not), see what changes (how many classes are added,
  changed and removed, each with its old and new values, and the rows with
  errors with their line number) and confirm. Nothing is saved before the
  confirmation, and a confirmation is refused if someone changed the
  timetable since the preview.
- The import preview shows the week of one group after the import on the
  hour grid, with added classes outlined in green, changed ones in yellow
  and removed ones faded and dashed. A list picks the group among those
  the import touches, starting with the one with most changes.
- The import preview counts the student accounts the import touches, with
  no names: students whose group or half-group gains, changes or loses a
  class, Erasmus students who picked a changed or removed class, and
  students with a removed class among their extra or dropped slots. The
  confirm step says how many students lose a picked class.
- A row with an error can be corrected from the import preview: "Corectează"
  opens the row's cells as the columns were matched, and saving rewrites
  that row in the uploaded file and shows the preview again, so a typo no
  longer means editing the file and uploading it again.
- API tokens for programs that send the timetable without the browser:
  administrators create them on the new "Tokenuri API" page (shown once,
  optional expiry, revocable), and a program sends the CSV to
  `/api/admin/v1/semesters/<id>/timetable`, with `dry_run=true` to only get
  the differences. Every import with a token is in the log.
- Two-step sign-in for the dashboard with an authenticator app (a QR code
  to scan, a six-digit code after the password) and ten one-time recovery
  codes for a lost phone.
- "Contul meu" in the dashboard: change the password (the current one is
  asked for), see and close open sessions, and see recent sign-ins,
  including failed ones.
- Administrators can change another account's role, give it a new
  temporary password, close its sessions, reset its two-step sign-in, and
  disable or delete it. New accounts get a temporary password shown once,
  and the person picks their own at the first sign-in.
- A log ("Jurnal") of every change made in the dashboard: who, when and
  what, filterable by category and person. Entries cannot be edited or
  deleted.
- Writing an announcement or an event in the dashboard has its own page,
  with a phone beside the form that shows the post as the app will: the
  item in the list or the card, and the opened page, in the light or dark
  theme. It changes as you type, and a chosen picture shows before it is
  uploaded.

- An Events tab ("Evenimente") with the faculty's events as cards: the
  picture on top, the title under it, then the day, time and place. The
  coming ones come first, then those of the last 60 days under "Trecute".
  An event opens in full with its description and a button for its link.
  The pictures stay on the phone, so the tab works offline after one sync.
  A new event can come as a notification, on its own channel.
- Events in the dashboard: a form with the picture (JPEG or PNG, re-encoded
  without the camera's location), day and time, place, description and
  link, a preview of the card and the page, and "Trimite notificare". The
  overview lists the next three events.
- New announcements arrive on Android phones as notifications, with the
  title and the start of the text. Tapping one opens the announcement. The
  first start asks for permission once, saying what notifications are for.
  While the app is open, a slim bar above the tabs shows the title instead,
  and tapping it opens the announcement. Several at once show as one bar
  with how many there are to read. Reading an announcement in the app
  clears its notification, and signing out clears them all and stops the
  phone receiving announcements (after signing out offline, from the next
  sync).
  The server sends them when the deployment sets a Firebase service account
  in `ETT_FCM_SERVICE_ACCOUNT`; without it nothing changes. When the
  server's clock is more than 5 minutes off, Google refuses every message,
  so the dashboard says so after publishing, with how far the clock is off.
- The dashboard can search the entire schedule as you type, filter it by
  day or to classes without a room or professor, and change rooms,
  professors or times for up to 200 selected classes. A preview shows
  booking conflicts, and stale confirmations cannot overwrite newer edits.
- Android has a Professors tab: a searchable list with current teaching or
  office hours, rooms, contact details and the weekly schedule.
- Announcements can be searched and filtered to unread on Android, with a
  mark-all-read action. Edited text becomes unread again. Dashboard
  pagination keeps older announcements accessible, and old pinned posts
  stay available beyond the phone's recent-post limit.

- Students can report an incorrect class from its details on Android.
  The dashboard keeps the class as it was reported, links to its editor,
  and lets the secretariat mark the report fixed or dismiss it. Each
  account can send five reports per hour, with one open report per class.
- Android app: sign in or create an account, then choose a group and
  half-group, or, for Erasmus students, the course and lab slots to attend.
  A slot that overlaps one already picked is refused and the clash named.
- Today and week views of the timetable, with the week number and parity,
  the next class, a line at the current time and the details of each class.
- Announcements from the faculty, newest first, pinned ones on top, unread
  ones marked.
- The timetable works offline after the first update and refreshes every
  few hours; times are always Bucharest time, whatever the phone's time zone.
- Creating an account asks for first name, last name and phone number, and
  the password twice. "Remember me" keeps you signed in; without it the
  session ends when the app is closed.
- Announcements open in full with their formatting (lists, bold, links).
- Swiping between days, transitions between screens, and the About page
  with links to mehstudios.net and support@mehstudios.net.
- The current teaching week and whether it is odd or even, always visible
  at the top ("Săpt. 5, impară"), or "Vacanță" during a break.
- Romanian and English inside the app, chosen in the profile or on the
  sign-in screen, whatever the phone's language.
- Light or dark theme in the profile, or the phone's setting (the default).
- A home screen widget, "Orarul tău", in three sizes: the class now or
  next ("În 25 min"), the rest of the day, or today and the next day with
  classes. It works offline, follows the phone's light or dark theme and
  opens the app when tapped.
- Three timetable layouts to choose from in the profile: Timeline, List
  (cards with the breaks between classes, the week as an agenda) and Table
  (dense rows, the week as a table of times and days like the faculty's
  sheet), and whether the timetable opens on the day or the week.
- A page for each professor: where they are now, their office hours and
  their classes this week. Tapping a name on a class opens it.
- Labs and seminars name their assistant and the professor of the course.
- The app icon is the FAIMA seal.
- A Subjects tab: every subject, searchable, starting with your programme
  and year. A subject's page lists its course, seminar, lab and project
  slots with room, groups and teacher, and can hide the ones that overlap
  your timetable. Add another group's lab once (for a recovery) or for the
  whole semester; Erasmus students add and remove their picks here. A slot
  that overlaps your timetable is refused and the clash named. Tapping a
  subject's name on a class opens its page.
- A public page at the server's address for students: what the app does,
  download links set by the deployment, real screenshots, the current
  teaching week, in Romanian and English, with a link to the dashboard.
- Dashboard overview: today's teaching week, the semester's numbers, student
  accounts, and a list of what still needs doing (activities without a
  teacher or a room, double bookings, professors without an email).
- Announcements can be previewed before publishing and edited afterwards.
- The timetable can be corrected in the dashboard without a new import:
  subjects, single activities, professors with their office hours, rooms
  and buildings. One form sets the same teacher on all labs of a subject,
  which is how the lab assistants missing from the faculty's sheets get in.
- Administrators can find a student's account, give it a new password
  (which signs the student out everywhere) or delete it.

### Changed

- The CSV exports of timetable reports and form answers give times in
  faculty time, as the dashboard shows them (`2026-12-14 20:37:54`),
  instead of UTC.
- The timetable import explains each column in plainer Romanian and
  mentions `.xlsx` files. The calendar refuses a break that ends before it
  starts. Bulk edits show each class before and after the change before
  saving, and updating a report keeps the status filter. Staff can put a
  class on Sunday by hand, as the import already allowed.
- The dashboard refuses a semester longer than a year, which until now it
  saved without a word when the year of the first or last day was mistyped.
- The Students page counts an Erasmus student's picks as chosen classes
  ("Erasmus, 3 clase alese") instead of "3 ore", and an activity's Grupe
  field says that a course for the whole series takes the series code.
- A professor with nothing more today says when they are next in ("Liber
  acum. Următoarea dată: luni 14 dec., la 08:00") instead of only
  "Nothing more today", which on a weekend was every professor.
- Creating an account or signing in with fields still empty names them
  and outlines them in red; the button used to stay disabled without
  saying why.
- In the Erasmus picker a subject's name stays at the top while its slots
  scroll under it.
- The home screen widget is called "Orarul tău" ("Your timetable"), and a
  day further than tomorrow shows its date ("Joi, 17 dec.").
- A class that gets a room or a teacher where the timetable had none is
  tagged "Sală stabilită" or "Profesor stabilit" instead of "Sală
  schimbată".
- The onboarding chips show a choice with a blue outline, like the cards
  above them, instead of a grey fill.
- In Romanian the offline bar says "Fără internet" instead of "Offline".
- A group's page in the dashboard holds its settings; its week opens in
  Gestionare orar, the one week view with the editing panel.
- Choosing a group shows the programme's name instead of its code
  ("Inginerie economică în domeniul electric", not "IEDEEE"), and a
  faculty with one programme has it chosen already.
- The searches in Announcements and Professors have the magnifier icon,
  like the one in Subjects.
- Past events are folded under "Trecute" until you tap it, and event
  pictures fade in once loaded. List animations follow the phone's
  setting: with animations turned off nothing moves.
- The public page at the server's address is laid out again: a top bar
  with links to its sections, the teaching week as the app shows it ("7 ·
  Săptămâna impară · 9 - 13 noiembrie"), two phones with screenshots of the
  day, the week and the announcements, in the page's language, which
  change every 5 seconds (they stay still when the browser asks for reduced
  motion), how to start in four sentences, what the app does as a list, the
  way to the dashboard for the secretariat, the privacy note and a footer
  with the faculty, the university and support. The page is always light,
  uses FAIMA's colours and a laurel wreath after its seal, and fits a 390 px
  phone screen.
- The public page opens in Romanian unless the visitor chose English
  before; English is one tap away on the EN switch. It used to follow the
  browser's language.
- The browser tab of the public page and of the dashboard shows the FAIMA
  seal in white on dark, as on the app's icon, instead of the small black
  seal.
- The dashboard's announcements and events are paged tables (10, 25 or 50
  rows), the events split into "Următoare" and "Trecute", with "Anunț nou"
  and "Eveniment nou" buttons instead of a form above the list.
- The dashboard has a new frame: the sections are grouped under Orar,
  Comunicare and Conturi with icons, the sidebar counts the open problem
  reports, and a bar on top shows the teaching week and the semester. A
  switch next to it turns on the dark theme, which otherwise follows the
  computer's setting.
- Long lists in the dashboard come in pages of 10, 25 or 50 rows, with
  "11-20 din 243" and links to every page. The student list no longer
  stops at 200 accounts, and searching it treats `%` and `_` as plain
  characters. Empty lists say what to do next. Gestionare orar shows 25
  classes per page and its search covers every page.
- Săli in the dashboard is a table of rooms (building, seats, classes and
  hours taught per week) with a search and a building filter, and a second
  tab for buildings; a building's name and address are edited on its own
  page instead of in 33 cards.
- Profesori in the dashboard shows each teacher's subjects, classes, hours
  per week and office, and filters those without an email or without
  classes. Materii shows the classes of each type, the teachers and the
  hours per week. Pages use the whole width of the screen.
- The dashboard's start page shows the classes running right now (or the
  next ones today) with their rooms and teachers, the open timetable
  problems, a to-do list from the data, the next events and, for
  administrators, the latest changes and a security summary, as lists
  under the teaching week and a ruler of the semester's weeks. The tiles
  of bare numbers are gone.
- Table headers and the sidebar's group names in the dashboard are in
  sentence case, and an empty table says so in one row.
- Problems reported by students open in a panel next to the list: the
  class as the student saw it, what changed in it since, what they wrote,
  other open reports about the same class, and the actions. The list can
  be searched, filtered by semester and exported as CSV.
- A dashboard error, a missing page or a page for administrators only now
  shows a short page in the dashboard's language instead of JSON or a
  blank screen.
- The app stays in portrait when the phone is turned.
- Password fields on Android have a show or hide control. The password and
  confirmation fields are controlled separately when creating an account.
- The dashboard has a sidebar, page headers with their actions, groups
  listed by series and a cleaner look throughout.
- The current week sits in a quieter badge: its number in a grey block,
  "Săptămâna impară" beside it.
- The profile is a menu: settings (language, theme, timetable layout and
  the view it opens on) and the about page each have their own page, and
  every choice opens a list of options.
- Pages opened over a tab have a round back button and their name at the
  top, which stay in place while the page scrolls.
- Changing the language fades the screen out and back in instead of
  redrawing it at once.

### Fixed

- The Android home screen widget kept the old timetable, for up to an
  hour, when a class was added or removed within about 45 seconds of
  opening the app. In its large size it also left "Tomorrow" empty when
  today still had three classes.
- With a large font size on the phone, the hours beside the Android
  timetable broke in two, the week badge cut off "odd" or "even", and
  the tab names lost their last letters.
- A slot added on Android without a connection was lost when the next
  change met a server error. It now stays marked as unsent and goes out
  with the next sync.
- "Removed from your timetable" kept showing for the old group's classes
  after a student changed groups.
- Searching subjects and announcements on Android ignores diacritics, as
  the professors' search already did: "calitatii" finds "calității".
- Android: TalkBack reads the name of every switch, checkbox and option,
  says which one is chosen, and names the form fields and the pictures
  opened full screen. The words "Remember me" can be tapped too.
- A tap on an announcement's notification while an event was open on
  Android left the event in front.
- Text typed into a form while a slow server was still answering vanished
  on Android; now it stays, and a saved draft shows at once.
- Tapping an email address or a link crashed the Android app on a phone
  without a mail app or browser.
- The Android timetable stayed on yesterday when the app was still in
  memory the next morning, and for up to a minute after the phone woke it
  showed the time from before. It now moves on with the day and reads the
  clock whenever the app comes back.
- When Android ended the app in the background, it reopened on the first
  view instead of the day, the open class or the typed problem report.
- In the Android week view, the arrows went past the end of the semester
  into empty weeks, and after going back and forth the day view could
  open on another week. A class added on a Saturday no longer moves the
  day shown.
- On a Saturday or Sunday the "Today" button showed on the coming Monday,
  where it did nothing. The next class more than a week away now has its
  date, not only its weekday.
- A class added for the whole semester from a subject the student's group
  does not have could never be taken out again: the app called it "The
  last one". It can be removed now; only the last class of a kind the
  group has still stays.
- After too many sign-in tries the Android app says so and asks to wait a
  minute, once the server names the reason, instead of "Something went
  wrong".
- A change saved while the app was syncing (another group, a slot added)
  could disappear from the phone until the next sync, although the server
  had it. Signing out during a sync could leave that student's name and
  group on the phone, and could end the session of the next student who
  signed in.
- Picking Erasmus classes, a slot refused for a clash kept naming the
  clashing class after that class was unticked.
- An update on Windows could stop halfway and put the old version back
  when the server process ended on its own while the installer was
  stopping it ("Cannot find a process with the process identifier").
- The dashboard's session and sign-in lists showed the local address as
  `0:0:0:0:0:0:0:1` and other IPv6 addresses in full; they now show `::1`
  and the short form.
- When one part of a sync failed in the Android app (the announcements, for
  example, answering with an error), the parts after it were not fetched
  either: a new event or a profile change waited until everything worked
  again. Each part is now fetched on its own, and the bar under the status
  bar names the parts that could not be updated ("Could not update: the
  announcements") instead of saying the server is not answering. A server
  error on the profile or the events no longer passes without a bar.
- In English the Announcements tab label was cut to "Announcement" and
  drawn smaller than the others; the tab now says "News".
- The offline bar in the Android app was drawn over the status bar, on top
  of the clock, and could not be read. It now sits under it.
- The offline bar wrote the weekday with a capital in mid-sentence
  ("Datele sunt din Sâmbătă"); so did "Actualizat:" in the profile.
- When the phone was online but the faculty's server did not answer, the
  app said nothing, and a pull to refresh failed without a word. The bar
  now says "Serverul nu răspunde" and how old the data is, until a sync
  works.
- The class sheet left out the room without a word when the timetable
  had none; it now says "Nu apare încă în orar", as it does for a missing
  professor.
- A class for both half-groups of a group read "1541E/A 1541E/B"; it now
  reads "1541E", and lists of groups are separated by commas.
- In Romanian a subject's page counted its slots as hours ("Proiect · 4
  ore" for four two-hour slots); it now says "4 intervale".
- In the Erasmus picker a subject without classes opened to nothing; it
  now says it has no classes in the timetable yet.
- On Saturday and Sunday the dashboard showed the week that had just
  ended, in the sidebar and on its start page, while the apps and the
  public page already showed the coming one. All of them now show the
  coming week.
- With a large font, the table layout's day view broke the class's time
  in the middle ("10:00-12:0" and "0" on the next line). The time now
  stays on one line and the subject's name gives way.
- The phone's Back button on "Schimbă grupa sau materiile" closed the app
  instead of going back. It now returns to the profile without saving, as
  the back arrow at the top does, which until now went to the timetable.
- The limit of 10 sign-ups and logins a minute was meant per device but
  counted all students together, so at the start of a semester the 11th
  student to sign in within a minute was refused. It now counts each
  address on its own.
- The dashboard's "De făcut" list had its first item pressed against the
  heading's rule and a double line between items, because a style meant
  for the import page also applied to it.
- Counts in the dashboard read "1 conturi", "1 clase" or "21 grupe" on the
  students page, the overview, the rooms page, the semester page and the
  log. They now read "1 cont", "1 clasă" and "21 de grupe".
- After an import removed a class a student had picked, dropped or added
  as an extra slot, or removed their group, every later save of their
  profile was refused, even a new phone number. The server now drops the
  classes that no longer exist from what the student already had, and
  accepts their old group until they pick a new one.

- The dashboard accepted any number of wrong passwords. Five wrong
  passwords or codes for one account within 15 minutes now lock it for 15
  minutes.
- A dashboard form post with neither an `Origin` nor a `Referer` header was
  accepted. It is now refused, as are posts the browser marks as coming
  from another site.

- After adding another group's seminar or lab for the semester, the group's
  own one could not be removed, so both stayed in the timetable. Either can
  now be removed, as long as one weekly slot of that kind stays; a removed
  group slot can be added back.
- Coming back from a professor, a subject, an announcement or the profile
  reset the timetable to today's day view; it now stays on the day or week
  you were looking at, and the subjects search keeps its text.
- In the Romanian week view the "Azi" button was squeezed into a column of
  letters; the week arrows now sit next to the dates.
- One-hour classes no longer cut their text off: the card shows the name
  and one line with time, type and room.
- Room codes are written the same everywhere, without a space after the
  building ("BN212b", "L201 Polizu"), also when an admin imports them with
  spaces.
