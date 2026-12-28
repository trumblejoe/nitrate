namespace Nitrate.Companion.Partners;

/// <summary>
/// A group's progress, kept apart for each of its titles, and for a title's broadcast schedule apart
/// from the group's own pace: an episode in two of its playlists is watched in each on its own.
/// </summary>
public partial class PartnerHub
{
    /// <summary>How the apps name a group's progress in <paramref name="t"/>: the group's id alone while it has only that one.</summary>
    private static GroupRef RefOf(WatchGroup g, GroupTitle t) => g.Titles.Count == 1 ? new GroupRef(g.Id) : new GroupRef(g.Id, t.Id, t.Broadcast);

    /// <summary>
    /// Whether something kept for (<paramref name="title"/>, <paramref name="broadcast"/>) counts in a
    /// title's progress. Kept for no title (from before they were apart), it counts in each at the group's own pace.
    /// </summary>
    private static bool Counts(GroupTitle t, Guid title, bool broadcast) => broadcast == t.Broadcast && (title == t.Id || title == Guid.Empty);

    /// <summary>What was watched of <paramref name="t"/> with the group.</summary>
    private static List<GroupWatch> RecordOf(GroupTitle t, IEnumerable<GroupWatch> record) => record.Where(w => Counts(t, w.TitleId, w.Broadcast)).ToList();

    /// <summary>
    /// The titles of one of the caller's groups each of <paramref name="items"/> counts in: the one
    /// <paramref name="r"/> names while the group has it; else, for each, the one it's next in for the
    /// caller, or the first that holds it. Refuses (<paramref name="refusal"/>) what none holds.
    /// Reads the library, each title once however many items there are (and once for several groups given
    /// the same <paramref name="reads"/>): never under the lock.
    /// </summary>
    private List<(GroupTitle Title, List<Guid> Items)> RunsFor(Guid user, GroupRef r, IReadOnlyList<Guid> items, Said refusal, Dictionary<Guid, HashSet<Guid>>? reads = null)
    {
        reads ??= new Dictionary<Guid, HashSet<Guid>>();
        bool Holds(Guid title, Guid item) => title == item
            || (reads.TryGetValue(title, out var parts) ? parts : reads[title] = _watch.Order(title, user).ToHashSet()).Contains(item);

        List<(GroupTitle Title, List<GroupWatch> Record)> runs;
        GroupSchedule? schedule;
        lock (_lock)
        {
            var g = _state.Groups.FirstOrDefault(x => x.Id == r.Group && x.Members.Contains(user))
                ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_no_such_group", "No such group."));
            schedule = g.Schedule;
            runs = g.Titles.Select(t => (t, RecordOf(t, g.Watched))).ToList();
        }

        if (runs.Where(x => x.Title.Id == r.Title && x.Title.Broadcast == r.Broadcast).Take(1).ToList() is { Count: 1 } named)
        {
            runs = named;
        }

        var next = new Dictionary<GroupTitle, Guid?>();
        Guid? Next((GroupTitle Title, List<GroupWatch> Record) x) =>
            next.TryGetValue(x.Title, out var n) ? n : next[x.Title] = FromRecord(OrderIn(schedule, x.Title, user), x.Record, user).NextId;

        var result = new List<(GroupTitle Title, List<Guid> Items)>();
        foreach (var item in items.Distinct())
        {
            var holding = runs.Where(x => Holds(x.Title.Id, item)).ToList();
            if (holding.Count == 0)
            {
                throw new PartnerException(PartnerError.Invalid, refusal);
            }

            var title = (holding.Count == 1 ? holding[0] : holding.Where(x => Next(x) == item).Append(holding[0]).First()).Title;
            var found = result.FirstOrDefault(x => x.Title == title);
            if (found.Items is null)
            {
                result.Add((title, new List<Guid> { item }));
            }
            else
            {
                found.Items.Add(item);
            }
        }

        return result;
    }

    /// <summary>
    /// Under the lock: the group's titles as its schedule now has them. A title newly on its broadcast
    /// schedule gets progress of its own beside the group's own pace (starting fresh, or with what was
    /// watched so far: <see cref="BroadcastStart.Carry"/>), or simply goes on it when nothing was watched
    /// yet. One taken off it is gone again, or goes on at the group's own pace when that was all there was.
    /// </summary>
    private static void FollowSchedule(WatchGroup g)
    {
        var wanted = g.Schedule?.Broadcasts ?? new List<BroadcastStart>();
        foreach (var gone in g.Titles.Where(t => t.Broadcast && wanted.All(b => b.TitleId != t.Id)).ToList())
        {
            if (g.Titles.Any(t => !t.Broadcast && t.Id == gone.Id))
            {
                g.Titles.Remove(gone);
                continue;
            }

            Move(g, gone.Id, toBroadcast: false, keep: false);
            gone.Broadcast = false;
        }

        foreach (var b in wanted.Where(b => !g.Titles.Any(t => t.Broadcast && t.Id == b.TitleId)))
        {
            if (g.Titles.FirstOrDefault(t => t.Id == b.TitleId) is not { } own)
            {
                continue;
            }

            // An earlier try at it doesn't come back.
            Forget(g, b.TitleId, broadcast: true);
            var begun = RecordOf(own, g.Watched).Count > 0 || g.Resume.Any(r => Counts(own, r.TitleId, r.Broadcast));
            if (!begun)
            {
                own.Broadcast = true;
                continue;
            }

            if (b.Carry)
            {
                Move(g, b.TitleId, toBroadcast: true, keep: true);
            }

            g.Titles.Insert(g.Titles.IndexOf(own) + 1, new GroupTitle { Id = own.Id, Name = own.Name, Broadcast = true });
        }

        if (g.Schedule is { } s)
        {
            s.Broadcasts = wanted.Select(b => b with { Carry = false }).ToList();
        }

        FirstTitle(g);
    }

    /// <summary>Under the lock: takes what was watched of a title over to its broadcast schedule or back, leaving it where it was too with <paramref name="keep"/>.</summary>
    private static void Move(WatchGroup g, Guid title, bool toBroadcast, bool keep)
    {
        var from = new GroupTitle { Id = title, Broadcast = !toBroadcast };
        var watched = RecordOf(from, g.Watched);
        var resume = g.Resume.Where(r => Counts(from, r.TitleId, r.Broadcast)).ToList();
        var passed = g.Passed.Where(p => Counts(from, p.TitleId, p.Broadcast)).ToList();
        Forget(g, title, toBroadcast);
        if (!keep)
        {
            Forget(g, title, !toBroadcast);
        }

        g.Watched.AddRange(watched.Select(w => new GroupWatch { Member = w.Member, ItemId = w.ItemId, At = w.At, TitleId = title, Broadcast = toBroadcast }));
        g.Resume.AddRange(resume.Select(r => new GroupResume { Member = r.Member, ItemId = r.ItemId, PositionMs = r.PositionMs, At = r.At, TitleId = title, Broadcast = toBroadcast }));
        g.Passed.AddRange(passed.Select(p => p with { TitleId = title, Broadcast = toBroadcast }));
    }

    /// <summary>Under the lock: forgets a title's progress at the group's own pace, or on its broadcast schedule.</summary>
    private static void Forget(WatchGroup g, Guid title, bool broadcast)
    {
        g.Watched.RemoveAll(w => w.TitleId == title && w.Broadcast == broadcast);
        g.Resume.RemoveAll(r => r.TitleId == title && r.Broadcast == broadcast);
        g.Passed.RemoveAll(p => p.TitleId == title && p.Broadcast == broadcast);
    }

    /// <summary>
    /// Under the lock: before a group gets another title, whatever was kept for none in particular
    /// becomes its only title's, so the new one starts with nothing watched.
    /// </summary>
    private static void SettleOnlyTitle(WatchGroup g)
    {
        if (g.Titles.Count != 1)
        {
            return;
        }

        var only = g.Titles[0];
        foreach (var w in g.Watched.Where(w => w.TitleId == Guid.Empty))
        {
            (w.TitleId, w.Broadcast) = (only.Id, only.Broadcast);
        }

        foreach (var r in g.Resume.Where(r => r.TitleId == Guid.Empty))
        {
            (r.TitleId, r.Broadcast) = (only.Id, only.Broadcast);
        }
    }
}
