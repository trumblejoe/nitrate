namespace Nitrate.Companion.Mix;

/// <summary>How a title's dialogue sits in its mix, kept per title (see <see cref="MixFinder"/>).</summary>
/// <param name="Version">The file and its change date when measured (a new file is measured again).</param>
/// <param name="Sure">Enough speech was found to say; when not, the apps show nothing and learn while playing.</param>
/// <param name="TitleLufs">The whole title, integrated (LUFS).</param>
/// <param name="DialogueLufs">The voice while someone speaks, integrated (LUFS).</param>
/// <param name="SpreadDb">Between the quietest and loudest tenth of the conversations (dB).</param>
/// <param name="OthersLouder">Of the time someone speaks, the share when everything else is louder than the voice.</param>
/// <param name="VoiceDb">The voice's usual level while speaking, dB full scale (RMS), as the apps' Fuller dialogue measures it.</param>
/// <param name="BodyDb">The voice's usual body, its 100–250 Hz against its 500 Hz–2 kHz (dB), as Fuller dialogue measures it.</param>
/// <param name="ThinShare">Of the conversations, the share more than <see cref="MixFinder.ThinDb"/> under the usual body.</param>
/// <param name="SpeechFromSubtitles">Speech was found with the subtitle lines (else from the sound alone).</param>
/// <param name="Channels">The track's channels.</param>
/// <param name="Points">Every <see cref="MixFinder.StepSeconds"/>: [at ms, dialogue LUFS, others LUFS, body dB], null where too little was spoken.</param>
/// <param name="Checked">When.</param>
public record MixResult(
    string Version,
    bool Sure,
    double TitleLufs,
    double DialogueLufs,
    double SpreadDb,
    double OthersLouder,
    double VoiceDb,
    double BodyDb,
    double ThinShare,
    bool SpeechFromSubtitles,
    int Channels,
    IReadOnlyList<double?[]> Points,
    DateTimeOffset Checked);

/// <summary>
/// Turns a title's <see cref="MixBlock"/>s into a <see cref="MixResult"/>. Speech is a block whose
/// voice is above <see cref="FloorDb"/> with most of it in the speech band (the apps' own test), and,
/// where the title's subtitle lines are indexed, inside a line. Loudness is gated as BS.1770 gates it
/// (−70 LUFS, then 10 below the first pass). Nothing here names or marks a scene.
/// </summary>
public static class MixFinder
{
    /// <summary>A voice quieter than this (dB full scale) isn't speech.</summary>
    public const double FloorDb = -55;

    /// <summary>The share of the voice in the speech band that makes it speech.</summary>
    public const double SpeechShare = 0.25;

    /// <summary>A chart point every this long.</summary>
    public const int StepSeconds = 30;

    /// <summary>Each point covers this long around it.</summary>
    public const int WindowSeconds = 90;

    /// <summary>A point needs this much speech in its window.</summary>
    public const double PointSpeechSeconds = 12;

    /// <summary>A title needs this much speech to say anything.</summary>
    public const double TitleSpeechSeconds = 60;

    /// <summary>A conversation this far under the title's usual body is thin.</summary>
    public const double ThinDb = 3;

    /// <summary>Lines are taken to start this much early and end this much late (subtitles are timed loosely).</summary>
    public const long LinePadMs = 250;

    /// <summary>Measures [blocks] of a [channels]-channel track; [lines] are the subtitle lines (start, end ms), empty when none are indexed.</summary>
    public static MixResult Find(string version, IReadOnlyList<MixBlock> blocks, int channels, IReadOnlyList<(long StartMs, long EndMs)> lines, DateTimeOffset now)
    {
        var perSecond = 1 / MixMeter.BlockSeconds;
        var fromLines = lines.Count >= 20;
        var inLine = new bool[blocks.Count];
        foreach (var (start, end) in lines)
        {
            var a = (int)Math.Max(0, (start - LinePadMs) / 1000.0 * perSecond);
            var b = (int)Math.Min(blocks.Count, Math.Ceiling((end + LinePadMs) / 1000.0 * perSecond));
            for (var i = a; i < b; i++)
            {
                inLine[i] = true;
            }
        }

        var speech = new bool[blocks.Count];
        for (var i = 0; i < blocks.Count; i++)
        {
            speech[i] = Db(blocks[i].VoiceMs) > FloorDb && blocks[i].SpeechShare > SpeechShare && (!fromLines || inLine[i]);
        }

        var spoken = Enumerable.Range(0, blocks.Count).Where(i => speech[i]).ToList();
        var titleLufs = Gated(Groups(blocks.Select(b => b.AllK).ToList(), 4));
        if (spoken.Count < TitleSpeechSeconds * perSecond || titleLufs is null)
        {
            return new MixResult(version, false, titleLufs ?? 0, 0, 0, 0, 0, 0, 0, fromLines, channels, Array.Empty<double?[]>(), now);
        }

        var dialogue = Gated(spoken.Select(i => blocks[i].VoiceK).ToList()) ?? 0;
        var othersLouder = spoken.Count(i => blocks[i].OthersK > blocks[i].VoiceK) / (double)spoken.Count;
        var voiceDb = spoken.Average(i => Db(blocks[i].VoiceMs));
        var bodyDb = spoken.Average(i => Body(blocks[i]));

        var points = new List<double?[]>();
        var step = (int)(StepSeconds * perSecond);
        var half = (int)(WindowSeconds * perSecond / 2);
        for (var at = 0; at < blocks.Count; at += step)
        {
            var inWindow = Enumerable.Range(Math.Max(0, at - half), Math.Min(blocks.Count, at + half) - Math.Max(0, at - half)).Where(i => speech[i]).ToList();
            var atMs = at * MixMeter.BlockSeconds * 1000;
            if (inWindow.Count < PointSpeechSeconds * perSecond)
            {
                points.Add(new double?[] { atMs, null, null, null });
                continue;
            }

            points.Add(new double?[]
            {
                atMs,
                Round(Gated(inWindow.Select(i => blocks[i].VoiceK).ToList())),
                Round(Gated(inWindow.Select(i => blocks[i].OthersK).ToList())),
                Round(inWindow.Average(i => Body(blocks[i]))),
            });
        }

        var levels = points.Where(p => p[1] != null).Select(p => p[1]!.Value).OrderBy(v => v).ToList();
        var bodies = points.Where(p => p[3] != null).Select(p => p[3]!.Value).ToList();
        var spread = levels.Count >= 2 ? Percentile(levels, 0.9) - Percentile(levels, 0.1) : 0;
        var thin = bodies.Count > 0 ? bodies.Count(b => b < bodyDb - ThinDb) / (double)bodies.Count : 0;
        return new MixResult(version, true, R(titleLufs.Value), R(dialogue), R(spread), R(othersLouder, 3), R(voiceDb), R(bodyDb), R(thin, 3), fromLines, channels, points, now);
    }

    /// <summary>BS.1770's gated loudness of [powers] (each a block's K-weighted mean square); null when all are under the absolute gate.</summary>
    public static double? Gated(IReadOnlyList<double> powers)
    {
        var absolute = Math.Pow(10, (-70 + 0.691) / 10);
        var kept = powers.Where(p => p > absolute).ToList();
        if (kept.Count == 0)
        {
            return null;
        }

        var relative = Lufs(kept.Average()) - 10;
        var final = kept.Where(p => Lufs(p) > relative).ToList();
        return final.Count == 0 ? null : Lufs(final.Average());
    }

    private static List<double> Groups(IReadOnlyList<double> powers, int size)
    {
        var groups = new List<double>();
        for (var i = 0; i + size <= powers.Count; i += size)
        {
            var sum = 0.0;
            for (var j = 0; j < size; j++)
            {
                sum += powers[i + j];
            }

            groups.Add(sum / size);
        }

        return groups;
    }

    private static double Body(MixBlock b) => Db(b.LowMs) - Db(b.MidMs);

    private static double Lufs(double power) => -0.691 + (10 * Math.Log10(power));

    private static double Db(double meanSquare) => meanSquare <= 1e-12 ? -120 : 10 * Math.Log10(meanSquare);

    private static double Percentile(List<double> sorted, double p) => sorted[(int)Math.Round(p * (sorted.Count - 1))];

    private static double R(double v, int digits = 1) => Math.Round(v, digits);

    private static double? Round(double? v) => v is { } x ? Math.Round(x, 1) : null;
}
