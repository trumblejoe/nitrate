using Nitrate.Companion.Space;

namespace Nitrate.Companion.Insights;

/// <summary>How much of a library, or of a genre, gets watched. A show is one title; any of it watched by anyone counts.</summary>
/// <param name="Id">The library (null for a genre).</param>
/// <param name="Name">Its name.</param>
/// <param name="Titles">Films and shows in it.</param>
/// <param name="Recent">Watched in the last year.</param>
/// <param name="Earlier">Watched, but not in the last year (or nobody knows when).</param>
/// <param name="Never">Never watched by anyone.</param>
/// <param name="Bytes">The space its files take.</param>
/// <param name="NeverBytes">The space of those never watched.</param>
public record UseLine(Guid? Id, string Name, int Titles, int Recent, int Earlier, int Never, long Bytes, long NeverBytes);

/// <summary>What became of the titles added in the last year, once each had its first month.</summary>
/// <param name="Kind">"Movie" or "Series".</param>
/// <param name="Titles">How many were added.</param>
/// <param name="Soon">First watched within a month of being added.</param>
/// <param name="Later">Watched, but only after that.</param>
/// <param name="NotYet">Not watched so far.</param>
public record AdditionsLine(string Kind, int Titles, int Soon, int Later, int NotYet);

/// <summary>A show several people stopped watching with more of it to watch. Never says who.</summary>
/// <param name="Id">The show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Started">How many people watched any of it.</param>
/// <param name="Stopped">How many of them stopped.</param>
/// <param name="After">The episode they reached, counted from the first: the middle one of theirs.</param>
/// <param name="Episodes">How many episodes are here.</param>
public record StoppedShow(Guid Id, string Name, int Started, int Stopped, int After, int Episodes);

/// <summary>What the libraries' films and shows are used for. Totals only: never who, nor a show only one person stopped watching.</summary>
/// <param name="Libraries">Each library with films or shows, in the server's order.</param>
/// <param name="Genres">Each genre with enough titles to say anything of.</param>
/// <param name="Additions">Films and shows added since <paramref name="AddedSince"/>, those with any.</param>
/// <param name="AddedSince">From when additions are counted, epoch ms: a year ago, or when the record of viewings began (null: nothing recorded yet).</param>
/// <param name="Stopped">The shows most people stopped watching.</param>
public record LibraryUse(IReadOnlyList<UseLine> Libraries, IReadOnlyList<UseLine> Genres, IReadOnlyList<AdditionsLine> Additions, long? AddedSince, IReadOnlyList<StoppedShow> Stopped);

/// <summary>Works out <see cref="LibraryUse"/> from the libraries and everyone's watching.</summary>
public static class LibraryUseBuilder
{
    /// <summary>A show is named only when this many people stopped watching it: with one, someone could tell who.</summary>
    public const int MinPeople = 2;

    /// <summary>A genre with fewer titles says nothing.</summary>
    public const int MinGenre = 5;

    /// <summary>How many shows people stopped watching.</summary>
    public const int Top = 10;

    /// <summary>With fewer episodes left than this, someone is nearly done, not stopped.</summary>
    public const int MinLeft = 3;

    private const long DayMs = 86_400_000;

    /// <summary>"Lately" for libraries and genres, and how far back additions go.</summary>
    private const long YearMs = 365 * DayMs;

    /// <summary>How long a new title has to be watched "within a month".</summary>
    private const long MonthMs = 30 * DayMs;

    /// <summary>Not watched for this long: stopped, not between two evenings.</summary>
    private const long StoppedMs = 90 * DayMs;

    /// <summary>
    /// [libraries]: each with its films and shows (a title may be in several). [watches]: everything
    /// anyone watched, by any record, with who and when. [sittings]: when each viewing really began,
    /// recorded since [since]; a title's first viewing is only known for certain from these.
    /// </summary>
    public static LibraryUse Build(IReadOnlyList<(Guid Id, string Name, IReadOnlyList<SpaceItem> Items)> libraries, IReadOnlyList<SpaceWatch> watches, IReadOnlyList<(string Who, Sitting Sitting)> sittings, long? since, long nowMs)
    {
        var watched = watches.ToLookup(w => w.ItemId);
        var began = sittings.ToLookup(s => s.Sitting.ItemId);
        var all = libraries.SelectMany(l => l.Items).DistinctBy(i => i.Id).ToList();
        var use = all.ToDictionary(i => i.Id, i => UseOf(i, watched, nowMs));

        UseLine Line(Guid? id, string name, IReadOnlyCollection<SpaceItem> items)
        {
            int Count(Use u) => items.Count(i => use[i.Id] == u);
            return new UseLine(id, name, items.Count, Count(Use.Recent), Count(Use.Earlier), Count(Use.Never), items.Sum(Bytes), items.Where(i => use[i.Id] == Use.Never).Sum(Bytes));
        }

        var addedSince = since is { } s ? Math.Max(s, nowMs - YearMs) : (long?)null;
        return new LibraryUse(
            libraries.Where(l => l.Items.Count > 0).Select(l => Line(l.Id, l.Name, l.Items)).ToList(),
            all.SelectMany(i => (i.Genres ?? Array.Empty<string>()).Select(g => g.Trim()).Where(g => g.Length > 0).Distinct(StringComparer.OrdinalIgnoreCase).Select(g => (Genre: g, Item: i)))
                .GroupBy(g => g.Genre, g => g.Item, StringComparer.OrdinalIgnoreCase)
                .Select(g => (Name: g.Key, Items: g.ToList())).Where(g => g.Items.Count >= MinGenre)
                .OrderBy(g => g.Name, StringComparer.OrdinalIgnoreCase)
                .Select(g => Line(null, g.Name, g.Items)).ToList(),
            addedSince is { } from ? Additions(all, use, watched, began, from, nowMs) : new List<AdditionsLine>(),
            addedSince,
            all.Where(i => i.Kind == "Series").Select(i => Stopped(i, watched, began, nowMs)).OfType<StoppedShow>()
                .OrderByDescending(t => t.Stopped).ThenByDescending(t => t.Stopped / (double)t.Started).ThenBy(t => t.Name, StringComparer.OrdinalIgnoreCase)
                .Take(Top).ToList());
    }

    private enum Use
    {
        Never,
        Earlier,
        Recent,
    }

    private static long Bytes(SpaceItem item) => item.Files.Sum(f => f.Bytes ?? 0);

    private static Use UseOf(SpaceItem item, ILookup<Guid, SpaceWatch> watched, long nowMs)
    {
        var of = SpaceSurvey.Ids(item).SelectMany(id => watched[id]).ToList();
        return of.Count == 0 ? Use.Never : of.Any(w => w.AtMs >= nowMs - YearMs) ? Use.Recent : Use.Earlier;
    }

    private static List<AdditionsLine> Additions(IReadOnlyList<SpaceItem> all, Dictionary<Guid, Use> use, ILookup<Guid, SpaceWatch> watched, ILookup<Guid, (string Who, Sitting Sitting)> began, long from, long nowMs)
    {
        var lines = new List<(string Kind, int Fate)>();
        foreach (var item in all)
        {
            // A show is added once, with its first files.
            var added = item.Files.Min(f => f.AddedMs);
            if (added < from || added > nowMs - MonthMs)
            {
                continue;
            }

            var at = item.Files.SelectMany(f => began[f.Id]).Select(s => s.Sitting.StartedAt)
                .Concat(SpaceSurvey.Ids(item).SelectMany(id => watched[id]).Select(w => w.AtMs).OfType<long>()).ToList();
            if (at.Any(a => a < added))
            {
                // Watched before it was "added": a better file for something that was already here.
                continue;
            }

            lines.Add((item.Kind, at.Any(a => a <= added + MonthMs) ? 0 : at.Count > 0 || use[item.Id] != Use.Never ? 1 : 2));
        }

        return lines.GroupBy(l => l.Kind).OrderBy(g => g.Key, StringComparer.Ordinal)
            .Select(g => new AdditionsLine(g.Key, g.Count(), g.Count(l => l.Fate == 0), g.Count(l => l.Fate == 1), g.Count(l => l.Fate == 2)))
            .ToList();
    }

    private static StoppedShow? Stopped(SpaceItem show, ILookup<Guid, SpaceWatch> watched, ILookup<Guid, (string Who, Sitting Sitting)> began, long nowMs)
    {
        // Specials aren't on the way to the end.
        var order = show.Files.Where(f => f.Season > 0 && f.Number is not null).OrderBy(f => f.Season).ThenBy(f => f.Number).ToList();
        var by = order.SelectMany((f, i) => watched[f.Id].Where(w => w.Who is not null).Select(w => (Who: w.Who!.Value.ToString("N"), Index: i, w.AtMs))
                .Concat(began[f.Id].Select(s => (s.Who, Index: i, AtMs: (long?)s.Sitting.EndedAt))))
            .GroupBy(w => w.Who).ToList();
        var reached = new List<int>();
        foreach (var person in by)
        {
            // Never known when: nothing can be said of them. What came after they left isn't what they gave up on.
            var furthest = person.Max(w => w.Index);
            if (person.Max(w => w.AtMs) is { } last && last < nowMs - StoppedMs && order.Skip(furthest + 1).Count(f => f.AddedMs <= last) >= MinLeft)
            {
                reached.Add(furthest + 1);
            }
        }

        if (reached.Count < MinPeople)
        {
            return null;
        }

        reached.Sort();
        var middle = (reached[(reached.Count - 1) / 2] + reached[reached.Count / 2] + 1) / 2;
        return new StoppedShow(show.Id, show.Name, by.Count, reached.Count, middle, order.Count);
    }
}
