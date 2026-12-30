using System.Collections.Concurrent;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using MediaBrowser.Model.Entities;
using Raven.Companion.Partners;
using Raven.Companion.Playlists;

namespace Raven.Companion.Channels;

/// <summary>The Jellyfin library, as channels read it (from the server's database; files are never touched).</summary>
public class JellyfinChannelLibrary : IChannelLibrary, IBroadcastLibrary
{
    private static readonly TimeSpan ListsKept = TimeSpan.FromMinutes(1);

    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly ChannelFranchises? _franchises;
    private readonly IPlaylistManager? _playlists;
    private readonly PlaylistRecordBook? _records;
    private readonly Func<Guid, bool>? _noStory;
    private readonly ConcurrentDictionary<Guid, (DateTimeOffset At, ILookup<Guid, ChannelOrder> Lists)> _lists = new();

    /// <summary>Initializes a new instance of the <see cref="JellyfinChannelLibrary"/> class (the rest only for channels).</summary>
    /// <param name="library">Jellyfin's library.</param>
    /// <param name="users">Its accounts.</param>
    /// <param name="franchises">The franchises.</param>
    /// <param name="playlists">Its playlists.</param>
    /// <param name="records">Playlists' own records.</param>
    /// <param name="noStory">Whether a collection is only a list of titles (a smart one, a studio's films).</param>
    public JellyfinChannelLibrary(ILibraryManager library, IUserManager users, ChannelFranchises? franchises = null, IPlaylistManager? playlists = null, PlaylistRecordBook? records = null, Func<Guid, bool>? noStory = null)
    {
        _playlists = playlists;
        _records = records;
        _noStory = noStory;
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
    public ChannelOrder? OrderOf(ChannelSource source) => (source.Kind, _library.GetItemById(source.Id)) switch
    {
        (SourceKind.Playlist, Playlist list) => new ChannelOrder(list.Id, Playable(list).Select(p => p.Id).ToList()),
        (SourceKind.Collection, BoxSet set) when _noStory?.Invoke(set.Id) != true => new ChannelOrder(set.Id, set.GetLinkedChildren().OfType<Movie>()
            .OrderBy(f => f.PremiereDate ?? DateTime.MaxValue).ThenBy(f => f.ProductionYear ?? int.MaxValue).Select(f => f.Id).ToList()),
        _ => null,
    };

    /// <inheritdoc />
    public bool Holds(IReadOnlyList<ChannelSource> sources, Guid itemId) => _library.GetItemById(itemId) is { } item && sources.Any(s => s.Id == itemId || s.Kind switch
    {
        SourceKind.Series => (item as Episode)?.SeriesId == s.Id,
        SourceKind.Item => (item as Episode)?.SeasonId == s.Id,
        SourceKind.Library => _library.GetCollectionFolders(item).Any(f => f.Id == s.Id),
        _ => Expand(s).Any(p => p.Id == itemId),
    });

    /// <inheritdoc />
    public IReadOnlyList<ChannelOrder> ListsOf(Guid itemId, Guid userId)
    {
        if (_playlists is null)
        {
            return Array.Empty<ChannelOrder>();
        }

        // Read again after a minute: a guide asks for hundreds of titles at a time.
        var now = DateTimeOffset.UtcNow;
        if (!_lists.TryGetValue(userId, out var known) || now - known.At > ListsKept)
        {
            known = (now, Lists(userId));
            _lists[userId] = known;
        }

        return known.Lists[itemId].ToList();
    }

    private ILookup<Guid, ChannelOrder> Lists(Guid userId)
    {
        var started = (_records?.All(userId) ?? Array.Empty<PlaylistRecord>()).ToLookup(r => r.PlaylistId);
        return _playlists!.GetPlaylists(userId).Select(p => _library.GetItemById(p.Id)).OfType<Playlist>()
            // A watch order open to them, or a playlist of their own or that they've started; not one somebody else merely shares.
            .Select(p => (List: p, Story: !string.IsNullOrEmpty(p.GetProviderId(JellyfinGroupCopies.ListKey))))
            .Where(p => p.Story || p.List.OwnerUserId == userId || started.Contains(p.List.Id))
            .Select(p => new ChannelOrder(p.List.Id, Playable(p.List).Select(i => i.Id).ToList(), p.Story ? null : started[p.List.Id].SelectMany(r => r.Watched).ToHashSet(), !p.Story))
            .Where(o => o.Order.Count > 1)
            // Watch orders first: they bind more than a playlist they contradict.
            .OrderBy(o => o.OnlyHere)
            .SelectMany(o => o.Order.Distinct().Select(i => (Item: i, Order: o))).ToLookup(x => x.Item, x => x.Order);
    }

    private static PlayItem? Play(BaseItem i) =>
        i.RunTimeTicks is > 0 && !i.IsVirtualItem ? new PlayItem(i.Id, i.RunTimeTicks.Value / TimeSpan.TicksPerMillisecond) : null;

    private IReadOnlyList<PlayItem> Playable(BaseItem item) => item switch
    {
        // A show in viewing order (specials where they aired: Partners/EpisodeOrder); a season as numbered.
        Series s => ShowEpisodes(s.Id),
        Season season => Episodes(season.Id).Select(Play).OfType<PlayItem>().ToList(),
        Folder folder when item is BoxSet or Playlist =>
            folder.GetLinkedChildren().SelectMany(child => child is Series or Season ? Playable(child) : (Play(child) is { } p ? new[] { p } : Array.Empty<PlayItem>())).ToList(),
        _ => Play(item) is { } p ? new[] { p } : Array.Empty<PlayItem>(),
    };

    /// <summary>A show's episodes as it airs: viewing order, specials where they aired, unplaced ones left out.</summary>
    private List<PlayItem> ShowEpisodes(Guid seriesId) =>
        EpisodeOrder.Viewing(Episodes(seriesId), EpisodeOrder.Of).Select(Play).OfType<PlayItem>().ToList();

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
