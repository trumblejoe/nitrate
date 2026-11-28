using MediaBrowser.Controller.Entities.TV;

namespace Nitrate.Companion.Partners;

/// <summary>Where an episode sits: its numbers and, for a special (season 0), where it aired.</summary>
/// <param name="Id">The episode.</param>
/// <param name="Season">Its season number (0: a special).</param>
/// <param name="Number">Its episode number.</param>
/// <param name="AirsBeforeSeason">A special airing before this season.</param>
/// <param name="AirsBeforeEpisode">… before this episode of it.</param>
/// <param name="AirsAfterSeason">A special airing after this season.</param>
public record EpisodePlace(Guid Id, int? Season, int? Number, int? AirsBeforeSeason = null, int? AirsBeforeEpisode = null, int? AirsAfterSeason = null);

/// <summary>
/// A show's viewing order, the same rule as the apps' (core <c>episodes/EpisodeOrder.viewingOrder</c>):
/// regular episodes by season and number (unnumbered ones last in their season); specials where
/// they aired (before an episode, before a season, after a season); specials with no placement
/// left out. Ties go by id, as the apps do, so both sides list a show alike.
/// </summary>
public static class EpisodeOrder
{
    private const int Before = 0;
    private const int Episode = 1;
    private const int After = 2;

    /// <summary>Where [e] sits in its show's viewing order.</summary>
    public static EpisodePlace Of(Episode e) =>
        new(e.Id, e.ParentIndexNumber, e.IndexNumber, e.AirsBeforeSeasonNumber, e.AirsBeforeEpisodeNumber, e.AirsAfterSeasonNumber);

    /// <summary>
    /// A show's episodes for finding intros: [Order] the viewing order (what recaps look back
    /// through), [Seasons] the files compared with each other: each season with the specials that
    /// aired in it (before or after it), then the unplaced specials together.
    /// </summary>
    public static (List<T> Order, List<List<T>> Seasons) ForScanning<T>(IReadOnlyList<T> episodes, Func<T, EpisodePlace> place)
        where T : notnull
    {
        var order = Viewing(episodes, place);
        var placed = new HashSet<T>(order);
        static int SeasonOf(EpisodePlace p) => p.Season != 0 ? p.Season ?? int.MaxValue : p.AirsBeforeSeason ?? p.AirsAfterSeason ?? 0;
        var seasons = order.GroupBy(e => SeasonOf(place(e))).Select(g => g.ToList()).ToList();
        var loose = episodes.Where(e => !placed.Contains(e)).OrderBy(e => place(e).Number ?? int.MaxValue).ToList();
        if (loose.Count > 0)
        {
            seasons.Add(loose);
        }

        return (order, seasons);
    }

    /// <summary>[items] in viewing order, by each one's [place].</summary>
    public static List<T> Viewing<T>(IEnumerable<T> items, Func<T, EpisodePlace> place) =>
        items.Select(i => (Item: i, Place: place(i)))
            .Select(x => (x.Item, x.Place, Key: Key(x.Place)))
            .Where(x => x.Key is not null)
            .OrderBy(x => x.Key!.Value.Season).ThenBy(x => x.Key!.Value.Number).ThenBy(x => x.Key!.Value.Rank)
            .ThenBy(x => x.Place.Number ?? 0).ThenBy(x => x.Place.Id.ToString("D"), StringComparer.Ordinal)
            .Select(x => x.Item)
            .ToList();

    private static (int Season, int Number, int Rank)? Key(EpisodePlace p)
    {
        if (p.Season != 0)
        {
            return (p.Season ?? int.MaxValue, p.Number ?? int.MaxValue, Episode);
        }

        if (p.AirsBeforeSeason is { } s)
        {
            return (s, p.AirsBeforeEpisode ?? 0, Before);
        }

        return p.AirsAfterSeason is { } a ? (a, int.MaxValue, After) : null;
    }
}
