namespace Nitrate.Companion.Space;

/// <summary>One file of a title: a film's own, or one episode's.</summary>
/// <param name="Id">The film or episode.</param>
/// <param name="SeasonId">The season, for an episode.</param>
/// <param name="Bytes">Its size, as the server's database has it (null: not known; no file is ever looked at).</param>
/// <param name="AddedMs">When it was added, epoch ms.</param>
/// <param name="Season">The season's number, for an episode (0: specials).</param>
/// <param name="Number">The episode's number in it.</param>
public record SpaceFile(Guid Id, Guid? SeasonId, long? Bytes, long AddedMs, int? Season = null, int? Number = null);

/// <summary>A film or a whole show, with its files.</summary>
/// <param name="Id">The film or show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"Movie" or "Series".</param>
/// <param name="Year">Its year.</param>
/// <param name="Files">Its files.</param>
/// <param name="Deletable">Whether the asking admin's account may delete it (Jellyfin's own permission).</param>
/// <param name="Genres">Its genres.</param>
public record SpaceItem(Guid Id, string Name, string Kind, int? Year, IReadOnlyList<SpaceFile> Files, bool Deletable, IReadOnlyList<string>? Genres = null);

/// <summary>A sign that someone watched an item, from any account and any record.</summary>
/// <param name="ItemId">The film, episode, season or show.</param>
/// <param name="AtMs">When, epoch ms (null: watched, but nobody knows when).</param>
/// <param name="Who">Which account, to count people by (never sent to anyone).</param>
public record SpaceWatch(Guid ItemId, long? AtMs, Guid? Who = null);

/// <summary>A title that could go. Never says who watched it.</summary>
/// <param name="Id">The film or show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"Movie" or "Series".</param>
/// <param name="Year">Its year.</param>
/// <param name="Bytes">The space its files take.</param>
/// <param name="Files">How many files.</param>
/// <param name="AddedAt">When its newest file was added, epoch ms.</param>
/// <param name="Watched">Whether anyone has watched any of it.</param>
/// <param name="WatchedAt">When anyone last did, epoch ms (null: never, or not known).</param>
/// <param name="Deletable">Whether the asking admin's account may delete it.</param>
public record SpaceTitle(Guid Id, string Name, string Kind, int? Year, long Bytes, int Files, long AddedAt, bool Watched, long? WatchedAt, bool Deletable);

/// <summary>What could go, biggest first.</summary>
/// <param name="Bytes">The space every film and show looked at takes.</param>
/// <param name="Items">How many were looked at.</param>
/// <param name="FreeBytes">The space the titles that could go take.</param>
/// <param name="FreeItems">How many could go.</param>
/// <param name="Kept">How many were left out only because someone is keeping them.</param>
/// <param name="Titles">The biggest that could go, at most the limit.</param>
public record SpaceOverview(long Bytes, int Items, long FreeBytes, int FreeItems, int Kept, IReadOnlyList<SpaceTitle> Titles);

/// <summary>
/// Free up space: the films and shows nobody has watched (or been given) for a long time. A title
/// someone is keeping is never offered: a favourite, on a playlist, one of a watch group's titles,
/// part-watched, or playing now. A show counts as one title: one kept or lately watched episode
/// keeps all of it.
/// </summary>
public static class SpaceSurvey
{
    /// <summary>The most titles in one answer.</summary>
    public const int MaxTitles = 500;

    /// <summary>
    /// What of [items] could go: not watched by anyone ([watches]) nor added since [beforeMs], and
    /// nothing of it in [held] (film, episode, season and show ids). [neverOnly]: only what nobody
    /// has ever watched; [watchedOnly]: only what someone once watched (any of it).
    /// </summary>
    public static SpaceOverview Run(IReadOnlyList<SpaceItem> items, IEnumerable<SpaceWatch> watches, IReadOnlySet<Guid> held, long beforeMs, bool neverOnly, bool watchedOnly, int limit)
    {
        var last = new Dictionary<Guid, long?>();
        foreach (var w in watches)
        {
            last[w.ItemId] = last.TryGetValue(w.ItemId, out var had) && (w.AtMs is null || had > w.AtMs) ? had : w.AtMs;
        }

        var free = new List<SpaceTitle>();
        var kept = 0;
        foreach (var item in items)
        {
            var bytes = item.Files.Sum(f => f.Bytes ?? 0);
            if (bytes <= 0)
            {
                continue;
            }

            var ids = Ids(item);
            var seen = ids.Where(last.ContainsKey).Select(id => last[id]).ToList();
            var added = item.Files.Max(f => f.AddedMs);
            var at = seen.Max();
            if (added >= beforeMs || at >= beforeMs || (neverOnly && seen.Count > 0) || (watchedOnly && seen.Count == 0))
            {
                continue;
            }

            if (ids.Any(held.Contains))
            {
                kept++;
                continue;
            }

            free.Add(new SpaceTitle(item.Id, item.Name, item.Kind, item.Year, bytes, item.Files.Count, added, seen.Count > 0, at, item.Deletable));
        }

        return new SpaceOverview(
            items.Sum(i => i.Files.Sum(f => f.Bytes ?? 0)),
            items.Count,
            free.Sum(t => t.Bytes),
            free.Count,
            kept,
            free.OrderByDescending(t => t.Bytes).ThenBy(t => t.Name, StringComparer.OrdinalIgnoreCase).Take(Math.Clamp(limit, 1, MaxTitles)).ToList());
    }

    /// <summary>A title's own id and its episodes' and seasons'.</summary>
    internal static HashSet<Guid> Ids(SpaceItem item)
    {
        var ids = item.Files.Select(f => f.Id).Concat(item.Files.Where(f => f.SeasonId is not null).Select(f => f.SeasonId!.Value)).ToHashSet();
        ids.Add(item.Id);
        return ids;
    }
}
