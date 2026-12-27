namespace Nitrate.Companion.Partners;

/// <summary>One of a group's titles its live session can go on with, once a part ends.</summary>
/// <param name="RunId">The title as the group's progress names it.</param>
/// <param name="TitleId">The title.</param>
/// <param name="Title">Its name.</param>
/// <param name="PartId">The next part of it.</param>
/// <param name="PartLabel">"S1:E4", or a film's name.</param>
public record SessionOption(GroupRef RunId, Guid TitleId, string Title, Guid PartId, string? PartLabel);

/// <summary>What Group Watch Sessions (<see cref="WatchSessions"/>) ask of the watch groups.</summary>
public partial class PartnerHub
{
    /// <summary>
    /// A member's group for a Group Watch Session on <paramref name="itemId"/>: the group's id, its
    /// members, title names and which of its titles it counts in (<see cref="RunsFor"/>). Throws when the caller isn't in it, or the item isn't part of one of its titles.
    /// </summary>
    public (Guid Id, IReadOnlyList<Guid> Members, string Title, GroupRef Run) SessionGroup(Guid user, GroupRef groupId, Guid itemId)
    {
        // Outside the lock: it reads the library.
        var title = RunsFor(user, groupId, new[] { itemId }, Said.It("partner_only_what_groups_titles_watched", "Only what is in the group's titles can be watched in its Group Watch Session."))[0].Title;
        lock (_lock)
        {
            var g = Mine(user, groupId);
            return (g.Id, g.Members.ToList(), g.TitleNames, RefOf(g, title));
        }
    }

    /// <summary>Whether each of the group's titles has a session of its own, so that several can be live at once.</summary>
    public bool SeparateSessions(Guid groupId)
    {
        lock (_lock)
        {
            return _state.Groups.FirstOrDefault(x => x.Id == groupId)?.Schedule?.Party is { Separate: true };
        }
    }

    /// <summary>Whether the group has one session for several titles, which can go on with another of them when a part ends.</summary>
    public bool SharedSession(Guid groupId)
    {
        lock (_lock)
        {
            return _state.Groups.FirstOrDefault(x => x.Id == groupId) is { Titles.Count: > 1 } g && g.Schedule?.Party is not { Separate: true };
        }
    }

    /// <summary>
    /// What a session of the group can go on with once <paramref name="finished"/> (of
    /// <paramref name="run"/>) ends for those <paramref name="here"/>: in each title the first part
    /// not all of them have watched, the title that just played first. What the group's schedule
    /// still holds back, or one of them can't open, isn't offered. Reads the library.
    /// </summary>
    public IReadOnlyList<SessionOption> ContinueWith(Guid groupId, GroupRef run, Guid finished, IReadOnlyList<Guid> here)
    {
        WatchGroup? g;
        List<GroupWatch> record;
        lock (_lock)
        {
            g = _state.Groups.FirstOrDefault(x => x.Id == groupId);
            record = g?.Watched.ToList() ?? new();
        }

        if (g is null || here.Count == 0)
        {
            return Array.Empty<SessionOption>();
        }

        // What just ended is behind them, whether or not every player has said so yet.
        var titles = g.Titles.ToList();
        if (titles.FirstOrDefault(t => RefOf(g, t) == run) is { } played)
        {
            var its = RecordOf(played, record);
            record.AddRange(here.Where(m => !its.Any(w => w.Member == m && w.ItemId == finished))
                .Select(m => new GroupWatch { Member = m, ItemId = finished, At = _time.GetUtcNow(), TitleId = played.Id, Broadcast = played.Broadcast }));
        }

        var orders = Orders(g, here[0]);
        var held = View(g, here[0], record, orders).Titles!.ToDictionary(t => t.RunId, t => t.LockedFromId);
        return titles.OrderBy(t => RefOf(g, t) == run ? 0 : 1).Select(t =>
        {
            var order = orders.TryGetValue(t, out var o) ? o : Array.Empty<Guid>();
            var its = RecordOf(t, record);
            if (order.Count == 0 || PartOf(false, here.Select(m => FromRecord(order, its, m)).ToList()) is not { } part)
            {
                return null;
            }

            var out_ = !held.TryGetValue(RefOf(g, t), out var from) || from is not { } locked || IndexIn(order, part) < IndexIn(order, locked);
            return out_ && here.Skip(1).All(m => OrderIn(g.Schedule, t, m).Contains(part))
                ? new SessionOption(RefOf(g, t), t.Id, t.Name, part, Short(_watch.Label(part))) : null;
        }).OfType<SessionOption>().ToList();
    }

    /// <summary>The members of one of the caller's groups. Throws when they aren't in it.</summary>
    public IReadOnlyList<Guid> SessionMembers(Guid user, Guid groupId)
    {
        lock (_lock)
        {
            return (_state.Groups.FirstOrDefault(x => x.Id == groupId && x.Members.Contains(user))
                ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_no_such_group", "No such group."))).Members.ToList();
        }
    }

    /// <summary>Someone's name as the groups show it (null: no such account).</summary>
    public string? NameOf(Guid user) => _directory.NameOf(user);

    /// <summary>A part's short label ("S1:E4", or a film's name), when the library knows one.</summary>
    public string? PartLabel(Guid itemId) => Short(_watch.Label(itemId));
}
