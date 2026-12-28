namespace Nitrate.Companion.Partners;

/// <summary>One of the titles the caller watches with a group: what it holds and where everyone is in it.</summary>
/// <param name="Id">The title.</param>
/// <param name="Order">Its parts as the caller can see them, in watching order.</param>
/// <param name="Mine">Those the caller has watched themselves (Jellyfin's Watched, not a group's).</param>
/// <param name="Episodes">Whether every part is an episode.</param>
/// <param name="Progress">Where the other members of each group holding it are, as <see cref="PartnerHub.Progress"/> says.</param>
public record TitleStandingView(Guid Id, IReadOnlyList<Guid> Order, IReadOnlyList<Guid> Mine, bool Episodes, IReadOnlyList<PartnerProgressView> Progress);

/// <summary>Where everyone is in all the caller's group titles, with what Home's row of them shows.</summary>
public partial class PartnerHub
{
    /// <summary>
    /// Each of the caller's group titles once, whichever groups hold it, and the titles Home's cards show:
    /// for each group the caller's next part by its record, or the title itself where nothing is left, and
    /// what they're invited to. The library is read once for each title. Titles the caller can't see are left out.
    /// </summary>
    public (IReadOnlyList<TitleStandingView> Titles, IReadOnlyList<Guid> Cards) Standings(Guid user)
    {
        SeedRecords();
        List<(GroupTitle Title, GroupRef Run, List<Guid> Others, List<GroupWatch> Record, GroupSchedule? Schedule)> held;
        lock (_lock)
        {
            held = _state.Groups.Where(g => g.Members.Contains(user))
                .SelectMany(g => g.Titles.Select(t => (t, RefOf(g, t), g.Members.Where(m => m != user).ToList(), RecordOf(t, g.Watched), g.Schedule))).ToList();
        }

        var titles = new List<TitleStandingView>();
        var cards = new List<Guid>();

        // Outside the lock: it reads the library.
        foreach (var title in held.GroupBy(x => x.Title.Id))
        {
            if (_watch.Parts(title.Key, user) is not { } parts)
            {
                continue;
            }

            var seen = parts.Order.ToHashSet();
            var progress = new List<PartnerProgressView>();
            foreach (var x in title)
            {
                var order = x.Title.Broadcast ? OrderIn(x.Schedule, x.Title, user).Where(seen.Contains).ToList() : parts.Order;
                var mine = x.Record.Where(w => w.Member == user).Select(w => w.ItemId).ToHashSet();
                cards.Add(order.Where(id => !mine.Contains(id)).Select(id => (Guid?)id).FirstOrDefault() ?? title.Key);
                progress.AddRange(x.Others.Where(m => _directory.NameOf(m) is not null).Select(m => PlaceOf(x.Run, m, order, x.Record)));
            }

            titles.Add(new TitleStandingView(title.Key, parts.Order, parts.Watched, parts.Episodes, progress));
        }

        cards.AddRange(Incoming(user).Select(i => i.SeriesId));
        return (titles, cards.Distinct().ToList());
    }

    /// <summary>Where another member is in one of the group's titles.</summary>
    private PartnerProgressView PlaceOf(GroupRef run, Guid member, IReadOnlyList<Guid> order, IReadOnlyList<GroupWatch> record)
    {
        var p = FromRecord(order, record, member);
        return new PartnerProgressView(run.Group, member, _directory.NameOf(member)!, p.Watched, p.Last, p.NextId) { RunId = run };
    }
}
