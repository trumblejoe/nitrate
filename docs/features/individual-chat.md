# Viewing locked in the player, and Individual chat (spec)

Status: §1 built (the guard's "which group" question left out: a play from anywhere but a group's card or a Group page is Individual by design, and the page's pill makes that explicit). §2 built: the Companion's `solothreads` (endpoints in `companion.md`), the apps' Individual chat in the player and the details page's chat list with Share…/Stop sharing/Delete. Differences: endpoints take `itemId` (any part; resolved to its title); a share's "announced once" is shown as "Will shared a chat" under the shared thread each time, not counted per reader. Two decisions taken: the viewing (Group or Individual) is locked once
playback starts, and a shared Individual chat is a live link the owner can take back.

## 1. Viewing is locked in the player

What a play is for is chosen before it starts: the page's pill (`Viewing`), the card it was
played from, or the guard's question ("Watch individually"). The player only shows it.

- The player's pill becomes a label: the people mark and the group ("Will"), or the check and
  "Individual". No ▾, no "Change": `WithChip.label` loses " · Change", `button` its "  ▾".
- The group panel keeps what's about who's with you, not what the play is for: "Start a Group
  Watch Session" (Group only), "We're in the same room" (Group only), the session's controls.
  Its "Viewing" page (Group / Individual choices) goes; `WatchCompany.countFor` is no longer
  reachable from the player (kept for the guard's answer and Up Next carrying the origin).
- Up Next keeps the viewing of the play it follows (as now: `upNextOrigin`).
- Changing it: leave, flip the page's pill, play again. Each side keeps its own resume point
  (the group's, `setGroupResume`; the user's own, Jellyfin's), so nothing is lost.
- The "Counting for: Tommy" notice when several groups could count goes too: with the choice
  made before playing, there's nothing to correct mid-play. If a title is in several groups and
  the play starts from anywhere but a group's card or a Group page, the guard asks which
  (Group · Will / Group · Tommy & Suzy / Individual) before it plays, as it already does for
  schedules.
- Chat follows the same locked viewing: Group writes to that group's current thread, Individual
  to the user's Individual thread (below). Nothing ever moves between them mid-play.

## 2. Individual chat

Watching alone, the Chat button works the same as in a group: messages and reactions pinned to
the moment, popping up when replayed. They go into the user's **Individual thread** for that
title, which only they can read until they share it.

### Model (Companion, feature `soloThreads`)

- `ChatThread` gains an owner form: `GroupId` empty and `Owner` set (the user). Stored in the
  same `ThreadBook` records under an owner key `user:<id>:<title>` (no new table); the record's
  JSON gains `Owner` and `SharedWith` (below). Group threads are untouched.
- Threads per title per owner work like a group's: one current thread, "Start a new thread"
  begins another, older ones kept (the same limits as group threads, `ChatKeeping`).
- A note written in an Individual thread has `Audience = [owner]` and `ChatId = thread`. It is
  never shown outside that thread's readers (the privacy rule holds: its audience is fixed when
  written; sharing adds readers to the thread, not to the note's audience field).
- `SharedWith`: a list of `{ GroupId? , UserId? , At }`. Readers of the thread = the owner, plus
  the members of each shared group as they are now (a group's later members can read it while
  it's shared with the group), plus each named user. Private accounts follow the existing rule:
  a private account is never listed or findable as a choice to share with; it can still be in a
  group the thread is shared with.

### Sharing (a live link)

- From the title's chat list (TV: the details page's More → Chat threads; phone: the same list
  in the title's More), an Individual thread has **Share…**: pick one or more of the user's
  groups on that title and/or people from the same pickers as invites (typed names allowed;
  the answer always reads "Shared", whether the account exists or not).
- Live: what the owner writes later in that thread shows for readers too; **Stop sharing**
  (per group or person, or all) takes it away at once (the server filters on every read).
- The owner can delete a whole Individual thread (gone for everyone it was shared with).
- Readers see it as "Will's chat · 28 Nov" in their thread list for that title, and can pick it
  to replay ("Replaying Will's chat · 28 Nov") exactly as an older group thread is replayed.
  They can't write in it (their messages, if any, go to their own viewing's thread as usual).
- A share is announced once to each reader, quietly: a line in the title's chat list ("Will
  shared a chat"), no push notification.

### Replay

- The owner's own Individual threads list on the title's page with the group threads, and
  "Replay" works the same (the details page's chat choice before playing, `ChatPick`).
- Replaying while watching Individual: the old thread's notes pop up; new messages go to the
  current Individual thread (as replaying a group thread writes to the group's current one).

### Server API (Companion logic)

- `GET /Nitrate/Threads?titleId=` gains the caller's Individual threads (`Owner` = caller) and
  those shared with them (`SharedBy` name), alongside the groups'.
- `POST /Nitrate/Threads/Solo/{titleId}` start a new Individual thread.
- `POST /Nitrate/Notes` with `Solo: true` (no group ids) writes into the caller's current
  Individual thread (made if none).
- `PUT /Nitrate/Threads/{id}/Share` `{ GroupIds, UserIds, UserNames }` (owner only; always 200,
  never says whether a typed name exists); `DELETE /Nitrate/Threads/{id}/Share` `{ … }` or all.
- `DELETE /Nitrate/Threads/{id}` (owner only).
- `GET /Nitrate/Threads/{id}/Notes` already filters by reader: extend `ThreadBook.Find` and the
  note filter to "owner, or a current reader through `SharedWith`".
- Feature flag `solothreads` in `/Nitrate/Companion`; without it the apps keep today's
  behaviour (Individual: nothing is sent, as the player now says).

### Apps

- Core: `ChatThreads` gains `owner`/`sharedBy`/`sharedWith`; `TimelineChat` writes Solo when the
  viewing is Individual (`focus = emptyList()` today means "nothing is sent"; with the feature it
  means "the Individual thread").
- Chat line: "Chat · Individual" while writing Individual; "Replaying Will's chat · 28 Nov".
- TV and phone: the thread list shows the people mark for group threads and the check for
  Individual ones (the same marks as everywhere); Share…/Stop sharing/Delete on the owner's.
- Easy mode: chat is off in the player already; the thread list on the page shows no Share.

### Not in this

- Exporting a chat outside the server (a file or link outside Nitrate).
- Sharing a group's thread (only the owner's Individual threads can be shared).

## Tests

- Companion: an Individual note is invisible to everyone but the owner; sharing with a group
  shows it to its members (and to a member added later), not to others; Stop sharing hides it
  again at once; sharing to a typed name answers the same whether it exists or not; private
  accounts never appear among the share choices; delete removes it for readers.
- Core: `TimelineChat` with the feature writes Solo on Individual, and refuses (today's words)
  without it; the chat line; thread list ordering and marks.
- Apps: the player's pill has no ▾ and no Viewing page; the guard asks which group when several
  could count; screenshots of the thread list with Share, and of replaying a shared chat.

## Docs

- `partners.md`: viewing locked in the player; Individual chat and sharing; the privacy rule's
  stated exception (a thread its owner shares on purpose).
- `companion.md`: `solothreads`, the endpoints, storage under `ThreadBook`.
- CLAUDE.md: the locked viewing in the watch-groups rule, and the sharing exception in the
  privacy rule.
