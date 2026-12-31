namespace Raven.Companion.Partners;

/// <summary>What the caller's groups have to say about one title as it is about to play.</summary>
public partial class PartnerHub
{
    /// <summary>
    /// The caller's groups whose schedule could ask about <paramref name="itemId"/> as it plays, each with
    /// only its titles that hold it, their parts in <see cref="TitleView.Order"/>. Play waits for this, so
    /// unlike <see cref="Groups"/> it reads no title that doesn't hold it, nor what the others in a group can open.
    /// </summary>
    public IReadOnlyList<GroupView> GroupsPlaying(Guid user, Guid itemId)
    {
        List<(WatchGroup Group, List<GroupTitle> Titles, List<GroupWatch> Record)> mine;
        lock (_lock)
        {
            mine = _state.Groups.Where(g => g.Members.Contains(user) && g.Schedule is { Active: true })
                .Select(g => (g, g.Titles.ToList(), g.Watched.ToList())).ToList();
        }

        // Outside the lock: it reads the library, once for each title whichever groups have it.
        var may = new Dictionary<Guid, bool>();
        var read = new Dictionary<(Guid Title, int? Year), IReadOnlyList<Guid>>();
        bool May(Guid title) => may.TryGetValue(title, out var m) ? m : may[title] = _watch.MayHold(title, itemId, user);
        IReadOnlyList<Guid> Order(GroupSchedule? schedule, GroupTitle title)
        {
            var key = (title.Id, title.Broadcast ? schedule?.StartYear(title.Id) : null);
            return read.TryGetValue(key, out var o) ? o : read[key] = OrderIn(schedule, title, user);
        }

        var views = new List<GroupView>();
        foreach (var (g, titles, record) in mine)
        {
            var schedule = g.Schedule;
            var holding = titles.Where(t => May(t.Id) && Order(schedule, t).Contains(itemId)).ToHashSet();
            if (holding.Count == 0)
            {
                continue;
            }

            // One title after another: what holds this one back is counted across them all.
            var needed = schedule is { Sequential: true, Paced: true } ? titles : holding.ToList();
            var view = View(g, user, record, needed.ToDictionary(t => t, t => Order(schedule, t)), holding);
            views.Add(view);
        }

        return views;
    }
}
