namespace Nitrate.Companion.Insights;

/// <summary>What the server had to do for a play, from nothing to the most work.</summary>
public enum PlayWay
{
    /// <summary>The file as it is.</summary>
    AsIs,

    /// <summary>The same picture and sound in another container.</summary>
    Repackaged,

    /// <summary>The sound converted, the picture as it is.</summary>
    Sound,

    /// <summary>The picture converted (and perhaps the sound).</summary>
    Picture,
}

/// <summary>How a play is going, from the server's own state: the most the server had to do so far.</summary>
/// <param name="Way">What the server does.</param>
/// <param name="SoundConverted">Whether the sound is converted (also when the picture is).</param>
/// <param name="Hardware">Whether graphics hardware converts the picture (null: it isn't converted).</param>
/// <param name="Reasons">The server's reasons, by Jellyfin's names.</param>
public record PlayNow(PlayWay Way, bool SoundConverted, bool? Hardware, IReadOnlyList<string> Reasons)
{
    /// <summary>The heavier of two moments of one play, with both's reasons.</summary>
    public static PlayNow? Heavier(PlayNow? a, PlayNow? b) =>
        a is null ? b : b is null ? a : new PlayNow(
            a.Way >= b.Way ? a.Way : b.Way,
            a.SoundConverted || b.SoundConverted,
            // Any of it without hardware is what the processor felt.
            a.Hardware is { } x && b.Hardware is { } y ? x && y : a.Hardware ?? b.Hardware,
            a.Reasons.Union(b.Reasons).ToList());
}

/// <summary>One play, for the server's load. Nobody's: neither who watched, nor what, nor on whose device.</summary>
public record PlayRecord(long StartedAt, long EndedAt, string? App, PlayNow Play, string? Video, string? Range, bool Uhd, string? Audio);

/// <summary>An app's or a format's plays, by what the server had to do.</summary>
/// <param name="Name">The app, or the codec.</param>
/// <param name="Range">A video format's range ("HDR10", "DOVI"…), else null.</param>
/// <param name="Uhd">Whether it's 4K video.</param>
/// <param name="Plays">How many.</param>
/// <param name="AsIs">Untouched.</param>
/// <param name="Light">Repackaged, or only the sound converted (none for a sound format).</param>
/// <param name="Heavy">The picture converted (for a sound format: the sound converted).</param>
public record PlayLine(string? Name, string? Range, bool Uhd, int Plays, int AsIs, int Light, int Heavy);

/// <summary>Why the server didn't send a file as it is, and for how many plays.</summary>
public record PlayReason(string Name, int Plays);

/// <summary>How everything was played over some days. Totals only.</summary>
/// <param name="RecordedSince">When the record began, epoch ms (null: nothing recorded yet).</param>
/// <param name="Plays">How many plays of a minute or more.</param>
/// <param name="AsIs">Sent as they are.</param>
/// <param name="Repackaged">Only repackaged.</param>
/// <param name="Sound">Only the sound converted.</param>
/// <param name="Picture">The picture converted.</param>
/// <param name="Hardware">Of those, by graphics hardware throughout.</param>
/// <param name="MostAtOnce">The most plays with the picture converted at the same moment.</param>
/// <param name="MostAtOnceDay">The local day that happened (the latest, if several).</param>
/// <param name="Reasons">The reasons, most plays first; a play may have several.</param>
/// <param name="Apps">By app, most plays first.</param>
/// <param name="Video">By video format, most plays first.</param>
/// <param name="Audio">By audio format, most plays first.</param>
public record PlaybackStats(
    long? RecordedSince,
    int Plays,
    int AsIs,
    int Repackaged,
    int Sound,
    int Picture,
    int Hardware,
    int MostAtOnce,
    long? MostAtOnceDay,
    IReadOnlyList<PlayReason> Reasons,
    IReadOnlyList<PlayLine> Apps,
    IReadOnlyList<PlayLine> Video,
    IReadOnlyList<PlayLine> Audio);

/// <summary>Works out <see cref="PlaybackStats"/>.</summary>
public static class PlaybackStatsBuilder
{
    /// <summary>How many lines of each kind.</summary>
    public const int Top = 10;

    /// <summary>The plays begun in the last [days] local days (0: all of them).</summary>
    public static PlaybackStats Build(IReadOnlyList<PlayRecord> plays, long? since, long nowMs, int days, long offsetMs)
    {
        var from = days > 0 ? ServerStatsBuilder.From(nowMs, days, offsetMs) : long.MinValue;
        var now = plays.Where(p => p.StartedAt >= from && p.StartedAt <= nowMs).ToList();
        int Count(PlayWay w) => now.Count(p => p.Play.Way == w);
        var (most, at) = AtOnce(now.Where(p => p.Play.Way == PlayWay.Picture));
        return new PlaybackStats(
            since,
            now.Count,
            Count(PlayWay.AsIs),
            Count(PlayWay.Repackaged),
            Count(PlayWay.Sound),
            Count(PlayWay.Picture),
            now.Count(p => p.Play is { Way: PlayWay.Picture, Hardware: true }),
            most,
            at is { } a ? (long)Math.Floor((a + offsetMs) / 86_400_000d) : null,
            now.Where(p => p.Play.Way != PlayWay.AsIs).SelectMany(p => p.Play.Reasons.Distinct()).GroupBy(r => r)
                .Select(g => new PlayReason(g.Key, g.Count())).OrderByDescending(r => r.Plays).ThenBy(r => r.Name, StringComparer.Ordinal).Take(Top).ToList(),
            Lines(now, p => (p.App, null, false), p => p.Play.Way),
            Lines(now.Where(p => p.Video is not null), p => (p.Video, RangeOf(p.Range), p.Uhd), p => p.Play.Way),
            Lines(now.Where(p => p.Audio is not null), p => (p.Audio, null, false), p => p.Play.SoundConverted ? PlayWay.Picture : PlayWay.AsIs));
    }

    /// <summary>Dolby Vision's kinds as one, and nothing for ordinary video.</summary>
    internal static string? RangeOf(string? range) => range switch
    {
        null or "" or "SDR" or "Unknown" => null,
        _ when range.StartsWith("DOVI", StringComparison.Ordinal) => "DOVI",
        _ => range,
    };

    private static List<PlayLine> Lines(IEnumerable<PlayRecord> plays, Func<PlayRecord, (string? Name, string? Range, bool Uhd)> by, Func<PlayRecord, PlayWay> way) =>
        plays.GroupBy(by)
            .Select(g => new PlayLine(g.Key.Name, g.Key.Range, g.Key.Uhd, g.Count(), g.Count(p => way(p) == PlayWay.AsIs), g.Count(p => way(p) is PlayWay.Repackaged or PlayWay.Sound), g.Count(p => way(p) == PlayWay.Picture)))
            .OrderByDescending(l => l.Plays).ThenBy(l => l.Name, StringComparer.OrdinalIgnoreCase).Take(Top).ToList();

    private static (int Most, long? At) AtOnce(IEnumerable<PlayRecord> plays)
    {
        var (going, most, at) = (0, 0, (long?)null);
        // One stopping at the very moment another starts isn't at once: ends first.
        foreach (var (when, step) in plays.SelectMany(p => new[] { (At: p.StartedAt, Step: 1), (At: Math.Max(p.EndedAt, p.StartedAt + 1), Step: -1) }).OrderBy(e => e.At).ThenBy(e => e.Step))
        {
            going += step;
            if (step > 0 && going >= most)
            {
                (most, at) = (going, when);
            }
        }

        return (most, at);
    }
}
