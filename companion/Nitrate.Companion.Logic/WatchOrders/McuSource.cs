using System.Globalization;
using System.Text.Json.Serialization;

namespace Nitrate.Companion.WatchOrders;

public enum McuOrder
{
    Release,
    Chronological,
    SacredTimeline,

    /// <summary>
    /// For first-time viewers: release order, with films from other universes (Fox, Sony, New Line)
    /// released before the Multiverse Saga moved into one block just before it, and each
    /// Disney+/Netflix/Hulu season kept together. See <see cref="McuSource.BuildHybrid"/>.
    /// </summary>
    Hybrid
}

/// <summary>
/// The MCU in several orders, from the copy of https://aaronperris.com/mcu/ the lists come with (<see cref="OrderLists"/>).
/// Anything with a release date in the future is dropped, so unreleased titles never appear.
/// </summary>
public static class McuSource
{
    /// <summary>
    /// Names sort in pairs on Jellyfin's playlist page ("MCU Release", "MCU Release Extended", ...)
    /// and stay short because some clients scroll long names.
    /// </summary>
    /// <summary>What an order is kept by; never change one.</summary>
    public static string Id(McuOrder order, bool extended) => (order, extended) switch
    {
        (McuOrder.Release, false) => "591ebaec-9d16-405b-82d2-210644cd628a",
        (McuOrder.Release, true) => "6e760e50-065d-4abc-a765-69755223d7b5",
        (McuOrder.Chronological, false) => "825c428f-1860-4249-b2cf-5a9af38feb51",
        (McuOrder.Chronological, true) => "5b05243c-88b3-46a3-9760-e3ead954a077",
        (McuOrder.SacredTimeline, false) => "45b5ee26-86ae-4b9f-9f75-92cc2a8fadc0",
        (McuOrder.SacredTimeline, true) => "1fb7f986-d99b-42d8-8b5d-952cc83a0f36",
        (McuOrder.Hybrid, false) => "a645d3cc-8eb6-4b38-a88f-deb331df0009",
        (McuOrder.Hybrid, true) => "20407ed3-c084-41a4-a175-73bbeebaf29f",
        _ => throw new ArgumentOutOfRangeException(nameof(order)),
    };

    public static string PlaylistName(McuOrder order, bool extended)
    {
        var name = order switch
        {
            McuOrder.Release => "MCU Release",
            McuOrder.Chronological => "MCU Chronological",
            McuOrder.SacredTimeline => "MCU Sacred Timeline",
            McuOrder.Hybrid => "MCU Hybrid",
            _ => throw new ArgumentOutOfRangeException(nameof(order))
        };
        return extended ? name + " Extended" : name;
    }

    /// <summary>Spoiler-free description shown on the playlist: what the order is and who it suits.</summary>
    public static string Description(McuOrder order, bool extended)
    {
        var text = order switch
        {
            McuOrder.Hybrid =>
                "Best first watch. Release order, so nothing plays before what it assumes you've seen, starting with Iron Man. " +
                "The older Fox, Sony and Blade films play together just before the Multiverse Saga, and each Disney+ and Netflix season plays straight through.",
            McuOrder.Release =>
                "The MCU in the order it came out, including the Netflix and ABC shows, the older Fox and Sony films and the web shorts. " +
                "Spoiler-safe for a first watch, but it opens with the older films before Iron Man, and some films land in the middle of a series.",
            McuOrder.SacredTimeline =>
                "Best for a rewatch. The main MCU in story order through Endgame, then the stories from other universes. " +
                "Not for a first watch: prequels made later play early and can give things away.",
            McuOrder.Chronological =>
                "For a rewatch. Everything in story order, with the stories from other universes woven into the timeline. " +
                "Not for a first watch: prequels made later play early and can give things away.",
            _ => throw new ArgumentOutOfRangeException(nameof(order))
        };
        if (extended)
        {
            text += " Extended: also includes the non-canon entries the guide lists, such as the older Fox series and the 90s animated shows.";
        }

        return text + " Order from aaronperris.com/mcu; updated automatically.";
    }

    /// <summary>The Multiverse Saga's first release (WandaVision, Phase 4).</summary>
    public static readonly DateOnly MultiverseSagaStart = new(2021, 1, 15);

    /// <summary>Released one week at a time or all at once on a streaming service: kept together.</summary>
    private static readonly HashSet<string> StreamingTypes = new(StringComparer.OrdinalIgnoreCase) { "Disney+", "Netflix", "Hulu" };

    /// <summary>A few minutes each: they never earn a break.</summary>
    private static readonly HashSet<string> ShortTypes = new(StringComparer.OrdinalIgnoreCase) { "One Shot", "WHIH", "Daily Bugle", "YouTube" };

    /// <summary>
    /// MCU Hybrid, for first-time viewers:
    /// 1. Release order (spoiler-safe: nothing plays before what it assumes you've seen).
    /// 2. Items from other universes (multiverse != 0: Fox X-Men, Raimi's Spider-Man, Blade, ...)
    ///    released before the Multiverse Saga form one block, in their own release order, just
    ///    before it starts, so newcomers start with Iron Man and the Infinity Saga runs straight
    ///    through. Later ones stay at their release dates.
    /// 3. Each Disney+/Netflix/Hulu season plays straight through, at its premiere; broadcast shows
    ///    (ABC etc.) keep air-date order so tie-in episodes follow the films they react to.
    /// </summary>
    public static IEnumerable<McuItem> BuildHybrid(IEnumerable<McuItem> released)
    {
        var blockDate = MultiverseSagaStart.AddDays(-1);
        var ordered = released
            .OrderBy(i => i.Multiverse != 0 && i.ReleaseDate < MultiverseSagaStart ? blockDate : i.ReleaseDate)
            .ThenBy(i => i.ReleaseDate)
            .ThenBy(i => i.SourceIndex)
            .ToList();

        // Keep each streaming season together, at the position of its first episode.
        var seasons = ordered
            .Where(i => i.Show is not null && i.Season is not null && StreamingTypes.Contains(i.Type ?? string.Empty))
            .GroupBy(i => (i.Show, i.Season))
            .ToDictionary(g => g.Key, g => g.OrderBy(i => i.Episode).ToList());
        var placed = new HashSet<(string?, int?)>();
        foreach (var item in ordered)
        {
            if (item.Show is not null && seasons.TryGetValue((item.Show, item.Season), out var season))
            {
                if (placed.Add((item.Show, item.Season)))
                {
                    foreach (var episode in season)
                    {
                        yield return episode;
                    }
                }
            }
            else
            {
                yield return item;
            }
        }
    }

    /// <summary>Records each item's position in the feed (tie-break for same-day releases).</summary>
    public static IReadOnlyList<McuItem> Index(IReadOnlyList<McuItem> items)
    {
        for (var i = 0; i < items.Count; i++)
        {
            items[i].SourceIndex = i;
        }

        return items;
    }

    /// <param name="extended">false = canon only; true = canon plus the guide's non-canon entries.</param>
    public static WatchOrderList Build(IReadOnlyList<McuItem> items, McuOrder order, bool extended, DateOnly today)
    {
        var released = items
            .Where(i => extended || i.Canon)
            .Where(i => i.ReleaseDate is { } d && d <= today);

        IEnumerable<McuItem> sorted = order switch
        {
            McuOrder.Release => released.OrderBy(i => i.ReleaseDate).ThenBy(i => i.SourceIndex),
            McuOrder.Chronological => released.OrderBy(i => i.TimelineOrder),
            McuOrder.SacredTimeline => released.OrderBy(i => i.SacredTimeline),
            McuOrder.Hybrid => BuildHybrid(released),
            _ => throw new ArgumentOutOfRangeException(nameof(order))
        };

        sorted = sorted.ToList();
        var entries = sorted.Select(i => i.Show is not null && i.Season is not null && i.Episode is not null
                ? new WatchOrderEntry(i.Show, i.Season, i.Episode, null, i.ReleaseDate?.Year)
                : new WatchOrderEntry(null, null, null, i.Title, i.ReleaseDate?.Year, OtherTitles(i)))
            .Zip(sorted, (e, i) => e with { Aired = i.ReleaseDate, IsShort = ShortTypes.Contains(i.Type ?? string.Empty) })
            .ToList();

        return new WatchOrderList(PlaylistName(order, extended), entries) { Description = Description(order, extended) };
    }

    /// <summary>The guide leaves "Marvel One-Shot:" off those shorts' titles; libraries usually have it.</summary>
    private static string[]? OtherTitles(McuItem item) =>
        item.Type == "One Shot" && item.Title is not null ? ["Marvel One-Shot: " + item.Title] : null;

    public sealed class McuItem
    {
        // Movies/specials only (cleared for episodes). Used to match the library; never logged.
        [JsonPropertyName("title")]
        public string? Title { get; set; }

        [JsonPropertyName("release_date")]
        public string? ReleaseDateRaw { get; set; }

        [JsonPropertyName("show")]
        public string? Show { get; set; }

        [JsonPropertyName("season")]
        public int? Season { get; set; }

        [JsonPropertyName("episode")]
        public int? Episode { get; set; }

        [JsonPropertyName("canon")]
        public bool Canon { get; set; }

        [JsonPropertyName("timeline_order")]
        public int TimelineOrder { get; set; }

        [JsonPropertyName("sacred_timeline")]
        public int SacredTimeline { get; set; }

        /// <summary>The guide's universe number: 0 = the main MCU, anything else = another universe.</summary>
        [JsonPropertyName("multiverse")]
        public int Multiverse { get; set; }

        /// <summary>Where it was released, e.g. "Marvel Studios", "Disney+", "Netflix", "ABC", "Fox".</summary>
        [JsonPropertyName("type")]
        public string? Type { get; set; }

        [JsonIgnore]
        public int SourceIndex { get; set; }

        [JsonIgnore]
        public DateOnly? ReleaseDate =>
            DateOnly.TryParseExact(ReleaseDateRaw, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var d) ? d : null;
    }
}
