using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Nitrate.Companion.Playlists;

namespace Nitrate.Companion.Channels;

/// <summary>The Jellyfin library, as channels read it (from the server's database; files are never touched).</summary>
public class JellyfinChannelLibrary : IChannelLibrary, IBroadcastLibrary
{
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IUserDataManager? _userData;
    private readonly ChannelFranchises? _franchises;

    /// <summary>Initializes a new instance of the <see cref="JellyfinChannelLibrary"/> class (<paramref name="userData"/> and <paramref name="franchises"/> only for channels).</summary>
    public JellyfinChannelLibrary(ILibraryManager library, IUserManager users, IUserDataManager? userData = null, ChannelFranchises? franchises = null)
    {
        _userData = userData;
        _franchises = franchises;
        _library = library;
        _users = users;
    }

    /// <inheritdoc />
    public IReadOnlyList<PlayItem> Expand(ChannelSource source)
    {
        var item = _library.GetItemById(source.Id);
        if (item is null)
        {
            return Array.Empty<PlayItem>();
        }

        return source.Kind switch
        {
            SourceKind.Library => LibraryItems(item),
            _ => Playable(item),
        };
    }

    /// <inheritdoc />
    public IReadOnlyList<BroadcastTitle> Titles(Guid titleId) =>
        (_library.GetItemById(titleId) is { } title ? Playable(title) : Array.Empty<PlayItem>()).DistinctBy(p => p.Id).Select(p => _library.GetItemById(p.Id) is { } item
            ? new BroadcastTitle(p.Id, Premiere(item), (item as Episode)?.SeriesId, (item as Episode)?.ParentIndexNumber, p.RuntimeMs)
            : null).OfType<BroadcastTitle>().ToList();

    /// <summary>The day it first came out, as Jellyfin shows it (it keeps the day as midnight UTC).</summary>
    private static DateOnly? Premiere(BaseItem item) => item.PremiereDate is { Year: > 1880 } d ? DateOnly.FromDateTime(d) : null;

    /// <inheritdoc />
    public bool CanSee(Guid itemId, Guid userId)
    {
        var user = _users.GetUserById(userId);
        var item = _library.GetItemById(itemId);
        return user is not null && item is not null && item.IsVisibleStandalone(user);
    }

    /// <inheritdoc />
    public ProgramLabel? Describe(Guid itemId)
    {
        var item = _library.GetItemById(itemId);
        return item switch
        {
            null => null,
            Episode e => new ProgramLabel(e.SeriesId, e.SeriesName ?? e.Name, null, ChannelRun.Series),
            Movie m => new ProgramLabel(m.Id, m.Name, m.ProductionYear?.ToString(System.Globalization.CultureInfo.InvariantCulture), "Movie"),
            _ => new ProgramLabel(item.Id, item.Name, null, item.GetBaseItemKind().ToString()),
        };
    }

    /// <inheritdoc />
    public ChannelRun? RunOf(Guid itemId) => _library.GetItemById(itemId) switch
    {
        Episode e => new ChannelRun(e.SeriesId, e.SeriesName ?? e.Name, ChannelRun.Series, ShowEpisodes(e.SeriesId).Select(p => p.Id).ToList()),
        Movie m => _franchises?.Of(m.Id),
        _ => null,
    };

    /// <inheritdoc />
    public bool Watched(Guid itemId, Guid userId) =>
        _userData is not null && _users.GetUserById(userId) is { } user && _library.GetItemById(itemId) is { } item && _userData.GetUserData(user, item)?.Played == true;

    private static PlayItem? Play(BaseItem i) =>
        i.RunTimeTicks is > 0 && !i.IsVirtualItem ? new PlayItem(i.Id, i.RunTimeTicks.Value / TimeSpan.TicksPerMillisecond) : null;

    private IReadOnlyList<PlayItem> Playable(BaseItem item) => item switch
    {
        // A show in viewing order (specials where they aired: Partners/EpisodeOrder); a season as numbered.
        Series s => ShowEpisodes(s.Id),
        Season season => Episodes(season.Id).Select(Play).OfType<PlayItem>().ToList(),
        Folder folder when item is BoxSet or MediaBrowser.Controller.Playlists.Playlist =>
            folder.GetLinkedChildren().SelectMany(child => child is Series or Season ? Playable(child) : (Play(child) is { } p ? new[] { p } : Array.Empty<PlayItem>())).ToList(),
        _ => Play(item) is { } p ? new[] { p } : Array.Empty<PlayItem>(),
    };

    /// <summary>A show's episodes as it airs: viewing order, specials where they aired, unplaced ones left out.</summary>
    private List<PlayItem> ShowEpisodes(Guid seriesId) =>
        Nitrate.Companion.Partners.EpisodeOrder.Viewing(Episodes(seriesId), Nitrate.Companion.Partners.EpisodeOrder.Of).Select(Play).OfType<PlayItem>().ToList();

    private List<Episode> Episodes(Guid ancestor) => _library.GetItemList(new InternalItemsQuery
    {
        AncestorIds = new[] { ancestor },
        IncludeItemTypes = new[] { BaseItemKind.Episode },
        Recursive = true,
        IsVirtualItem = false,
        OrderBy = new[] { (ItemSortBy.ParentIndexNumber, SortOrder.Ascending), (ItemSortBy.IndexNumber, SortOrder.Ascending) },
    }).OfType<Episode>().ToList();

    private IReadOnlyList<PlayItem> LibraryItems(BaseItem library)
    {
        var movies = _library.GetItemList(new InternalItemsQuery
        {
            AncestorIds = new[] { library.Id },
            IncludeItemTypes = new[] { BaseItemKind.Movie },
            Recursive = true,
            IsVirtualItem = false,
            OrderBy = new[] { (ItemSortBy.SortName, SortOrder.Ascending) },
        }).Select(Play).OfType<PlayItem>().ToList();
        if (movies.Count > 0)
        {
            return movies;
        }

        return _library.GetItemList(new InternalItemsQuery
        {
            AncestorIds = new[] { library.Id },
            IncludeItemTypes = new[] { BaseItemKind.Series },
            Recursive = true,
            OrderBy = new[] { (ItemSortBy.SortName, SortOrder.Ascending) },
        }).SelectMany(s => ShowEpisodes(s.Id)).ToList();
    }
}
