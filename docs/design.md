# Design

The look of the apps and the dashboard. The tokens here are the source for
the Compose theme, the SwiftUI theme and the dashboard's CSS; change them
here first.

## Direction

FAIMA's own identity is monochrome: a black laurel seal and a near-black
website (`#292929`) with small red and yellow accents. Multimedia
Entertainment Hub works the same way: black and `rgb(20 20 20)` surfaces, the
maple red `#d92a21` and the two blues of the MEH mark. The app keeps that:
neutral surfaces, ink-coloured text, and colour only where it carries
information (the current time, the subject, a change, something to tap).
Two of FAIMA's own colours are used on purpose: its near-black `#292929`
is the text colour in the light theme, and its yellow `#F5C753` marks
changes to the timetable. The public page goes further and also uses
FAIMA's red `#ED5B52` and lilac `#CED4F8` and a laurel drawn after the
seal's (see "Public page"); the app and the dashboard do not. The colours
are the ones faima.upb.ro declares in its stylesheet (`--color-primary`,
`--color-secondary`, `--color-accent1`, `--color-accent2`), read on 12
December 2026.

Things we do not do: gradients (except the event page's fade into the
background), glows, glass effects, emoji, oversized
greeting headlines, stat tiles that repeat what the timetable already
shows, cards inside cards, and illustrations as filler.

## Colour

| Token | Light | Dark | Use |
| --- | --- | --- | --- |
| `background` | `#FAFAF9` | `#0A0A0A` | Behind everything |
| `surface` | `#FFFFFF` | `#141414` | Sheets, list rows, timetable blocks |
| `surfaceAlt` | `#F2F2F0` | `#1E1E1E` | Grouped sections, the week grid |
| `border` | `#E3E3E0` | `#2A2A2A` | Hairlines, 1 px |
| `text` | `#292929` | `#EDEDED` | Body text (FAIMA's near-black) |
| `textMuted` | `#5C5C5A` | `#9A9A9A` | Secondary text |
| `primary` | `#1D6FA5` | `#2EBFF6` | Links, selected tab, buttons |
| `onPrimary` | `#FFFFFF` | `#0A0A0A` | Text on `primary` |
| `now` | `#D92A21` | `#F0564C` | The current-time line, "live" status, unread marks |
| `change` | `#F5C753` | `#F5C753` | Background of change notices, such as a moved room (text `#292929`, 9.1:1) |
| `error` | `#D92A21` | `#F0564C` | Errors and refused picks |

`primary` is a darker step of the MEH blue `#2689ca`, which only reaches
3.8:1 on white. Measured contrast (WCAG formula): `text` on `background`
13.9:1 (light) and 15.7:1 (dark), `textMuted` 6.4:1 (light) and 6.6:1 (dark), `primary` 5.4:1 on
white and 8.7:1 on `#141414`, `now` 4.9:1 on white and 5.4:1 on `#141414`.

### Subject colours

Each subject gets one of eight muted colours, assigned in a fixed order
and changeable by the student, as in Smart Timetable. It appears as a 4 px
bar on the left of a timetable block and a tint behind it (12% light, 20%
dark), never as a full fill.

`#4C6A92` slate blue, `#2F7F7A` teal, `#6F7F2F` olive, `#B07A1F` ochre,
`#A84B3A` brick, `#7A4C7F` plum, `#4B4F9E` indigo, `#3F7A4F` moss.

### Activity types

Shown as a short text label, not a colour: Curs, Seminar, Laborator,
Proiect (Course, Seminar, Lab, Project in English).

## Type

Libre Franklin (SIL Open Font License, bundled with the apps), the MEH
typeface. Times use tabular figures so columns of hours line up.

| Style | Size / line | Weight |
| --- | --- | --- |
| Title | 22 / 28 | 600 |
| Heading | 17 / 22 | 600 |
| Body | 15 / 21 | 400 |
| Label | 13 / 18 | 500 |
| Caption | 12 / 16 | 400 |
| Time (timetable) | 13 / 16 | 600, tabular |

Sentence case everywhere, including buttons and tabs.

## Shape and space

- 4 px grid. Screen gutters 16 px on phones, 24 px on tablets.
- Corner radius 8 px for blocks and sheets, 6 px for buttons and inputs.
- Separation by hairline borders and spacing. Shadows only on sheets and
  menus that float over content.
- Touch targets at least 48 x 48 dp (Android) and 44 x 44 pt (iOS).
- Event cards: all the same size, the picture full width on top cut to
  16:9 from the centre, clipped by the card's 8 px corners, on `surfaceAlt`
  while it loads; under it the title in Title and one Caption line in
  `textMuted`, one line each. No text over the picture on a card. Past
  events at 70 % opacity.
- The event page is the one place a picture goes behind content: it fills
  the top (1:1 to 3:4), stays clear for its upper half and fades to the
  `background` colour at its foot, where the title starts. This is a fade
  into the page, not a decorative gradient; it works the same in both
  themes.

## Motion

Short and functional: 150 ms for state changes, 250 ms for sheets and
screen changes, standard platform easing. Nothing animates on its own while
the student is not touching the screen, apart from the current-time line.

## Logos

- The FAIMA seal appears on the sign-in screen (168 dp wide, 112 dp while
  creating an account) and on the About screen (72 dp). In the dark theme it
  is shown in white. It is never recoloured, stretched, cropped or placed on
  a subject colour.
- The Multimedia Entertainment Hub mark appears next to the copyright on
  the About screen (34 dp, with the site and support links) and, smaller and
  without links, in the sign-in footer (20 dp).
- The public page (`/`) shows the seal in its top bar (black) and ends on
  FAIMA's near-black (`#292929`) with the white seal, the faculty's and the university's names
  and the Multimedia Entertainment Hub mark beside "Dezvoltată de".
- The launcher icon is the white seal on `#292929`, 60 dp wide inside the
  108 dp adaptive icon, so launchers that cut a circle keep the lettering.
  The same image is the monochrome (themed) icon.
- The iOS icon is the same seal, 780 of 1024 px wide: iOS rounds the corners
  and cuts no circle. It is scaled up from the 512 px file, so it is one
  of the things to redraw once we have the vector version.
- The laurel wreath on the public page is our own drawing after
  the seal's wreath (generated leaf by leaf, not traced), so the seal itself
  is never cut apart.
- Files are in `design/brand/`: `faima-seal.png` (250 x 191, black) and
  `faima-seal-white.png` (512 x 505, cut from the 1267 px white logo on
  faima.upb.ro, without the faculty name under the seal). We still need a
  vector version from FAIMA before the first store release.

## Icons

Material Symbols (outlined, weight 400) on Android and in the dashboard, SF
Symbols on iOS. No custom illustrations.

## Dashboard

The dashboard uses the same tokens, with Libre Franklin served by the server
itself. Its layout was chosen on 10 November 2026 from three drawn options
(the one called "Evoluție": the existing tokens made consistent, no new
brand colours):

- A page frame on every page: the ink sidebar (`#292929`, `#141414` in the
  dark theme) with the sections grouped under Orar, Comunicare and Conturi
  (group names in sentence case over a hairline), each with a stroke icon,
  and a count of open problem reports; a top bar
  with the teaching week as the app shows it ("7 · Săptămâna impară"), the
  current semester and the theme switch.
- One table component (`tableCard` in `admin/Components.kt`): a filter bar,
  sentence-case headers over a hairline, row hover, and a footer with "11-20 din 243",
  10, 25 or 50 rows per page and the page links. Every list with more than
  a handful of rows uses it; the paging happens in the database where the
  list comes from there.
- Empty tables say what is missing and what to do, never just "nimic", in
  one left-aligned row where the rows would be.
- The overview is a page of lists, not of cards: each part is a heading
  over a 2 px rule in the text colour, then rows divided by hairlines. On
  top, the teaching week's number at 72 px with a ruler of the semester's
  weeks (past ones grey, this one in `now`) beside "De făcut"; under them
  today's classes, the open problem reports and the log on the left, the
  coming events and the security facts on the right. Under 1100 px it is
  one column.
- One week grid (`weekGrid` in `admin/WeekGrid.kt`) wherever the dashboard
  shows a week: Gestionare orar's "Săptămână" view and the group, room and
  professor pages. An hour axis from 08:00 to 20:00 (stretched when a class
  falls outside), a column per weekday, each class a block placed by its
  times with the 4 px subject bar and tint, its type as text, room, time
  and an "Impară" or "Pară" mark. Overlapping classes share the day in
  sub-columns. Subject colours go by the subjects' ids in sorted order, so
  a subject keeps its colour between pages. Office hours are neutral
  blocks. Toate / Impare / Pare are links that fade the other weeks'
  classes. On a phone the grid scrolls sideways inside its card.
- A flow of several steps (the timetable import) shows a stepper on top:
  numbered steps, the done ones with a green check and a link back, the
  current one underlined in the primary colour. Changes are tagged
  "Adăugată" (green outline), "Modificată" (yellow), "Eliminată" (red
  dashed) and "Eroare" (red); a changed value shows the old one struck
  through and the new one on yellow, as on the app's "Modificat" cards.
- Dark theme from the dark column of the colour table. It follows the
  system until the admin picks one with the switch; the choice is a cookie,
  so the server renders the right theme and nothing flashes.
- Motion: 150 ms for hover and focus, 180 ms for a page's content rising
  into place. `prefers-reduced-motion` turns all of it off.
- JavaScript is optional: `admin/static/admin.js` adds the theme switch,
  applies the rows-per-page choice as soon as it changes and keeps the
  phone preview on the compose pages in step with the form (the Markdown
  body through `POST /admin/preview/markdown`, about 300 ms after the last
  key; a chosen picture at once, from the file on the computer). Without it
  every page still works through plain links and forms.
- The compose pages for announcements and events put the form on the left
  and a 320 px phone on the right (under the form on narrow screens). The
  phone uses the app's own tokens in either theme, whatever the
  dashboard's theme, and its Card / Pagină and Luminos / Întunecat
  switches are radio buttons read by CSS. Collapsible sections let staff
  attach galleries, custom buttons, polls and forms, with matching blocks
  shown in the live phone preview.
- On tablet widths (>= 600 dp) in the Android app, navigation moves to a
  left rail beside a 1 dp hairline divider, Timetable expands up to 1200 dp,
  and list tabs use two-column master-detail while sign-in and profile stay
  centered within 600 dp.

## Public page

The page at `/` uses the same tokens, always in the light theme, with more
of FAIMA's identity than the app has. It was laid out again on 12 December
2026 so that the app's own screens and type carry it, without cards, icon
tiles or numbered steps:

- A top bar with the seal, links to the sections, the RO / EN switch and
  "Descarcă".
- The hero is split. On the left: the teaching week as a ribbon in FAIMA's
  yellow with its tail cut in a V, the week number on ink
  ("7 · Săptămâna impară · 9 - 13 noiembrie"), the headline at 56 px (44 px
  under 1100 px, 36 px under 520 px), the lead, the store buttons and three
  short facts, one per line. On the right: a block in FAIMA's near-black
  (`#292929`) that runs to the edge of the window, with its lower left
  corner cut at 45 degrees as on the Multimedia Entertainment Hub mark.
  Behind the phones, a laurel wreath open at the top, as on the seal, in
  FAIMA's lilac at 30 % (`site/laurel.svg`, used as a CSS mask so the
  colour stays in the styles).
- Two phones stand on that block: a larger one (62 % of the pair's width)
  and a smaller one (45 %) in front of it, to the left and 15 % down. The
  frames are drawn in CSS; the screens are screenshots of the Android app
  (`site/app-<screen>-<lang>-light.webp`, 720 x 1616): a Tuesday with
  five classes, the week and the announcements, in Romanian or English as
  the page is, always the light theme.
- The screens change: each phone holds all three and fades to the next
  every 5 seconds over 1 second (the larger one day, week, announcements;
  the smaller one a step ahead, so the pair never shows a screen twice).
  With `prefers-reduced-motion` nothing fades and the pair stays on the day
  and the week.
- "Cum funcționează" on a band of FAIMA's lilac: running text at 21 px,
  four sentences that each open with the step in bold.
- "Ce face aplicația" on a `surface` band: the two things the app is for
  (the group's timetable, odd and even weeks) set larger on the left, the
  other seven as a list of terms and descriptions under a 2 px rule in
  FAIMA's red on the right.
- "Pentru secretariat", with the link to `/admin`, and the privacy note
  share the last row, 5 to 7; then the footer.

- It is always light (`color-scheme: light`), whatever the browser's
  theme: the dark column of the colour table is for the app and the
  dashboard only.
- The favicon, here and in the dashboard, is the white seal on `#292929`
  in a rounded square (`site/faima-icon.png`, 192 px), like the launcher
  icon.
- A store button without a link is a dashed outline with "în curând".
- Motion: 150 ms for hover and focus colour changes and the buttons' 1 px
  lift; the fade between screens; smooth scrolling to the sections only
  without `prefers-reduced-motion`, which also turns the transitions off.
- From 860 px down the page is one column, the phones come under the copy
  and the section links move to a second row of the top bar; from 520 px
  down the gutters are 16 px and the store buttons full width. Nothing
  scrolls sideways at 390 px.
- Everything comes from the server: Libre Franklin from
  `/admin/static`, the pictures from `/static`, no scripts.

To make the screenshots again: start the development server with a
timetable in which a group has four or five classes a day, sign in to the
debug app on the `Pixel_9` emulator, set the clock to a teaching day with
`adb shell cmd alarm set-time`, switch the status bar to demo mode, and for
each language (`cmd locale set-app-locales`), in the light theme, take
`adb exec-out screencap -p` of the day, the week and the announcements.
Resize to 720 px wide and save as WebP at quality 80.

## Platform behaviour

Each app follows its platform: Material 3 components and navigation on
Android, standard SwiftUI navigation and sheets on iOS. The tokens above
keep them recognisably the same app.

## Mockups

The approved screens are in [`design/mockups/`](../design/mockups/) as PNG
files, with their sources in `design/mockups/source/`. After changing a
source, regenerate the images:

```sh
cd tools/render-mockups && npm install && npx playwright install chromium
node render.mjs            # all screens
node render.mjs Main Week  # only these
```

The mockups use made-up names, rooms and announcements. Only the group code
format (`1541E`, half-groups A and B) and the building codes follow FAIMA's
real ones.
