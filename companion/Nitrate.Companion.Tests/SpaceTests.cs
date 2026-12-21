using Nitrate.Companion.Space;
using Xunit;

namespace Nitrate.Companion.Tests;

public class SpaceTests
{
    private const long Old = 1_000;
    private const long Cutoff = 10_000;
    private const long Recent = 20_000;
    private static readonly Guid Film = Guid.NewGuid();
    private static readonly Guid Show = Guid.NewGuid();
    private static readonly Guid Season = Guid.NewGuid();
    private static readonly Guid Ep1 = Guid.NewGuid();
    private static readonly Guid Ep2 = Guid.NewGuid();

    private static SpaceItem Movie(long? bytes = 50, long added = Old) => new(Film, "Silver Screen", "Movie", 2021, new[] { new SpaceFile(Film, null, bytes, added) }, true);

    private static SpaceItem Series(long secondAdded = Old) =>
        new(Show, "The Night Reel", "Series", 2021, new[] { new SpaceFile(Ep1, Season, 40, Old), new SpaceFile(Ep2, Season, 60, secondAdded) }, true);

    private static SpaceOverview Run(IReadOnlyList<SpaceItem> items, SpaceWatch[]? watches = null, Guid[]? held = null, bool never = false, bool watchedOnce = false, int limit = 10) =>
        SpaceSurvey.Run(items, watches ?? Array.Empty<SpaceWatch>(), (held ?? Array.Empty<Guid>()).ToHashSet(), Cutoff, never, watchedOnce, limit);

    [Fact]
    public void BiggestFirstWithTheTotals()
    {
        var o = Run(new[] { Movie(), Series() });
        Assert.Equal(new[] { Show, Film }, o.Titles.Select(t => t.Id));
        Assert.Equal((150, 150, 2, 0), (o.Bytes, o.FreeBytes, o.FreeItems, o.Kept));
        Assert.Equal(2, o.Titles[0].Files);
        Assert.False(o.Titles[0].Watched);
        // The totals count everything, whatever the limit.
        var one = Run(new[] { Movie(), Series() }, limit: 1);
        Assert.Single(one.Titles);
        Assert.Equal(150, one.FreeBytes);
    }

    [Fact]
    public void OneEpisodeWatchedOrAddedLatelyKeepsTheShow()
    {
        Assert.Empty(Run(new[] { Series() }, new[] { new SpaceWatch(Ep1, Recent) }).Titles);
        Assert.Empty(Run(new[] { Series(Recent) }).Titles);
        // Neither is someone keeping it: it simply isn't old.
        Assert.Equal(0, Run(new[] { Series(Recent) }, held: new[] { Ep1 }).Kept);
    }

    [Fact]
    public void TheLatestWatchCountsWhicheverOrderTheyCome()
    {
        foreach (var watches in new[]
        {
            new[] { new SpaceWatch(Film, Old), new SpaceWatch(Film, Recent), new SpaceWatch(Film, null) },
            new[] { new SpaceWatch(Film, null), new SpaceWatch(Film, Recent), new SpaceWatch(Film, Old) },
        })
        {
            Assert.Empty(Run(new[] { Movie() }, watches).Titles);
        }

        var t = Run(new[] { Movie() }, new[] { new SpaceWatch(Film, null), new SpaceWatch(Film, Old) }).Titles.Single();
        Assert.Equal((true, (long?)Old), (t.Watched, t.WatchedAt));
    }

    [Fact]
    public void WatchedWithNoDateIsStillWatched()
    {
        var watched = new[] { new SpaceWatch(Film, null) };
        var t = Run(new[] { Movie() }, watched).Titles.Single();
        Assert.Equal((true, (long?)null), (t.Watched, t.WatchedAt));
        Assert.Empty(Run(new[] { Movie() }, watched, never: true).Titles);
        Assert.Single(Run(new[] { Movie() }, never: true).Titles);
    }

    [Fact]
    public void WatchedAtLeastOnceLeavesOutWhatNobodyEverWatched()
    {
        // One episode is enough for a show; the totals follow, and what's kept counts only what matches.
        var o = Run(new[] { Series(), Movie() }, new[] { new SpaceWatch(Ep1, Old) }, watchedOnce: true);
        Assert.Equal(Show, o.Titles.Single().Id);
        Assert.Equal((100, 1), (o.FreeBytes, o.FreeItems));
        Assert.Equal(0, Run(new[] { Movie() }, held: new[] { Film }, watchedOnce: true).Kept);
        Assert.Single(Run(new[] { Movie() }, new[] { new SpaceWatch(Film, null) }, watchedOnce: true).Titles);
        Assert.Empty(Run(new[] { Movie() }, new[] { new SpaceWatch(Film, Recent) }, watchedOnce: true).Titles);
    }

    [Fact]
    public void AnythingHeldKeepsItsTitle()
    {
        // The show itself, a season, or one episode (on a playlist, say).
        foreach (var id in new[] { Show, Season, Ep2 })
        {
            var o = Run(new[] { Series(), Movie() }, held: new[] { id });
            Assert.Equal(Film, o.Titles.Single().Id);
            Assert.Equal(1, o.Kept);
            Assert.Equal(50, o.FreeBytes);
        }
    }

    [Fact]
    public void NothingIsSaidOfAnUnknownSize() => Assert.Empty(Run(new[] { Movie(bytes: null) }).Titles);
}
