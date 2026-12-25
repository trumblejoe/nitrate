namespace Nitrate.Companion.Playlists;

/// <summary>A title of a playlist or show with a broadcast schedule, in the order of what it's made from.</summary>
/// <param name="Id">The title.</param>
/// <param name="Premiere">The day it first came out (null: not known, it goes with the one before it).</param>
/// <param name="Series">Its show, for an episode.</param>
/// <param name="Season">Its season, for an episode.</param>
/// <param name="RuntimeMs">How long it runs.</param>
public record BroadcastTitle(Guid Id, DateOnly? Premiere, Guid? Series = null, int? Season = null, long RuntimeMs = 0);

/// <summary>A title on a broadcast schedule: the day it comes round, and the day it first came out (null: not known).</summary>
public record BroadcastPart(Guid Id, DateOnly Day, DateOnly? Aired, long RuntimeMs);

/// <summary>
/// The dates of a broadcast schedule: each title comes round on the weekday and at the time of year
/// it first came out, from a chosen year on. The arithmetic:
/// <list type="bullet">
/// <item>The order is the playlist's own; a title placed there out of its release order goes with its neighbours.</item>
/// <item>Episodes released all at once come one a week from the day they were released.</item>
/// <item>Episodes with no date (never broadcast) follow the one before them a week apart, while that's before the next title's day.</item>
/// <item>Whole calendar years in which nothing came out are skipped; nothing else is shortened.</item>
/// <item>Each year moves by whole weeks, so weekdays stay and dates stay within a few days.</item>
/// </list>
/// Pure: the same titles and year always give the same dates.
/// </summary>
public static class BroadcastDates
{
    /// <summary>This many episodes of a season on one day are a release all at once, not a long premiere.</summary>
    private const int AtOnce = 4;

    /// <summary>How far a title's place in the playlist may be from its release before it counts as out of order.</summary>
    private const int NearDays = 45;

    /// <summary>How much of a playlist must be in release order for its broadcast dates to make sense.</summary>
    private const double InOrderShare = 0.85;

    /// <summary>Whether the titles run roughly in the order they came out (a story-order playlist jumps back and forth, so it has no broadcast dates to follow).</summary>
    public static bool Suits(IReadOnlyList<BroadcastTitle> titles)
    {
        var dated = titles.Where(t => t.Premiere is not null).ToList();
        if (dated.Count == 0 || dated.Count < titles.Count * 0.8)
        {
            return false;
        }

        var placed = InPlace(dated);
        var near = dated.Where((t, i) => Math.Abs(t.Premiere!.Value.DayNumber - placed[i]) <= NearDays).Count();
        return near >= dated.Count * InOrderShare;
    }

    /// <summary>Every title with the day it comes round, in the order they do, the first of them in <paramref name="startYear"/>.</summary>
    public static IReadOnlyList<BroadcastPart> Place(IReadOnlyList<BroadcastTitle> titles, int startYear)
    {
        if (titles.All(t => t.Premiere is null))
        {
            return Array.Empty<BroadcastPart>();
        }

        var days = Weekly(titles, Spread(titles, InPlace(titles)));
        var ordered = titles.Select((t, i) => (Title: t, Day: days[i], At: i)).OrderBy(x => x.Day).ThenBy(x => x.At).ToList();
        var years = ordered.Select(x => DateOnly.FromDayNumber(x.Day).Year).Distinct().Select((year, i) => (year, To: startYear + i)).ToDictionary(x => x.year, x => x.To);
        var result = new List<BroadcastPart>(ordered.Count);
        var latest = int.MinValue;
        foreach (var x in ordered)
        {
            var year = DateOnly.FromDayNumber(x.Day).Year;
            latest = Math.Max(latest, x.Day + Shift(year, years[year]));
            result.Add(new BroadcastPart(x.Title.Id, DateOnly.FromDayNumber(latest), x.Title.Premiere, x.Title.RuntimeMs));
        }

        return result;
    }

    /// <summary>
    /// How many days a year's titles move: whole weeks, the nearest to the same date, measured where
    /// the year's holidays are, so those stay closest. One move for the whole year keeps a season's rhythm.
    /// </summary>
    private static int Shift(int from, int to)
    {
        var days = new DateOnly(to, 12, 25).DayNumber - new DateOnly(from, 12, 25).DayNumber;
        return (int)Math.Round(days / 7.0, MidpointRounding.AwayFromZero) * 7;
    }

    /// <summary>
    /// Each title's release day as a run that never goes back: the longest run of titles already in
    /// order keep their own days; the rest (and those with no date) take the nearest day between
    /// their neighbours'.
    /// </summary>
    private static int[] InPlace(IReadOnlyList<BroadcastTitle> titles)
    {
        // The longest non-decreasing run of dates (patience sorting).
        var tails = new List<int>();
        var before = new int[titles.Count];
        for (var i = 0; i < titles.Count; i++)
        {
            before[i] = -1;
            if (titles[i].Premiere is not { } day)
            {
                continue;
            }

            int lo = 0, hi = tails.Count;
            while (lo < hi)
            {
                var mid = (lo + hi) / 2;
                if (titles[tails[mid]].Premiere!.Value <= day)
                {
                    lo = mid + 1;
                }
                else
                {
                    hi = mid;
                }
            }

            before[i] = lo > 0 ? tails[lo - 1] : -1;
            if (lo == tails.Count)
            {
                tails.Add(i);
            }
            else
            {
                tails[lo] = i;
            }
        }

        var kept = new bool[titles.Count];
        for (var i = tails.Count > 0 ? tails[^1] : -1; i >= 0; i = before[i])
        {
            kept[i] = true;
        }

        var next = new int[titles.Count];
        var after = int.MaxValue;
        for (var i = titles.Count - 1; i >= 0; i--)
        {
            after = kept[i] ? titles[i].Premiere!.Value.DayNumber : after;
            next[i] = after;
        }

        var days = new int[titles.Count];
        var last = int.MinValue;
        for (var i = 0; i < titles.Count; i++)
        {
            var own = titles[i].Premiere?.DayNumber ?? (last == int.MinValue ? next[i] : last);
            days[i] = Math.Min(Math.Max(own, last), next[i]);
            last = days[i];
        }

        return days;
    }

    /// <summary>
    /// Episodes with no date a week after the one before them, rather than all on its night; one that
    /// wouldn't be before the next dated title stays there, so nothing with a date is ever moved for them.
    /// </summary>
    private static int[] Spread(IReadOnlyList<BroadcastTitle> titles, int[] days)
    {
        var result = (int[])days.Clone();
        var next = new int[titles.Count];
        for (var i = titles.Count - 1; i >= 0; i--)
        {
            next[i] = i == titles.Count - 1 ? int.MaxValue : titles[i + 1].Premiere is null ? next[i + 1] : days[i + 1];
        }

        for (var i = 1; i < titles.Count; i++)
        {
            if (titles[i].Premiere is null && titles[i].Series is { } show && titles[i - 1].Series == show)
            {
                result[i] = result[i - 1] + 7 < next[i] ? result[i - 1] + 7 : Math.Max(days[i], result[i - 1]);
            }
        }

        return result;
    }

    /// <summary>
    /// Episodes released all at once spread one a week from their release day. The rest of the show
    /// stays after them: an episode their weeks have run past follows a week after the one before it.
    /// </summary>
    private static int[] Weekly(IReadOnlyList<BroadcastTitle> titles, int[] days)
    {
        var result = (int[])days.Clone();
        foreach (var show in Enumerable.Range(0, titles.Count).Where(i => titles[i].Series is not null).GroupBy(i => titles[i].Series!.Value))
        {
            var seasonSizes = show.GroupBy(i => titles[i].Season).ToDictionary(g => g.Key ?? -1, g => g.Count());
            var together = show.GroupBy(i => (Season: titles[i].Season ?? -1, titles[i].Premiere)).Where(g => g.Key.Premiere is not null)
                .Where(g => g.Count() >= AtOnce || (g.Count() == AtOnce - 1 && seasonSizes[g.Key.Season] == g.Count()))
                .SelectMany(g => g).ToHashSet();
            if (together.Count == 0)
            {
                continue;
            }

            var pushed = false;
            var last = -1;
            foreach (var i in show)
            {
                if (last >= 0 && (days[i] < result[last] || (together.Contains(i) && together.Contains(last) && titles[i].Season == titles[last].Season) || (pushed && days[i] == result[last])))
                {
                    result[i] = Math.Max(days[i], result[last] + 7);
                    pushed = true;
                }
                else
                {
                    pushed = false;
                }

                last = i;
            }
        }

        return result;
    }
}
