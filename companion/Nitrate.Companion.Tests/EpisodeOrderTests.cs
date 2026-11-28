using Nitrate.Companion.Partners;
using Nitrate.Companion.Recommendations;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>A show's viewing order: the same rule as the apps' (core EpisodeOrder / UpNextTest), so groups' records line up.</summary>
public class EpisodeOrderTests
{
    private static EpisodePlace Ep(int season, int? number, int? before = null, int? beforeEpisode = null, int? after = null) =>
        new(Guid.NewGuid(), season, number, before, beforeEpisode, after);

    [Fact]
    public void SpecialsGoWhereTheyAiredAndUnplacedOnesAreLeftOut()
    {
        var s1e1 = Ep(1, 1);
        var s1e2 = Ep(1, 2);
        var afterS1 = Ep(0, 1, after: 1);
        var beforeS2E2 = Ep(0, 2, before: 2, beforeEpisode: 2);
        var s2e1 = Ep(2, 1);
        var s2e2 = Ep(2, 2);
        var unnumbered = Ep(2, null);
        var unplaced = Ep(0, 9);
        var shuffled = new[] { s2e2, unplaced, afterS1, unnumbered, s1e2, beforeS2E2, s2e1, s1e1 };

        var order = EpisodeOrder.Viewing(shuffled, e => e);

        Assert.Equal(new[] { s1e1, s1e2, afterS1, s2e1, beforeS2E2, s2e2, unnumbered }, order);
    }

    [Fact]
    public void TiesGoByIdAsTheAppsDo()
    {
        var a = new EpisodePlace(Guid.Parse("00000000-0000-0000-0000-00000000000a"), 0, 1, AirsBeforeSeason: 2);
        var b = new EpisodePlace(Guid.Parse("00000000-0000-0000-0000-00000000000b"), 0, 1, AirsBeforeSeason: 2);
        Assert.Equal(new[] { a, b }, EpisodeOrder.Viewing(new[] { b, a }, e => e));
    }

    [Fact]
    public void PlaylistFactsCarryWhereASpecialAired()
    {
        var special = Guid.NewGuid();
        var shape = new PlaylistShape(Guid.NewGuid(), new[]
        {
            new EntryShape(Guid.NewGuid(), "Series", null, null, null, new[] { new EpisodeShape(special, null, 0, 1, false, 2, 3, null) }),
        }, DateTime.UtcNow);
        var facts = PlaylistFacts.Assemble(shape, _ => new WatchState(false, null, 0));
        var ep = facts.Entries[0].Episodes![0];
        Assert.Equal(2, ep.AirsBeforeSeason);
        Assert.Equal(3, ep.AirsBeforeEpisode);
        Assert.Null(ep.AirsAfterSeason);
    }

    [Fact]
    public void IntrosAreFoundWithTheSeasonASpecialAiredIn()
    {
        var s1e1 = Ep(1, 1);
        var s1e2 = Ep(1, 2);
        var afterS1 = Ep(0, 1, after: 1);
        var beforeS2 = Ep(0, 2, before: 2);
        var s2e1 = Ep(2, 1);
        var s2e2 = Ep(2, 2);
        var looseA = Ep(0, 8);
        var looseB = Ep(0, 7);

        var (order, seasons) = EpisodeOrder.ForScanning(new[] { s2e2, looseA, beforeS2, s1e1, afterS1, s2e1, looseB, s1e2 }, e => e);

        // Recaps look back through the viewing order, placed specials in it.
        Assert.Equal(new[] { s1e1, s1e2, afterS1, beforeS2, s2e1, s2e2 }, order);
        // Each season with the specials that aired in it; the unplaced ones together, by number.
        Assert.Equal(3, seasons.Count);
        Assert.Equal(new[] { s1e1, s1e2, afterS1 }, seasons[0]);
        Assert.Equal(new[] { beforeS2, s2e1, s2e2 }, seasons[1]);
        Assert.Equal(new[] { looseB, looseA }, seasons[2]);
    }
}
