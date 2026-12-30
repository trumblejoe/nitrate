using System.Text.Json.Serialization;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Audio;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;

namespace Raven.Companion.Titles;

/// <summary>A film or show as anyone would know it: its ids at TMDB, TheTVDB and IMDb, else its name and year.</summary>
public record Work(string Name, int? Year, IReadOnlyDictionary<string, string> Ids)
{
    /// <summary>
    /// Whether they're the same one: by the ids both have, which must all agree; by name and year only where they have none in common.
    /// </summary>
    public bool Is(Work other)
    {
        var both = Ids.Keys.Where(other.Ids.ContainsKey).ToList();
        return both.Count > 0
            ? both.All(k => string.Equals(Ids[k], other.Ids[k], StringComparison.OrdinalIgnoreCase))
            : Year is not null && Year == other.Year && string.Equals(Name.Trim(), other.Name.Trim(), StringComparison.OrdinalIgnoreCase);
    }
}

/// <summary>
/// What a title in the library is, apart from the id Jellyfin gives it (made from its file's path, so a
/// renamed file, or a better copy under another name, is another id).
/// </summary>
/// <param name="Kind">"Movie", "Series", "Episode" or "Audio" (a song).</param>
/// <param name="Work">The film or song, or the show (an episode's too).</param>
/// <param name="Libraries">The libraries it's in: the same title in another one (a 4K library not everyone sees) is another copy, never its replacement.</param>
/// <param name="SeriesId">An episode's show, by Jellyfin's id.</param>
/// <param name="Season">An episode's season.</param>
/// <param name="Episode">An episode's number.</param>
/// <param name="Last">The last episode in its file, where that holds several.</param>
/// <param name="Album">A song's album and its artist, its disc and its number: with its name, what it is without a MusicBrainz id.</param>
public record TitleIdentity(
    string Kind,
    Work Work,
    IReadOnlyList<Guid> Libraries,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] Guid? SeriesId = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] int? Season = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] int? Episode = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] int? Last = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? Album = null)
{
    /// <summary>Whether they're the same title, in the same library.</summary>
    public bool Is(TitleIdentity other) =>
        Kind == other.Kind && Libraries.Intersect(other.Libraries).Any()
        && (Kind != "Episode"
            ? Work.Is(other.Work) || (Album is not null && Album == other.Album && string.Equals(Work.Name, other.Work.Name, StringComparison.OrdinalIgnoreCase) && !Work.Ids.Keys.Any(other.Work.Ids.ContainsKey))
            : Season is not null && Episode is not null && (Season, Episode, Last ?? Episode) == (other.Season, other.Episode, other.Last ?? other.Episode)
                && (SeriesId == other.SeriesId || Work.Is(other.Work)));
}

/// <summary>The library, as following titles needs it.</summary>
public interface ITitleLibrary
{
    /// <summary>What <paramref name="id"/> is; null when it isn't there, or isn't a film, show, episode or song with a file.</summary>
    TitleIdentity? Of(Guid id);

    /// <summary>Whether anything in the library has the id.</summary>
    bool Has(Guid id);

    /// <summary>Titles that may be <paramref name="title"/>, newest first (each is still compared).</summary>
    IEnumerable<(Guid Id, TitleIdentity Identity)> Like(TitleIdentity title);
}

/// <summary>Jellyfin's library.</summary>
public class JellyfinTitleLibrary(ILibraryManager library) : ITitleLibrary
{
    private static readonly string[] Providers = ["Tmdb", "Tvdb", "Imdb", "MusicBrainzRecording", "MusicBrainzTrack"];

    /// <inheritdoc />
    public TitleIdentity? Of(Guid id) => library.GetItemById(id) is { IsVirtualItem: false } item ? Of(item) : null;

    /// <inheritdoc />
    public bool Has(Guid id) => library.GetItemById(id) is not null;

    /// <inheritdoc />
    public IEnumerable<(Guid Id, TitleIdentity Identity)> Like(TitleIdentity title)
    {
        if (title.Kind != "Episode")
        {
            return Works(title.Kind == "Movie" ? BaseItemKind.Movie : title.Kind == "Audio" ? BaseItemKind.Audio : BaseItemKind.Series, title.Work).Select(Known).OfType<(Guid, TitleIdentity)>();
        }

        var shows = title.SeriesId is { } id && library.GetItemById(id) is Series same ? [same] : Works(BaseItemKind.Series, title.Work);
        return shows.SelectMany(s => library.GetItemList(new InternalItemsQuery
        {
            AncestorIds = [s.Id], IncludeItemTypes = [BaseItemKind.Episode], ParentIndexNumber = title.Season, IndexNumber = title.Episode, Recursive = true, IsVirtualItem = false,
        })).OrderByDescending(e => e.DateCreated).Select(Known).OfType<(Guid, TitleIdentity)>();
    }

    private (Guid Id, TitleIdentity Identity)? Known(BaseItem item) => Of(item) is { } what ? (item.Id, what) : null;

    private IEnumerable<BaseItem> Works(BaseItemKind kind, Work work)
    {
        IReadOnlyList<BaseItem> Ask(Action<InternalItemsQuery> how)
        {
            var query = new InternalItemsQuery { IncludeItemTypes = [kind], Recursive = true, IsVirtualItem = false, GroupByPresentationUniqueKey = false };
            how(query);
            return library.GetItemList(query);
        }

        var found = work.Ids.Count == 0 ? [] : Ask(q => q.HasAnyProviderId = work.Ids.ToDictionary(i => i.Key, i => i.Value));
        return found.Concat(Ask(q => q.Name = work.Name)).DistinctBy(i => i.Id).OrderByDescending(i => i.DateCreated);
    }

    private TitleIdentity? Of(BaseItem item)
    {
        var libraries = library.GetCollectionFolders(item).Select(f => f.Id).ToList();
        return item switch
        {
            Movie or Series => new TitleIdentity(item is Movie ? "Movie" : "Series", WorkOf(item), libraries),
            Audio { Album.Length: > 0 } a => new TitleIdentity("Audio", WorkOf(a), libraries, Album: string.Join('|', a.AlbumArtists.Append(a.Album).Append($"{a.ParentIndexNumber}.{a.IndexNumber}"))),
            Episode e when e.Series is { } show => new TitleIdentity("Episode", WorkOf(show), libraries, show.Id, e.ParentIndexNumber, e.IndexNumber, e.IndexNumberEnd),
            _ => null,
        };
    }

    private static Work WorkOf(BaseItem item) => new(
        item.Name ?? string.Empty, item.ProductionYear,
        Providers.Where(p => item.ProviderIds.TryGetValue(p, out var id) && !string.IsNullOrWhiteSpace(id)).ToDictionary(p => p, p => item.ProviderIds[p]));
}
