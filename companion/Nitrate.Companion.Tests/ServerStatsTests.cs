using System.Text.Json;
using Nitrate.Companion.Insights;
using Nitrate.Companion.Storage;
using Xunit;

namespace Nitrate.Companion.Tests;

public class ServerStatsTests
{
    private const long Hour = 3_600_000;
    private const long Day = 24 * Hour;

    // Monday 10 March 2025; now is Wednesday the 12th, 21:00 UTC.
    private const long Monday = 20_157;
    private const long Now = ((Monday + 2) * Day) + (21 * Hour);
    private static readonly Guid Film = Guid.NewGuid();
    private static readonly Guid Ep1 = Guid.NewGuid();
    private static readonly Guid Ep2 = Guid.NewGuid();
    private static readonly Guid Show = Guid.NewGuid();

    private static (string, Sitting) Sat(string who, long day, double hour, double hours, Guid? item = null, string? series = null, double? watched = null)
    {
        var at = (day * Day) + (long)(hour * Hour);
        return (who, new Sitting(item ?? Film, series is null ? "Movie" : "Episode", "Name", series, at, at + (long)(hours * Hour), (long)((watched ?? hours) * Hour)));
    }

    private static ServerStats Build(IReadOnlyList<(string, Sitting)> all, int days = 7, long offset = 0, long? since = null) =>
        ServerStatsBuilder.Build(all, since ?? (all.Count == 0 ? null : all.Min(s => s.Item2.StartedAt)), Now, days, offset, ids => new Dictionary<Guid, Guid> { [Ep1] = Show }.Where(p => ids.Contains(p.Key)).ToDictionary());

    [Fact]
    public void TimeIsSpreadOverTheHoursAndDaysItLasted()
    {
        // 23:00 to 01:00 with half of it paused: half an hour each side of midnight.
        var s = Build(new[] { Sat("a", Monday, 23, 2, watched: 1) });
        Assert.Equal(new[] { new StatsDay(Monday, Hour / 2), new StatsDay(Monday + 1, Hour / 2) }, s.Days);
        Assert.Equal(Hour / 2, s.Hours[23]);
        Assert.Equal(Hour / 2, s.Hours[24]);
        Assert.Equal(168, s.Hours.Count);
        Assert.Equal((Hour, Hour, 1, 1), (s.WatchedMs, s.Hours.Sum(), s.Viewings, s.People));
    }

    [Fact]
    public void DaysAndHoursAreLocal()
    {
        // Tuesday 01:00 UTC is Monday 20:00 five hours west.
        var s = Build(new[] { Sat("a", Monday + 1, 1, 1) }, offset: -5 * Hour);
        Assert.Equal(Monday, s.Days.Single().Day);
        Assert.Equal(Hour, s.Hours[20]);
        Assert.Equal((Monday - 4, Monday + 2), (s.FromDay, s.ToDay));
    }

    [Fact]
    public void WatchingAtOnceCountsPeopleNotDevices()
    {
        var s = Build(new[] { Sat("a", Monday, 20, 2), Sat("a", Monday, 20.5, 1), Sat("b", Monday, 21, 2), Sat("c", Monday, 23, 1) });
        // The third starts as the second stops: never three at once.
        Assert.Equal((2, (long?)Monday), (s.MostAtOnce, s.MostAtOnceDay));
        Assert.Equal((0, (long?)null), (Build(Array.Empty<(string, Sitting)>()).MostAtOnce, Build(Array.Empty<(string, Sitting)>()).MostAtOnceDay));
    }

    [Fact]
    public void ATitleOnePersonWatchedIsNeverNamed()
    {
        var alone = Guid.NewGuid();
        var s = Build(new[] { Sat("a", Monday, 20, 5, alone), Sat("a", Monday, 1, 5, alone), Sat("a", Monday, 8, 1), Sat("b", Monday, 9, 1) });
        Assert.Equal((Film, 2, 2 * Hour), (s.Titles.Single().Id!.Value, s.Titles.Single().People, s.Titles.Single().WatchedMs));
        Assert.Equal(12 * Hour, s.WatchedMs);
        Assert.DoesNotContain(alone.ToString(), JsonSerializer.Serialize(s), StringComparison.Ordinal);
    }

    [Fact]
    public void AShowsEpisodesAreOneTitleEvenOneNoLongerThere()
    {
        var s = Build(new[] { Sat("a", Monday, 20, 1, Ep1, "Alpha"), Sat("b", Monday, 20, 1, Ep2, "Alpha"), Sat("a", Monday, 1, 1, Guid.NewGuid(), "Gone"), Sat("b", Monday, 1, 1, Guid.NewGuid(), "Gone") });
        Assert.Equal(new (Guid?, string, int)[] { (Show, "Alpha", 2), (null, "Gone", 2) }, s.Titles.Select(t => (t.Id, t.Name, t.People)));
        Assert.All(s.Titles, t => Assert.Equal("Series", t.Kind));
    }

    [Fact]
    public void TheTopByPeopleIsThereToo()
    {
        var long1 = Enumerable.Range(0, ServerStatsBuilder.Top).Select(_ => Guid.NewGuid()).SelectMany(id => new[] { Sat("a", Monday, 0, 5, id), Sat("b", Monday, 0, 5, id) });
        var popular = new[] { "a", "b", "c" }.Select(w => Sat(w, Monday, 10, 0.1));
        var s = Build(long1.Concat(popular).ToList());
        Assert.Equal(ServerStatsBuilder.Top + 1, s.Titles.Count);
        Assert.Equal(Film, s.Titles[^1].Id);
    }

    [Fact]
    public void ComparedWithTheSameLengthBeforeUpToTheSameTime()
    {
        var all = new[]
        {
            Sat("a", Monday, 20, 2),
            Sat("b", Monday - 7, 20, 1),
            // The Wednesday before, later than it is now: not counted.
            Sat("c", Monday - 5, 22, 1),
            Sat("a", Monday - 40, 1, 1),
        };
        Assert.Equal(new StatsBefore(Hour, 1, 1), Build(all).Before);
        // The record doesn't go back that far, or there's nothing before it all.
        Assert.Null(Build(all.Take(3).ToList()).Before);
        Assert.Null(Build(all, days: 0).Before);
        Assert.Equal(5 * Hour, Build(all, days: 0).WatchedMs);
    }

    [Fact]
    public void EveryonesSittingsAreReadWithWhose()
    {
        using var db = new CompanionDb(":memory:");
        var records = new PeopleRecords(db);
        Assert.Null(records.FirstSitting());
        var (a, b) = (Guid.NewGuid(), Guid.NewGuid());
        records.AddSitting(a, Sat("a", Monday, 20, 1).Item2);
        records.AddSitting(b, Sat("b", Monday, 20, 1).Item2);
        records.AddSitting(b, Sat("b", Monday - 3, 20, 1).Item2);
        Assert.Equal(new[] { a.ToString("N"), b.ToString("N") }.Order(), records.EveryonesSittings(Monday * Day, Now).Select(s => s.Who).Order());
        Assert.Equal(((Monday - 3) * Day) + (20 * Hour), records.FirstSitting());
    }
}
