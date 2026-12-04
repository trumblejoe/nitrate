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

    /// <summary>Initializes a new instance of the <see cref="JellyfinNightLibrary"/> class.</summary>
    public JellyfinNightLibrary(ILibraryManager library, IUserManager users, IUserDataManager userData, IDeviceManager devices, ILocalizationManager localization)
    {
        _library = library;
        _users = users;
        _userData = userData;
        _devices = devices;
        _localization = localization;
    }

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

    private bool Within(BaseItem item, GuestRules rules)
    {
        var libraries = _library.GetCollectionFolders(item).Select(f => f.Id).ToHashSet();
        if (!rules.LibraryIds.Any(libraries.Contains))
        {
            return false;
        }

        if (string.IsNullOrEmpty(rules.MaxRating))
        {
            return true;
        }

        // Unrated titles aren't let in under a limit; rated ones by Jellyfin's own scale.
        var max = _localization.GetRatingScore(rules.MaxRating, null);
        var own = string.IsNullOrEmpty(item.OfficialRating) ? null : _localization.GetRatingScore(item.OfficialRating, null);
        return max is not null && own is not null && own.Score <= max.Score;
    }

    private static NightTitle TitleOf(BaseItem item) => new(
        item.Id,
        item.Name,
        item is Series ? "Series" : "Movie",
        item.ProductionYear,
        item.RunTimeTicks is { } t ? t / TimeSpan.TicksPerMillisecond : null,
        item.OfficialRating);
}
