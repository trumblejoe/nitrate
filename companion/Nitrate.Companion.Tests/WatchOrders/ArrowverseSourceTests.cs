using Nitrate.Companion.WatchOrders;
using Xunit;

namespace Nitrate.Companion.Tests.WatchOrders;

// Sample data is made up. Never paste real guide content (titles) into tests.
public class ArrowverseSourceTests
{
    private static List<WatchOrderEntry> Season(string show, int season, params int[] episodes) =>
        episodes.Select(e => new WatchOrderEntry(show, season, e, null, 2020)).ToList();

    [Fact]
    public void Legends_season_5_is_renumbered_with_its_crossover_episode()
    {
        List<WatchOrderEntry> guide =
        [
            .. Season("Arrow", 8, 8), .. Season("Batwoman", 1, 10),
            .. Season("DC's Legends of Tomorrow", 5, [.. Enumerable.Range(1, 14)])
        ];

        var fixedList = ArrowverseSource.Build(guide).Entries;

        Assert.Equal(("DC's Legends of Tomorrow", 5, 1), (fixedList[1].SeriesName, fixedList[1].Season, fixedList[1].Episode)); // right after Arrow
        Assert.Equal(Enumerable.Range(1, 15), fixedList.Where(e => e.Season == 5).Select(e => e.Episode!.Value));
        Assert.Equal(("Batwoman", 2), (fixedList[2].SeriesName, fixedList[3].Episode));
        Assert.Equal(fixedList, ArrowverseSource.Build(fixedList).Entries); // applying it again changes nothing
    }

    [Fact]
    public void A_corrected_guide_is_left_alone()
    {
        List<WatchOrderEntry> guide =
        [
            .. Season("Arrow", 8, 8), .. Season("DC's Legends of Tomorrow", 5, [.. Enumerable.Range(1, 15)]), .. Season("Stargirl", 1, 10, 11, 12, 13)
        ];

        Assert.Equal(guide, ArrowverseSource.Build(guide).Entries);
    }

    [Fact]
    public void Stargirl_gets_its_skipped_episode_back_and_loses_the_repeats()
    {
        var list = ArrowverseSource.Build(Season("Stargirl", 1, 7, 8, 8, 9, 10, 12, 12, 13, 13));

        Assert.Equal([7, 8, 9, 10, 11, 12, 13], list.Entries.Select(e => e.Episode!.Value));
    }
}
