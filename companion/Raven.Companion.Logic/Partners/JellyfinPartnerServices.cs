using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;

namespace Raven.Companion.Partners;

/// <summary>Jellyfin's accounts for partners; admin-private accounts come from the plugin's settings.</summary>
public class JellyfinPartnerDirectory : IPartnerDirectory
{
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="JellyfinPartnerDirectory"/> class.</summary>
    public JellyfinPartnerDirectory(IUserManager users) => _users = users;

    /// <inheritdoc />
    public IReadOnlyList<(Guid Id, string Name)> Users() =>
        _users.GetUsers().Where(u => !u.HasPermission(PermissionKind.IsDisabled)).Select(u => (u.Id, u.Username)).ToList();

    /// <inheritdoc />
    public (Guid Id, string Name)? Find(string name)
    {
        var u = _users.GetUserByName(name.Trim())
            ?? _users.GetUsers().FirstOrDefault(x => string.Equals(x.Username, name.Trim(), StringComparison.OrdinalIgnoreCase));
        return u is null || u.HasPermission(PermissionKind.IsDisabled) ? null : (u.Id, u.Username);
    }

    /// <inheritdoc />
    public string? NameOf(Guid id)
    {
        var u = _users.GetUserById(id);
        return u is null || u.HasPermission(PermissionKind.IsDisabled) ? null : u.Username;
    }

    /// <inheritdoc />
    public bool AdminPrivate(Guid id) =>
        (Plugin.Instance?.Configuration.PrivateUserIds ?? Array.Empty<string>()).Any(s => Guid.TryParse(s, out var g) && g == id);
}

/// <summary>Watched state from Jellyfin's database (never the media files).</summary>
public class JellyfinWatchState : IWatchState
{
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IUserDataManager _userData;
    private readonly Changes.ChangeCounters _changes;
    private readonly KeptOrders _orders = new();

    /// <summary>Initializes a new instance of the <see cref="JellyfinWatchState"/> class.</summary>
    public JellyfinWatchState(ILibraryManager library, IUserManager users, IUserDataManager userData, Changes.ChangeCounters changes)
    {
        _changes = changes;
        _library = library;
        _users = users;
        _userData = userData;
    }

    /// <inheritdoc />
    public bool HiddenFrom(Guid titleId, Guid userId) =>
        _library.GetItemById(titleId) is MediaBrowser.Controller.Playlists.Playlist p
        && _users.GetUserById(userId) is not null
        && !p.OpenAccess && p.OwnerUserId != userId && !p.Shares.Any(s => s.UserId == userId);

    /// <inheritdoc />
    public int? Reach(Guid titleId, Guid userId, int parts)
    {
        var user = _users.GetUserById(userId);
        var title = _library.GetItemById(titleId);
        if (user is null || title is null)
        {
            return null;
        }

        if (!Visible(title, user))
        {
            return 0;
        }

        // A show's episodes go with the show; a playlist's or collection's parts each by their own rating and library.
        if (title is Series)
        {
            return null;
        }

        var theirs = Order(titleId, userId).Count;
        return theirs >= parts ? null : theirs;
    }

    /// <summary>
    /// Whether someone can open a title. A playlist goes by its owner and shares (its single lookup is stricter
    /// than its lists); anything else by the account's libraries and parental rating.
    /// </summary>
    private static bool Visible(BaseItem title, Jellyfin.Database.Implementations.Entities.User user) =>
        title is MediaBrowser.Controller.Playlists.Playlist p
            ? p.OpenAccess || p.OwnerUserId == user.Id || p.Shares.Any(s => s.UserId == user.Id)
            : title.IsVisibleStandalone(user);

    /// <inheritdoc />
    public TitleParts? Parts(Guid titleId, Guid userId)
    {
        if (_users.GetUserById(userId) is not { } user || _library.GetItemById(titleId) is not { } title || !Visible(title, user))
        {
            return null;
        }

        // The marks in one read, not one for each part.
        var items = TitleItems(titleId, user).Where(i => i.IsVisible(user)).ToList();
        var marks = items.Count == 0 ? new() : _userData.GetUserDataBatch(items, user);
        return new TitleParts(
            items.Select(i => i.Id).ToList(),
            items.Where(i => marks.TryGetValue(i.Id, out var d) && d.Played).Select(i => i.Id).ToList(),
            items.All(i => i is Episode));
    }

    /// <summary>
    /// Adds the share to the playlist itself: Jellyfin's own <c>IPlaylistManager.AddUserToShares</c>
    /// looks the playlist up as the person being added, who can't see it yet, and fails for everyone
    /// it's needed for (12.4).
    /// </summary>
    public void ShareWith(Guid titleId, Guid userId)
    {
        if (_library.GetItemById(titleId) is MediaBrowser.Controller.Playlists.Playlist p && !p.Shares.Any(s => s.UserId == userId))
        {
            SetShares(p, p.Shares.Append(new MediaBrowser.Model.Entities.PlaylistUserPermissions(userId, false)));
        }
    }

    /// <inheritdoc />
    public void Unshare(Guid titleId, Guid userId)
    {
        if (_library.GetItemById(titleId) is MediaBrowser.Controller.Playlists.Playlist p && p.Shares.Any(s => s.UserId == userId))
        {
            SetShares(p, p.Shares.Where(s => s.UserId != userId));
        }
    }

    private static void SetShares(MediaBrowser.Controller.Playlists.Playlist playlist, IEnumerable<MediaBrowser.Model.Entities.PlaylistUserPermissions> shares)
    {
        playlist.Shares = shares.ToList();
        playlist.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, CancellationToken.None).GetAwaiter().GetResult();
    }

    /// <inheritdoc />
    public ShowProgress Progress(Guid userId, Guid titleId)
    {
        var user = _users.GetUserById(userId);
        if (user is null)
        {
            return new ShowProgress(Array.Empty<Guid>(), null, null);
        }

        var items = TitleItems(titleId, user);
        var watched = items.Where(e => _userData.GetUserData(user, e)?.Played == true).ToList();
        var last = watched.LastOrDefault();
        var next = last is null ? items.FirstOrDefault() : items.SkipWhile(e => e.Id != last.Id).Skip(1).FirstOrDefault(e => !watched.Contains(e));
        var at = last is null ? null : _userData.GetUserData(user, last)?.LastPlayedDate;
        return new ShowProgress(
            watched.Select(e => e.Id).ToList(), last is null ? null : Label(last), next?.Id,
            items.Select(i => i.Id).ToList(), at is { } d ? new DateTimeOffset(DateTime.SpecifyKind(d, DateTimeKind.Utc)) : null);
    }

    /// <inheritdoc />
    public bool Belongs(Guid titleId, Guid itemId, Guid userId)
    {
        var user = _users.GetUserById(userId);
        return user is not null && TitleItems(titleId, user).Any(i => i.Id == itemId);
    }

    /// <inheritdoc />
    public bool MayHold(Guid titleId, Guid itemId, Guid userId)
    {
        if (titleId == itemId)
        {
            return true;
        }

        if (_users.GetUserById(userId) is not { } user || _library.GetItemById(titleId) is not { } title)
        {
            return false;
        }

        // Worked out already, and nothing has changed since: a big playlist needn't be opened.
        if (_orders.Find(titleId, userId, Stamp(user)) is { } order)
        {
            return order.Contains(itemId);
        }

        var show = (_library.GetItemById(itemId) as Episode)?.SeriesId;
        return title switch
        {
            Series => titleId == show,
            MediaBrowser.Controller.Playlists.Playlist p => Lists(p.GetChildren(user, true, new InternalItemsQuery(user))),
            Folder f => Lists(f.GetChildren(user, true, new InternalItemsQuery(user))),
            _ => false,
        };

        bool Lists(IEnumerable<BaseItem> items) => items.Any(i => i.Id == itemId || i.Id == show);
    }

    /// <inheritdoc />
    public string? Label(Guid itemId) => _library.GetItemById(itemId) is { } item ? Label(item) : null;

    /// <inheritdoc />
    public long RuntimeMs(Guid itemId) => (_library.GetItemById(itemId)?.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;

    /// <summary>"S2 E4" for an episode, else the title's name.</summary>
    private static string Label(BaseItem item) =>
        item is Episode e ? $"S{e.ParentIndexNumber ?? 0} E{e.IndexNumber ?? 0}" : item.Name;

    /// <summary>
    /// What a group's title holds, in watching order: a show's episodes in viewing order (specials
    /// where they aired, unplaced ones left out: <see cref="EpisodeOrder"/>), a
    /// playlist's items in its own order, a collection's in release order (shows in either
    /// expanded to their episodes), or a film or video on its own.
    /// </summary>
    private IReadOnlyList<BaseItem> TitleItems(Guid titleId, Jellyfin.Database.Implementations.Entities.User user)
    {
        var title = _library.GetItemById(titleId);
        switch (title)
        {
            case null:
                return Array.Empty<BaseItem>();
            case Series:
                return Episodes(titleId);
            case MediaBrowser.Controller.Playlists.Playlist playlist:
                return Expand(playlist.GetChildren(user, true, new InternalItemsQuery(user)));
            case Folder folder:
                return Expand(folder.GetChildren(user, true, new InternalItemsQuery(user))
                    .OrderBy(i => i.PremiereDate ?? DateTime.MaxValue).ThenBy(i => i.ProductionYear ?? int.MaxValue));
            default:
                return new[] { title };
        }
    }

    /// <summary>A list's items with its shows as their episodes, all of them read in one question however many shows it has.</summary>
    private List<BaseItem> Expand(IEnumerable<BaseItem> listed)
    {
        var items = listed.ToList();
        var shows = items.OfType<Series>().Select(s => s.Id).Distinct().ToArray();
        if (shows.Length < 2)
        {
            return items.SelectMany(i => i is Series ? Episodes(i.Id) : i.IsFolder ? new List<BaseItem>() : new List<BaseItem> { i }).ToList();
        }

        var of = Read(shows).ToLookup(e => shows.Contains(e.SeriesId) ? e.SeriesId : e.FindSeriesId());
        var ordered = shows.ToDictionary(s => s, s => EpisodeOrder.Viewing(of[s], EpisodeOrder.Of).Cast<BaseItem>().ToList());
        return items.SelectMany(i => i is Series ? ordered[i.Id] : i.IsFolder ? new List<BaseItem>() : new List<BaseItem> { i }).ToList();
    }

    private List<BaseItem> Episodes(Guid seriesId) =>
        EpisodeOrder.Viewing(Read(new[] { seriesId }), EpisodeOrder.Of).Cast<BaseItem>().ToList();

    private IEnumerable<Episode> Read(Guid[] shows) => _library.GetItemList(new InternalItemsQuery
    {
        AncestorIds = shows,
        IncludeItemTypes = new[] { BaseItemKind.Episode },
        Recursive = true,
        IsVirtualItem = false,
    }).OfType<Episode>();

    /// <summary>What a kept order goes by: the library and playlists as they are, and what the account may see of them.</summary>
    private object Stamp(Jellyfin.Database.Implementations.Entities.User user) => (
        _changes.Held,
        user.MaxParentalRatingScore,
        user.MaxParentalRatingSubScore,
        user.HasPermission(PermissionKind.EnableAllFolders),
        string.Join('\n', new[] { PreferenceKind.EnabledFolders, PreferenceKind.BlockedMediaFolders, PreferenceKind.BlockedTags, PreferenceKind.AllowedTags, PreferenceKind.BlockUnratedItems }
            .Select(k => string.Join('\t', user.GetPreference(k)))));

    /// <inheritdoc />
    public IReadOnlyList<Guid> Order(Guid titleId, Guid userId)
    {
        var user = _users.GetUserById(userId);
        return user is null ? Array.Empty<Guid>() : _orders.Get(titleId, userId, Stamp(user), () => TitleItems(titleId, user).Select(i => i.Id).ToList());
    }
}
