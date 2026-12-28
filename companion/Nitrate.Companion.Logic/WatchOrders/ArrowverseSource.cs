namespace Nitrate.Companion.WatchOrders;

/// <summary>
/// The Arrowverse in viewing order, from the copy of https://arrowverse.info/ the lists come with
/// (<see cref="OrderLists"/>): shows, episode numbers and dates only.
/// </summary>
public static class ArrowverseSource
{
    public const string PlaylistName = "Arrowverse";

    /// <summary>What it's kept by; never change it.</summary>
    public const string Id = "5072d78d-6ba5-4bdd-960c-117f3ce17cdc";

    public const string Description =
        "Every Arrowverse episode in the order it first aired, with the shows interleaved so crossover episodes play in the right place. " +
        "Order from arrowverse.info; updated automatically.";

    /// <summary>
    /// The playlist from the guide's entries , with the guide's
    /// known numbering mistakes put right. Each fix looks for the mistake first, so it does nothing
    /// once the guide is corrected, or when it has already been applied.
    /// </summary>
    public static WatchOrderList Build(IReadOnlyList<WatchOrderEntry> entries)
    {
        var list = entries.ToList();
        FixLegendsSeason5(list);
        FixStargirlSeason1(list);
        return new WatchOrderList(PlaylistName, list.Distinct().ToList()) { Description = Description };
    }

    /// <summary>
    /// The guide numbers Legends of Tomorrow season 5 without its crossover episode, which TheTVDB
    /// counts as S05E01, so every code is one too low. Shift them, and put the crossover episode
    /// where it aired: right after Arrow S08E08.
    /// </summary>
    private static void FixLegendsSeason5(List<WatchOrderEntry> list)
    {
        bool IsSeason5(WatchOrderEntry e) => e.Season == 5 && Is(e, "legendsoftomorrow");
        var season = list.Where(IsSeason5).ToList();
        var crossover = list.FindIndex(e => Is(e, "arrow") && e is { Season: 8, Episode: 8 });
        if (crossover < 0 || !season.Select(e => e.Episode!.Value).Order().SequenceEqual(Enumerable.Range(1, 14)))
        {
            return;
        }

        for (var i = 0; i < list.Count; i++)
        {
            if (IsSeason5(list[i]))
            {
                list[i] = list[i] with { Episode = list[i].Episode + 1 };
            }
        }

        list.Insert(crossover + 1, season[0] with { Episode = 1, Year = list[crossover].Year, Aired = list[crossover].Aired });
    }

    /// <summary>The guide lists Stargirl S01E12 twice and S01E11 never; the first one is E11.</summary>
    private static void FixStargirlSeason1(List<WatchOrderEntry> list)
    {
        bool IsEpisode(WatchOrderEntry e, int number) => e.Season == 1 && e.Episode == number && Is(e, "stargirl");
        if (!list.Exists(e => IsEpisode(e, 11)) && list.Count(e => IsEpisode(e, 12)) == 2)
        {
            var first = list.FindIndex(e => IsEpisode(e, 12));
            list[first] = list[first] with { Episode = 11 };
        }
    }

    private static bool Is(WatchOrderEntry entry, string show) =>
        entry.IsEpisode && LibraryMatcher.Normalize(entry.SeriesName) == show;
}
