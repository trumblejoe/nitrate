# Styles (draft for review)

Not built yet. This is the list of styles to agree before any code changes.

## The idea

A style is a complete look: one choice in Settings → Display that sets the theme and every layout that goes
with it, so the pages look the way the theme was designed. Today a theme sets only colours, typefaces and
corners (core `look/AppTheme`); about a dozen separate layout settings decide the rest, and they win over the
theme. A style sets them together.

- Picking a style shows it first: a sample Home and a sample film page in that style, then Use this style.
- Any setting a style sets can still be changed afterwards. Settings → Display then reads "Glass, with 3
  changes"; the changes are listed, each with its own Undo, and "Back to Glass" undoes them all.
- Settings a style doesn't set (below) are never touched by picking one.
- Everyone's settings stay as they are on the update: they read "Your own" until a style is picked.
- Styles are per display profile and sync, like the settings they set.

## What a style sets

| Setting | TV | Phone, tablet, iPhone, Windows |
| --- | --- | --- |
| Theme (and its accent: the theme's own) | yes | yes |
| Home arrangement: Full art, Rows one at a time or Stacked rows | yes | no (phones have one Home) |
| Home captions: corner and size | yes | no |
| Where the row sits: along the bottom, along the top, down a side | yes | no |
| Cards: corners, spacing, when titles show, progress (bar or circle) | yes | titles only |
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

One per theme, named after it, so there's a single name to learn. Glass, the first and the default, is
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

## Questions for the owner

1. **Pages you've customised.** "Customize this page" can give one page its own arrangement, captions and
   cards. When a style is picked, should those stay (and count as changes), or should the style clear them?
   Recommendation: keep them, and list them under the changes, so nothing set by hand is lost by surprise.
2. **The library's first view.** Should a style set it, or should that stay a choice made in each library?
   Recommendation: set it only for libraries where no view has been chosen yet.
3. **The pairings.** Any style above that should look different (for example Soft with Full frame instead
   of Drenched poster, or Signal without the Dial menu)?
4. **Easy mode.** Turning Easy mode on could suggest Soft. Recommendation: suggest it once, never switch to it
   by itself.
