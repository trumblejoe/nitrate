using System.Text.RegularExpressions;

namespace Nitrate.Companion.Partners;

/// <summary>
/// Live Group Sessions (stored and called "party" in code and JSON): a group's recurring time (<see cref="GroupSchedule.Party"/>) and what
/// happens to each occurrence. +15 minutes applies at once (once per person per night); +30, +60
/// and "Not tonight" are requests that pass on a majority of the group (the asker counts as yes,
/// as with schedule changes) and lapse at the current start time; a failed "Not tonight" is its
/// asker's "Can't make it". The first member to join starts the watch party. Only members see a
/// group's party, and announcements go only to members (<see cref="PartyAnnounced"/>).
/// </summary>
public partial class PartnerHub
{
    /// <summary>How long a night's state is kept after it was set for.</summary>
    private static readonly TimeSpan KeepNights = TimeSpan.FromDays(3);

    /// <summary>How early someone may start the party.</summary>
    private static readonly TimeSpan EarlyJoin = TimeSpan.FromHours(1);

    /// <summary>Raised (outside the hub's lock) when a group's members should hear about its party at once.</summary>
    public event Action<PartyAnnouncement>? PartyAnnounced;

    /// <summary>The group's members now (empty for no such group): who its announcements go to.</summary>
    public IReadOnlyList<Guid> MembersOf(Guid groupId)
    {
        lock (_lock)
        {
            return _state.Groups.FirstOrDefault(g => g.Id == groupId)?.Members.ToList() ?? new List<Guid>();
        }
    }

    /// <summary>The group's titles (only the one <paramref name="groupId"/> names, if it does) and the other members' names, as [user] (a member) sees them; null when they're not in it.</summary>
    public (string Title, IReadOnlyList<string> Others)? Names(Guid user, GroupRef groupId)
    {
        lock (_lock)
        {
            var g = _state.Groups.FirstOrDefault(x => x.Id == groupId.Group && x.Members.Contains(user));
            return g is null ? null : (g.Titles.FirstOrDefault(t => t.Id == groupId.Title)?.Name ?? g.TitleNames, g.Members.Where(m => m != user).Select(m => _directory.NameOf(m) ?? "Former account").ToList());
        }
    }

    /// <summary>
    /// The caller's group's next (or current) watch party, or null when it has no party time. Where
    /// each title has its own, that of the title <paramref name="groupId"/> names, else the soonest.
    /// </summary>
    public PartyView? Party(Guid user, GroupRef groupId)
    {
        SeedRecords();
        WatchGroup g;
        PartySeen? stub;
        List<GroupWatch> record;
        var said = new List<PartyAnnouncement>();
        lock (_lock)
        {
            g = _state.Groups.FirstOrDefault(x => x.Id == groupId.Group && x.Members.Contains(user))
                ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_no_such_group", "No such group."));
            var now = _time.GetUtcNow();
            stub = PartyStub(g, user, now, said, SlotOf(g, groupId, now));
            record = g.Watched.ToList();
        }

        Tell(said);
        if (stub is null)
        {
            return null;
        }

        var orders = Orders(g, user);
        return WithPart(stub, g, record, orders, View(g, user, record, orders).Titles!);
    }

    /// <summary>
    /// Pushes tonight's party back: 15 minutes at once (once per person per night), 30 or 60 as a
    /// request to the group. Returns the party as the caller sees it now.
    /// </summary>
    public PartyView? PushBack(Guid user, GroupRef groupId, int minutes)
    {
        Night(user, groupId, (g, n, now, said) =>
        {
            if (n.Skipped || n.StartedBy is not null || now >= PartyRules.Start(n.At, n))
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_tonights_group_watch_session_cannot", "Tonight's Live Group Session cannot be moved now."));
            }

            if (minutes == 15)
            {
                if (n.Pushed.Contains(user))
                {
                    throw new PartnerException(PartnerError.Invalid, Said.It("partner_have_already_pushed_back_once", "You have already pushed it back once tonight."));
                }

                n.Minutes += 15;
                n.Pushed.Add(user);
                n.Pushes.Add(new PartyDelay { By = user, Minutes = 15 });
                said.Add(new PartyAnnouncement(g.Id, PartyRules.Pushed, user, 15, TitleId: n.TitleId));
                return;
            }

            if (!PartyRules.Asks.Contains(minutes))
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_push_back_15_30_60", "Push it back 15, 30 or 60 minutes."));
            }

            Ask(g, n, user, PartyRequest.Later, minutes, now, said);
        });
        return Party(user, groupId);
    }

    /// <summary>Asks the group to skip tonight's party ("Not tonight"); if it doesn't pass, the asker can't make it.</summary>
    public PartyView? SkipTonight(Guid user, GroupRef groupId)
    {
        Night(user, groupId, (g, n, now, said) =>
        {
            if (n.Skipped)
            {
                return;
            }

            if (n.StartedBy is not null)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_tonights_group_watch_session_started", "Tonight's Live Group Session has started."));
            }

            Ask(g, n, user, PartyRequest.Skip, 0, now, said);
        });
        return Party(user, groupId);
    }

    /// <summary>The caller can't make it tonight (or can after all): the others are asked at start time whether to start without them.</summary>
    public PartyView? CantMake(Guid user, GroupRef groupId, bool cant)
    {
        Night(user, groupId, (g, n, _, said) =>
        {
            n.CantMake.Remove(user);
            if (cant)
            {
                n.CantMake.Add(user);
            }

            said.Add(new PartyAnnouncement(g.Id, PartyRules.Changed, user, TitleId: n.TitleId));
        });
        return Party(user, groupId);
    }

    /// <summary>A member's yes or no to tonight's waiting request.</summary>
    public PartyView? PartyVote(Guid user, GroupRef groupId, Guid requestId, bool yes)
    {
        Night(user, groupId, (g, n, now, said) =>
        {
            var r = n.Request is { } x && x.Id == requestId ? x : throw new PartnerException(PartnerError.NotFound, Said.It("partner_request_been_settled_lapsed", "That request has been settled or has lapsed."));
            r.Yes.Remove(user);
            r.No.Remove(user);
            (yes ? r.Yes : r.No).Add(user);
            if (!SettleNight(g, n, now, said))
            {
                said.Add(new PartyAnnouncement(g.Id, PartyRules.Changed, user, TitleId: n.TitleId));
            }
        });
        return Party(user, groupId);
    }

    /// <summary>
    /// Joining tonight's party: the first to join starts it (<see cref="PartyJoin.Start"/>: the app
    /// starts the live session, invites the others and plays the part); later joiners get the live
    /// session to join, once its starter has said which (<see cref="PartySession"/>).
    /// </summary>
    public PartyJoin JoinParty(Guid user, GroupRef groupId)
    {
        // Before anyone counts as having started it: with nothing to play, it can't start.
        if (Party(user, groupId) is { PartId: null, Started: false, Skipped: false })
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_session_nothing_new", "There is nothing new to watch for this session. Choose something else to watch."));
        }

        PartyJoin? join = null;
        Night(user, groupId, (g, n, now, said) =>
        {
            if (n.Skipped)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_tonights_group_watch_session_off", "Tonight's Live Group Session is off."));
            }

            if (now < PartyRules.Start(n.At, n) - EarlyJoin)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_not_yet_time_group_watch", "It is not yet time for the Live Group Session."));
            }

            n.CantMake.Remove(user);
            if (n.StartedBy is null || n.StartedBy == user)
            {
                n.StartedBy = user;
                said.Add(new PartyAnnouncement(g.Id, PartyRules.Changed, user, TitleId: n.TitleId));
                join = new PartyJoin(true, n.SessionId, null);
            }
            else
            {
                join = new PartyJoin(false, n.SessionId, null);
            }
        });
        var party = Party(user, groupId);
        if (join!.Start && party is { RunId: { } run })
        {
            Plays(user, party, run);
        }

        return join! with { PartId = party?.PartId, RunId = party?.RunId };
    }

    /// <summary>
    /// A member chooses which of the group's titles its next session plays, in place of the one it
    /// would by itself (anyone may, without asking: the last choice stands). It holds for that
    /// session only, and for a group with one session for all its titles that aren't taken in turn.
    /// </summary>
    public PartyView? ChooseTitle(Guid user, GroupRef groupId)
    {
        SeedRecords();
        WatchGroup g;
        List<GroupWatch> record;
        lock (_lock)
        {
            g = _state.Groups.FirstOrDefault(x => x.Id == groupId.Group && x.Members.Contains(user))
                ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_no_such_group", "No such group."));
            record = g.Watched.ToList();
        }

        var title = g.Titles.FirstOrDefault(t => t.Id == groupId.Title && t.Broadcast == groupId.Broadcast)
            ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_not_one_groups_titles", "That is not one of the group's titles."));
        if (g.Schedule?.Party is { Titles: not PartyTime.OneSession })
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_session_title_by_schedule", "This group's schedule decides which title each Live Group Session plays."));
        }

        // Outside the lock: it reads the library.
        var order = OrderIn(g.Schedule, title, user);
        var its = RecordOf(title, record);
        if (order.Count == 0 || PartOf(false, g.Members.Select(m => FromRecord(order, its, m)).ToList()) is not { } part)
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_session_title_finished", "The group has watched all of that title."));
        }

        var held = View(g, user, record, Orders(g, user)).Titles!.FirstOrDefault(t => t.RunId == RefOf(g, title));
        if (Party(user, groupId) is { } party && !IsOut(held, order, part, party.StartsAt))
        {
            throw NotOutYet();
        }

        Choose(user, groupId, title, null);
        return Party(user, groupId);
    }

    /// <summary>
    /// What a member can have the next session play, whatever it would play by itself: of each title
    /// the parts not everyone has watched, the next first, then those everyone has, the latest first
    /// (at most <see cref="ChoicesEach"/> of either). What isn't out by then, or someone in the group
    /// can't open, isn't offered. A title's own session has only that title. Reads the library.
    /// </summary>
    public IReadOnlyList<PartyOption> PartyChoices(Guid user, GroupRef groupId)
    {
        if (Party(user, groupId) is not { } party)
        {
            return Array.Empty<PartyOption>();
        }

        WatchGroup g;
        List<GroupWatch> record;
        lock (_lock)
        {
            g = Mine(user, groupId);
            record = g.Watched.ToList();
        }

        var orders = Orders(g, user);
        var held = View(g, user, record, orders).Titles!;
        return g.Titles.ToList().Where(t => party.GroupId.Title == Guid.Empty || t.Id == party.GroupId.Title).SelectMany(t =>
        {
            var run = RefOf(g, t);
            var order = orders[t];
            var its = RecordOf(t, record);
            var seenBy = its.ToLookup(w => w.ItemId, w => w.Member);
            var others = g.Members.Where(m => m != user).Select(m => OrderIn(g.Schedule, t, m).ToHashSet()).ToList();
            var lockOf = held.FirstOrDefault(x => x.RunId == run);
            var parts = order.Distinct().Where(id => IsOut(lockOf, order, id, party.StartsAt) && others.All(o => o.Contains(id)))
                .Select(id => (Id: id, Seen: g.Members.All(m => seenBy[id].Contains(m)))).ToList();
            return parts.Where(p => !p.Seen).Take(ChoicesEach).Concat(parts.Where(p => p.Seen).Reverse().Take(ChoicesEach))
                .Select(p => new PartyOption(run, t.Id, t.Name, p.Id, Short(_watch.Label(p.Id)), p.Seen, party.RunId == run && party.PartId == p.Id));
        }).ToList();
    }

    /// <summary>
    /// A member chooses the very part the group's next session plays (<see cref="PartyChoices"/>; one
    /// already watched too), for that session only; the last choice stands. <paramref name="run"/>
    /// names its title.
    /// </summary>
    public PartyView? ChoosePart(Guid user, GroupRef run, Guid partId)
    {
        var option = PartyChoices(user, run).FirstOrDefault(o => o.RunId == run && o.PartId == partId) ?? throw NotOutYet();
        Choose(user, run, new GroupTitle { Id = option.TitleId, Name = option.Title, Broadcast = run.Broadcast }, partId);
        return Party(user, run);
    }

    /// <summary>How many parts of each title <see cref="PartyChoices"/> gives, watched and not.</summary>
    private const int ChoicesEach = 10;

    private static PartnerException NotOutYet() =>
        new(PartnerError.Invalid, Said.It("partner_session_part_not_out", "That will not be available when the Live Group Session starts."));

    private void Choose(Guid user, GroupRef groupId, GroupTitle title, Guid? partId) =>
        Night(user, groupId, (_, n, _, said) =>
        {
            if (n.Skipped)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_tonights_group_watch_session_off", "Tonight's Live Group Session is off."));
            }

            if (n.StartedBy is not null)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_tonights_group_watch_session_started", "Tonight's Live Group Session has started."));
            }

            (n.PlaysId, n.PlaysBroadcast, n.PartId, n.ChosenBy) = (title.Id, title.Broadcast, partId, user);
            said.Add(new PartyAnnouncement(n.GroupId, PartyRules.Changed, user, TitleId: n.TitleId));
        });

    /// <summary>The starter says which live session tonight's party is (later joiners join it; what it plays counts for the group).</summary>
    public void PartySession(Guid user, GroupRef groupId, string sessionId)
    {
        Night(user, groupId, (g, n, _, said) =>
        {
            if (n.StartedBy != user)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_someone_else_started_tonights_group", "Someone else started tonight's Live Group Session."));
            }

            n.SessionId = sessionId;
            said.Add(new PartyAnnouncement(g.Id, PartyRules.Changed, user, TitleId: n.TitleId));
        });
    }

    /// <summary>
    /// What's due by the clock (called every half minute): the reminder 15 minutes before each
    /// party, requests lapsing at start time, and at start time, with nobody having started it, that
    /// it can start (without whoever can't make it, where someone can't). Each is announced once;
    /// returns them (also raised).
    /// </summary>
    public IReadOnlyList<PartyAnnouncement> DueParties()
    {
        var said = new List<PartyAnnouncement>();
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var changed = PruneNights(now);
            foreach (var (g, slot) in _state.Groups.SelectMany(g => Slots(g).Select(slot => (g, slot))).ToList())
            {
                if (PartyRules.Tonight(g.Schedule, g.Id, _state.Parties, now, slot) is not { } t)
                {
                    continue;
                }

                var n = t.Night;
                var start = PartyRules.Start(t.At, n);
                if (n?.Request is not null && now >= start)
                {
                    SettleNight(g, n, now, said);
                    changed = true;
                }

                if (n is { Skipped: true })
                {
                    continue;
                }

                if (now >= start - PartyRules.Lead && now < start + TimeSpan.FromMinutes(5) && n?.Reminded is null && n?.StartedBy is null)
                {
                    n ??= NewNight(g.Id, t.At, slot);
                    n.Reminded = start;
                    said.Add(new PartyAnnouncement(g.Id, PartyRules.Reminder, TitleId: n.TitleId));
                    changed = true;
                }

                if (n is { CantMake.Count: > 0, AskedWithout: false, StartedBy: null } && now >= start && now < start + TimeSpan.FromMinutes(30)
                    && n.CantMake.Count(g.Members.Contains) < g.Members.Count)
                {
                    n.AskedWithout = true;
                    n.AskedStart = true;
                    said.Add(new PartyAnnouncement(g.Id, PartyRules.Without, TitleId: n.TitleId));
                    changed = true;
                }

                if (now >= start && now < start + TimeSpan.FromMinutes(30) && n is null or { AskedStart: false, StartedBy: null, CantMake.Count: 0 })
                {
                    n ??= NewNight(g.Id, t.At, slot);
                    n.AskedStart = true;
                    said.Add(new PartyAnnouncement(g.Id, PartyRules.Begin, TitleId: n.TitleId));
                    changed = true;
                }
            }

            if (changed)
            {
                _storage.Save(_state);
            }
        }

        Tell(said);
        return said;
    }

    /// <summary>Someone left a group: what they asked or said about its parties goes with them.</summary>
    private void ForgetInParties(Guid groupId, Guid user)
    {
        foreach (var n in _state.Parties.Where(n => n.GroupId == groupId))
        {
            n.CantMake.Remove(user);
            n.ChosenBy = n.ChosenBy == user ? null : n.ChosenBy;
            if (n.Request is { } r && r.From == user)
            {
                n.Request = null;
            }

            n.Request?.Yes.Remove(user);
            n.Request?.No.Remove(user);
        }
    }

    /// <summary>Tonight's party of the caller's group, changed by [change] under the lock, saved, then announced.</summary>
    private void Night(Guid user, GroupRef groupId, Action<WatchGroup, PartyNight, DateTimeOffset, List<PartyAnnouncement>> change)
    {
        var said = new List<PartyAnnouncement>();
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            PruneNights(now);
            var g = _state.Groups.FirstOrDefault(x => x.Id == groupId.Group && x.Members.Contains(user))
                ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_no_such_group", "No such group."));
            var slot = SlotOf(g, groupId, now);
            var t = PartyRules.Tonight(g.Schedule, g.Id, _state.Parties, now, slot)
                ?? throw new PartnerException(PartnerError.Invalid, Said.It("partner_group_no_group_watch_session", "This group has no Live Group Session time."));
            var n = t.Night ?? NewNight(g.Id, t.At, slot);
            SettleNight(g, n, now, said);
            change(g, n, now, said);
            _storage.Save(_state);
        }

        Tell(said);
    }

    private PartyNight NewNight(Guid groupId, DateTimeOffset at, Guid title)
    {
        var n = new PartyNight { GroupId = groupId, At = at, TitleId = title };
        _state.Parties.Add(n);
        return n;
    }

    /// <summary>A new request (replacing the caller's own earlier one; someone else's must be settled first).</summary>
    private void Ask(WatchGroup g, PartyNight n, Guid user, string kind, int minutes, DateTimeOffset now, List<PartyAnnouncement> said)
    {
        if (n.Request is { } waiting && waiting.From != user)
        {
            throw new PartnerException(PartnerError.Invalid, _directory.NameOf(waiting.From) is { } waiter ? Said.It("partner_request_waiting_from", $"{waiter}'s request is waiting: answer that one first.", waiter) : Said.It("partner_request_waiting", "Another request is waiting: answer that one first."));
        }

        n.Request = new PartyRequest { Id = Guid.NewGuid(), From = user, Kind = kind, Minutes = minutes, Yes = new() { user } };
        if (!SettleNight(g, n, now, said))
        {
            said.Add(new PartyAnnouncement(g.Id, PartyRules.Asked, user, minutes, TitleId: n.TitleId));
        }
    }

    /// <summary>
    /// Applies tonight's request once a majority agrees; drops it once it can't pass or the start
    /// time comes (the current time stands; a failed "Not tonight" is its asker's can't-make-it).
    /// Returns whether it settled.
    /// </summary>
    private bool SettleNight(WatchGroup g, PartyNight n, DateTimeOffset now, List<PartyAnnouncement> said)
    {
        if (n.Request is not { } r)
        {
            return false;
        }

        var members = g.Members.Count;
        if (ScheduleRules.Passes(r.Yes.Count(g.Members.Contains), members))
        {
            n.Request = null;
            if (r.Kind == PartyRequest.Skip)
            {
                n.Skipped = true;
                said.Add(new PartyAnnouncement(g.Id, PartyRules.Skipped, r.From, TitleId: n.TitleId));
            }
            else
            {
                n.Minutes += r.Minutes;
                n.Pushes.Add(new PartyDelay { By = r.From, Minutes = r.Minutes });
                said.Add(new PartyAnnouncement(g.Id, PartyRules.Pushed, r.From, r.Minutes, TitleId: n.TitleId));
            }

            return true;
        }

        if (ScheduleRules.Fails(r.No.Count(g.Members.Contains), members) || now >= PartyRules.Start(n.At, n))
        {
            n.Request = null;
            if (r.Kind == PartyRequest.Skip && !n.CantMake.Contains(r.From))
            {
                n.CantMake.Add(r.From);
            }

            said.Add(new PartyAnnouncement(g.Id, PartyRules.Changed, r.From, TitleId: n.TitleId));
            return true;
        }

        return false;
    }

    private bool PruneNights(DateTimeOffset now)
    {
        var groups = _state.Groups.Select(g => g.Id).ToHashSet();
        return _state.Parties.RemoveAll(n => !groups.Contains(n.GroupId) || n.At < now - KeepNights) > 0;
    }

    /// <summary>The group's sessions: each title with a time of its own, or the one for all of them (empty id).</summary>
    private static IReadOnlyList<Guid> Slots(WatchGroup g) =>
        g.Schedule?.Party is not { } p ? Array.Empty<Guid>()
        : p.Separate ? g.Titles.Select(t => t.Id).Distinct().Where(id => p.For(id) is not null).ToList()
        : new[] { Guid.Empty };

    /// <summary>Under the lock: which of the group's sessions <paramref name="r"/> means: its title's, the soonest when it names none, or the one for all of them.</summary>
    private Guid SlotOf(WatchGroup g, GroupRef r, DateTimeOffset now) =>
        g.Schedule?.Party is not { Separate: true } ? Guid.Empty
        : r.Title != Guid.Empty ? r.Title
        : Slots(g).Select(id => (Id: id, Tonight: PartyRules.Tonight(g.Schedule, g.Id, _state.Parties, now, id))).Where(x => x.Tonight is not null)
            .OrderBy(x => PartyRules.Start(x.Tonight!.Value.At, x.Tonight.Value.Night)).Select(x => x.Id).FirstOrDefault();

    /// <summary>A started session keeps to the title it started with, and that title has had its turn.</summary>
    private void Plays(Guid user, PartyView party, GroupRef run)
    {
        lock (_lock)
        {
            var g = _state.Groups.FirstOrDefault(x => x.Id == run.Group);
            var n = _state.Parties.FirstOrDefault(x => x.GroupId == run.Group && x.TitleId == party.GroupId.Title && x.At == party.At);
            if (g?.Titles.FirstOrDefault(t => RefOf(g, t) == run) is not { } title || n is null || n.StartedBy != user)
            {
                return;
            }

            n.ChosenBy = n.PlaysId == title.Id && n.PlaysBroadcast == title.Broadcast ? n.ChosenBy : null;
            (n.PlaysId, n.PlaysBroadcast) = (title.Id, title.Broadcast);
            g.LastTurn = g.Schedule?.Party?.Titles == PartyTime.InTurn ? new GroupTitle { Id = title.Id, Name = title.Name, Broadcast = title.Broadcast } : null;
            _storage.Save(_state);
        }
    }

    /// <summary>A party before what it plays is read: its session's title (<paramref name="Slot"/>), and the title chosen or started with.</summary>
    private sealed record PartySeen(PartyView View, Guid Slot, Guid? PlaysId, bool PlaysBroadcast, Guid? PartId, Guid? ChosenBy, Guid User);

    /// <summary>The party as [user] sees it, without what plays (that reads the library: <see cref="WithPart"/>, outside the lock).</summary>
    private PartySeen? PartyStub(WatchGroup g, Guid user, DateTimeOffset now, List<PartyAnnouncement> said, Guid slot)
    {
        var s = g.Schedule;
        if (PartyRules.Tonight(s, g.Id, _state.Parties, now, slot) is not { } t)
        {
            return null;
        }

        var n = t.Night;
        if (n is not null && SettleNight(g, n, now, said))
        {
            _storage.Save(_state);
        }

        string Name(Guid m) => _directory.NameOf(m) ?? "Former account";
        var request = n?.Request is { } r
            ? new PartyRequestView(r.Id, Name(r.From), r.Kind, r.Minutes, r.Yes.Where(g.Members.Contains).Select(Name).ToList(), r.No.Where(g.Members.Contains).Select(Name).ToList(), r.Yes.Contains(user) || r.No.Contains(user), r.From == user)
            : null;
        var start = PartyRules.Start(t.At, n);
        var after = PartyRules.Next(s, t.At, slot) ?? t.At.AddDays(7);
        var view = new PartyView(
            new GroupRef(g.Id, slot), t.At, start, null, null,
            n?.Pushes.Select(p => new PartyPushView(Name(p.By), p.Minutes, p.By == user)).ToList() ?? new List<PartyPushView>(),
            PartyRules.CanPushBack(n, user, t.At, now),
            request,
            n?.CantMake.Where(m => m != user && g.Members.Contains(m)).Select(Name).ToList() ?? new List<string>(),
            n?.CantMake.Contains(user) == true,
            n?.Skipped == true,
            n?.StartedBy is not null,
            n?.StartedBy is { } by ? Name(by) : null,
            n?.SessionId,
            after,
            (int)ScheduleRules.Zone(s!).GetUtcOffset(now).TotalMinutes);
        return new PartySeen(view, slot, n?.PlaysId, n?.PlaysBroadcast == true, n?.PartId, n?.ChosenBy, user);
    }

    /// <summary>
    /// What plays at the Live Group Session: the title a member chose for it or it started with;
    /// else, taking turns, the one after the last session's; else the title the group watched most
    /// lately. Only titles with a part left count (a title's own session has only that title). Of
    /// it, the part a member chose, else the first part not everyone has watched (so nobody misses
    /// one), "S1:E4" or by name. What the group's schedule (<paramref name="held"/>) lets out only
    /// after the session starts isn't played: with nothing else left, there's no part until a member chooses one.
    /// </summary>
    private PartyView WithPart(PartySeen seen, WatchGroup g, IReadOnlyList<GroupWatch> record, IReadOnlyDictionary<GroupTitle, IReadOnlyList<Guid>> orders, IReadOnlyList<TitleView> held)
    {
        var parts = g.Titles.Where(t => seen.Slot == Guid.Empty || t.Id == seen.Slot)
            .Select(t => (Title: t, Order: orders.TryGetValue(t, out var order) ? order : Array.Empty<Guid>(), Record: RecordOf(t, record)))
            .Where(x => x.Order.Count > 0)
            .Select(x => (
                x.Title,
                Part: seen.PartId is { } chosen && x.Title.Id == seen.PlaysId && x.Title.Broadcast == seen.PlaysBroadcast && x.Order.Contains(chosen)
                    ? chosen : PartOf(false, g.Members.Select(m => FromRecord(x.Order, x.Record, m)).ToList()),
                x.Order, x.Record,
                Latest: x.Record.Where(w => x.Order.Contains(w.ItemId)).Select(w => w.At ?? DateTimeOffset.MinValue).DefaultIfEmpty(DateTimeOffset.MinValue).Max()))
            .Where(x => x.Part is { } part && (seen.View.Started || IsOut(held.FirstOrDefault(t => t.RunId == RefOf(g, x.Title)), x.Order, part, seen.View.StartsAt))).ToList();
        if (parts.Count == 0)
        {
            return seen.View with { PartId = null, PartLabel = null };
        }

        var decided = parts.FindIndex(x => x.Title.Id == seen.PlaysId && x.Title.Broadcast == seen.PlaysBroadcast);
        var turn = g.Schedule?.Party?.Titles == PartyTime.InTurn ? Turns(g).First(t => parts.Any(x => x.Title == t)) : null;
        var plays = decided >= 0 ? parts[decided]
            : turn is not null ? parts.First(x => x.Title == turn)
            : parts.OrderByDescending(x => x.Latest).First();
        var watched = plays.Record.Where(w => w.ItemId == plays.Part).Select(w => w.Member).ToHashSet();
        return seen.View with
        {
            Seen = watched.Contains(seen.User),
            NotSeenBy = g.Members.Where(m => m != seen.User && !watched.Contains(m)).Select(m => _directory.NameOf(m)).OfType<string>().ToList(),
            PartId = plays.Part, PartLabel = Short(_watch.Label(plays.Part!.Value)), RunId = RefOf(g, plays.Title),
            PlaysTitle = seen.Slot == Guid.Empty && g.Titles.Count > 1 ? plays.Title.Name : null,
            ChosenBy = decided >= 0 && seen.ChosenBy is { } by ? _directory.NameOf(by) : null,
            ChosenByMe = decided >= 0 && seen.ChosenBy == seen.User,
        };
    }

    /// <summary>Whether <paramref name="part"/> of a title held as <paramref name="held"/> says is out by <paramref name="by"/>.</summary>
    private static bool IsOut(TitleView? held, IReadOnlyList<Guid> order, Guid part, DateTimeOffset by) =>
        held?.LockedFromId is not { } locked || IndexIn(order, part) < IndexIn(order, locked) || (part == locked && held.OpensAt is { } opens && opens <= by);

    /// <summary>The group's titles as its sessions take them, from the one after the last session's (the schedule's order, else the group's).</summary>
    private static List<GroupTitle> Turns(WatchGroup g)
    {
        var order = ScheduleRules.InOrder(g.Schedule!, g.Titles.Select(t => t.Id).Distinct().ToList());
        var titles = g.Titles.OrderBy(t => order.IndexOf(t.Id)).ToList();
        var from = g.LastTurn is { } last ? titles.FindIndex(t => t.Id == last.Id && t.Broadcast == last.Broadcast) + 1 : 0;
        return titles.Skip(from).Concat(titles.Take(from)).ToList();
    }

    /// <summary>The session's part in one title (see <see cref="WithPart"/>; <paramref name="record"/>: Together on); null when everyone's seen everything.</summary>
    public static Guid? PartOf(bool record, IReadOnlyList<ShowProgress> everyone)
    {
        var order = everyone.Select(x => x.Order).FirstOrDefault(o => o is { Count: > 0 });
        if (order is null || everyone.Count == 0)
        {
            return null;
        }

        var index = order.Select((id, i) => (id, i)).GroupBy(x => x.id).ToDictionary(x => x.Key, x => x.First().i);
        var reach = everyone.Select(x => x.Watched.Where(index.ContainsKey).Select(id => index[id]).DefaultIfEmpty(-1).Max()).ToList();
        // The first part not everyone has watched, so nobody misses one (with Together on as well:
        // offering the part after the furthest anyone had watched skipped it for the rest).
        _ = record;
        var from = reach.Min();
        return from + 1 < order.Count ? order[from + 1] : null;
    }

    /// <summary>"S1 E4" → "S1:E4"; a film's name as it is.</summary>
    private static string? Short(string? label) =>
        label is null ? null : Regex.Replace(label, @"^S(\d+) E(\d+)$", "S$1:E$2");

    private void Tell(List<PartyAnnouncement> said)
    {
        foreach (var a in said)
        {
            try
            {
                PartyAnnounced?.Invoke(a);
            }
            catch (Exception)
            {
                // Telling people is never in the way of the change.
            }
        }
    }
}
