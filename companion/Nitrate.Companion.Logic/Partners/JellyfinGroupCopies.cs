using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using MediaBrowser.Controller.Providers;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.IO;
using MediaBrowser.Model.Playlists;

namespace Nitrate.Companion.Partners;

/// <summary><see cref="IGroupCopies"/> over Jellyfin's playlists.</summary>
public class JellyfinGroupCopies : IGroupCopies
{
    /// <summary>On every playlist the Watch Order plugin keeps (and on their copies): the list's id (its name, on one the plugin made and the Companion hasn't taken over yet). The mark's name there; never rename.</summary>
    public const string ListKey = "WatchOrderList";

    /// <summary>On a group's copy: the group's id. The Watch Order plugin fills playlists with both; never rename.</summary>
    public const string GroupKey = "NitrateGroup";

    private readonly ILibraryManager _library;
    private readonly IPlaylistManager _playlists;
    private readonly IProviderManager _providers;
    private readonly IFileSystem _files;

    /// <summary>Initializes a new instance of the <see cref="JellyfinGroupCopies"/> class.</summary>
    public JellyfinGroupCopies(ILibraryManager library, IPlaylistManager playlists, IProviderManager providers, IFileSystem files)
    {
        _library = library;
        _playlists = playlists;
        _providers = providers;
        _files = files;
    }

    /// <inheritdoc />
    public string? ListOf(Guid titleId) => _library.GetItemById(titleId) is Playlist p ? Mark(p, ListKey) : null;

    /// <inheritdoc />
    public bool IsCopyOf(Guid titleId, Guid groupId) =>
        _library.GetItemById(titleId) is Playlist p && Mark(p, GroupKey) == groupId.ToString("N");

    /// <inheritdoc />
    public bool Exists(Guid titleId) => _library.GetItemById(titleId) is not null;

    /// <inheritdoc />
    public IReadOnlyDictionary<string, Guid> Own(Guid userId) =>
        All().Where(p => p.OwnerUserId == userId && Mark(p, ListKey) is not null && Mark(p, GroupKey) is null)
            .GroupBy(p => Mark(p, ListKey)!).ToDictionary(g => g.Key, g => g.First().Id);

    /// <inheritdoc />
    public Guid? Make(Guid sourceId, Guid groupId, IReadOnlyList<Guid> members)
    {
        if (_library.GetItemById(sourceId) is not Playlist source || Mark(source, ListKey) is not { } list || members.Count == 0)
        {
            return null;
        }

        // Jellyfin makes a playlist for someone; it's nobody's a moment later.
        var made = _playlists.CreatePlaylist(new PlaylistCreationRequest
        {
            Name = source.Name, UserId = members[0], MediaType = source.MediaType, Public = false,
        }).GetAwaiter().GetResult();
        if (_library.GetItemById(Guid.Parse(made.Id)) is not Playlist copy)
        {
            return null;
        }

        copy.OwnerUserId = Guid.Empty;
        copy.OpenAccess = false;
        copy.Shares = members.Select(m => new PlaylistUserPermissions(m, false)).ToList();
        copy.LinkedChildren = source.LinkedChildren.ToArray();
        copy.Overview = source.Overview;
        copy.SetProviderId(ListKey, list);
        copy.SetProviderId(GroupKey, groupId.ToString("N"));
        copy.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, CancellationToken.None).GetAwaiter().GetResult();
        // A picture now rather than after the next scan (the plugin puts the list's own cover over it, where it has one).
        _providers.QueueRefresh(copy.Id, new MetadataRefreshOptions(new DirectoryService(_files)), RefreshPriority.High);
        return copy.Id;
    }

    /// <inheritdoc />
    public void DeleteUnused(IReadOnlySet<Guid> used)
    {
        foreach (var p in All().Where(p => Mark(p, GroupKey) is not null && !used.Contains(p.Id)).ToList())
        {
            _library.DeleteItem(p, new DeleteOptions { DeleteFileLocation = true }, true);
        }
    }

    private static string? Mark(Playlist p, string key) => p.GetProviderId(key) is { Length: > 0 } v ? v : null;

    private IEnumerable<Playlist> All() =>
        _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Playlist }, Recursive = true }).OfType<Playlist>();
}
