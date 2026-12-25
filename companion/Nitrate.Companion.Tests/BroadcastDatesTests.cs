using System.Globalization;
using Nitrate.Companion.Playlists;
using Xunit;

namespace Nitrate.Companion.Tests;

public class BroadcastDatesTests
{
    private static readonly Guid Show = Guid.NewGuid();
    private static readonly Guid Other = Guid.NewGuid();

    private static DateOnly D(string day) => DateOnly.Parse(day, CultureInfo.InvariantCulture);

    private static BroadcastTitle T(string? day, Guid? show = null, int? season = null) => new(Guid.NewGuid(), day is null ? null : D(day), show, season);

    private static List<BroadcastTitle> Season(string first, int count, int season, int everyDays, Guid? show = null) =>
        Enumerable.Range(0, count).Select(i => new BroadcastTitle(Guid.NewGuid(), D(first).AddDays(i * everyDays), show ?? Show, season)).ToList();

    private static List<string> Days(IEnumerable<BroadcastTitle> titles, int year) =>
        BroadcastDates.Place(titles.ToList(), year).Select(p => p.Day.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture)).ToList();

    [Fact]
    public void AWeeklySeasonKeepsItsWeekdayAndTimeOfYear()
    {
        // A Monday in March 1997 comes round on the nearest Monday of 2027.
        Assert.Equal(new[] { "2027-03-08", "2027-03-15", "2027-03-22" }, Days(Season("1997-03-10", 3, 1, 7), 2027));
    }

    [Fact]
    public void OnlyWholeEmptyYearsAreSkipped()
    {
        // Spring 2011 to 2012, summer 2017, spring 2019 (none in 2018), then 2022 and 2024.
        var titles = new[] { "2011-04-17", "2012-04-01", "2017-07-16", "2019-04-14", "2022-08-21", "2024-06-16" }.Select(d => T(d)).ToList();
        Assert.Equal(new[] { "2027-04-18", "2028-04-02", "2029-07-15", "2030-04-14", "2031-08-24", "2032-06-13" }, Days(titles, 2027));
        Assert.All(BroadcastDates.Place(titles, 2027), p => Assert.Equal(DayOfWeek.Sunday, p.Day.DayOfWeek));
    }

    [Fact]
    public void ALongGapInsideTheYearsStaysAsItWas()
    {
        // January 2001 to December 2002: nearly two years, but no year without a title.
        Assert.Equal(new[] { "2027-01-05", "2028-12-05" }, Days(new[] { T("2001-01-02"), T("2002-12-03") }, 2027));
    }

    [Fact]
    public void HolidaysStayWithinThreeDays()
    {
        for (var from = 1990; from < 2024; from++)
        {
            for (var to = 2025; to < 2040; to++)
            {
                var day = BroadcastDates.Place(new[] { T($"{from}-12-25") }, to).Single().Day;
                Assert.InRange(day.DayNumber - new DateOnly(to, 12, 25).DayNumber, -3, 3);
                Assert.Equal(new DateOnly(from, 12, 25).DayOfWeek, day.DayOfWeek);
            }
        }
    }

    [Fact]
    public void ASeasonAcrossALeapDayKeepsOneAWeek()
    {
        for (var to = 2025; to < 2040; to++)
        {
            var parts = BroadcastDates.Place(Season("2004-01-06", 16, 1, 7), to);
            Assert.All(parts.Zip(parts.Skip(1)), p => Assert.Equal(7, p.Second.Day.DayNumber - p.First.Day.DayNumber));
        }
    }

    [Fact]
    public void ASeasonReleasedAtOnceComesOneAWeek()
    {
        Assert.Equal(new[] { "2027-04-09", "2027-04-16", "2027-04-23", "2027-04-30" }, Days(Season("2015-04-10", 4, 1, 0), 2027));
        // Three at once are a whole short season, or the start of a weekly one.
        Assert.Equal(3, Days(Season("2015-04-10", 3, 1, 0), 2027).Distinct().Count());
        var three = Season("2022-09-21", 3, 1, 0).Concat(Season("2022-09-28", 2, 1, 7)).ToList();
        Assert.Equal(new[] { "2027-09-22", "2027-09-22", "2027-09-22", "2027-09-29", "2027-10-06" }, Days(three, 2027));
    }

    [Fact]
    public void ASecondHalfWaitsForTheFirstHalfsWeeks()
    {
        // Seven at once, then two five weeks later: those follow on, still a week apart.
        var titles = Season("2022-05-27", 7, 4, 0).Concat(Season("2022-07-01", 2, 4, 0)).ToList();
        var days = BroadcastDates.Place(titles, 2027);
        Assert.Equal(titles.Select(t => t.Id), days.Select(d => d.Id));
        Assert.All(days.Zip(days.Skip(1)), p => Assert.Equal(7, p.Second.Day.DayNumber - p.First.Day.DayNumber));
    }

    [Fact]
    public void AnotherShowsEpisodesFallAmongASeasonReleasedAtOnce()
    {
        var atOnce = Season("2015-04-10", 4, 1, 0);
        var weekly = Season("2015-04-14", 2, 2, 7, Other);
        var ids = BroadcastDates.Place(atOnce.Concat(weekly).ToList(), 2027).Select(p => p.Id).ToList();
        Assert.Equal(new[] { atOnce[0].Id, weekly[0].Id, atOnce[1].Id, weekly[1].Id, atOnce[2].Id, atOnce[3].Id }, ids);
    }

    [Fact]
    public void ThePlaylistsOrderIsKeptAndATitleWithNoDateGoesWithTheOneBefore()
    {
        // A crossover the playlist puts in story order (the later night first), and one with no date.
        var titles = new[] { T("2016-11-28"), T("2016-11-30"), T("2016-11-29"), T(null), T("2016-12-05") }.ToList();
        var parts = BroadcastDates.Place(titles, 2028);
        Assert.Equal(titles.Select(t => t.Id), parts.Select(p => p.Id));
        // The undated one on the same night as the one before it, never earlier.
        Assert.Equal(parts[2].Day, parts[3].Day);
        Assert.Null(parts[3].Aired);
        Assert.All(parts.Zip(parts.Skip(1)), p => Assert.True(p.Second.Day >= p.First.Day));
    }

    [Fact]
    public void AStoryOrderPlaylistDoesNotSuit()
    {
        var release = Enumerable.Range(0, 40).Select(i => T(D("2010-01-01").AddDays(i * 60).ToString("yyyy-MM-dd", CultureInfo.InvariantCulture))).ToList();
        Assert.True(BroadcastDates.Suits(release));
        // One prequel out of place is no matter; every other title out of place is.
        Assert.True(BroadcastDates.Suits(release.Skip(39).Concat(release.Take(39)).ToList()));
        Assert.False(BroadcastDates.Suits(release.Where((_, i) => i % 2 == 0).Zip(release.Where((_, i) => i % 2 == 1).Reverse()).SelectMany(p => new[] { p.First, p.Second }).ToList()));
        Assert.False(BroadcastDates.Suits(new List<BroadcastTitle> { T(null), T(null) }));
        Assert.Empty(BroadcastDates.Place(new List<BroadcastTitle> { T(null) }, 2027));
    }

    [Fact]
    public void EpisodesNeverBroadcastFollowAWeekApart()
    {
        // A season cut short with four episodes left, then a film the next year.
        var titles = Season("1993-07-10", 3, 2, 7).Concat(Enumerable.Range(0, 4).Select(_ => T(null, Show, 2))).Append(T("1994-10-15", Show, 0)).ToList();
        Assert.True(BroadcastDates.Suits(titles.Concat(Season("1995-01-07", 13, 3, 7)).ToList()));
        Assert.Equal(
            new[] { "2027-07-10", "2027-07-17", "2027-07-24", "2027-07-31", "2027-08-07", "2027-08-14", "2027-08-21", "2028-10-14" },
            Days(titles, 2027));
        Assert.Equal(titles.Select(t => t.Id), BroadcastDates.Place(titles, 2027).Select(p => p.Id));
    }

    [Fact]
    public void EpisodesWithNoDateNeverMoveTheNextOne()
    {
        // Only one week free before the next episode: the second undated one shares the first's night.
        var titles = new[] { T("1993-07-10", Show, 1), T(null, Show, 1), T(null, Show, 1), T("1993-07-24", Show, 1) };
        Assert.Equal(new[] { "2027-07-10", "2027-07-17", "2027-07-17", "2027-07-24" }, Days(titles, 2027));
    }
}
