using System.Globalization;
using System.Text.Json;

namespace Nitrate.Companion.Timing;

/// <summary>One thing wrong with a file's timing, for Library health.</summary>
/// <param name="Kind">"start-offset", "audio-gap", "video-gap", "audio-backwards", "video-backwards", "variable-frame-rate" or "no-seek-index".</param>
/// <param name="AtMs">Where in the file (null: the whole file).</param>
/// <param name="AmountMs">How big (the offset, the gap; null when it doesn't apply).</param>
/// <param name="Text">In plain words.</param>
public record TimingIssue(string Kind, long? AtMs, long? AmountMs, string Text);

/// <summary>A stream's start as ffprobe reports it.</summary>
/// <param name="Index">The stream's index in the file.</param>
/// <param name="Type">"video" or "audio" (others are ignored).</param>
/// <param name="StartMs">When its first packet plays.</param>
/// <param name="AverageFps">Its average frame rate (video).</param>
/// <param name="BaseFps">Its base frame rate (video): far from the average means a variable frame rate.</param>
public record ProbedStream(int Index, string Type, long? StartMs, double? AverageFps = null, double? BaseFps = null);

/// <summary>One packet: which stream, when it plays (and is decoded), and how long it lasts.</summary>
public record ProbedPacket(int Stream, long? PtsMs, long? DtsMs, long? DurationMs);

/// <summary>
/// Reads ffprobe's answer about the start of a file (its streams' start times and the packets of
/// the first few minutes) for what puts sound and picture out of step in players: the sound
/// starting well before or after the picture (players and the server's converting don't all
/// handle it), gaps in the sound or picture, timestamps going backwards, and a variable frame rate.
/// </summary>
public static class TimingFinder
{
    /// <summary>A start offset smaller than this (100 ms) isn't worth naming.</summary>
    public const long OffsetMs = 100;

    /// <summary>A hole in the sound longer than this (300 ms) is a gap.</summary>
    public const long AudioGapMs = 300;

    /// <summary>A hole in the picture longer than this (half a second) is a gap.</summary>
    public const long VideoGapMs = 500;

    /// <summary>At most this many gaps of each kind are named.</summary>
    public const int MaxGaps = 3;

    /// <summary>How much of the start of a file is read (five minutes).</summary>
    public const long ReadMs = 5 * 60_000;

    /// <summary>The issues in what ffprobe reported (the first video and the first audio stream).</summary>
    public static IReadOnlyList<TimingIssue> Find(IReadOnlyList<ProbedStream> streams, IReadOnlyList<ProbedPacket> packets)
    {
        var issues = new List<TimingIssue>();
        var video = streams.FirstOrDefault(s => s.Type == "video");
        var audio = streams.FirstOrDefault(s => s.Type == "audio");
        if (video?.StartMs is { } vs && audio?.StartMs is { } aStart)
        {
            var offset = aStart - vs;
            if (Math.Abs(offset) >= OffsetMs)
            {
                issues.Add(new TimingIssue(
                    "start-offset", null, offset,
                    $"The audio starts {Seconds(Math.Abs(offset))} s {(offset > 0 ? "after" : "before")} the picture. Most players allow for this, but some (and, in places, the server's conversion) do not, which leaves audio and picture out of step by that amount."));
            }
        }

        if (audio != null)
        {
            Gaps(packets.Where(p => p.Stream == audio.Index).ToList(), useDts: false, AudioGapMs, "audio-gap", "the audio", issues);
            Backwards(packets.Where(p => p.Stream == audio.Index).Select(p => p.PtsMs).ToList(), "audio-backwards", "the audio", issues);
        }

        if (video != null)
        {
            Gaps(packets.Where(p => p.Stream == video.Index).ToList(), useDts: true, VideoGapMs, "video-gap", "the picture", issues);
            // Video packets come in decoding order: their decode times must only go forward.
            Backwards(packets.Where(p => p.Stream == video.Index).Select(p => p.DtsMs).ToList(), "video-backwards", "the picture", issues);
            var rates = Rates(packets.Where(p => p.Stream == video.Index).Select(p => p.PtsMs).OfType<long>().ToList());
            if (rates.Count >= 2)
            {
                // Mixed standard rates (anime moving between 23.976 and 29.97): the TV's refresh rate can only match one.
                var named = string.Join(" and ", rates.Select(r => Fps(r)));
                issues.Add(new TimingIssue(
                    "variable-frame-rate", null, null,
                    $"The picture switches between {named} fps. The TV's refresh rate can follow only one of them, so the other parts judder a little; converting it to one steady rate evens that out."));
            }
            else if (video.AverageFps is > 0 and var avg && video.BaseFps is > 0 and var b && Math.Abs(avg - b) / b > 0.05)
            {
                issues.Add(new TimingIssue(
                    "variable-frame-rate", null, null,
                    $"The picture's frame rate varies (on average {Fps(avg)} fps against {Fps(b)}), as phone recordings and some web videos do. Players can drift on it; converting it to a steady rate fixes that."));
            }
        }

        return issues;
    }

    /// <summary>The frame rates a file's video is made of.</summary>
    public static readonly double[] StandardRates = { 23.976, 24, 25, 29.97, 30, 47.952, 48, 50, 59.94, 60, 119.88, 120 };

    /// <summary>Frames per window when measuring the rate (whole-millisecond timestamps even out over it).</summary>
    public const int Window = 24;

    /// <summary>
    /// The standard frame rates the picture runs at, from its frames' times ([pts], any order): the
    /// rate over each run of <see cref="Window"/> frames, matched to the nearest standard rate within
    /// 1%; a rate counts when it holds at least 5% of the runs (and two of them). Runs straddling a
    /// change match nothing and are left out.
    /// </summary>
    public static IReadOnlyList<double> Rates(IReadOnlyList<long> pts)
    {
        var times = pts.Distinct().OrderBy(t => t).ToList();
        var counts = new Dictionary<double, int>();
        var windows = 0;
        for (var i = 0; i + Window < times.Count; i += Window)
        {
            var span = times[i + Window] - times[i];
            if (span <= 0)
            {
                continue;
            }

            windows++;
            var fps = Window * 1000.0 / span;
            var match = StandardRates.Where(r => Math.Abs(fps - r) / r < 0.01).OrderBy(r => Math.Abs(fps - r)).Select(r => (double?)r).FirstOrDefault();
            if (match is { } m)
            {
                counts[m] = counts.GetValueOrDefault(m) + 1;
            }
        }

        return counts.Where(kv => kv.Value >= 2 && kv.Value >= windows * 0.05).Select(kv => kv.Key).OrderBy(r => r).ToList();
    }

    private static string Fps(double fps) => fps.ToString("0.###", CultureInfo.InvariantCulture);

    private static void Gaps(IReadOnlyList<ProbedPacket> list, bool useDts, long minimum, string kind, string what, List<TimingIssue> issues)
    {
        var found = 0;
        for (var i = 1; i < list.Count && found < MaxGaps; i++)
        {
            var prev = list[i - 1];
            var at = useDts ? list[i].DtsMs : list[i].PtsMs;
            var before = useDts ? prev.DtsMs : prev.PtsMs;
            if (at is not { } now || before is not { } then)
            {
                continue;
            }

            var gap = now - (then + (prev.DurationMs ?? 0));
            if (gap >= minimum)
            {
                found++;
                issues.Add(new TimingIssue(kind, then, gap, $"A {Seconds(gap)} s gap in {what} at {Clock(then)}: audio and picture can drift apart there."));
            }
        }
    }

    private static void Backwards(IReadOnlyList<long?> times, string kind, string what, List<TimingIssue> issues)
    {
        long? last = null;
        foreach (var t in times)
        {
            if (t is not { } now)
            {
                continue;
            }

            if (last is { } then && now < then - 1)
            {
                issues.Add(new TimingIssue(kind, now, then - now, $"The timing of {what} goes backwards at {Clock(now)}, a fault in how the file was made: players can lose step there."));
                return;
            }

            last = now;
        }
    }

    /// <summary>Reads ffprobe's JSON (-show_entries stream=…:packet=…).</summary>
    public static (IReadOnlyList<ProbedStream> Streams, IReadOnlyList<ProbedPacket> Packets) Parse(string json)
    {
        using var doc = JsonDocument.Parse(json);
        var streams = new List<ProbedStream>();
        if (doc.RootElement.TryGetProperty("streams", out var s))
        {
            foreach (var e in s.EnumerateArray())
            {
                streams.Add(new ProbedStream(
                    e.TryGetProperty("index", out var i) ? i.GetInt32() : -1,
                    e.TryGetProperty("codec_type", out var ty) ? ty.GetString() ?? string.Empty : string.Empty,
                    Ms(e, "start_time"),
                    Rate(e, "avg_frame_rate"),
                    Rate(e, "r_frame_rate")));
            }
        }

        var packets = new List<ProbedPacket>();
        if (doc.RootElement.TryGetProperty("packets", out var p))
        {
            foreach (var e in p.EnumerateArray())
            {
                packets.Add(new ProbedPacket(e.TryGetProperty("stream_index", out var si) ? si.GetInt32() : -1, Ms(e, "pts_time"), Ms(e, "dts_time"), Ms(e, "duration_time")));
            }
        }

        return (streams, packets);
    }

    private static long? Ms(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String && double.TryParse(v.GetString(), NumberStyles.Float, CultureInfo.InvariantCulture, out var d)
            ? (long)Math.Round(d * 1000)
            : null;

    private static double? Rate(JsonElement e, string name)
    {
        if (!e.TryGetProperty(name, out var v) || v.GetString() is not { } text)
        {
            return null;
        }

        var parts = text.Split('/');
        return parts.Length == 2 && double.TryParse(parts[0], NumberStyles.Float, CultureInfo.InvariantCulture, out var n) && double.TryParse(parts[1], NumberStyles.Float, CultureInfo.InvariantCulture, out var d) && d > 0 && n > 0
            ? n / d
            : null;
    }

    private static string Seconds(long ms) => (ms / 1000.0).ToString("0.0#", CultureInfo.InvariantCulture);

    private static string Clock(long ms)
    {
        var t = TimeSpan.FromMilliseconds(ms);
        return t.Hours > 0 ? t.ToString(@"h\:mm\:ss", CultureInfo.InvariantCulture) : t.ToString(@"m\:ss", CultureInfo.InvariantCulture);
    }
}
