# Styles

## The idea

A style is a complete look: one choice (TV: Customize → Style; phone: the same) that sets the theme and every layout that goes
with it, so the pages look the way the theme was designed. Today a theme sets only colours, typefaces and
corners (core `look/AppTheme`); about a dozen separate layout settings decide the rest, and they win over the
theme. A style sets them together.

- TV: Customize → Style tries the style in focus on the page itself. The phone's does the same: a tap uses the style, shown on the page drawn small, with Undo. In first-run setup picking one shows it first: a small Home and a small film
  page drawn in it (show-views `look/StylePreview`, pictures only), with its name and what it's like. In the TV's first-run setup the
  picker (`StylePicker`) takes the screen (the styles down the left, the focused one previewed on the right; OK uses it, Back
  leaves unchanged); on the phone, tablet, iPhone and Windows they are a sheet, a tap uses one.
- Any setting a style sets can still be changed afterwards. Settings → Display then says how many; the changes are listed ("Changed since you picked Glass": each setting with what it is now, each with its own
  Undo), and "Back to Glass" undoes them all. On TV they are one line at the foot of Customize, "19 changes from Glass", however much is set up; it opens `StyleChangesPanel`: "Back to
  Glass…", then a line for each page (core `RowLooks.byPage`: "Every page" for the shared settings, Home, the
  libraries, the user's own pages) saying how much changed on it, "Its own layout · 8 rows". OK unfolds one into its
  changes, with "Undo all 9…" where there are several; that and Back to the style ask first. The phone's are the same, in Customize's sheet (`phone-ui.md` "Customize"). It counts and undoes only the settings it has
  (the TV's own layouts are set on the TV).
- Pages with a layout of their own (TV Customize, `DisplayPrefs.pageLooks`) and libraries with a view of their own
  keep them when a style is picked, and are listed among the changes ("Home has its own layout", "Movies has its own
  view", each with Undo); Back to the style clears them too. So are rows with a look of their own (`StyleChange.Row`,
  "Next up", Film strip, named by what's kept with the look; `DisplaySettingsStore.rowLooks`/`clearRowLooks`, on
  the TV) and one look used on every row (`StyleSetting.ROW_LOOK`, `DisplayPrefs.rowLook`; every app). On TV, picking a style names them (rows only counted) and asks at once: Use
  the style everywhere, or Keep them as they are (`StyleEverywhere`).
- A library's first view is set by the style (`DisplayPrefs.libraryView`, read by `BrowseViewModel` until the library
  has saved options of its own; `DisplaySettingsStore.libraryViews`/`useLibraryView` for those that have, their sort,
  filters and columns kept).
- Turning Easy mode on suggests Soft once, with its preview (Use Soft / Not now); it never switches by itself,
  and isn't asked again either way (`DisplayPrefs.easyStyleAsked`).
- Settings a style doesn't set (below) are never touched by picking one.
- Someone new is offered a style by the first-run setup ("Choose your look", core `setup/SetupLook`; `settings.md` "First-run setup"), four first and the rest under More styles.
- Everyone's settings stay as they are on the update: they read "Your own" until a style is picked.
- Styles are per display profile and sync, like the settings they set. Found by settings search ("Style",
  "look", a style's name).

Code: core `pages/Styles` (`AppStyle`: each style's settings on the defaults; `StyleSetting`: what a style
sets, read, written back and worded; `Styles.pick`/`state`/`undo`/`reset`; `StyleSuggestion`), held to this
page by `StylesTest` (Glass is exactly the defaults, every style differs, pages kept, undo, suggestion). TV
`ui/pages/StyleSettings.kt`, phone mobile-ui `StyleSettings.kt`; screenshot tests TV `styleChanges`,
`stylePicker`, `stylePickSteadyEverywhere`, `styleChangesRows`, `easyModeSuggestsSoft`, `styleLibraryView`, phone `styleChanges`, `styleSheet`; in the setup, `setupLook` on both and TV `setupLookMore`, `setupLookOwn`.

## What a style sets

| Setting | TV | Phone, tablet, iPhone, Windows |
| --- | --- | --- |
| Theme (and its accent: the theme's own) | yes | yes |
| Home arrangement: Full art, Rows one at a time or Stacked rows | yes | no (its own, below) |
| How Home opens: Large title or Artwork rows | no | yes: Artwork rows in Signal and Drench, Large title in the rest |
| Home captions: corner and size | yes | no |
| Where the row sits: along the bottom, along the top, down a side | yes | no |
| Cards: corners, spacing, when titles show, progress (bar or circle) | yes | titles only |
| Every row's look: none, each row as it comes | yes | yes |
| Focus: always the theme's own | yes | no (touch) |
| Menu: Overlay, Side rail, Top bar or Dial | yes | no |
| Details look (film and episode pages), part by part | yes | yes |
| Show page layout and season page layout | yes | yes |
| A library's first view: Posters, Artwork or List | yes | yes |

## What a style leaves alone

What each page shows (ratings, genres, descriptions, each details-page part, Cast & crew, More like this),
spoiler hiding, Easy mode, chat, theme music and videos, effects and seasonal effects, reduced motion, menu
stops and their order, libraries chosen for Home and the menu, and each library's own view once chosen there.
Those are about what you want to see, not how it looks.

## The styles

One per theme, named after it, so there's a single name to learn, and Steady, a layout that goes with any theme
(`AppStyle.theme` null, a `label` of its own): it leaves the theme, accent and menu as they are (`AppStyle.sets`), so
changing those is never a change against it, and its previews are drawn in the user's theme. Glass, the first and the default, is
exactly today's defaults: nobody who never changed anything sees a difference.

### TV pages

| Style | Home | Captions | Row | Cards | Progress | Menu |
| --- | --- | --- | --- | --- | --- | --- |
| Glass | Full art | Alternate sides, Normal | Along the bottom | Rounded, Normal spacing, titles by row | Bar | Overlay |
| Marquee | Full art | Bottom left, Normal | Along the bottom | Rounded, Normal spacing, titles always | Bar | Overlay |
| Editorial | Stacked rows | Top left, Compact | Along the bottom | Square, Roomy spacing, titles always | Bar | Top bar |
| Paper | Rows one at a time | Top left, Normal | Along the bottom | Rounded, Roomy spacing, titles always | Bar | Side rail |
| Signal | Rows one at a time | Bottom left, Compact | Along the bottom | Rounded, Normal spacing, titles by row | Circle | Dial |
| Drench | Full art | Bottom centre, Normal | Along the bottom | Rounded, Normal spacing, titles never | Bar | Overlay |
| Velvet | Full art | Bottom centre, Normal | Along the bottom | Rounded, Roomy spacing, titles by row | Bar | Overlay |
| Archive | Stacked rows | Top left, Compact | Along the bottom | Square, Tight spacing, titles always | Bar | Side rail, kept in view |
| Poster board | Rows one at a time | Top left, Minimal | Along the bottom | Square, Roomy spacing, titles never | Bar | Top bar |
| Soft | Full art | Bottom left, Normal | Along the bottom | Rounded, Roomy spacing, titles always | Bar | Overlay |
| Steady | Steady | Bottom left, Normal | Along the bottom | Rounded, Normal spacing, titles by row, Outline focus | Bar | the user's own |

### Details, show and season pages (every app)

| Style | Film and episode pages | Show page | Season page | Library |
| --- | --- | --- | --- | --- |
| Glass | Drenched poster | Classic | Classic | Posters |
| Marquee | Opening credits | Cinematic | List with preview | Posters |
| Editorial | Artwork top, Title card, ratings as rings, cast as faces (its own mix; no Drench: the theme is black and white) | Magazine | Poster and grid | Posters |
| Paper | Poster top, Serif title, ratings as rings, cast as faces (Drenched poster without the drench) | Poster and tabs | Classic | Posters |
| Signal | Full frame | Cinematic | Timeline | Artwork |
| Drench | Drenched poster | Poster and tabs | Timeline | Artwork |
| Velvet | Opening credits | Cinematic | List with preview | Posters |
| Archive | Classic, with the Catalogue layout (the file's technical details beside the title) | Classic | Classic | List |
| Poster board | Poster top, Billing title, ratings as rings, cast as faces | Poster and tabs | Poster and grid | Posters |
| Soft | Drenched poster | Classic | Timeline (large episode pictures) | Posters |
| Steady | Steady | Classic | Classic | Steady (Posters on the phone) |

### Why each one

- **Glass**: today's app, unchanged.
- **Marquee**: a cinema lobby. Films open like a trailer in a letterbox with the billing underneath; shows
  open on their artwork.
- **Editorial**: a film magazine. Everything on one scrolling page, square cards with room round them, the
  show page set like a magazine spread.
- **Paper**: a printed programme. One row at a time with plenty of white space, the poster beside the title.
- **Signal**: modern and bold. Big artwork everywhere, progress as circles, the Dial menu.
- **Drench**: the title's own colours. Poster pages drenched in them; the cards carry no titles, so the colour
  does the talking.
- **Velvet**: an old picture palace. The letterbox opening, centred captions, roomy cards.
- **Archive**: a catalogue for people who care about files. Dense rows, the technical details on every film,
  the menu always in view, libraries as lists.
- **Poster board**: pasted-up posters. Posters large, square and spaced out, titles in condensed capitals.
- **Soft**: gentle, for families and Easy mode. Big pictures, titles always shown, nothing that hides itself.
- **Steady**: the same calm frame everywhere. The title, its artwork and what to press stay in one place on Home, in
  libraries and on film pages, in whatever theme the user has.

## Decided

1. Pages customised by hand keep their own layout when a style is picked, listed as changes, unless the user says otherwise when asked.
2. A style sets a library's first view; one chosen there stays unless the user says otherwise when asked.
3. The pairings above, as drafted.
4. Easy mode suggests Soft, once; it never switches by itself.
