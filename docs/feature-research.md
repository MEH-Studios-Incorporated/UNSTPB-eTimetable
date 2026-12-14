# Features to add next

Roadmap item B2: which features the app can take on without crowding its
main job, the timetable. Written on 13 December 2026. None of this is
built. This is a list for the maintainer and FAIMA to choose from.
Galleries, buttons, polls and forms on posts (B3) came with #58 and are
not repeated here.

## How we judged them

A feature makes the list when it passes all of these:

- It helps with the question the app answers: where and when is my next
  class, and what changed. Anything else needs a reason of its own.
- It works offline after a sync, like the rest of the app (`brief.md`).
- It adds no outside service. The push gateways are the only ones allowed
  (`AGENTS.md`, section 1).
- It does not turn the app into a record of anything official. The brief
  rules out grades and attendance, and nothing a student enters is
  checked.
- It fits the five tabs as they are. A sixth tab is the clearest sign of
  crowding, so a new feature lives on a screen that already exists or
  behind a row in the profile.

What other apps offer, to calibrate:

- Smart Timetable, the app the brief points to, has class reminders,
  homework with attachments, a "time left" timer and phone calendar sync.
  Some of these need its paid version.
- Studo, used at more than 400 universities in Germany, adds grades with
  alerts, mail, canteen menus, job offers and chat.
- The UPB app in Paderborn (a different university with the same
  initials) has grades, library reminders, a campus map, the canteen and
  campus radio.
- In the Ex Libris "Digital lives" survey (2020, six institutions), more
  than half of students named a university app among the most important
  digital services, and the course timetable ranked among the top uses.

Most of what those apps add beyond the timetable comes from systems we do
not have (grades, mail, library, canteen) or would need moderation (chat).
That leaves a short list.

## Recommended

In the order we suggest building them. "Review" says whether the change
touches the data model, the sync format or the design tokens, which need
the maintainer's review (`AGENTS.md`, section 6).

| # | Feature | What the student gets | Where it lives | Data needed | Review | Size |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | Change alerts | A notification when one of their own classes changes: "Marketing, joi: sala e acum BN 024". | A new notification channel, "Schimbări în orarul tău", that can be muted on its own. | None new. The app already works out the changes after each sync (`schedule/ChangeNotes.kt`). | Sync format, for the push that starts the sync | Small |
| 2 | Class reminders | Optional, off by default: a notification 10, 15 or 30 minutes before each class, with the room. | Setări, Orar, one row. | None. It reads the offline copy, like the widget. | No | Small |
| 3 | Exam schedule | The exams and colloquia of the session for their group or subjects: date, time, room. | The timetable during an exam session (shown today as an empty break) and the subject page. | New: an exam slot (subject, date, start and end, room, audience, kind). Entered or imported on the dashboard. | Data model and sync | Large |
| 4 | One-off cancellations and moves | A class cancelled or moved for one date shows on that date: "Nu se ține azi", "Mutat joi, 10:00". | The timetable, with the same yellow as the change notes. | New: an exception on an activity for one date. | Data model and sync | Medium |
| 5 | The year at a glance | The semester's weeks, breaks and exam sessions on one page, with odd and even weeks. | Opens from the week ticket in the top bar. | None. The semester is already synced. | No | Small |

### 1. Change alerts

Today a student learns about a changed room only when they open the app
and see the yellow tag. The tag exists to answer "what changed", and the
notification only delivers it sooner. The app builds it from the change
notes after a sync, so it names only the student's own classes and needs
no list of students on the server.

The part that needs the review: the sync after a new timetable happens
only when the app opens, after a push, or every 6 hours. For the alert to
come within minutes, publishing a timetable on the dashboard should send
a push with no text that only starts a sync. The model and the change
notes stay as they are.

Limits: a change made and undone before the phone syncs gives no alert.
The first sync, a new semester and a change of group make no notes today,
so they would give no alert either, which is right.

### 2. Class reminders

Every planner app we looked at has it. It costs a row in the settings and
code that already exists in another form: the widget already wakes at the
start and end of each class (`WidgetWorker`). Android 14 and newer no
longer grant exact alarms to apps like ours by default, so the reminder
uses an inexact alarm (`setAndAllowWhileIdle`). While the phone is in
Doze, Android holds those until its next maintenance window and fires
them at most about once every 9 minutes per app, so a reminder can come
several minutes late. That is why the shortest choice is 10 minutes, not
5. It still needs no permission prompt.

Off by default, because a student who did not ask for it gets six
notifications on a long day.

### 3. Exam schedule

The largest gap. The app has nothing to show during the session, which is
when students are most anxious about where to be. The semester already
holds the sessions as breaks, so the place for the exams exists.

What we need from FAIMA before we design it: how the exam schedule is
published today (one sheet per programme? per group?), whether retakes
(restanțe) use the same format, and who enters it. If it comes as a
sheet like the timetable, the import wizard can read it; otherwise staff
enter it on the dashboard.

### 4. One-off cancellations and moves

Today a professor who cancels one class is an announcement to every
student, which the rule "announcements go to every student" makes noisy.
An exception on one date of one activity reaches only the groups that
attend it, on the date it applies, and change alerts (1) would carry it.
The staff side is one more action on the week grid editor: "Anulează doar
pe 17 decembrie".

### 5. The year at a glance

Students ask "is week 8 odd?" and "when does the session start?", and the
semester the app syncs already answers both. A page with the weeks listed,
the breaks named and today's week marked costs one screen and no data.

## Possible later

Worth doing once the list above is done, or when FAIMA asks:

- A room page: what is in BN 030 today and this week, opened by tapping a
  room. The data is there. A "free rooms now" list is tempting, but the
  rooms are shared with other faculties whose classes we do not have, so
  the app would call a room free when it is not. Only with FAIMA's word
  that the rooms are theirs alone.
- Another group's week, read only, without changing your own group. For
  checking a friend's group or the one you are moving to. The subject page
  already covers the most common case, recovering a lab.
- Adding the timetable to the phone's calendar. A one-time export goes
  stale the first time the faculty changes the timetable, and a feed the
  phone subscribes to needs a secret address per student on the server.
  Both are more work than they seem, and the widget already puts the next
  class on the home screen.
- A short note on a class ("bring the lab report"), kept on the phone only.
  Smart Timetable's homework, without attachments. It crowds the class
  sheet a little, so only if students ask.
- Lock screen and watch: Android's lock screen widgets and Wear OS,
  iOS Live Activities for the class on now. After the iOS app syncs.

## Left out, and why

- Grades, attendance and check-in: the brief says the app is not a system
  for either.
- Chat, comments and following friends: they need moderation and hold
  personal data that the privacy note promises we do not keep.
- Canteen, buses, library, jobs: no source the server could read, and each
  would be an outside service.
- Booking office hours: a process the professors would have to agree to
  and keep up. The professor page already shows the hours and the email.
- Announcements by group or year: ruled out in `AGENTS.md`. One-off
  cancellations (4) cover the case that usually asks for it.
- Analytics, crash reporting, assistants: outside services, and the
  privacy note says the app sends none.

## Questions for FAIMA

1. How is the exam schedule published, and would staff enter it in the
   dashboard?
2. When a professor cancels one class, how do students learn about it
   today?
3. Are the rooms in the timetable used by other faculties too?
4. Would they want students to get a notification when their timetable
   changes, or only when an announcement says so?

## Sources

- Smart Timetable on the App Store,
  https://apps.apple.com/app/id1278473923, and its site as archived in
  August 2022,
  https://web.archive.org/web/20220822064234/https://smart-timetable.app
- Studo on the App Store, https://apps.apple.com/app/id1095630119
- UPB-App, Paderborn University,
  https://uninow.com/partneruniversity/paderborn-university/upb-app
- Ex Libris, "Understanding the digital lives of university students",
  2020 edition,
  https://knowledge.exlibrisgroup.com/@api/deki/files/86180/Understanding_the_Digital_Lives_of_University_Students_2020.pdf?revision=3
