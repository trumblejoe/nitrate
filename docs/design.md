# Design: how Nitrate looks

One set of rules for every app (TV, phone and tablet, iPhone and iPad, Windows), so a page drawn on one
looks like the same page on the others. Feature docs say how each screen is built; this page says how it
should look and why. A new screen, or a screen being reworked, follows it; where an existing screen
doesn't yet, it moves over as it's touched (`docs/backlog.md`).

The details looks (`docs/features/browsing.md` "Details looks") are where these rules started and are the
reference for them; the design canvas the owner chose from showed the three ideas below as "C".

## 1. The artwork comes first

The title's artwork is the page. Words and controls sit along one edge of it, on a shade that is dark only
where they are; the rest of the picture stays clear.

- Shade the artwork where the words sit (the bottom, and a little more on the side the title is on), never
  as a flat veil over the whole picture.
- No frame or poster is needed when the artwork fills the screen (Full screen); a poster is one look among
  others, not the default way to show a title.
- Never blur a picture when a safe one exists. An unwatched episode shows its show's artwork, which gives
  nothing away, rather than its own still blurred (`safeArtUrl`). Blur is the last resort, for a picture
  that has no safe alternative (a card's own still, a chapter frame).
- A page whose artwork fills the screen can open on the artwork alone (Artwork first, `IdleFade`): the title
  small in a corner with how to bring the rest in; the first press only fades the words and buttons in, and
  after a while with nothing pressed they fade out again. Never while a screen reader is on.

## 2. Read above, act below

A page has one order, top to bottom, and the same order on every app:

1. **What it is:** the title (its look's type). An episode's title is its own name ("Episode 4" while
   it's a spoiler), with one quiet line above it: the show and season, then the episodes either side
   ("The Night Reel · Season 2   ‹ S2:E3   S2:E5 ›"), never a second heading or a row of pills.
2. **The facts, on one line:** year, rating, length, genres, when it ends, and the ratings (unless the look
   draws rings), an episode's number first when its title is its name. Genres are facts, in the facts'
   colour, not links.
3. **The description:** two lines at most; OK (or a tap) opens the rest. Held back as a spoiler, it reads
   "Description hidden" with the crossed-out eye, a quiet link, and the same press shows it.
4. **Credits:** one quiet line ("Directed by …").
5. **Everything to do, together** under the words (`ButtonBar`): never buttons scattered between the
   paragraphs, and no slab or panel behind them: the buttons stand on their own.

Always in this order: Resume or Play, From start, Watched (or the group's mark), Favourite, More;
then, a little apart, what Play starts with (Audio, Subtitles, Version, Chat) and a show's finish time.
These take a line of their own under the buttons, starting where the words above do: beside the buttons they
ran out over the artwork. (Steady keeps them beside while they fit: its ground there is the page's own.)

Side panel (`LookSidePanel.kt`) is the one look with a slab: a solid panel down the left holds the words and the
buttons so that nothing at all sits over the artwork beside it. In it each part is as wide as the panel (Play with
its time left at the far end and its progress along its foot, the marks sharing one row, then a line each for
Audio, Subtitles, Version and Chat, the choice at the far end), choices open to its right, and the words give way
in a fixed order until every button is on the first screen (`SideFit`: a shorter description, a smaller title,
then the credits go to the foot of the page's rows).

Few layers, one heading. A page has one big heading (the title) and everything else is a step down from
it: never a second heading under the first (the episode's name is the title, not a line under the show's),
never a row of pills where a line of words will do. Every line of words, quiet links included, starts on
the same left edge as the title. Fewer, calmer lines beat more boxes: when a page feels busy, take a layer
away rather than restyling it.

The first screen holds whole things: what sits along its bottom edge is shown in full or starts below it,
never cut in half by the edge of the screen.

Sizes step down evenly on the TV: the title (52 sp in the serif), the description and Play's name (18), the
facts, credits and what Play starts with (16), the file's details (14); nothing smaller (`LookType`; Steady
keeps the sizes of its page of rows). The phone, tablet, iPhone and Windows step the same way: the description
and Play's name (16), the places, facts, credits and what Play starts with (14), the file's details (12)
(`LookPage.kt`'s `LookType`). Credits and history sit close together, and the buttons stand further from
the words than any two lines do from each other.

Text uses one colour in three strengths (the words, the facts, the quiet lines), not a new grey per line,
and never link colours for plain facts. Spacing groups things: a small gap within a group, a large one
between groups, never the same gap everywhere.

## 3. One button style

- Every button in a row is the same height (48 dp on the TV, Play and the round ones alike), 12 dp apart so the
  focused one grows without touching the next (8 on Steady), with its icon and its name inside it. Names never hang under a
  button, and a button never hides its name until focused.
- One bright button per page: the main action (Resume or Play). Everything else is dark glass
  (`ButtonGlass`), never see-through, so it reads over any artwork.
- Round, icon-only buttons only for what everyone knows by its mark: More, Watched, Favourite, Download,
  From start, Shuffle, Play on (the TV mark) and an episode's previous and next (the arrows, a
  pair after its title so the title keeps the left edge; one each side where the page is centred), on every look, Classic too (lit when on). Their names are still spoken, and whether they're on. Play
  in order keeps its name. A trailer is under More, never a button of its own.
- What the bright button starts says what it needs beside its name: the time left, or for a show when what it
  starts would end ("Play S2:E4 · Ends 8:32 PM"), never a line of its own under the buttons.
- A choice (Audio, Subtitles, Version, Chat) opens its choices beside itself (`AnchoredPanel`), not in a
  dialog in the middle of the screen. On a details page, what Play starts with is one quiet line under the
  buttons ("Audio English · 5.1   Subtitles Off": the name faint, the choice plain, glass only when focused),
  so the buttons stay the page's actions; elsewhere (downloads, the remote) each is a button showing its name
  over what's chosen.
- A form's settings (a watch group's schedule, a guided setup, a row's filter, a channel, Movie night, bulk edit) are quiet lines, never a row of chips showing
  every answer to every question: the setting's name, what's chosen at the far end with "›", only the focused
  line lit, its choices and what they mean opening beside it (TV `lists/SettingLines.kt`: `ChoiceLine`, `SettingLine`,
  `TicksLine` for several answers, `ClockLine`, `SwitchLine`, `StepLine`). Two answers that are all a dialog asks
  stay in view as ticked lines (`OptionLine`), and Movie night's people stay as chips: several are ticked every
  time. On the phone, iPhone and Windows the same lines (mobile-ui `SettingLines.kt`) open a sheet from the bottom.
  A page's filters that are changed while reading its results (Free up space, the images and playback overviews,
  the picture search): a long list, or one that grows with the server (libraries, providers, kinds of picture), is a
  line; a few short answers and on/off filters stay chips, one press each.
  So do tabs, colours and themes (chosen by eye), Customize and the player's More.
  The form's own buttons are one bright one and quiet ones beside it (`QuietButton`: words only until focused).
- Places and reveals are quiet links (`QuietLink`), not buttons: plain words, lined up with the text around
  them, taking the glass and a white edge only when focused (an episode's show, season and neighbours;
  "Description hidden"). Buttons are only for what the page does.
- Panels are drawn, not clipped, so a focused button can grow past their edge.

## Glass, colour and motion

- Panels, sheets and dialogs are dark glass (core `look/DarkGlass`), tinted with the title's colour
  where there is one (`LocalDialogTint`, TV's `LocalTint`).
- The title's colour can drench the page (Colour from the artwork); it tints, it never replaces the
  artwork.
- Motion is slow and optional: drifting artwork, fades. Nothing moves when effects are off or reduced
  motion is on (`TitleThemes.still`), and nothing that only moves carries information.
- Glows and soft edges are radial fades, not blurs (older TVs draw `Modifier.blur` as a hard box).

## Words

The words rules in `CLAUDE.md` (Conventions) apply everywhere: professional, complete English from the
strings files, Jellyfin's own terms, no emoji. On a page, say things with headings, marks and short labels
("Description hidden"), not explanations.

## Across the apps

The same page has the same parts in the same order on every app; only the input differs (D-pad focus on
TV, touch on the phone, pointer on Windows). TV is where a design is built first; the other apps follow
(`docs/backlog.md` lists what hasn't moved over yet). The phone's details page (shared by the tablet, iPhone,
iPad and Windows) follows it: the same order, one facts line, quiet links for places, Play bright and
every other action a pill with its name inside; so do its collection, playlist and season pages (the
details looks), More (grouped under headings), Sort & filter (parts and their choices) and Settings
(quiet headings and chevrons, dark-glass buttons).
