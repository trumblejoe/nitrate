namespace Nitrate.Companion.Partners;

/// <summary>
/// Playlists a server plugin keeps for each person (Watch Order Playlists makes everyone their own,
/// marked with the list's name) and the copies watch groups have of them: the one place that makes
/// and deletes such a copy. Nobody owns a copy, so no one's watching, settings or account changes it;
/// the plugin fills it with the whole list and keeps it up to date.
/// </summary>
public interface IGroupCopies
{
    /// <summary>The list a playlist is one of, by the plugin's mark (a group's copy too); null for anything else.</summary>
    string? ListOf(Guid titleId);

    /// <summary>Whether the playlist is the copy of <paramref name="groupId"/>.</summary>
    bool IsCopyOf(Guid titleId, Guid groupId);

    /// <summary>Whether the library still has it.</summary>
    bool Exists(Guid titleId);

    /// <summary>The user's own playlist of each kept list, by the list's name.</summary>
    IReadOnlyDictionary<string, Guid> Own(Guid userId);

    /// <summary>Makes the group's copy of <paramref name="sourceId"/>, for its members to watch; null when it can't be made.</summary>
    Guid? Make(Guid sourceId, Guid groupId, IReadOnlyList<Guid> members);

    /// <summary>Deletes every group's copy not in <paramref name="used"/>.</summary>
    void DeleteUnused(IReadOnlySet<Guid> used);
}
