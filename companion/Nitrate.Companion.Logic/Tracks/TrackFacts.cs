using Nitrate.Companion.Lines;

namespace Nitrate.Companion.Tracks;

/// <summary>What one subtitle track holds, measured from its lines (the apps turn it into a kind: full, signs and songs…).</summary>
/// <param name="Index">The server's stream index.</param>
/// <param name="Lines">How many lines (cues).</param>
/// <param name="SpokenMs">How long lines are on screen in all, overlaps counted once.</param>
/// <param name="Spread">The share (0–1) of the running time's tenths with at least one line.</param>
/// <param name="Sounds">The share (0–1) of lines describing sounds or naming speakers (hearing-impaired subtitles).</param>
/// <param name="Picture">A picture-based track: lines and timing measured, words unknown.</param>
public record SubtitleFacts(int Index, int Lines, long SpokenMs, double Spread, double Sounds = 0, bool Picture = false);

/// <summary>A file's subtitle readings, kept per file version.</summary>
/// <param name="Version">The file and its tracks when read (a changed file is read again).</param>
/// <param name="RuntimeMs">The running time they were measured against.</param>
/// <param name="Subtitles">Each subtitle track read.</param>
/// <param name="Checked">When.</param>
/// <param name="Beside">Each subtitle file beside the video as it was when read (its date and size), by stream index: the library doesn't say when one is edited or replaced under the same name.</param>
public record TrackFactsResult(string Version, long RuntimeMs, IReadOnlyList<SubtitleFacts> Subtitles, DateTimeOffset Checked, IReadOnlyDictionary<int, string>? Beside = null);

/// <summary>Measures subtitle tracks: how many lines, how they spread, how long they're on screen.</summary>
public static class TrackMeasure
{
    /// <summary>The running time is cut into this many equal parts for <see cref="SubtitleFacts.Spread"/>.</summary>
    public const int Slices = 10;

    /// <summary>A picture subtitle packet smaller than this clears the screen rather than showing a line (PGS end-of-display sets).</summary>
    public const int PictureClearBytes = 100;

    /// <summary>Measures a text track's [cues] (read with sound descriptions kept) against [runtimeMs].</summary>
    public static SubtitleFacts FromCues(int index, IReadOnlyList<LineCue> cues, long runtimeMs) =>
        Measure(index, cues.Select(c => (c.StartMs, c.EndMs)).ToList(), runtimeMs, cues.Count == 0 ? 0 : cues.Count(c => c.Marks.HasFlag(CueMarks.Sounds)) / (double)cues.Count, false);

    /// <summary>
    /// Measures a picture track from its packets (start, duration where known, size): packets too
    /// small to hold a picture clear the screen and end the line before them; a line without an
    /// end lasts until the next packet, at most 10 s.
    /// </summary>
    public static SubtitleFacts FromPackets(int index, IReadOnlyList<(long StartMs, long? DurationMs, int Bytes)> packets, long runtimeMs)
    {
        // One display set per moment: inside a video each is one packet, but a .sup file beside it
        // lists every part of the set (composition, window, palette, picture, end) on its own.
        var sorted = packets.GroupBy(p => p.StartMs)
            .Select(g => (StartMs: g.Key, DurationMs: g.Max(p => p.DurationMs), Bytes: g.Sum(p => p.Bytes)))
            .OrderBy(p => p.StartMs).ToList();
        var spans = new List<(long Start, long End)>();
        for (var i = 0; i < sorted.Count; i++)
        {
            var p = sorted[i];
            if (p.Bytes < PictureClearBytes)
            {
                continue;
            }

            var next = i + 1 < sorted.Count ? sorted[i + 1].StartMs : p.StartMs + 10_000;
            var end = p.DurationMs is > 0 ? p.StartMs + p.DurationMs.Value : Math.Min(next, p.StartMs + 10_000);
            spans.Add((p.StartMs, Math.Max(end, p.StartMs)));
        }

        return Measure(index, spans, runtimeMs, 0, true);
    }

    private static SubtitleFacts Measure(int index, IReadOnlyList<(long Start, long End)> spans, long runtimeMs, double sounds, bool picture)
    {
        long spoken = 0;
        long reach = long.MinValue;
        foreach (var (start, rawEnd) in spans.OrderBy(s => s.Start))
        {
            var end = runtimeMs > 0 ? Math.Min(rawEnd, runtimeMs) : rawEnd;
            var from = Math.Max(start, reach);
            if (end > from)
            {
                spoken += end - from;
            }

            reach = Math.Max(reach, end);
        }

        var spread = 0.0;
        if (runtimeMs > 0)
        {
            var slice = runtimeMs / (double)Slices;
            var hit = new bool[Slices];
            foreach (var (start, end) in spans)
            {
                var first = (int)Math.Clamp(start / slice, 0, Slices - 1);
                var last = (int)Math.Clamp(Math.Max(start, end - 1) / slice, 0, Slices - 1);
                for (var s = first; s <= last; s++)
                {
                    hit[s] = true;
                }
            }

            spread = hit.Count(h => h) / (double)Slices;
        }

        return new SubtitleFacts(index, spans.Count, spoken, Math.Round(spread, 3), Math.Round(sounds, 3), picture);
    }
}

/// <summary>Subtitle readings in companion.db (results kind "trackfacts"), one per title.</summary>
public class TrackFactsStore
{
    private const string Kind = "trackfacts";
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, TrackFactsResult> _results;

    /// <summary>Initializes a new instance of the <see cref="TrackFactsStore"/> class ([db] null: in memory only).</summary>
    public TrackFactsStore(Nitrate.Companion.Storage.CompanionDb? db)
    {
        _db = db;
        _results = db?.Results<TrackFactsResult>(Kind) ?? new();
    }

    /// <summary>[item]'s readings, if it was read.</summary>
    public TrackFactsResult? Get(Guid item)
    {
        lock (_lock)
        {
            return _results.TryGetValue(item, out var r) ? r : null;
        }
    }

    /// <summary>Whether [item] needs reading (never read, or read as another version).</summary>
    public bool Needs(Guid item, string version) => Get(item)?.Version != version;

    /// <summary>Keeps [item]'s readings.</summary>
    public void Put(Guid item, TrackFactsResult result)
    {
        lock (_lock)
        {
            _results[item] = result;
            _db?.PutResult(Kind, item, result);
        }
    }

    /// <summary>Forgets titles no longer in the library.</summary>
    public void KeepOnly(ISet<Guid> present)
    {
        lock (_lock)
        {
            var gone = _results.Keys.Where(k => !present.Contains(k)).ToList();
            foreach (var g in gone)
            {
                _results.Remove(g);
            }

            if (gone.Count > 0)
            {
                _db?.DeleteResults(Kind, gone);
            }
        }
    }
}
