using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.IO;
using MediaBrowser.Model.Playlists;
using Nitrate.Companion.Partners;

namespace Nitrate.Companion.WatchOrders;

/// <summary>A playlist made from a watch order.</summary>
/// <param name="Id">The playlist.</param>
/// <param name="List">The list's id, as marked on it (its name, on one the old plugin made and that isn't taken over yet).</param>
/// <param name="Owner">Whose it is; empty: a watch group's copy.</param>
/// <param name="Items">What's in it, in order.</param>
/// <param name="Bare">It has no picture somebody chose, or the list's own: none, or Jellyfin's collage.</param>
public sealed record OrderPlaylist(Guid Id, string List, Guid Owner, IReadOnlyList<Guid> Items, bool Bare = false);

/// <summary>What the watch orders need of Jellyfin.</summary>
public interface IOrderShelf
{
    /// <summary>Everyone with an account, admins first.</summary>
    IReadOnlyList<Guid> People();

    /// <summary>Every playlist made from a list, people's own and watch groups' copies.</summary>
    IReadOnlyList<OrderPlaylist> Playlists();

    /// <summary>The playlists [person] can open.</summary>
    IReadOnlySet<Guid> Open(Guid person);

    /// <summary>The library as [person] may see it (null: all of it), to find lists' titles in.</summary>
    LibraryMatcher Library(Guid? person, string aliases, IdStore ids);

    /// <summary>Which of [items] [person] marked watched.</summary>
    IReadOnlySet<Guid> Watched(Guid person, IReadOnlyList<Guid> items);

    /// <summary>What [person] is playing now.</summary>
    IReadOnlySet<Guid> Playing(Guid person);

    /// <summary>Makes [person] an empty private playlist for [list].</summary>
    Task<OrderPlaylist?> MakeAsync(Guid person, WatchOrderList list, CancellationToken cancellationToken);

    /// <summary>Marks the playlist as made from the list [id].</summary>
    Task MarkAsync(Guid playlist, string id, CancellationToken cancellationToken);

    /// <summary>Calls the playlist [to] if it's still called [from].</summary>
    Task RenameAsync(Guid playlist, string from, string to, CancellationToken cancellationToken);

    /// <summary>Puts exactly [items] in the playlist.</summary>
    Task FillAsync(OrderPlaylist playlist, IReadOnlyList<Guid> items, CancellationToken cancellationToken);

    /// <summary>Gives it its description, and [cover], if any, as its picture.</summary>
    Task DressAsync(Guid playlist, string? description, string? cover, CancellationToken cancellationToken);

    /// <summary>Deletes the playlist.</summary>
    void Delete(Guid playlist);
}

/// <summary><see cref="IOrderShelf"/> over Jellyfin.</summary>
public class JellyfinOrderShelf : IOrderShelf
{
    private readonly ILibraryManager _library;
    private readonly IPlaylistManager _playlists;
    private readonly IUserManager _users;
    private readonly IUserDataManager _userData;
    private readonly ISessionManager _sessions;
    private readonly IFileSystem _files;
    private readonly OldPlugin _old;
    private readonly string _pictures;

    /// <summary>Initializes a new instance of the <see cref="JellyfinOrderShelf"/> class, keeping playlists' pictures in [pictures].</summary>
    public JellyfinOrderShelf(
        ILibraryManager library, IPlaylistManager playlists, IUserManager users, IUserDataManager userData, ISessionManager sessions, IFileSystem files, OldPlugin old, string pictures)
    {
        _library = library;
        _playlists = playlists;
        _users = users;
        _userData = userData;
        _sessions = sessions;
        _files = files;
        _old = old;
        _pictures = pictures;
    }

    /// <inheritdoc />
    public IReadOnlyList<Guid> People() =>
        _users.GetUsers().OrderByDescending(u => u.HasPermission(PermissionKind.IsAdministrator)).Select(u => u.Id).ToList();

    /// <inheritdoc />
    public IReadOnlyList<OrderPlaylist> Playlists() =>
        _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = [BaseItemKind.Playlist], Recursive = true })
            .Where(p => !string.IsNullOrEmpty(p.GetProviderId(JellyfinGroupCopies.ListKey)))
            .Select(p => _library.GetItemById(p.Id)) // The library's own instance, which others change too.
            .OfType<Playlist>().Select(Read).OfType<OrderPlaylist>().ToList();

    /// <inheritdoc />
    public IReadOnlySet<Guid> Open(Guid person) => _playlists.GetPlaylists(person).Select(p => p.Id).ToHashSet();

    /// <inheritdoc />
    public LibraryMatcher Library(Guid? person, string aliases, IdStore ids) =>
        new(_library, aliases, ids, person is { } id ? _users.GetUserById(id) : null);

    /// <inheritdoc />
    public IReadOnlySet<Guid> Watched(Guid person, IReadOnlyList<Guid> items)
    {
        if (_users.GetUserById(person) is not { } user || items.Count == 0)
        {
            return new HashSet<Guid>();
        }

        var data = _userData.GetUserDataBatch(items.Select(i => _library.GetItemById(i)).OfType<BaseItem>().ToList(), user);
        return data.Where(d => d.Value.Played).Select(d => d.Key).ToHashSet();
    }

    /// <inheritdoc />
    public IReadOnlySet<Guid> Playing(Guid person) =>
        _sessions.Sessions.Where(s => s.UserId == person || s.AdditionalUsers.Any(u => u.UserId == person))
            .Select(s => s.NowPlayingItem?.Id).OfType<Guid>().ToHashSet();

    /// <inheritdoc />
    public async Task<OrderPlaylist?> MakeAsync(Guid person, WatchOrderList list, CancellationToken cancellationToken)
    {
        // Empty at first: with titles in it, Jellyfin would begin a collage of their posters.
        var made = await _playlists.CreatePlaylist(new PlaylistCreationRequest { Name = list.PlaylistName, UserId = person, MediaType = MediaType.Video, Public = false }).ConfigureAwait(false);
        if (_library.GetItemById(Guid.Parse(made.Id)) is not Playlist playlist)
        {
            return null;
        }

        playlist.SetProviderId(JellyfinGroupCopies.ListKey, list.Id);
        await playlist.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, cancellationToken).ConfigureAwait(false);
        return Read(playlist);
    }

    /// <inheritdoc />
    public async Task MarkAsync(Guid playlist, string id, CancellationToken cancellationToken)
    {
        if (_library.GetItemById(playlist) is Playlist item)
        {
            item.SetProviderId(JellyfinGroupCopies.ListKey, id);
            await item.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, cancellationToken).ConfigureAwait(false);
        }
    }

    /// <inheritdoc />
    public async Task RenameAsync(Guid playlist, string from, string to, CancellationToken cancellationToken)
    {
        if (_library.GetItemById(playlist) is Playlist item && item.Name == from)
        {
            item.Name = to;
            await item.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, cancellationToken).ConfigureAwait(false);
        }
    }

    /// <inheritdoc />
    public async Task FillAsync(OrderPlaylist playlist, IReadOnlyList<Guid> items, CancellationToken cancellationToken)
    {
        // Set on the playlist itself: Jellyfin's own call works as one person, and leaves out of a group's what they can't see.
        if (_library.GetItemById(playlist.Id) is not Playlist item)
        {
            return;
        }

        item.LinkedChildren = items.Select(i => _library.GetItemById(i)).OfType<BaseItem>().Select(LinkedChild.Create).ToArray();
        item.DateLastMediaAdded = DateTime.UtcNow;
        await item.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, cancellationToken).ConfigureAwait(false);
    }

    /// <inheritdoc />
    public async Task DressAsync(Guid playlist, string? description, string? cover, CancellationToken cancellationToken)
    {
        if (_library.GetItemById(playlist) is not { } item)
        {
            return;
        }

        var locked = item.LockedFields.Contains(MetadataField.Overview);
        if (description is not null && (item.Overview != description || !locked))
        {
            item.Overview = description;
            if (!locked)
            {
                item.LockedFields = [.. item.LockedFields, MetadataField.Overview];
            }

            await item.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, cancellationToken).ConfigureAwait(false);
        }

        if (cover is null)
        {
            return;
        }

        // Jellyfin's own collage makes way, and the old plugin's copy, which may be deleted with it.
        var current = item.GetImageInfo(ImageType.Primary, 0);
        if (!Bare(item))
        {
            return;
        }

        // Kept outside the playlist's own folder, where every refresh puts a new collage.
        Directory.CreateDirectory(_pictures);
        var picture = Path.Combine(_pictures, playlist.ToString("N") + ".jpg");
        File.Copy(cover, picture, overwrite: true);
        if (current is not null && IsCollage(item, current) && File.Exists(current.Path))
        {
            File.Delete(current.Path);
        }

        item.SetImagePath(ImageType.Primary, 0, _files.GetFileInfo(picture));
        await item.UpdateToRepositoryAsync(ItemUpdateType.ImageUpdate, cancellationToken).ConfigureAwait(false);
    }

    /// <inheritdoc />
    public void Delete(Guid playlist)
    {
        if (_library.GetItemById(playlist) is Playlist item)
        {
            _library.DeleteItem(item, new DeleteOptions { DeleteFileLocation = true }, true);
            File.Delete(Path.Combine(_pictures, playlist.ToString("N") + ".jpg"));
        }
    }

    private bool IsCollage(BaseItem item, ItemImageInfo image) => image.IsLocalFile && _files.ContainsSubPath(item.GetInternalMetadataPath(), image.Path);

    private bool Bare(BaseItem item) =>
        item.GetImageInfo(ImageType.Primary, 0) is not { } image || IsCollage(item, image) || (image.IsLocalFile && _files.ContainsSubPath(_old.DataFolder, image.Path));

    private OrderPlaylist? Read(Playlist p) =>
        p.GetProviderId(JellyfinGroupCopies.ListKey) is not { Length: > 0 } list ? null
            : new OrderPlaylist(p.Id, list, string.IsNullOrEmpty(p.GetProviderId(JellyfinGroupCopies.GroupKey)) ? p.OwnerUserId : Guid.Empty, p.LinkedChildren.Select(c => c.ItemId ?? Guid.Empty).ToList(), Bare(p));
}
