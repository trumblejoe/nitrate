using System.Text.Json;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Providers;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Unwanted;

/// <summary>
/// The languages a title may originally be in: what the server has for it and for its show, and
/// only when neither names a language, what the library's own metadata providers say (the server
/// asks them with the ids it already has, through its own plugins). An episode may carry something
/// no language list knows ("American Sign Language"), which must not hide its show's language.
/// Several answers are all kept: each only ever protects tracks.
/// </summary>
public sealed class OriginalLanguages
{
    private const string Kind = "unwantedoriginals";
    private static readonly TimeSpan Each = TimeSpan.FromSeconds(20);
    private readonly ILibraryManager _library;
    private readonly IProviderManager _providers;
    private readonly CompanionDb _db;
    private readonly ILogger<OriginalLanguages> _log;

    /// <summary>Initializes a new instance of the <see cref="OriginalLanguages"/> class.</summary>
    public OriginalLanguages(ILibraryManager library, IProviderManager providers, CompanionDb db, ILogger<OriginalLanguages> log)
    {
        _library = library;
        _providers = providers;
        _db = db;
        _log = log;
    }

    /// <summary>The title a video's original language belongs to: an episode's show, else itself.</summary>
    public static BaseItem Title(Video video) => (video as Episode)?.Series ?? (BaseItem)video;

    /// <summary>What is known of [video] without asking anyone; empty when nothing names a language.</summary>
    public IReadOnlyList<string> Of(Video video)
    {
        var title = Title(video);
        var own = Named([video.OriginalLanguage, title.OriginalLanguage]);
        return own.Count > 0 || _db.Pair(Kind, Key(title)) is not { } kept ? own : Named(JsonSerializer.Deserialize<List<string>>(kept) ?? []);
    }

    /// <summary>The languages among [codes], each once.</summary>
    public static IReadOnlyList<string> Named(IEnumerable<string?> codes) => codes.Select(TrackPlanner.Language).OfType<string>().Distinct().ToList();

    /// <summary>Asks the library's metadata providers for [video]'s original language, and keeps what they say. True when one knew.</summary>
    public async Task<bool> AskAsync(Video video, CancellationToken stop)
    {
        var title = Title(video);
        var found = title switch
        {
            Series series => await AskAsync<Series, SeriesInfo>(series, series.GetLookupInfo, stop).ConfigureAwait(false),
            Movie movie => await AskAsync<Movie, MovieInfo>(movie, movie.GetLookupInfo, stop).ConfigureAwait(false),
            _ => [],
        };
        if (found.Count == 0)
        {
            return false;
        }

        _db.PutPair(Kind, Key(title), JsonSerializer.Serialize(found));
        return true;
    }

    /// <summary>Whether [found] is certainly the title asked for: they share an id. A provider may otherwise have gone by the name alone.</summary>
    public static bool SameTitle(IReadOnlyDictionary<string, string> asked, IReadOnlyDictionary<string, string>? found) =>
        found != null && asked.Any(a => !string.IsNullOrWhiteSpace(a.Value) && found.Any(f => string.Equals(f.Key, a.Key, StringComparison.OrdinalIgnoreCase) && string.Equals(f.Value, a.Value, StringComparison.OrdinalIgnoreCase)));

    private static string Key(BaseItem title) => title.Id.ToString("N");

    private async Task<IReadOnlyList<string>> AskAsync<TItem, TInfo>(TItem title, Func<TInfo> info, CancellationToken stop)
        where TItem : BaseItem, IHasLookupInfo<TInfo>
        where TInfo : ItemLookupInfo, new()
    {
        var ids = new Dictionary<string, string>(title.ProviderIds);
        var said = new List<string?>();
        foreach (var provider in _providers.GetMetadataProviders<TItem>(title, _library.GetLibraryOptions(title)).OfType<IRemoteMetadataProvider<TItem, TInfo>>())
        {
            using var time = CancellationTokenSource.CreateLinkedTokenSource(stop);
            time.CancelAfter(Each);
            try
            {
                var answer = await provider.GetMetadata(info(), time.Token).WaitAsync(time.Token).ConfigureAwait(false);
                if (answer is { HasMetadata: true, Item: { } item } && SameTitle(ids, item.ProviderIds))
                {
                    said.Add(item.OriginalLanguage);
                }
            }
            catch (Exception e) when (e is not OutOfMemoryException && !stop.IsCancellationRequested)
            {
                _log.LogInformation("Unwanted tracks: {Provider} could not say what language {Name} is in: {Message}", provider.Name, title.Name, e.Message);
            }
        }

        var found = Named(said);
        _log.LogInformation("Unwanted tracks: the original language of {Name} is {Languages} (the server has {Own})", title.Name, found.Count == 0 ? "not known to any provider" : string.Join(", ", found), title.OriginalLanguage ?? "none");
        return found;
    }
}
