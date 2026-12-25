using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Devices;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Jellyfin.Data.Queries;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Model.Globalization;

namespace Nitrate.Companion.Nights;

/// <summary>A movie night's library and accounts, read from Jellyfin (never widening anyone's access).</summary>
public class JellyfinNightLibrary : INightLibrary
{
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IUserDataManager _userData;
    private readonly IDeviceManager _devices;
    private readonly ILocalizationManager _localization;
    private readonly Nitrate.Companion.Playlists.PlaylistRecordBook _playlists;

    /// <summary>Initializes a new instance of the <see cref="JellyfinNightLibrary"/> class.</summary>
    public JellyfinNightLibrary(ILibraryManager library, IUserManager users, IUserDataManager userData, IDeviceManager devices, ILocalizationManager localization, Nitrate.Companion.Playlists.PlaylistRecordBook playlists)
    {
        _playlists = playlists;
        _library = library;
        _users = users;
        _userData = userData;
        _devices = devices;
        _localization = localization;
    }

    /// <summary>A playlist entry as the ids played through: a show's episodes in watch order, anything else itself.</summary>
    private IEnumerable<Guid> Entries(BaseItem entry) => entry is Series
        ? Nitrate.Companion.Partners.EpisodeOrder.Viewing(
            _library.GetItemList(new InternalItemsQuery
            {
                AncestorIds = new[] { entry.Id },
                IncludeItemTypes = new[] { BaseItemKind.Episode },
                Recursive = true,
                IsVirtualItem = false,
            }).OfType<Episode>(),
            Nitrate.Companion.Partners.EpisodeOrder.Of).Select(e => e.Id)
        : new[] { entry.Id };

    /// <inheritdoc />
    public bool Seen(Guid user, Guid itemId)
    {
        var u = _users.GetUserById(user);
        var item = _library.GetItemById(itemId);
        return u is not null && item is not null && _userData.GetUserData(u, item)?.Played == true;
    }

    /// <inheritdoc />
    public bool Opens(Guid user, Guid itemId)
    {
        var u = _users.GetUserById(user);
        var item = _library.GetItemById(itemId);
        return u is not null && item is not null && item.IsVisibleStandalone(u);
    }

    /// <inheritdoc />
    public bool SignedInOn(Guid user, string deviceId) =>
        !string.IsNullOrEmpty(deviceId) && _devices.GetDevices(new DeviceQuery { DeviceId = deviceId, UserId = user }).Items.Count > 0;

    /// <inheritdoc />
    public NightTitle? Title(Guid host, Guid itemId, GuestRules? rules)
    {
        var u = _users.GetUserById(host);
        var item = _library.GetItemById(itemId);
        if (u is null || item is null || !item.IsVisibleStandalone(u))
        {
            return null;
        }

        // An episode is offered as its show (never by its own name).
        if (item is Episode e && e.Series is { } show)
        {
            item = show;
        }

        return item is Movie or Series && (rules is null || Within(item, rules)) ? TitleOf(item) : null;
    }

    /// <inheritdoc />
    public IReadOnlyList<NightTitle> Search(Guid host, string term, GuestRules rules, int limit)
    {
        var u = _users.GetUserById(host);
        if (u is null)
        {
            return Array.Empty<NightTitle>();
        }

        // The host's own view of the library (their access and rating), then the guests' rules.
        return _library.GetItemList(new InternalItemsQuery(u)
        {
            SearchTerm = term,
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
            IsVirtualItem = false,
            Limit = limit * 3,
        }).Where(i => Within(i, rules)).Take(limit).Select(TitleOf).ToList();
    }

    /// <inheritdoc />
    public IReadOnlySet<Guid> HeldBack(Guid user, IReadOnlyCollection<Guid> itemIds)
    {
        var u = _users.GetUserById(user);
        var wanted = itemIds.ToHashSet();
        var held = new HashSet<Guid>();
        if (u is null || wanted.Count == 0)
        {
            return held;
        }

        // Playlists they're partway through, by each one's own record: the entries after its next one
        // (on a broadcast schedule of it they no longer follow, nothing waits).
        var records = _playlists.All(user);
        foreach (var record in records)
        {
            if ((record.Watched.Count == 0 && record.Resume.Count == 0) || (record.Broadcast && record.StartYear is null))
            {
                continue;
            }

            if (_library.GetItemById(record.PlaylistId) is not MediaBrowser.Controller.Playlists.Playlist playlist)
            {
                continue;
            }

            // A whole show in the playlist stands for its episodes in watch order, as the apps play it.
            var watched = record.Watched.ToHashSet();
            var ahead = playlist.GetLinkedChildren().SelectMany(Entries).Where(id => !watched.Contains(id)).Skip(1);
            // Watched in it the other way already: nothing to wait for.
            var seen = records.Where(r => r.PlaylistId == record.PlaylistId).SelectMany(r => r.Watched).ToHashSet();
            held.UnionWith(ahead.Where(id => wanted.Contains(id) && !seen.Contains(id)));
        }

        // Collections they're partway through (one film watched, not all): the films after their next.
        var boxSets = _library.GetItemList(new InternalItemsQuery(u) { IncludeItemTypes = new[] { BaseItemKind.BoxSet }, Recursive = true });
        foreach (var set in boxSets.OfType<BoxSet>())
        {
            var films = set.GetLinkedChildren().OfType<Movie>().OrderBy(f => f.PremiereDate ?? DateTime.MaxValue).ThenBy(f => f.ProductionYear ?? int.MaxValue).ToList();
            if (!films.Any(f => wanted.Contains(f.Id)))
            {
                continue;
            }

            var played = films.Select(f => _userData.GetUserData(u, f)?.Played == true).ToList();
            if (!played.Contains(true) || !played.Contains(false))
            {
                continue;
            }

            var ahead = films.Where((f, i) => !played[i]).Skip(1).Select(f => f.Id);
            held.UnionWith(ahead.Where(wanted.Contains));
        }

        return held;
    }

    private bool Within(BaseItem item, GuestRules rules)
    {
        var libraries = _library.GetCollectionFolders(item).Select(f => f.Id).ToHashSet();
        if (!rules.LibraryIds.Any(libraries.Contains))
        {
            return false;
        }

        if (rules.MaxAge is not { } max)
        {
            return true;
        }

        // Unrated titles aren't let in under a limit; rated ones by Jellyfin's own scale (a score is the age a rating is for).
        var own = string.IsNullOrEmpty(item.OfficialRating) ? null : _localization.GetRatingScore(item.OfficialRating, null);
        return own is not null && own.Score <= max;
    }

    private static NightTitle TitleOf(BaseItem item) => new(
        item.Id,
        item.Name,
        item is Series ? "Series" : "Movie",
        item.ProductionYear,
        item.RunTimeTicks is { } t ? t / TimeSpan.TicksPerMillisecond : null,
        item.OfficialRating);
}
