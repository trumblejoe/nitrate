using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations;
using MediaBrowser.Controller.BaseItemManager;
using MediaBrowser.Controller.Collections;
using MediaBrowser.Controller.Configuration;
using MediaBrowser.Controller.Drawing;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Providers;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.Globalization;
using MediaBrowser.Model.Providers;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Partners;
using Nitrate.Companion.SmartCollections;

namespace Nitrate.Companion.Franchises;

/// <summary>The server's own library and collections.</summary>
public class JellyfinShelf : ICollectionShelf
{
    /// <summary>The provider id the Companion marks its collections with: the franchise's key.</summary>
    public const string Mark = "NitrateFranchise";

    /// <summary>TheTVDB plugin's provider id for the lists a title is on (numbers, each followed by a semicolon).</summary>
    private const string TvdbLists = "TvdbCollection";

    private readonly ILibraryManager _library;
    private readonly ICollectionManager _collections;
    private readonly IProviderManager _providers;
    private readonly IImageProcessor _images;
    private readonly IBaseItemManager _items;
    private readonly ILogger<JellyfinShelf> _log;
    private readonly IServerConfigurationManager _server;
    private readonly IDbContextFactory<JellyfinDbContext> _database;
    private readonly PartnerHub _partners;
    private readonly SmartCollectionStore _smart;
    private readonly ILocalizationManager _localization;

    /// <summary>Initializes a new instance of the <see cref="JellyfinShelf"/> class.</summary>
    public JellyfinShelf(
        ILibraryManager library,
        ICollectionManager collections,
        IProviderManager providers,
        IImageProcessor images,
        IBaseItemManager items,
        IServerConfigurationManager server,
        IDbContextFactory<JellyfinDbContext> database,
        PartnerHub partners,
        SmartCollectionStore smart,
        ILocalizationManager localization,
        ILogger<JellyfinShelf> log)
    {
        _library = library;
        _collections = collections;
        _providers = providers;
        _images = images;
        _items = items;
        _log = log;
        _server = server;
        _database = database;
        _partners = partners;
        _smart = smart;
        _localization = localization;
    }

    /// <inheritdoc />
    public string? Language => _server.Configuration.PreferredMetadataLanguage;

    /// <inheritdoc />
    public IReadOnlyList<LibraryTitle> Library() => _library.GetItemList(new InternalItemsQuery
    {
        IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
        Recursive = true,
        IsVirtualItem = false,
        CollapseBoxSetItems = false,
    }).Where(i => i is not Video { PrimaryVersionId: not null }).Select(TitleOf).ToList();

    /// <summary>A film or show as the planner reads it.</summary>
    public static LibraryTitle TitleOf(BaseItem item)
    {
        var ids = new Dictionary<string, string>();
        foreach (var (name, provider) in new[] { ("nitrate", "NitrateDb"), ("tmdb", "Tmdb"), ("imdb", "Imdb"), ("tvdb", "Tvdb") })
        {
            if (item.ProviderIds.GetValueOrDefault(provider) is { Length: > 0 } id)
            {
                ids[name] = id;
            }
        }

        return new LibraryTitle(
            item.Id,
            item is Series ? "series" : "movie",
            item.Name,
            item.PremiereDate?.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture) ?? item.ProductionYear?.ToString(System.Globalization.CultureInfo.InvariantCulture),
            ids,
            item.ProviderIds.GetValueOrDefault(nameof(MetadataProvider.TmdbCollection)),
            (item as Movie)?.CollectionName,
            item.ProviderIds.GetValueOrDefault(TvdbLists)?.Split(';', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries));
    }

    /// <inheritdoc />
    public IReadOnlyList<ShelfCollection> Collections()
    {
        var smart = _smart.Rules().Select(_smart.Get).OfType<Guid>().ToHashSet();
        var used = _partners.InUse().Titles.ToHashSet();
        using (var db = _database.CreateDbContext())
        {
            used.UnionWith(db.UserData.AsNoTracking().Where(u => u.IsFavorite).Select(u => u.ItemId).Distinct().ToList());
        }

        return _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.BoxSet }, Recursive = true, CollapseBoxSetItems = false })
            .OfType<BoxSet>().Where(s => !smart.Contains(s.Id)).Select(s =>
            {
                var titles = s.GetLinkedChildren();
                var tmdb = s.ProviderIds.GetValueOrDefault(nameof(MetadataProvider.Tmdb)) ?? s.ProviderIds.GetValueOrDefault(nameof(MetadataProvider.TmdbCollection));
                return new ShelfCollection(
                    s.Id, s.Name, s.Overview, titles.Select(t => t.Id).ToHashSet(),
                    s.ProviderIds.GetValueOrDefault(Mark), tmdb,
                    tmdb is not null || s.ProviderIds.ContainsKey(TvdbLists) || s.ProviderIds.ContainsKey(nameof(MetadataProvider.Tvdb)) || titles.OfType<Movie>().Any(m => m.CollectionName == s.Name),
                    used.Contains(s.Id),
                    s.HasImage(ImageType.Primary),
                    s.OfficialRating,
                    s.LockedFields.Contains(MetadataField.OfficialRating));
            }).ToList();
    }

    /// <inheritdoc />
    public async Task<Guid> CreateAsync(FranchisePlan plan, IReadOnlyList<Guid> titles)
    {
        var ids = new Dictionary<string, string> { [Mark] = plan.Key };
        if (plan.Tmdb is not null)
        {
            ids[nameof(MetadataProvider.Tmdb)] = plan.Tmdb;
        }

        // Jellyfin keeps a collection in a folder of its name, and two of one name would be the same
        // collection: ours is made under its key as well, then named. Locked, so that Jellyfin's
        // search for the name doesn't replace what we write; its pictures are fetched here (below).
        var made = await _collections.CreateCollectionAsync(new CollectionCreationOptions
        {
            Name = plan.Name + " " + plan.Key.Replace(':', '-'),
            IsLocked = true,
            ProviderIds = ids,
            ItemIdList = titles.Select(g => g.ToString("N", System.Globalization.CultureInfo.InvariantCulture)).ToArray(),
        }).ConfigureAwait(false);
        await DescribeAsync(made.Id, plan.Name, plan.Overview).ConfigureAwait(false);
        await PictureAsync(made.Id).ConfigureAwait(false);
        return made.Id;
    }

    /// <inheritdoc />
    public async Task ChangeAsync(Guid collection, IReadOnlyList<Guid> add, IReadOnlyList<Guid> remove)
    {
        if (add.Count > 0)
        {
            await _collections.AddToCollectionAsync(collection, add).ConfigureAwait(false);
        }

        if (remove.Count > 0)
        {
            await _collections.RemoveFromCollectionAsync(collection, remove).ConfigureAwait(false);
        }
    }

    /// <inheritdoc />
    public async Task DescribeAsync(Guid collection, string name, string? overview)
    {
        if (_library.GetItemById(collection) is not BoxSet set)
        {
            return;
        }

        set.Name = name;
        set.Overview = overview;
        await set.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, CancellationToken.None).ConfigureAwait(false);
    }

    /// <inheritdoc />
    public IReadOnlyList<TitleRating> Ratings(IEnumerable<Guid> titles) => titles.Select(_library.GetItemById).OfType<BaseItem>().Where(t => !string.IsNullOrEmpty(t.OfficialRating)).Select(t =>
    {
        var score = _localization.GetRatingScore(t.OfficialRating, t.GetPreferredMetadataCountryCode());
        return new TitleRating(t.OfficialRating, score?.Score, score?.SubScore);
    }).ToList();

    /// <inheritdoc />
    public async Task RateAsync(Guid collection, string rating)
    {
        if (_library.GetItemById(collection) is not BoxSet set)
        {
            return;
        }

        set.OfficialRating = rating;
        if (!set.LockedFields.Contains(MetadataField.OfficialRating))
        {
            // Else the refresh Jellyfin queues after every change puts its lowest one back.
            set.LockedFields = set.LockedFields.Append(MetadataField.OfficialRating).ToArray();
        }

        await set.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, CancellationToken.None).ConfigureAwait(false);
    }

    /// <inheritdoc />
    public void Delete(Guid collection)
    {
        // Its own folder (Jellyfin's, in its data) goes with it, else the next scan would bring it back; never a title's files.
        if (_library.GetItemById(collection) is BoxSet set)
        {
            _library.DeleteItem(set, new DeleteOptions { DeleteFileLocation = true }, true);
        }
    }

    /// <inheritdoc />
    /// <remarks>
    /// TMDB's (or another source's the server's owner has on) for one with TMDB's number, else a
    /// collage of its first titles' posters, drawn by Jellyfin. Jellyfin does neither for a locked item,
    /// whatever refresh is asked for (12.4): <c>GetAvailableRemoteImages</c> leaves out every source, and
    /// <c>RefreshWithProviders</c> stops before the collage, which is itself only for locked ones.
    /// </remarks>
    public async Task PictureAsync(Guid collection)
    {
        if (_library.GetItemById(collection) is not BoxSet set || set.HasImage(ImageType.Primary))
        {
            return;
        }

        try
        {
            if (set.ProviderIds.ContainsKey(nameof(MetadataProvider.Tmdb)))
            {
                await DownloadAsync(set).ConfigureAwait(false);
            }

            if (!set.HasImage(ImageType.Primary))
            {
                await CollageAsync(set).ConfigureAwait(false);
            }

            await set.UpdateToRepositoryAsync(ItemUpdateType.ImageUpdate, CancellationToken.None).ConfigureAwait(false);
        }
        catch (Exception e) when (e is IOException or InvalidOperationException or ArgumentException or UnauthorizedAccessException)
        {
            // A poster that can't be read: tried again on the next run, the collection is fine without.
            _log.LogWarning(e, "No picture could be made for the franchise collection {Name}", set.Name);
        }
    }

    private async Task DownloadAsync(BoxSet set)
    {
        var options = _library.GetLibraryOptions(set).GetTypeOptions(nameof(BoxSet));
        foreach (var source in _providers.GetRemoteImageProviderInfo(set).Where(p => _items.IsImageFetcherEnabled(set, options, p.Name)))
        {
            var found = (await _providers.GetAvailableRemoteImages(set, new RemoteImageQuery(source.Name) { IncludeAllLanguages = true, IncludeDisabledProviders = true }, CancellationToken.None).ConfigureAwait(false)).ToList();
            foreach (var type in new[] { ImageType.Primary, ImageType.Backdrop, ImageType.Thumb })
            {
                // Best first; a backdrop without words on it before one with.
                var image = found.Where(i => i.Type == type && i.Url is not null && (type != ImageType.Backdrop || i.Width is null or >= 1280))
                    .OrderBy(i => type == ImageType.Backdrop && !string.IsNullOrEmpty(i.Language)).FirstOrDefault();
                if (image is null || set.HasImage(type))
                {
                    continue;
                }

                try
                {
                    await _providers.SaveImage(set, image.Url!, type, null, CancellationToken.None).ConfigureAwait(false);
                }
                catch (Exception e) when (e is HttpRequestException or TaskCanceledException)
                {
                    _log.LogInformation("A picture for the franchise collection {Name} couldn't be downloaded: {Reason}", set.Name, e.Message);
                }
            }
        }
    }

    private async Task CollageAsync(BoxSet set)
    {
        var posters = !_images.SupportsImageCollageCreation
            ? new List<string>()
            : set.GetLinkedChildren().OrderBy(t => t.PremiereDate ?? DateTime.MaxValue)
                .Select(t => t.GetImageInfo(ImageType.Primary, 0)).Where(i => i is { IsLocalFile: true } && File.Exists(i.Path)).Select(i => i!.Path).Take(4).ToList();
        if (posters.Count == 0)
        {
            return;
        }

        var folder = _server.ApplicationPaths.TempDirectory;
        var file = Path.Combine(folder, "nitrate-" + Guid.NewGuid().ToString("N") + ".png");
        try
        {
            Directory.CreateDirectory(folder);
            _images.CreateImageCollage(new ImageCollageOptions { InputPaths = posters, OutputPath = file, Width = 400, Height = 600 }, set.Name);
            await _providers.SaveImage(set, file, "image/png", ImageType.Primary, null, false, CancellationToken.None).ConfigureAwait(false);
        }
        finally
        {
            File.Delete(file);
        }
    }
}
