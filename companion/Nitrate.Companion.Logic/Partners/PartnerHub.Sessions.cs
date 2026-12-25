namespace Nitrate.Companion.Partners;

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
