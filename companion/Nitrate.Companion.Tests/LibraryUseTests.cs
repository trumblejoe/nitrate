using System.Text.Json;
using Nitrate.Companion.Insights;
using Nitrate.Companion.Space;
using Xunit;

namespace Nitrate.Companion.Tests;

public class LibraryUseTests
{
    private const long Day = 86_400_000;
    private const long Now = 20_000 * Day;
    private static readonly Guid Films = Guid.NewGuid();
    private static readonly Guid Ann = Guid.NewGuid();
    private static readonly Guid Bob = Guid.NewGuid();
    private static readonly Guid Cat = Guid.NewGuid();

    private static SpaceItem Film(double addedDaysAgo = 1000, long bytes = 10, params string[] genres)
    {
        var id = Guid.NewGuid();
        return new SpaceItem(id, "Film", "Movie", 2021, new[] { new SpaceFile(id, null, bytes, Ago(addedDaysAgo)) }, true, genres);
    }

    /// <summary>Ten episodes in two seasons and a special, given out of order.</summary>
    private static SpaceItem Show(double addedDaysAgo = 1000, double secondSeasonDaysAgo = 1000) => new(
        Guid.NewGuid(),
        "Show",
        "Series",
        2021,
        Enumerable.Range(0, 10).Reverse().Select(i => new SpaceFile(Guid.NewGuid(), Guid.NewGuid(), 1, Ago(i < 5 ? addedDaysAgo : secondSeasonDaysAgo), (i / 5) + 1, (i % 5) + 1))
            .Append(new SpaceFile(Guid.NewGuid(), Guid.NewGuid(), 1, Ago(addedDaysAgo), 0, 1)).ToList(),
        true);

    private static long Ago(double days) => Now - (long)(days * Day);

    private static Guid Episode(SpaceItem show, int nth) => show.Files.Single(f => f.Season == ((nth - 1) / 5) + 1 && f.Number == ((nth - 1) % 5) + 1).Id;

    private static SpaceWatch Saw(Guid who, Guid item, double? daysAgo) => new(item, daysAgo is { } d ? Ago(d) : null, who);

    private static (string, Sitting) Sat(Guid who, Guid item, double daysAgo) => (who.ToString("N"), new Sitting(item, "Movie", "x", null, Ago(daysAgo), Ago(daysAgo) + 1000, 1000));

    private static LibraryUse Build(IReadOnlyList<SpaceItem> items, SpaceWatch[]? watches = null, (string, Sitting)[]? sittings = null, double? since = 500) =>
        LibraryUseBuilder.Build(new[] { (Films, "Films", items) }, watches ?? Array.Empty<SpaceWatch>(), sittings ?? Array.Empty<(string, Sitting)>(), since is { } s ? Ago(s) : null, Now);

    [Fact]
    public void ALibraryIsSplitByWhenAnyoneLastWatched()
    {
        var (recent, earlier, undated, never) = (Film(), Film(), Film(), Film(bytes: 70));
        var u = Build(new[] { recent, earlier, undated, never }, new[] { Saw(Ann, recent.Id, 900), Saw(Bob, recent.Id, 10), Saw(Ann, earlier.Id, 400), Saw(Ann, undated.Id, null) });
        Assert.Equal(new UseLine(Films, "Films", 4, 1, 2, 1, 100, 70), u.Libraries.Single());
    }

    [Fact]
    public void OneEpisodeIsEnoughForAShowAndAnEmptyLibraryIsLeftOut()
    {
        var show = Show();
        Assert.Equal((1, 0), (Build(new[] { show }, new[] { Saw(Ann, Episode(show, 7), 3) }).Libraries.Single().Recent, Build(new[] { show }, new[] { Saw(Ann, Episode(show, 7), 3) }).Libraries.Single().Never));
        Assert.Empty(Build(Array.Empty<SpaceItem>()).Libraries);
    }

    [Fact]
    public void AGenreNeedsEnoughTitlesAndATitleInTwoLibrariesCountsOnce()
    {
        var items = Enumerable.Range(0, LibraryUseBuilder.MinGenre).Select(i => Film(genres: i == 0 ? new[] { "western", "Western", "Rare" } : new[] { "Western" })).ToList();
        var u = LibraryUseBuilder.Build(new[] { (Films, "Films", (IReadOnlyList<SpaceItem>)items), (Guid.NewGuid(), "Again", items) }, new[] { Saw(Ann, items[0].Id, 1) }, Array.Empty<(string, Sitting)>(), null, Now);
        var western = u.Genres.Single();
        Assert.Equal((5, 1, 4), (western.Titles, western.Recent, western.Never));
        Assert.Equal(2, u.Libraries.Count);
    }

    [Fact]
    public void WhatBecameOfNewTitles()
    {
        var (soon, later, notYet) = (Film(100), Film(100), Film(100));
        var (tooNew, tooOld, replaced) = (Film(10), Film(600), Film(100));
        var show = Show(200, 20);
        var u = Build(
            new[] { soon, later, notYet, tooNew, tooOld, replaced, show },
            // Jellyfin only keeps the last time: the first viewing comes from the sittings.
            new[] { Saw(Ann, soon.Id, 5), Saw(Ann, later.Id, 5), Saw(Ann, replaced.Id, 5) },
            new[] { Sat(Ann, soon.Id, 90), Sat(Bob, replaced.Id, 300), Sat(Ann, Episode(show, 1), 150) });
        Assert.Equal(new[] { new AdditionsLine("Movie", 3, 1, 1, 1), new AdditionsLine("Series", 1, 0, 1, 0) }, u.Additions);
        Assert.Equal(Ago(365), u.AddedSince);
    }

    [Fact]
    public void AdditionsFromBeforeTheRecordBeganAreLeftOut()
    {
        Assert.Empty(Build(new[] { Film(100) }, since: 50).Additions);
        Assert.Equal(((long?)null, 0), (Build(new[] { Film(100) }, since: null).AddedSince, Build(new[] { Film(100) }, since: null).Additions.Count));
    }

    [Fact]
    public void AShowIsNamedOnlyWhenTwoPeopleStopped()
    {
        var show = Show();
        var one = new[] { Saw(Ann, Episode(show, 2), 200), Saw(Bob, Episode(show, 10), 200) };
        Assert.Empty(Build(new[] { show }, one).Stopped);
        Assert.DoesNotContain(show.Id.ToString(), JsonSerializer.Serialize(Build(new[] { show }, one)), StringComparison.Ordinal);

        // By a sitting too; the furthest reached counts, whichever came last.
        var two = Build(new[] { show }, one.Append(Saw(Cat, Episode(show, 6), 300)).Append(Saw(Cat, Episode(show, 1), 200)).ToArray(), new[] { Sat(Ann, Episode(show, 4), 250) });
        Assert.Equal(new StoppedShow(show.Id, "Show", 3, 2, 5, 10), two.Stopped.Single());
        Assert.DoesNotContain(Ann.ToString(), JsonSerializer.Serialize(two), StringComparison.Ordinal);
        Assert.DoesNotContain(Ann.ToString("N"), JsonSerializer.Serialize(two), StringComparison.Ordinal);
    }

    [Fact]
    public void SomeoneStillWatchingNearlyDoneOrCaughtUpDidNotStop()
    {
        var show = Show();
        LibraryUse With(SpaceItem of, int reached, double? daysAgo) => Build(new[] { of }, new[] { Saw(Ann, Episode(of, 2), 200), Saw(Bob, Episode(of, reached), daysAgo) });
        Assert.Single(With(show, 7, 200).Stopped);
        Assert.Empty(With(show, 8, 200).Stopped);
        Assert.Empty(With(show, 7, 20).Stopped);
        Assert.Empty(With(show, 7, null).Stopped);
        // The second season came after they had seen all there was.
        Assert.Empty(With(Show(1000, 100), 5, 200).Stopped);
    }
}
