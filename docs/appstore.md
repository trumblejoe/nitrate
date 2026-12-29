# Amazon's Appstore

Raven's TV app in Amazon's Appstore: people install it from a link or by searching on their Fire TV, and Amazon keeps it up to date. Only the owner, signed in to Amazon's developer console, can submit it.

## The Appstore's copy

- The same app as each stable release, built with `-Pstore=amazon` (`tv/build.gradle.kts`): app id `dev.raven.tv` (never to change once submitted), without the permissions to install apps (`tv/src/appstore/AndroidManifest.xml`), and without Raven's own updates: `BuildConfig.FROM_STORE` gives `NoUpdates(byStore = true)`, and Settings → Updates shows the version and opens Raven's page in the Appstore instead.
- Built by hand: Actions → Amazon Appstore → Run workflow, with a stable release's tag (the first stable release that has this workflow, or later). Version name and code are the release's (1000 + its number), so they rise with each. The file `raven-appstore-<version>.apk` is kept with the run for 30 days. Without a tag it is a trial, not for uploading.
- Amazon removes the signature and signs the app with its own, so the public dev key is enough and there is no release key to keep. Copies from GitHub (`dev.raven.tv.dev`) are separate apps: someone who changes over signs in again and removes the old one.
- Fire TV Sticks on Vega OS (the 4K Select, the 2026 HD and newer) don't run Android apps, this one included.
- The privacy policy is Settings → About → Privacy policy (TV strings `privacy_…`) and [privacy.md](privacy.md), which the listing links to; `PrivacyPolicyTest` keeps them the same. Change both when Raven sends something new anywhere.
- Pictures: `docs/appstore/`, drawn by `tools/generate-icons.py`.

## What goes in the console

| Field | What to enter |
|---|---|
| App title, display title | Raven for Jellyfin |
| App SKU | dev.raven.tv |
| Category | The closest to films and TV |
| Customer support email | An address the owner already has, `+raven` before the `@` where the mailbox allows it (Gmail does); no new mailbox (the owner's choice). Customers may see it |
| Customer support website | https://github.com/trumblejoe/raven/issues |
| Privacy policy | https://github.com/trumblejoe/raven/blob/main/docs/privacy.md |
| Apply Amazon DRM | No |
| Devices | Fire TV only, no tablets |
| App icon | `docs/appstore/icon-1280x720.png` |
| Background image | `docs/appstore/background-1920x1080.png` |
| Screenshots | 3 to 10, 1920 × 1080, of public-domain or openly licensed titles only, such as Caminandes on the demo server (some films there may still be in copyright) |
| Content rating | The owner answers. Raven has chat between people on the same server (user-to-user communication), accounts on the user's own server, no advertising, no gambling and no location |

**Short description** (Fire TV shows the first 200 characters):

> Watch your own Jellyfin server's films and shows on your TV, with artwork first and playback matched to your screen and speakers. Requires a Jellyfin server and an account on it. Raven includes no films or shows.

**Long description:**

> Raven is a TV app for Jellyfin, the free media server you run yourself. Sign in to your server and your films, shows and music are ready to play.
>
> Raven works out what your TV and sound system can play, and plays the original file whenever they can. Make each page your own, choose what children can watch, and carry on where you left off on another device.
>
> You need a Jellyfin server and an account on it. Raven does not provide, sell or link to films or shows. Raven is an independent app and is not made by the Jellyfin project.

**Feature bullets:**

- Plays your own Jellyfin library on your TV
- Matches picture and sound to your equipment
- Pages, rows and themes you can arrange yourself
- Profiles, with limits for children
- No advertising and no tracking

**Testing instructions:**

> Raven needs a Jellyfin server. Please use the Jellyfin project's public demo. Server address: https://demo.jellyfin.org/stable. User name: demo. Leave the password empty.

The demo is the Jellyfin project's, not Raven's: it can be down, change or be emptied, so sign in to it with Raven just before each submission. It has no Raven Companion, so what needs that stays hidden. If Amazon asks for a server of our own, or for rights to what's on it, a small rented one with public-domain titles takes its place.

## Before the first submission

1. The owner's Amazon developer account.
2. The screenshots.
3. A stable release with this workflow in it, built with its tag and tried on a real Fire TV.
4. Live App Testing (invitations by email address), then the public listing.
