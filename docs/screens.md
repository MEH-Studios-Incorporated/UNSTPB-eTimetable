# Screens

What the apps show, screen by screen, derived from [brief.md](brief.md).
FAIMA's web prototype was only a loose picture of the idea; where this list
differs from it, this list is right.

## Navigation

A bottom bar with five tabs: Timetable, Subjects, Professors,
Announcements, Events (in English the Announcements tab says "News", the
only label that fits). The profile opens from the top bar on every tab.
Tapping a subject, room or professor anywhere opens its page.

The apps run in portrait on phones. On screens at least 600 dp wide
(tablets, unfolded foldables), Android switches from the bottom bar to a
left navigation rail, expands Timetable up to 1200 dp centred, shows
two-column master-detail layouts on Subjects, Professors, Announcements and
Events, and keeps sign-in, onboarding, notification prompt and profile at
most 600 dp wide, centred. iOS keeps the whole app at most 600 points
wide, so an iPad shows the phone's layout, centred.

## First start

1. Sign in with email and password, or create an account with first name,
   last name, email, phone number and the password typed twice. A "remember
   me" box keeps the session; without it the session ends when the app is
   closed. Each password field has its own show or hide control, so the
   confirmation can be checked without exposing both fields. The button
   is always tappable; with fields still empty it names them ("Completează:
   Telefon, Parolă") and outlines them in red. The FAIMA seal
   sits above the form; the footer is a small Multimedia Entertainment Hub
   credit (mark and copyright, no links; those are on the About page). A RO /
   EN switch in the top corner changes the language before signing in.
2. A forgotten password is reset by email when the server has email
   configured, otherwise by an admin from the dashboard.
3. Enrollment: national or Erasmus.
4. National: programme, year, group, half-group if the group has halves.
   The programmes at FAIMA today are IMA, BEM, IEDEEE, IEICM and IBM; the
   chips show their full names. With one programme it is already chosen.
5. Erasmus: search subjects across all programmes and years and add them,
   then pick a course and a lab slot for each one. A slot that overlaps one
   already picked is refused, naming the clash.
6. Notifications: ask for permission, explaining that announcements arrive
   this way.

Every choice can be changed later from the profile. Nothing is checked.

## Timetable

- Three layouts, chosen in the profile (Orar, Aspect); each has a day and
  a week view, and the profile also sets which of the two opens first:
  - Timeline (default): the day on an hour scale with a line at the
    current time; the week as columns of hours, Monday to Friday, Saturday
    only when it has something.
  - List: a card per class with the breaks between them written out
    ("Pauză · 4 h"); the week as an agenda, day by day, free days marked.
  - Table: one dense line per class (time, type letter, name, room); the
    week as a table of starting times by days, like the faculty's sheet.
- Above today's day view, the class on now: "Acum, până la 12:00", the
  subject, type, room and professor, and on the right the time left ("1 h
  36 rămase", "36 min rămase"), which changes once a minute. The next class
  follows on one line under it ("Urmează Informatică aplicată · EC 004",
  its time on the right). Between classes the card shows only the next one,
  with how long until it starts.
- Changes to the student's own classes are marked in the `change` yellow
  for 7 days, or until the class has met once since the change, whichever
  comes first:
  - a class card in the day view, the agenda and the card above today get
    a tag: "Sală schimbată, era BN 024", "Oră schimbată, era 10:00 -
    12:00", "Zi schimbată, era luni, 10:00", "Săptămâni schimbate, erau
    săptămâni impare", "Profesor schimbat, era Conf. dr. I. Marinescu",
    "Nou în orarul tău", and "Sală stabilită" or "Profesor stabilit" when
    the timetable named none before; with several changes, "Schimbat:
    sala, ora";
  - where there is no room for a tag (the week grid, the week table, the
    dense rows, an hour long block on the timeline) a yellow dot that reads
    out the same text;
  - a class taken out of the timetable shows as a yellow line on the days
    it would have met ("Scos din orarul tău: Marketing, Proiect, 16:00 -
    18:00");
  - the class sheet lists every change in full.
  The first sync, a new semester and a change of group make no notes; only
  a new timetable from the faculty does.
- Pull down on the day or week view to sync.
- The header shows the date range, the teaching week number and whether it
  is odd or even. Breaks are labelled as such instead of an empty week.
- The top bar always shows the current teaching week as a small ticket:
  the number in a solid block, "Săptămâna impară" beside it; "Vacanță"
  during a break. On Saturday and Sunday it shows the coming week.
- In the week view the arrows to the previous and next week sit next to
  the dates.
- A class card shows as much as its height allows: two hours or more get
  type, name on two lines, time, room and professor; an hour gets the name
  and one line with time, type and room.
- Swipe between days or weeks; a "today" control jumps back.
- Tapping an activity opens a sheet: subject, type, time, room and building
  (with a map link), who runs it, which weeks it runs, which groups attend.
  A course names its professor; a seminar, lab or project names its
  assistant and, below, the professor of the subject's course for the same
  series. When the timetable names nobody the sheet says so. Every name
  opens that professor's page.
- The class sheet has "Report a timetable problem". The form identifies
  the selected class and asks what is wrong and what should change, with a
  10 to 2,000 character description. It confirms only after the server
  accepts the report. A failed request keeps the text for retry; reports
  are not queued offline. Duplicate and hourly-limit messages explain why
  the report could not be sent. The timetable remains usable offline.

## Subjects

- A searchable list of all subjects, filtered by default to the student's
  programme and year, with a switch to see all.
- The subject page lists every activity grouped by type (course, seminar,
  lab, project): day, time, weeks, room, professor, groups.
- "Fits my timetable" filters the list to slots that do not overlap
  anything the student already has. This is how a national student finds a
  lab to recover or another group's lab to attend.
- A national student can add a slot to their own timetable, once (a single
  date) or for the rest of the semester. An Erasmus student adds and
  removes their picks here. Overlaps are refused in both cases.
- Once another weekly slot of the same kind is in the timetable, the
  group's own slot can be removed too ("Scoate"); it then reads "Grupa ta,
  scoasă" with "Adaugă înapoi". One weekly slot of each kind always stays:
  the last one has no "Scoate" and says "Ultima rămasă". A single visit can
  always be removed.

## Professors

Android has a Professors tab. Search matches a professor's name without
diacritics, email or subject name. A switch shows only people scheduled
to teach or hold office hours now. Each result opens the professor's page.
The current or next activity includes the room and available building
address. The page also shows the office, email and missing-contact labels.
Locations are inferred from the timetable, not tracked from the professor.

- A searchable list with each professor's current status in one line:
  teaching (subject, room, until when), office hours (room, until when),
  next activity today, or, with nothing more today, their next slot in the
  coming two weeks ("Liber acum. Următoarea dată: luni 14 dec., la 08:00").
- The professor page: status, the week's schedule (the coming week on a
  weekend), office hours, office, email.

## Announcements

Android can search titles, text and authors, show only unread items and
mark all downloaded announcements as read. A title or body edit marks the
item unread again; changing its pin alone does not.

- Previews, pinned ones on top under "Fixate", then newest first under a
  heading per day ("Azi", "Ieri", "Luni, 9 noiembrie"), unread ones marked:
  title, two lines of text, date and author. Pull down to sync.
- The Announcements tab shows the number of unread announcements on its
  icon (up to "99+").
- Tapping one opens it in full, with its Markdown (paragraphs, lists, bold,
  italic, links) formatted, and marks it read. Announcements can also carry
  an image gallery (swipeable with a full-screen viewer), custom action
  buttons, an anonymous poll (students can change their vote while open;
  students see the totals only when staff turn that on), and a one-time form
  whose draft answers save automatically on the phone.
- A push notification opens the announcement directly. Reading an
  announcement in the app removes its notification; signing out removes
  all of them.
- While the app is open, a new announcement shows as a slim bar above the
  tab bar instead of a notification: "Anunț nou" and the title. Tapping it
  opens the announcement; it hides itself after 6 seconds. When another
  arrives while it shows, it is replaced by "Anunțuri noi, 2 anunțuri de
  citit", which opens the announcements tab. The bar appears and goes
  without animation. If the announcement is not on the phone yet, the
  announcements tab shows until the sync brings it.

## Events

- Under the title, how many events are coming and when the app last
  synced: "2 urmează · actualizat azi la 10:20" ("ieri la", or the date).
- Cards, the coming events first, all the same size: the picture cut to
  16:9 on top, the title under it on one line, then one line with the day,
  the time and the place ("Joi, 19 noiembrie, 10:00 - 14:00 · Aula BN").
  Until the picture loads, the card keeps its size on a plain surface; the
  picture fades in over 150 ms.
- Below them, "Trecute (3)", folded: tapping it shows the events that ended
  in the last 60 days, the latest first, slightly dimmed.
- Pull down to sync.
- Tapping a card opens the event: the picture fills the top of the page
  (square for a photo, up to 3:4 for a poster) and fades into the
  background, where the title starts; the back button floats over it. Then
  the day and time, the place, the description with Markdown, an optional
  extra image gallery, custom action buttons (or legacy "Deschide linkul"),
  and optional poll and one-time form.
- A notification for a new event opens it; it has its own channel,
  "Evenimentele facultății". Events have no read state and no badge.

Lists animate their items into place in 150 ms when they change (an
announcement arrives, the past events unfold). With the phone's animations
turned off (animator duration scale 0, "Remove animations" in the
accessibility settings) these animations, the picture fade and the
pull-to-refresh indicator's movement are skipped; the indicator only
appears for a sync the student pulled for.

## Profile and settings

The profile is a menu, like the phone's own settings: a header with the
student's initials, name, email and phone, then grouped rows that show
their current value and open the next step:

- Grupa și orarul: change group or subjects (shows the group, or the number
  of Erasmus picks), update now (with the time of the last update, or that
  a change waits to be sent).
- Aplicația: Setări and Despre aplicație, each its own page.
- Sign out and Delete account, in red, in their own group. Delete account
  opens a sheet that says what is deleted and that it cannot be undone,
  with Anulează and a red "Șterge contul". It works online only; while the
  server is asked, the sheet cannot be closed. Once the server confirms,
  the phone signs out as for Sign out. An ended session asks the student
  to sign in again first.

Setări has two groups. General: language (same as the phone, Română or
English; on Android 13 and newer this is the same setting as the phone's
per-app language) and theme (same as the phone, light, dark). Orar: the
layout and the view it opens on. Each row opens a sheet with the options
and a short line about each. Despre aplicație has the FAIMA seal, the
version, the privacy note, the FAIMA site and the Multimedia Entertainment
Hub credit.

Pages opened over a tab (profile, a professor, a subject, an announcement,
changing the group) have the same top bar: a round back button and the
page's name, which stay in place while the page scrolls.

Changing the language fades the screen out and back in, since the app is
drawn again in the new language.

## About and legal

Opened from the profile. It shows the FAIMA seal and the app version (the
last sync is on the profile itself, under "Sincronizează acum"), then:

- Privacy policy: what the server keeps (email, password hash, name, phone
  number, enrollment, group or picked slots, language, the phone's push
  token while signed in) and what it does not (location, contacts,
  analytics or tracking), how to delete the account. New announcements
  reach the phone through Google's Firebase Cloud Messaging, which carries
  the title and the first lines of the text. Timetable reports and their
  class details are visible to the staff managing the timetable and are
  deleted with the account, along with poll votes and form responses.
- Terms of use: the timetable is for information; the faculty's official
  announcements prevail.
- Report a problem: opens an email to support@mehstudios.net with the app
  version, the version of Android or iOS and the phone's model filled in.
- Open source licenses: a page listing every library with its version and
  license, from the list the AboutLibraries Gradle plugin writes at build
  time, plus Libre Franklin (SIL Open Font License). Tapping one opens the
  full text for Apache 2.0 and the OFL, which ship with the app in
  `assets/licenses/`, and the license's page for the others. On iOS the list is in
  `AboutView.swift`, because the plugin sees only Android's libraries: a
  new library in `shared/` has to be added there by hand.
- FAIMA's website.

Then the MEH mark next to "Multimedia Entertainment Hub LLC" and "© 2026.
All rights reserved.", links to https://mehstudios.net/ and to
support@mehstudios.net, and a line saying the app was commissioned by
FAIMA, UNSTPB, and that the FAIMA and UNSTPB names and logos belong to the
university.

## Offline

After the first sync every screen works without a connection. A thin bar
under the status bar says "Fără internet. Datele sunt din <date and time>" while
there is no connection, with the weekday in lower case as it is
mid-sentence; nothing else changes. When the phone is online but the last
sync could not reach the server (the server is down, or answers with an
error), the same bar says "Serverul nu răspunde. Datele sunt din <date and
time>" until a sync works. When only some parts of the sync failed, it
names them: "Nu s-au actualizat: anunțurile. Trage în jos pentru a
încerca din nou." (the parts are the timetable, the announcements, the
events and the profile).

When the server needs a newer app (its `minAppVersion`), a red bar above
everything says this version no longer works with the server, with an
"Actualizează" button that opens the server's public page and its download
links. It stays until the app is updated; the timetable on the phone still
shows.

## Widgets

One widget, "Orarul tău" ("Your timetable"), that changes its layout with
the size it is given on the home screen (design/mockups/Widgets.png):

| Size | Shows |
| --- | --- |
| Small (2 x 2) | The class happening now ("Acum, până la 14:00") or the next one ("În 25 min", "Azi", "Mâine", or a day and its date, "Joi, 17 dec."): time, subject, type and room |
| Medium (4 x 2) | The date and the teaching week, then the rest of today, one line per class with its room; once today is over, the next day with classes |
| Large (4 x 4) | Today's remaining classes in full, then the next day with classes |

It reads the app's offline copy, so it works without the app open and
without signal, and uses the phone's light or dark theme. It is redrawn
after every update of the app's data, every 5 minutes while a class starts
within the hour, otherwise at the next class's start or end and at least
hourly. Tapping it opens the app.

## Public page (web, part of the server)

At `/`, in Romanian, or in English through the switch (`?lang=en`): a
top bar with links to the sections, the language switch and "Descarcă";
today's teaching week from the current semester as the app's ticket ("7 ·
Săptămâna impară · 9 - 13 noiembrie", the break and its days during one,
the coming week on Saturday and Sunday, nothing without a current
semester); the download buttons from `ETT_ANDROID_URL` and `ETT_IOS_URL`
("în curând" while one is not set); two phones, a larger one and a smaller
one in front of it, with screenshots of the app's day, week and
announcements that change every 5 seconds, in the page's language, on a
near-black block with a laurel wreath after FAIMA's seal; the page is always
light and uses FAIMA's red, lilac and yellow; "Cum funcționează" as four sentences;
"Ce face aplicația" as the two main uses and a list of the rest;
"Pentru secretariat" with the way to the dashboard next to the privacy note
from the app; and a footer with the faculty and the university, "Dezvoltată de
Multimedia Entertainment Hub LLC", the copyright, privacy, support, "Șterge
contul" and the other language.

At `/sterge-contul` (also `?lang=en`), linked from the privacy note and the
footer: deleting an account without the app, the address the Google Play
listing gives for it. It says what is deleted, that the app does it from
the profile, and asks for the account's email and password. A wrong pair
deletes nothing and says so; the right one deletes the account as the app
does, and phones signed in to it sign out at their next sync. The sign-in
rate limit applies (10 a minute per address).

## Admin dashboard (web, part of the server)

The Gestionare orar section searches subject names, professors, rooms and
groups across the current semester. It can filter by day or show classes
without a room or professor. Staff select up to 200 activities, then choose
a new room, a new professor, a shift of the times in minutes, or any mix of
the three, and preview before confirming.
The preview lists the resulting slots and any new booking conflicts.
Moves across midnight are refused. A changed semester revision requires
staff to reload instead of overwriting another editor's work.
Its "Săptămână" tab shows the week of one group, half-group, room or
professor on an hour grid. Clicking a class opens a panel beside the grid
(`?activity=<id>`, rendered by the server) with its clashes and the
activity form; a save returns to the same view with the class selected.

A dark sidebar with the sections, each page with a title, a context line and
its main actions on the right: an overview (the current week, the coming one on Saturday and Sunday, counts, a list of
what still needs doing), semesters with their calendar, CSV export and a
four-step import (upload, columns matched by name with a select per column
and the first rows, a preview of the classes added, changed and removed
with the old value struck through and the file's errors inline, then a
confirmation with "Am verificat diferențele"), groups by series and each
group's week on an hour grid; subjects (search, filters,
rename, every activity, one professor for all of a subject's labs or
seminars); single activities (add, edit, delete, with the importer's rules
for days, times and weeks; a new room adds itself); professors (contact,
office, office hours one per line, their week); rooms by building
(building names and addresses, each room's week); announcements (a paged table
to edit, pin and delete, and a page to write one); events (a paged table
of the coming and past ones with a small picture, and a page to write one
with the picture, day, start and optional end, place, description and
link, "Trimite notificare" ticked for a new event; the picture is kept as
soon as it is sent, so a preview or a mistake in the form does not ask for
it again). Writing an announcement or an event shows a phone beside the
form, drawn as the app draws it: the list item or card, and the opened
page (for an event, the picture fading into the page under the title), in
the light or dark theme. It follows the form as the person types; without
JavaScript, "Previzualizează" draws it on the server;
student accounts (administrators only: search,
a new password that signs them out, delete); admin accounts; API tokens
(administrators only: create with a name, scope and optional expiry, the
token shown once, last use, revoke).

Timetable reports have a sidebar entry and an open count on the overview.
The list separates open reports from closed ones. A report shows the
student's name and email, description, original class details, submission
time and status.
"Edit class" opens the activity's existing editor when the class still
exists. Staff save any correction there, then return to the report and
mark it fixed. "Dismiss" closes a report without changing the timetable.
Closed reports remain available as history until the student deletes the
account. Both administrators and editors can handle reports.
