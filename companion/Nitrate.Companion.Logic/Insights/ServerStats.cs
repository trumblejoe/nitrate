namespace Nitrate.Companion.Insights;

/// <summary>Time watched on one local day (days since 1970-01-01).</summary>
public record StatsDay(long Day, long WatchedMs);

/// <summary>A film or show watched by at least <see cref="ServerStatsBuilder.MinPeople"/> people.</summary>
/// <param name="Id">The film or show, when it's still in the library.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"Movie" or "Series".</param>
/// <param name="WatchedMs">Time watched, everyone's together.</param>
/// <param name="People">How many people watched it.</param>
public record StatsTitle(Guid? Id, string Name, string Kind, long WatchedMs, int People);

/// <summary>The totals of the same length of time just before, to compare with.</summary>
public record StatsBefore(long WatchedMs, int Viewings, int People);

/// <summary>What the whole server watched over some days. Totals only: never who, nor a title only one person watched.</summary>
/// <param name="FromDay">The first local day counted.</param>
/// <param name="ToDay">Today, the last.</param>
/// <param name="RecordedSince">When the record began, epoch ms (null: nothing recorded yet).</param>
/// <param name="WatchedMs">Time watched, everyone's together (pauses left out).</param>
/// <param name="Viewings">How many viewings of a minute or more.</param>
/// <param name="People">How many people watched anything.</param>
/// <param name="MostAtOnce">The most people watching at the same moment.</param>
/// <param name="MostAtOnceDay">The local day that happened (the latest, if several).</param>
/// <param name="Days">Each day with any watching, in order.</param>
/// <param name="Hours">Time watched by weekday and hour, local: Monday 00:00 first, 168 of them.</param>
/// <param name="Titles">The most watched by time and the most watched by people, by time.</param>
/// <param name="Before">The same length of time before, when the record goes back that far.</param>
public record ServerStats(
    long FromDay,
    long ToDay,
    long? RecordedSince,
    long WatchedMs,
    int Viewings,
    int People,
    int MostAtOnce,
    long? MostAtOnceDay,
    IReadOnlyList<StatsDay> Days,
    IReadOnlyList<long> Hours,
    IReadOnlyList<StatsTitle> Titles,
    StatsBefore? Before);

/// <summary>Works out <see cref="ServerStats"/> from everyone's sittings.</summary>
public static class ServerStatsBuilder
{
    /// <summary>A title is named only when this many people watched it: with one, the name would say who.</summary>
    public const int MinPeople = 2;

    /// <summary>How many titles by time, and how many by people.</summary>
    public const int Top = 10;

    private const long HourMs = 3_600_000;
    private const long DayMs = 24 * HourMs;

    /// <summary>When the days asked for began, epoch ms: midnight, local, of the first of [days] ending today.</summary>
    public static long From(long nowMs, int days, long offsetMs) => ((Day(nowMs, offsetMs) - days + 1) * DayMs) - offsetMs;

    /// <summary>
    /// The numbers for [days] local days ending now (0: since the record began). [sittings]: everyone's, with
    /// whose; those of twice as long back, for the comparison. [since]: when the record began. [seriesOf]:
    /// the shows of episodes still in the library.
    /// </summary>
    public static ServerStats Build(IReadOnlyList<(string Who, Sitting Sitting)> sittings, long? since, long nowMs, int days, long offsetMs, Func<IReadOnlyCollection<Guid>, IReadOnlyDictionary<Guid, Guid>> seriesOf)
    {
        var today = Day(nowMs, offsetMs);
        var fromMs = days > 0 ? From(nowMs, days, offsetMs) : since ?? nowMs;
        var now = sittings.Where(s => s.Sitting.StartedAt >= fromMs && s.Sitting.StartedAt <= nowMs).ToList();

        var byDay = new SortedDictionary<long, long>();
        var hours = new long[7 * 24];
        foreach (var (_, s) in now)
        {
            foreach (var (at, ms) in Spread(s, offsetMs))
            {
                var day = Math.Min(at / DayMs, today);
                byDay[day] = byDay.GetValueOrDefault(day) + ms;
                // 1970-01-01 was a Thursday: 3 days after a Monday.
                hours[((((at / DayMs) + 3) % 7) * 24) + (at % DayMs / HourMs)] += ms;
            }
        }

        var (most, mostAt) = AtOnce(now);
        StatsBefore? before = null;
        if (days > 0 && since <= fromMs - (days * DayMs))
        {
            // Up to the same time of day, so today's unfinished day is compared with an unfinished one.
            var length = days * DayMs;
            var then = sittings.Where(s => s.Sitting.StartedAt >= fromMs - length && s.Sitting.StartedAt <= nowMs - length).ToList();
            before = new StatsBefore(then.Sum(s => s.Sitting.WatchedMs), then.Count, People(then));
        }

        return new ServerStats(
            Day(fromMs, offsetMs),
            today,
            since,
            now.Sum(s => s.Sitting.WatchedMs),
            now.Count,
            People(now),
            most,
            mostAt is { } m ? Day(m, offsetMs) : null,
            byDay.Select(d => new StatsDay(d.Key, d.Value)).ToList(),
            hours,
            Titles(now, seriesOf),
            before);
    }

    private static int People(IEnumerable<(string Who, Sitting Sitting)> sittings) => sittings.Select(s => s.Who).Distinct().Count();

    private static long Day(long ms, long offsetMs) => (long)Math.Floor((ms + offsetMs) / (double)DayMs);

    /// <summary>A sitting's watched time over the local hours it lasted, evenly (where the pauses were isn't kept).</summary>
    private static IEnumerable<(long LocalAt, long Ms)> Spread(Sitting s, long offsetMs)
    {
        var from = s.StartedAt + offsetMs;
        var length = Math.Max(1, s.EndedAt - s.StartedAt);
        long given = 0;
        for (var at = from; at < from + length;)
        {
            var next = Math.Min(from + length, ((at / HourMs) + 1) * HourMs);
            // Counted from the start each time, so the parts always add up to the whole.
            var upTo = (long)(s.WatchedMs * ((next - from) / (double)length));
            yield return (at, upTo - given);
            given = upTo;
            at = next;
        }
    }

    /// <summary>The most different people watching at one moment, and when it last began.</summary>
    private static (int Most, long? At) AtOnce(IReadOnlyList<(string Who, Sitting Sitting)> sittings)
    {
        // Someone stopping at the very moment another starts isn't watching at once: ends first.
        var steps = sittings.SelectMany(s => new[] { (At: s.Sitting.StartedAt, Step: 1, s.Who), (At: Math.Max(s.Sitting.EndedAt, s.Sitting.StartedAt + 1), Step: -1, s.Who) })
            .OrderBy(e => e.At).ThenBy(e => e.Step);
        var watching = new Dictionary<string, int>();
        var most = 0;
        long? at = null;
        foreach (var (when, step, who) in steps)
        {
            var left = watching.GetValueOrDefault(who) + step;
            if (left > 0)
            {
                watching[who] = left;
            }
            else
            {
                watching.Remove(who);
            }

            if (step > 0 && watching.Count >= most)
            {
                most = watching.Count;
                at = when;
            }
        }

        return (most, at);
    }

    private static List<StatsTitle> Titles(IReadOnlyList<(string Who, Sitting Sitting)> sittings, Func<IReadOnlyCollection<Guid>, IReadOnlyDictionary<Guid, Guid>> seriesOf)
    {
        var films = sittings.Where(s => s.Sitting.Kind == "Movie").GroupBy(s => s.Sitting.ItemId)
            .Select(g => Title(g.Key, "Movie", g.Last().Sitting.Name, g));

        // Two shows may share a name, so an episode counts for its own show; one no longer in the
        // library goes by the name, to the show of that name when there's only one.
        var episodes = sittings.Where(s => s.Sitting.SeriesName is not null).ToList();
        var shows = seriesOf(episodes.Select(s => s.Sitting.ItemId).Distinct().ToList());
        var named = episodes.Where(s => shows.ContainsKey(s.Sitting.ItemId)).GroupBy(s => s.Sitting.SeriesName!)
            .ToDictionary(g => g.Key, g => g.Select(s => shows[s.Sitting.ItemId]).Distinct().ToList());
        Guid? ShowOf(Sitting s) => shows.TryGetValue(s.ItemId, out var id) ? id : named.TryGetValue(s.SeriesName!, out var ids) && ids.Count == 1 ? ids[0] : null;
        var series = episodes.GroupBy(s => (Id: ShowOf(s.Sitting), Name: ShowOf(s.Sitting) is null ? s.Sitting.SeriesName : null))
            .Select(g => Title(g.Key.Id, "Series", g.Last().Sitting.SeriesName!, g));

        var all = films.Concat(series).Where(t => t.People >= MinPeople).ToList();
        return all.OrderByDescending(t => t.WatchedMs).Take(Top)
            .Union(all.OrderByDescending(t => t.People).ThenByDescending(t => t.WatchedMs).Take(Top))
            .OrderByDescending(t => t.WatchedMs).ThenBy(t => t.Name, StringComparer.OrdinalIgnoreCase)
            .ToList();
    }

    private static StatsTitle Title(Guid? id, string kind, string name, IEnumerable<(string Who, Sitting Sitting)> of)
    {
        var list = of.ToList();
        return new StatsTitle(id, name, kind, list.Sum(s => s.Sitting.WatchedMs), People(list));
    }
}
