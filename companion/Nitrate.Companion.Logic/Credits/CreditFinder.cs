namespace Nitrate.Companion.Credits;

/// <summary>A scene in the credits: the credits start, and where the scene after them starts.</summary>
/// <param name="CreditsStartMs">Where this stretch of credits starts.</param>
/// <param name="SceneStartMs">Where the scene after it starts.</param>
/// <param name="AfterCredits">The last one (after the credits), rather than during them.</param>
/// <param name="Spoken">The title's subtitles have someone speaking in the scene: it's a scene, not more credits.</param>
public record CreditSkip(long CreditsStartMs, long SceneStartMs, bool AfterCredits, bool Spoken = false);

/// <summary>One subtitle line, as the dialogue vote sees it.</summary>
/// <param name="StartMs">When it starts.</param>
/// <param name="EndMs">When it ends.</param>
/// <param name="Sung">Marked as music (♪): lyrics, never dialogue.</param>
/// <param name="Italic">All in italics (lyrics, or a voice off screen).</param>
public record DialogueLine(long StartMs, long EndMs, bool Sung = false, bool Italic = false);

/// <summary>A stretch that looked like credits but was not counted, and why.</summary>
/// <param name="StartMs">Where it starts.</param>
/// <param name="EndMs">Where it ends.</param>
/// <param name="Why">In a few words.</param>
public record VetoedStretch(long StartMs, long EndMs, Said Why);

/// <summary>What the reader decided about a title's last part.</summary>
/// <param name="Verdicts">One letter per frame (<see cref="CreditFinder"/>'s verdict codes).</param>
/// <param name="Skips">The scenes in the credits.</param>
/// <param name="OutroStartMs">Where the final credits start, if it ends on credits.</param>
/// <param name="Vetoed">Stretches not counted as credits.</param>
public record CreditDecision(string Verdicts, IReadOnlyList<CreditSkip> Skips, long? OutroStartMs, IReadOnlyList<VetoedStretch> Vetoed);

/// <summary>
/// Finds scenes in the credits from the features of a title's last part (<see cref="CreditFeatures"/>,
/// one frame a second on the server; the apps read their scrub thumbnails the same way, core
/// CreditScenes, keep the two in step): long runs of credits frames with pictures after them.
/// A frame is credits when it holds text (crisp, small strokes in lines on black) or is part of a
/// steady scroll, unless its marks are coloured (fire, lamps) or its brightness too spread to be
/// text on black; black frames right after credits count with them, and so do short gaps (a fade
/// between cards). With the title's subtitles indexed, a stretch with dialogue spread over it is
/// not credits, and a scene after the credits with dialogue is a scene for sure.
/// </summary>
/// <remarks>
/// Verdict codes: C text, S steady scroll, B black after credits, g short gap between credits
/// (all four count); b black elsewhere, o coloured marks, e brightness too spread, w text that
/// moves without scrolling, f a stretch with too little text in it, d dialogue over it, . picture.
/// </remarks>
public static class CreditFinder
{
    /// <summary>A scene this long at least, after its credits.</summary>
    public const long MinSceneMs = 15_000;

    /// <summary>Credits at least this long.</summary>
    public const long MinCreditsMs = 60_000;

    /// <summary>Credits start in the title's last part, from this share of its length.</summary>
    public const double CreditsFrom = 0.7;

    /// <summary>
    /// A scene in or after the credits is short: more pictures than this after a dark stretch means
    /// the film went on (a night or smoke-filled scene read as credits). Core's MAX_SCENE_MS.
    /// </summary>
    public const long MaxSceneMs = 6 * 60_000;

    /// <summary>The final stretch of credits (to the end, after any scene) is at least this long.</summary>
    public const long MinFinalCreditsMs = 15_000;

    /// <summary>A frame is mostly black: more than this share darker than <see cref="CreditFeatureReader.DarkBelow"/>…</summary>
    public const double DarkMin = 0.72;

    /// <summary>…less than this bright…</summary>
    public const double BrightMax = 0.22;

    /// <summary>…and less than this in between.</summary>
    public const double MidMax = 0.18;

    /// <summary>A black frame (card gap): this dark, and next to no marks.</summary>
    public const double BlankDark = 0.97;

    /// <summary>Text: at least this share of crisp edges…</summary>
    public const double SharpMin = 0.5;

    /// <summary>…this share of narrow runs (strokes)…</summary>
    public const double StrokesMin = 0.75;

    /// <summary>…and this share of its marks in text lines.</summary>
    public const double LineInkMin = 0.6;

    /// <summary>Sure text: two lines or more this alike in height, or…</summary>
    public const double RegularMin = 0.5;

    /// <summary>…one line or more this well centred (a card).</summary>
    public const double SymmetryMin = 0.85;

    /// <summary>Coloured marks (fire, lamps, a lit window): mean saturation above this is no credits.</summary>
    public const double SaturationMax = 40;

    /// <summary>Brightness spread wider than this (bits) is a scene, not text on black.</summary>
    public const double EntropyMax = 3.0;

    /// <summary>Gaps up to this long between credits frames (a fade between cards) count as credits.</summary>
    public const long GapMs = 3_000;

    /// <summary>
    /// One frame between credits frames counts as a gap when it lasts up to this long: read one
    /// per keyframe, a fade between cards is a single frame a few seconds long.
    /// </summary>
    public const long SingleGapMs = 6_000;

    /// <summary>A stretch of credits is at least this share text or scroll (not just black and gaps).</summary>
    public const double MinTextShare = 0.5;

    /// <summary>Dialogue vetoes a stretch from this many spoken lines in it…</summary>
    public const int DialogueVetoLines = 4;

    /// <summary>…spread over at least this long (lyrics sung over the credits come in a cluster shorter than this).</summary>
    public const long LyricClusterMs = 30_000;

    /// <summary>A stretch this much scroll is rolling credits, whatever is said over it.</summary>
    public const double ScrollSure = 0.5;

    /// <summary>Whether a verdict code counts as credits.</summary>
    public static bool Counts(char verdict) => verdict is 'C' or 'S' or 'B' or 'g';

    /// <summary>One frame's verdict on its own (the sequence rules come after, in <see cref="Classify"/>); 's' = scrolled, steadiness not known yet.</summary>
    public static char Verdict(CreditFeatures f)
    {
        if (!(f.Dark > DarkMin && f.Bright < BrightMax && f.Mid < MidMax))
        {
            return '.';
        }

        if (f.Dark >= BlankDark && f.Marks < CreditFeatureReader.MinMarks)
        {
            return 'b';
        }

        if (f.Marks < CreditFeatureReader.MinMarks)
        {
            return '.';
        }

        if (f.Saturation is { } sat && sat > SaturationMax)
        {
            return 'o';
        }

        if (f.Entropy > EntropyMax)
        {
            return 'e';
        }

        var text = f.Sharp >= SharpMin && f.Strokes >= StrokesMin && f.Lines >= 1 && f.LineInk >= LineInkMin;
        if (text && ((f.Lines >= 2 && f.Regular >= RegularMin) || f.Symmetry >= SymmetryMin))
        {
            return 'C';
        }

        if (text && (f.Still || f.Scrolled))
        {
            return 'C';
        }

        if (f.Scrolled)
        {
            return 's';
        }

        return text ? 'w' : '.';
    }

    /// <summary>Whether one frame, alone, looks like credits (or a black card between them).</summary>
    public static bool LooksLikeCredits(CreditFeatures f) => Verdict(f) is 'C' or 'b';

    /// <summary>Every frame's verdict ([frames] one every [intervalMs]), with the sequence rules: steady scroll, black after credits, short gaps.</summary>
    public static char[] Classify(IReadOnlyList<CreditFeatures> frames, long intervalMs) =>
        Classify(frames, CreditTimeline.Regular(0, frames.Count, Math.Max(1, intervalMs)));

    /// <summary>Every frame's verdict ([frames] at the times in [timeline]), with the sequence rules: steady scroll, black after credits, short gaps.</summary>
    public static char[] Classify(IReadOnlyList<CreditFeatures> frames, CreditTimeline timeline)
    {
        var v = frames.Select(Verdict).ToArray();
        for (var i = 0; i < v.Length; i++)
        {
            if (v[i] == 's' || (v[i] == 'w' && frames[i].Scrolled))
            {
                v[i] = Steady(frames, timeline, i) ? 'S' : '.';
            }
        }

        BlackAfterCredits(v);
        for (var i = 0; i < v.Length;)
        {
            if (Counts(v[i]))
            {
                i++;
                continue;
            }

            var start = i;
            while (i < v.Length && !Counts(v[i]))
            {
                i++;
            }

            var lasting = timeline.At(i) - timeline.At(start);
            if (start > 0 && i < v.Length && (lasting <= GapMs || (i - start == 1 && lasting <= SingleGapMs)))
            {
                for (var k = start; k < i; k++)
                {
                    v[k] = 'g';
                }
            }
        }

        BlackAfterCredits(v);
        return v;
    }

    /// <summary>
    /// What the reader makes of a title's last part: [frames] one every [intervalMs] from
    /// [startMs] of a title [runtimeMs] long, and [dialogue] (its subtitle lines, one language; null
    /// when it has none indexed: the pictures decide alone).
    /// </summary>
    public static CreditDecision Decide(long runtimeMs, long startMs, IReadOnlyList<CreditFeatures> frames, long intervalMs, IReadOnlyList<DialogueLine>? dialogue) =>
        intervalMs <= 0
            ? new CreditDecision(string.Empty, Array.Empty<CreditSkip>(), null, Array.Empty<VetoedStretch>())
            : Decide(runtimeMs, frames, CreditTimeline.Regular(startMs, frames.Count, intervalMs), dialogue);

    /// <summary>The same, for [frames] at the times in [timeline] (one per keyframe, denser at the boundaries).</summary>
    public static CreditDecision Decide(long runtimeMs, IReadOnlyList<CreditFeatures> frames, CreditTimeline timeline, IReadOnlyList<DialogueLine>? dialogue)
    {
        if (runtimeMs <= 0 || frames.Count == 0 || timeline.Count != frames.Count)
        {
            return new CreditDecision(string.Empty, Array.Empty<CreditSkip>(), null, Array.Empty<VetoedStretch>());
        }

        var v = Classify(frames, timeline);
        long At(int i) => timeline.At(i);
        var vetoed = new List<VetoedStretch>();
        foreach (var (start, end) in Runs(v))
        {
            // Shares by time, not by frames: frames are irregular.
            var length = At(end) - At(start);
            var text = Enumerable.Range(start, end - start).Where(i => v[i] is 'C' or 'S').Sum(timeline.Span);
            Said? why = null;
            char code = 'f';
            if (text < length * MinTextShare)
            {
                why = Said.It("credits_too_little_text", "too little text in it");
            }
            else if (dialogue != null && Enumerable.Range(start, end - start).Where(i => frames[i].Scrolled).Sum(timeline.Span) < length * ScrollSure)
            {
                var vote = DialogueVote(dialogue, At(start), At(end));
                if (vote.Veto)
                {
                    why = vote.Why;
                    code = 'd';
                }
            }

            if (why != null)
            {
                for (var i = start; i < end; i++)
                {
                    v[i] = code;
                }

                if (length >= MinCreditsMs / 2)
                {
                    vetoed.Add(new VetoedStretch(At(start), At(end), why));
                }
            }
        }

        var credits = v.Select(Counts).ToArray();
        var skips = Find(runtimeMs, credits, timeline);
        if (dialogue != null)
        {
            var runStarts = Runs(v).Select(r => At(r.Start)).ToList();
            skips = skips.Select(s =>
            {
                var sceneEnd = runStarts.Where(e => e > s.SceneStartMs).DefaultIfEmpty(runtimeMs).Min();
                return s with { Spoken = dialogue.Any(l => !l.Sung && l.StartMs >= s.SceneStartMs && l.StartMs < sceneEnd) };
            }).ToList();
        }

        return new CreditDecision(new string(v), skips, FinalCredits(runtimeMs, credits, timeline), vetoed);
    }

    /// <summary>
    /// Whether the [lines] said in [fromMs, toMs) make it a scene rather than credits: at least
    /// <see cref="DialogueVetoLines"/> spoken lines spread over <see cref="LyricClusterMs"/> or
    /// more. Lines marked as music (♪) never count; lines all in italics are lyrics (or a voice
    /// off screen) and don't veto; a few lines, or a cluster shorter than that, are a song over the
    /// credits.
    /// </summary>
    public static (bool Veto, Said Why) DialogueVote(IReadOnlyList<DialogueLine> lines, long fromMs, long toMs)
    {
        var spoken = lines.Where(l => !l.Sung && l.StartMs >= fromMs && l.StartMs < toMs).OrderBy(l => l.StartMs).ToList();
        if (spoken.Count < DialogueVetoLines)
        {
            return (false, spoken.Count == 0 ? Said.It("credits_no_dialogue", "no dialogue") : Said.It("credits_few_lines", $"{spoken.Count} lines: a song at most", spoken.Count));
        }

        if (spoken.All(l => l.Italic))
        {
            return (false, Said.It("credits_italic_lines", "lines all in italics: lyrics"));
        }

        var spread = spoken[^1].StartMs - spoken[0].StartMs;
        if (spread < LyricClusterMs)
        {
            return (false, Said.It("credits_song_cluster", $"{spoken.Count} lines within {spread / 1000} s: a song", spoken.Count, spread / 1000));
        }

        var over = $"{spread / 60_000}:{spread / 1000 % 60:00}";
        return (true, Said.It("credits_dialogue", $"{spoken.Count} lines of dialogue over {over}", spoken.Count, over));
    }

    /// <summary>
    /// The skips in [credits] (one verdict every [intervalMs] from [startMs]) of a title
    /// [runtimeMs] long: a run of credits at least <see cref="MinCreditsMs"/> long in the last part,
    /// with a scene of <see cref="MinSceneMs"/> to <see cref="MaxSceneMs"/> after it.
    /// </summary>
    public static IReadOnlyList<CreditSkip> Find(long runtimeMs, long startMs, IReadOnlyList<bool> credits, long intervalMs) =>
        intervalMs <= 0 ? Array.Empty<CreditSkip>() : Find(runtimeMs, credits, CreditTimeline.Regular(startMs, credits.Count, intervalMs));

    /// <summary>The same, for verdicts at the times in [timeline]: every length in milliseconds.</summary>
    public static IReadOnlyList<CreditSkip> Find(long runtimeMs, IReadOnlyList<bool> credits, CreditTimeline timeline)
    {
        if (runtimeMs <= 0 || credits.Count == 0)
        {
            return Array.Empty<CreditSkip>();
        }

        var from = (long)(runtimeMs * CreditsFrom);
        long At(int i) => timeline.At(i);

        var runs = new List<(int Start, int End, bool Credits)>();
        var start = 0;
        for (var i = 1; i <= credits.Count; i++)
        {
            if (i == credits.Count || credits[i] != credits[start])
            {
                runs.Add((start, i, credits[start]));
                start = i;
            }
        }

        var creditRuns = runs.Where(r => r.Credits && r.End - r.Start >= 3 && At(r.End) - At(r.Start) >= MinCreditsMs && At(r.Start) >= from).ToList();
        var skips = new List<CreditSkip>();
        for (var k = 0; k < creditRuns.Count; k++)
        {
            var run = creditRuns[k];
            var next = k + 1 < creditRuns.Count ? creditRuns[k + 1].Start : credits.Count;
            // The scene: the pictures (not credits) until the next long run of credits, or the end.
            var scene = Enumerable.Range(run.End, Math.Max(0, next - run.End)).Where(i => !credits[i]).Sum(timeline.Span);
            if (scene > MinSceneMs && scene <= MaxSceneMs)
            {
                skips.Add(new CreditSkip(At(run.Start), At(run.End), k == creditRuns.Count - 1));
            }
        }

        return skips;
    }

    /// <summary>
    /// Where the final stretch of credits starts: credits that run to the title's end with no scene
    /// after them (a short logo or black at the very end is fine), from [credits] as for
    /// <see cref="Find"/>. Breaks shorter than a scene (a picture card) don't end it; a scene does,
    /// so a mid- or post-credits scene is never inside it. Null when the title doesn't end on credits.
    /// </summary>
    public static long? FinalCredits(long runtimeMs, long startMs, IReadOnlyList<bool> credits, long intervalMs) =>
        intervalMs <= 0 ? null : FinalCredits(runtimeMs, credits, CreditTimeline.Regular(startMs, credits.Count, intervalMs));

    /// <summary>The same, for verdicts at the times in [timeline].</summary>
    public static long? FinalCredits(long runtimeMs, IReadOnlyList<bool> credits, CreditTimeline timeline)
    {
        if (runtimeMs <= 0 || credits.Count == 0)
        {
            return null;
        }

        var from = (long)(runtimeMs * CreditsFrom);

        // Back from the end: past a short tail that isn't credits, then over credits and short breaks.
        var i = credits.Count - 1;
        long tail = 0;
        while (i >= 0 && !credits[i])
        {
            tail += timeline.Span(i);
            i--;
        }

        if (i < 0 || tail > MinSceneMs)
        {
            return null;
        }

        var tailStart = i + 1;
        var first = i;
        long gap = 0;
        for (; i >= 0; i--)
        {
            if (credits[i])
            {
                first = i;
                gap = 0;
            }
            else if ((gap += timeline.Span(i)) > MinSceneMs)
            {
                break;
            }
        }

        var startAt = timeline.At(first);
        var length = timeline.At(tailStart) - startAt;
        return startAt >= from && length >= MinFinalCreditsMs ? startAt : null;
    }

    // Rolling credits move at the same speed frame after frame: a neighbour scrolled about as fast
    // (rows a second, since frames are irregular: within 2 rows over the shorter of the two gaps, or
    // a quarter). One a second, that's within max(2, dy/4) rows as before.
    private static bool Steady(IReadOnlyList<CreditFeatures> frames, CreditTimeline timeline, int i)
    {
        var dy = frames[i].ScrollDy;
        var gap = timeline.ScrollGapSeconds(i);
        if (dy <= 0 || gap <= 0)
        {
            return false;
        }

        var speed = dy / gap;
        bool Near(int k)
        {
            if (k < 0 || k >= frames.Count || frames[k].ScrollDy <= 0 || timeline.ScrollGapSeconds(k) <= 0)
            {
                return false;
            }

            var other = frames[k].ScrollDy / timeline.ScrollGapSeconds(k);
            return Math.Abs(other - speed) <= Math.Max(2 / Math.Min(gap, timeline.ScrollGapSeconds(k)), speed / 4) + 1e-9;
        }

        return Near(i - 1) || Near(i + 1);
    }

    // Black right after credits frames (between cards, or to the end) counts with them.
    private static void BlackAfterCredits(char[] v)
    {
        for (var i = 1; i < v.Length; i++)
        {
            if (v[i] == 'b' && Counts(v[i - 1]))
            {
                v[i] = 'B';
            }
        }
    }

    // Runs of counting verdicts, as (start, end exclusive).
    private static IEnumerable<(int Start, int End)> Runs(char[] v)
    {
        for (var i = 0; i < v.Length;)
        {
            if (!Counts(v[i]))
            {
                i++;
                continue;
            }

            var start = i;
            while (i < v.Length && Counts(v[i]))
            {
                i++;
            }

            yield return (start, i);
        }
    }
}
