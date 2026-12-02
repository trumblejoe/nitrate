# Nitrate's shared receiver database

What Nitrate users have found about their receivers, soundbars, TV boxes and TVs: which sound
formats to send untouched or decode on the TV box, and which pictures to have the server convert.
Nitrate's apps use it to suggest settings to people with the same equipment. Nothing changes on
anyone's device until they choose it.

## Where it is

- Each record: one file on the [`receivers`](https://github.com/trumblejoe/nitrate/tree/receivers) branch, `records/<receiver>/<issue>.json`.
- The database built from them: the [`receivers-db`](https://github.com/trumblejoe/nitrate/tree/receivers-db) branch:
  `receivers.db` (SQLite), `summary.json` (what the apps read), `models.json` (the model lists the
  apps offer).

## How a record gets here

An admin of a Jellyfin server with the Nitrate Companion plugin opens its dashboard, **Shared
receiver database → Show receivers**, reads each record and chooses **Share on GitHub**. That opens
a "Receiver data" issue here, filled in. Submitting it is the consent. Nothing is ever sent from a
server by itself. A record too long for a link (GitHub's pages take about 8,000 characters) first
loses its oldest play and timing lines; if it's still too long, the dashboard offers **Copy record**
and **Open the form on GitHub** instead, to paste it into the form's record field.

A record carries the receiver's firmware version (`Firmware`) where the receiver reports it on the
home network (Denon/Marantz, Yamaha, Onkyo/Pioneer/Integra), a plain version only. Measured audio
sync is also kept per firmware (`Delays` entries with `Firmware`, keyed with it), and the starting
point offered to others prefers records on the same firmware, then any.

A record also says how the TV box was wired (`Wiring`): `tv` (straight into the TV), `tv-receiver`
(into the TV, sound back to the receiver over ARC or eARC) or `receiver-tv` (through the receiver),
empty when not known. Measured audio sync is also kept per wiring (`Delays` entries with `Wiring`,
keyed with `|W:` and it), and the starting point offered prefers setups wired the same way, then
any: the delays add up differently through the TV and through the receiver.

A record also carries what the playback test found about the TV box's own decoder turning HDR into
SDR (`ToneMaps`: `HDR10` and `HLG` only, each yes or no). The summary counts, per box (`Boxes`), how
many tried each (`ToneMapTried`) and how many saw it work (`ToneMapped`); when most of at least two
did, a box of that model that hasn't tried is offered HDR to SDR on This device.

A record also says what HDR the TV takes from devices plugged straight into it (`TvHdr`): `none`,
HDR kinds joined by commas (`HDR10`, `HLG`, `DOVI`, `HDR10Plus`, e.g. `HDR10,HLG`), or empty when not
known. It comes from the box's straight-in test, or from what the screen offered when the box was
wired straight into the TV. `summary.json`'s `Tvs` gives, per TV model, how many records said
(`Records`), each answer's count (`Results`) and the most common one (`Hdr`), which Nitrate shows to
people with the same TV who haven't tested theirs ("2 of 3 setups with this TV found the same").

The `receivers` workflow then checks the record again (`tools/receivers.py`): only the fields
below, each of the right kind and size. Anything else, a repeat of a record already kept, or more
than 5 records a day from one account is refused with a comment saying why.

## What a record holds

- **Receiver**: the name the receiver, soundbar or TV gives itself over HDMI ("DENON-AVR").
- **Model** and **Tv**: the receiver's and the TV's model, as the person chose or typed them.
- **Device**: the playing device's model ("AFTKRT", a Fire TV Stick 4K Max).
- **Wiring**: how it was wired: straight into the TV, into the TV with sound back to the receiver, or
  through the receiver (worked out on the box from its place on the HDMI chain, which itself is never
  shared).
- **TvHdr**: what HDR the TV takes from devices plugged straight in (`none` or the kinds).
- **App**: Nitrate's version.
- **Sound**: the connection, its channels, the formats it says it takes untouched, the formats
  decoded on the device instead, DTS-HD sent as its core.
- **Picture**: the HDR formats and Dolby Vision profiles the device reports, the display's refresh
  rates, frame-rate matching, and what the server converts (formats, 10-bit, above a height).
- **Plays**, **Measured**, **Checked**: how real plays went per format, the phone's audio sync
  measurements, and the answers to Nitrate's TV & receiver check (by its own clips' titles).
- **Reported**: what the HDMI device says of itself in its EDID, where the box could read it: its
  name, lip-sync latencies, sound formats, PCM channels, DTS:X and TrueHD with Atmos. Never its
  serial number or its place on the HDMI chain. `summary.json`'s `Delays` gives each setup's
  reported medians too, offered when nobody measured that setup.
- **Delays**: the phone's audio sync measurements as numbers (milliseconds per way the sound goes
  out and per picture: refresh rate, 4K, HDR), only ones the phone measured, never a starting point
  taken from this database or from the HDMI device's own report. `summary.json`'s `Delays` gives
  each setup's median (receiver and TV, narrowed by the receiver's model and the TV box where
  shared), which Nitrate offers as a starting point to people with the same setup.

**Never in a record:** people, accounts, devices' own names or ids, film or episode titles, the
server's name or address.

**Public:** the issue, and the GitHub name of whoever opened it, can be seen by anyone.

## Licence

The records and the database are dedicated to the public domain under
[CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/): anyone may use them for anything.

## Removing a record

Open an issue (not from the form) naming the record's issue number. A maintainer deletes its file
from the `receivers` branch and runs the **Receiver data** workflow by hand (Actions → Receiver data
→ Run workflow), which rebuilds the database without it.
