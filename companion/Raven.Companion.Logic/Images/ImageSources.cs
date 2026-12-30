using Jellyfin.Data.Enums;
using MediaBrowser.Common.Plugins;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Providers;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.IO;
using MediaBrowser.Model.Providers;
using Microsoft.Extensions.Logging;
using Raven.Companion.Metadata;

namespace Raven.Companion.Images;

/// <summary>A kind of picture TMDb's plugin fetches shrunken.</summary>
/// <param name="Type">"Primary", "Backdrop", "Logo", "Still" or "Profile" (people's photos).</param>
/// <param name="Size">TMDb's name for the size: "w45" (45 pixels wide), "h632".</param>
public record ShrunkKind(string Type, string Size);

/// <summary>How one image provider answered for the titles tried.</summary>
/// <param name="Name">The provider.</param>
/// <param name="Answer">"ok", "nothing" (answered, with no picture for any), "failed" (every ask failed) or "off" (in those titles' libraries).</param>
public record ProviderCheck(string Name, string Answer);

/// <summary>The check of the server's image providers.</summary>
/// <param name="Shrunk">Kinds TMDb's plugin fetches shrunken.</param>
/// <param name="Providers">How each provider answered.</param>
/// <param name="Tried">How many titles they were asked for.</param>
public record ImageProvidersCheck(IReadOnlyList<ShrunkKind> Shrunk, IReadOnlyList<ProviderCheck> Providers, int Tried);

/// <summary>A saved logo as small as one of TMDb's shrunken sizes.</summary>
/// <param name="Id">Its title.</param>
/// <param name="Name">The title's name.</param>
/// <param name="Width">The logo's width.</param>
/// <param name="Height">Its height.</param>
public record ShrunkLogo(Guid Id, string Name, int Width, int Height);

/// <summary>Whether a logo was replaced.</summary>
/// <param name="Replaced">False when TMDb has no larger picture that matches.</param>
public record RestoredLogo(bool Replaced);

/// <summary>TMDb's plugin's image sizes, read and set through its own settings (its class isn't in Jellyfin's packages).</summary>
public static class TmdbSizes
{
    /// <summary>TMDb's name for the size a picture was uploaded at.</summary>
    public const string Original = "original";

    /// <summary>The kinds the plugin has a size for, each its setting's name less "Size", and what the apps call it.</summary>
    private static readonly (string Setting, string Type)[] Kinds =
        [("Poster", "Primary"), ("Backdrop", "Backdrop"), ("Logo", "Logo"), ("Still", "Still"), ("Profile", "Profile")];

    /// <summary>The kinds [settings] shrinks; none set is the original.</summary>
    public static IReadOnlyList<ShrunkKind> Shrunk(object settings) => Kinds
        .Select(k => new ShrunkKind(k.Type, settings.GetType().GetProperty(k.Setting + "Size")?.GetValue(settings) as string ?? string.Empty))
        .Where(k => k.Size.Length > 0 && !string.Equals(k.Size, Original, StringComparison.OrdinalIgnoreCase))
        .ToList();

    /// <summary>Sets [type] to the original in [settings]; false when it has no such size.</summary>
    public static bool SetOriginal(object settings, string type)
    {
        var setting = Kinds.FirstOrDefault(k => string.Equals(k.Type, type, StringComparison.OrdinalIgnoreCase)).Setting;
        if (setting is null || settings.GetType().GetProperty(setting + "Size") is not { CanWrite: true } property)
        {
            return false;
        }

        property.SetValue(settings, Original);
        return true;
    }
}

/// <summary>Which saved logos are TMDb's shrunken ones, and which original each was.</summary>
public static class LogoMatch
{
    /// <summary>The widths TMDb shrinks logos to.</summary>
    private static readonly int[] Widths = [45, 92, 154, 185, 300, 500];

    /// <summary>Whether a logo [width] wide is as wide as TMDb's shrunken ones (it can round one pixel down).</summary>
    public static bool Shrunken(int width) => Widths.Any(w => width == w || width == w - 1);

    /// <summary>
    /// The original of a [width] by [height] logo: the first of [found] (Jellyfin's order: the title's
    /// language, English, no words, then the rest, best rated first) that is larger and has the same
    /// height when shrunk to that width. At the smallest sizes several can; the first is the one
    /// Jellyfin would have chosen.
    /// </summary>
    public static RemoteImageInfo? Original(int width, int height, IEnumerable<RemoteImageInfo> found) => found.FirstOrDefault(i =>
        i.Type == ImageType.Logo && !string.IsNullOrEmpty(i.Url) && i.Width > width && i.Height > 0
        && Math.Abs(((double)i.Height.Value * width / i.Width.Value) - height) <= 1);
}

/// <summary>
/// The server's image providers for the Library images overview (admins): sizes TMDb's plugin shrinks
/// pictures to, whether each provider answers, and saved logos that are such shrunken copies. Looking
/// changes nothing; a size or a logo changes only when it's asked for.
/// </summary>
public class ImageSources
{
    /// <summary>TMDb's plugin, as every Jellyfin comes with it.</summary>
    private static readonly Guid Tmdb = Guid.Parse("b8715ed1-6c47-4528-9ad3-f72deb539cd4");

    /// <summary>TMDb's name as an image provider.</summary>
    private const string TmdbProvider = "TheMovieDb";

    /// <summary>How many films, and how many shows, the providers are asked for.</summary>
    private const int Tries = 4;

    private static readonly TimeSpan Patience = TimeSpan.FromSeconds(20);

    private readonly ILibraryManager _library;
    private readonly IProviderManager _providers;
    private readonly IPluginManager _plugins;
    private readonly IFileSystem _files;
    private readonly IMetadataServer _server;
    private readonly ImageFiles _sizes;
    private readonly ILogger<ImageSources> _log;

    /// <summary>Initializes a new instance of the <see cref="ImageSources"/> class.</summary>
    public ImageSources(ILibraryManager library, IProviderManager providers, IPluginManager plugins, IFileSystem files, IMetadataServer server, ImageFiles sizes, ILogger<ImageSources> log)
    {
        _library = library;
        _providers = providers;
        _plugins = plugins;
        _files = files;
        _server = server;
        _sizes = sizes;
        _log = log;
    }

    /// <summary>The sizes, and how each provider answers for a few of the newest films and shows.</summary>
    public async Task<ImageProvidersCheck> CheckAsync(CancellationToken cancellationToken)
    {
        var titles = new[] { BaseItemKind.Movie, BaseItemKind.Series }.SelectMany(kind => _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = [kind],
            Recursive = true,
            IsVirtualItem = false,
            HasTmdbId = true,
            OrderBy = [(ItemSortBy.DateCreated, Jellyfin.Database.Implementations.Enums.SortOrder.Descending)],
            Limit = Tries,
        })).ToList();

        var names = new List<string>();
        var asks = new List<Task<(string Name, bool Failed, bool Any)>>();
        foreach (var title in titles)
        {
            names.AddRange(_providers.GetRemoteImageProviderInfo(title).Select(p => p.Name));

            // A full refresh's list: only what the title's library has turned off is left out, not everything for a locked title.
            var options = new ImageRefreshOptions(new DirectoryService(_files)) { ImageRefreshMode = MetadataRefreshMode.FullRefresh };
            asks.AddRange(_providers.GetImageProviders(title, options).OfType<IRemoteImageProvider>().Select(p => AskAsync(p, title, cancellationToken)));
        }

        var answers = (await Task.WhenAll(asks).ConfigureAwait(false)).ToLookup(a => a.Name, StringComparer.OrdinalIgnoreCase);
        var providers = names.Distinct(StringComparer.OrdinalIgnoreCase).Select(name => new ProviderCheck(name, Answer(answers[name].Select(a => (a.Failed, a.Any)).ToList()))).ToList();
        return new ImageProvidersCheck(Shrunk(), providers, titles.Count);
    }

    /// <summary>What a provider's answers come to (each: whether the ask failed, whether it gave any picture).</summary>
    public static string Answer(IReadOnlyCollection<(bool Failed, bool Any)> answers) =>
        answers.Count == 0 ? "off" : answers.Any(a => a.Any) ? "ok" : answers.All(a => a.Failed) ? "failed" : "nothing";

    /// <summary>Has TMDb's plugin fetch [kind] as uploaded from now on.</summary>
    public void FetchOriginal(string kind)
    {
        if (Settings() is not { } plugin || !TmdbSizes.SetOriginal(plugin.Configuration, kind))
        {
            throw new SaidException(Said.It("images_no_tmdb_size", "The TMDb plugin has no such image size setting."));
        }

        plugin.UpdateConfiguration(plugin.Configuration);
        _log.LogInformation("TMDb's plugin now fetches {Kind} images at their original size", kind);
    }

    /// <summary>Films' and shows' saved logos that are as small as TMDb's shrunken ones, by name.</summary>
    public IReadOnlyList<ShrunkLogo> ShrunkLogos(Guid? libraryId) => _library.GetItemList(new InternalItemsQuery
    {
        IncludeItemTypes = [BaseItemKind.Movie, BaseItemKind.Series],
        Recursive = true,
        IsVirtualItem = false,
        HasTmdbId = true,
        ParentId = libraryId ?? Guid.Empty,
    })
        .Select(item => (Item: item, Size: LogoSize(item)))
        .Where(t => t.Size is { } size && LogoMatch.Shrunken(size.Width))
        .Select(t => new ShrunkLogo(t.Item.Id, t.Item.Name ?? string.Empty, t.Size!.Value.Width, t.Size.Value.Height))
        .OrderBy(l => l.Name, StringComparer.OrdinalIgnoreCase)
        .ToList();

    /// <summary>Replaces [item]'s shrunken logo with its original; false when it isn't one, or TMDb has none that matches.</summary>
    public async Task<bool> RestoreAsync(BaseItem item, CancellationToken cancellationToken)
    {
        // Shrunken, TMDb's plugin doesn't say how big its pictures are, so nothing could be matched (and the next refresh would shrink it again).
        if (Shrunk().Any(k => k.Type == "Logo"))
        {
            throw new SaidException(Said.It("images_logos_shrunk", "Set TMDb's logos to full size first."));
        }

        if (LogoSize(item) is not { } size || !LogoMatch.Shrunken(size.Width))
        {
            return false;
        }

        var found = await _providers.GetAvailableRemoteImages(
            item,
            new RemoteImageQuery(TmdbProvider) { ImageType = ImageType.Logo, IncludeAllLanguages = true, IncludeDisabledProviders = true },
            cancellationToken).ConfigureAwait(false);
        if (LogoMatch.Original(size.Width, size.Height, found) is not { } original)
        {
            return false;
        }

        try
        {
            await _server.DownloadImageAsync(item, new Uri(original.Url!), ImageType.Logo).ConfigureAwait(false);
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or IOException or UnauthorizedAccessException)
        {
            _log.LogWarning(e, "The original logo of {Name} could not be saved", item.Name);
            throw new SaidException(Said.It("images_logo_not_saved", "The original logo could not be downloaded or saved. The Jellyfin log says why."));
        }

        return true;
    }

    private IReadOnlyList<ShrunkKind> Shrunk() => Settings() is { } plugin ? TmdbSizes.Shrunk(plugin.Configuration) : [];

    private IHasPluginConfiguration? Settings() => _plugins.GetPlugin(Tmdb)?.Instance as IHasPluginConfiguration;

    private (int Width, int Height)? LogoSize(BaseItem item)
    {
        if (item.GetImageInfo(ImageType.Logo, 0) is not { IsLocalFile: true } logo)
        {
            return null;
        }

        if (logo.Width > 0 && logo.Height > 0)
        {
            return (logo.Width, logo.Height);
        }

        var file = _sizes.Of(new SurveyImage(nameof(ImageType.Logo), 0, logo.Path, logo.Width, logo.Height, true, logo.DateModified));
        return file is { Width: { } width, Height: { } height } ? (width, height) : null;
    }

    private async Task<(string Name, bool Failed, bool Any)> AskAsync(IRemoteImageProvider provider, BaseItem title, CancellationToken cancellationToken)
    {
        try
        {
            // Asked directly: through the server's own list a failure only reaches its log. Some providers don't heed the token, so the wait has an end too.
            var images = await provider.GetImages(title, cancellationToken).WaitAsync(Patience, cancellationToken).ConfigureAwait(false);
            return (provider.Name, false, images.Any());
        }
        catch (Exception e) when (!cancellationToken.IsCancellationRequested)
        {
            _log.LogWarning(e, "The image provider {Provider} failed for {Name}", provider.Name, title.Name);
            return (provider.Name, true, false);
        }
    }
}
