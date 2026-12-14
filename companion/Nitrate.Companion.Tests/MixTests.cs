using Nitrate.Companion.Mix;
using Xunit;

namespace Nitrate.Companion.Tests;

public class MixTests
{
    private const int Rate = MixMeter.Rate;

    /// <summary>A voice: a 120 Hz fundamental with harmonics shaped like speech, in syllables 4 times a second (as the apps' tests make it).</summary>
    private static double Voice(double t)
    {
        var s = 0.0;
        for (var h = 1; h <= 25; h++)
        {
            var f = 120.0 * h;
            var d = (f - 900) / 700;
            s += 1 / (1 + (d * d)) * Math.Sin((2 * Math.PI * f * t) + h);
        }

        return s * (0.55 + (0.45 * Math.Sin(2 * Math.PI * 4 * t))) / 4;
    }

    /// <summary>A 5.1 title: [seconds] long, a voice at [voice] in the centre for [talking], a score at [score] in the fronts.</summary>
    private static MixMeter FiveOne(double seconds, Func<double, double> voice, Func<double, double> score)
    {
        var meter = new MixMeter(6);
        var n = (int)(seconds * Rate);
        var chunk = new float[6 * 4_800];
        var at = 0;
        while (at < n)
        {
            var frames = Math.Min(4_800, n - at);
            for (var i = 0; i < frames; i++)
            {
                var t = (at + i) / (double)Rate;
                var s = (float)(score(t) * Math.Sin(2 * Math.PI * 55 * t));
                chunk[(i * 6) + 0] = s;
                chunk[(i * 6) + 1] = s;
                chunk[(i * 6) + 2] = (float)(voice(t) * Voice(t));
                chunk[(i * 6) + 3] = 0;
                chunk[(i * 6) + 4] = s * 0.5f;
                chunk[(i * 6) + 5] = s * 0.5f;
            }

            meter.Add(chunk.AsSpan(0, frames * 6));
            at += frames;
        }

        return meter;
    }

    [Fact]
    public void AFullScaleToneMeasuresAsBs1770Says()
    {
        // BS.1770: a 997 Hz sine at full scale in one channel reads -3.01 LKFS.
        var meter = new MixMeter(1);
        var samples = Enumerable.Range(0, Rate * 5).Select(i => (float)Math.Sin(2 * Math.PI * 997 * i / Rate)).ToArray();
        meter.Add(samples);
        var lufs = MixFinder.Gated(meter.Blocks.Select(b => b.AllK).ToList());
        Assert.NotNull(lufs);
        Assert.InRange(lufs!.Value, -3.11, -2.91);
    }

    [Fact]
    public void QuietDialogueUnderALoudScoreReadsAsSuch()
    {
        // Two minutes of loud score with no one speaking, then two minutes of quiet talk over a soft score.
        var meter = FiveOne(240, t => t < 120 ? 0 : 0.05, t => t < 120 ? 0.5 : 0.02);
        var r = MixFinder.Find("v", meter.Blocks, 6, Array.Empty<(long, long)>(), DateTimeOffset.UnixEpoch);
        Assert.True(r.Sure);
        Assert.False(r.SpeechFromSubtitles);
        // The title is far louder than its dialogue.
        Assert.True(r.TitleLufs - r.DialogueLufs > 10, $"{r.TitleLufs} vs {r.DialogueLufs}");
        // The soft score is louder than so quiet a voice for part of the time.
        Assert.InRange(r.OthersLouder, 0.2, 0.8);
        Assert.Equal(8, r.Points.Count);
        Assert.Null(r.Points[1][1]);
        Assert.NotNull(r.Points[6][1]);
    }

    [Fact]
    public void SubtitleLinesNarrowWhereSpeechIs()
    {
        var meter = FiveOne(180, _ => 0.1, _ => 0.02);
        var lines = Enumerable.Range(0, 30).Select(i => ((long)(i * 2_000), (long)(i * 2_000 + 1_500))).ToList();
        var r = MixFinder.Find("v", meter.Blocks, 6, lines, DateTimeOffset.UnixEpoch);
        Assert.False(r.Sure);
        Assert.True(r.SpeechFromSubtitles);
    }

    [Fact]
    public void TooLittleSpeechSaysNothing()
    {
        var meter = FiveOne(120, _ => 0, _ => 0.3);
        var r = MixFinder.Find("v", meter.Blocks, 6, Array.Empty<(long, long)>(), DateTimeOffset.UnixEpoch);
        Assert.False(r.Sure);
        Assert.Empty(r.Points);
    }

    [Fact]
    public void ALouderConversationRaisesTheSpread()
    {
        var even = MixFinder.Find("v", FiveOne(300, _ => 0.1, _ => 0.02).Blocks, 6, Array.Empty<(long, long)>(), DateTimeOffset.UnixEpoch);
        var swinging = MixFinder.Find("v", FiveOne(300, t => t < 150 ? 0.03 : 0.3, _ => 0.02).Blocks, 6, Array.Empty<(long, long)>(), DateTimeOffset.UnixEpoch);
        Assert.InRange(even.SpreadDb, 0, 1);
        Assert.True(swinging.SpreadDb > 15, $"spread {swinging.SpreadDb}");
        // The voice's level as Fuller dialogue measures it lies between the two.
        Assert.InRange(swinging.VoiceDb, 20 * Math.Log10(0.03) - 15, 20 * Math.Log10(0.3));
    }
}

/// <summary>
/// Measures a real file end to end (the server's ffmpeg decoding into <see cref="MixMeter"/>) when
/// NITRATE_MIX_FILE names one (and NITRATE_FFMPEG the ffmpeg, else "ffmpeg" on the path); does nothing otherwise.
/// </summary>
public class MixRealFileTests
{
    [Fact]
    public async Task MeasuresARealFileWhenGivenOne()
    {
        var path = Environment.GetEnvironmentVariable("NITRATE_MIX_FILE");
        if (string.IsNullOrEmpty(path) || !File.Exists(path))
        {
            return;
        }

        var ffmpeg = Environment.GetEnvironmentVariable("NITRATE_FFMPEG") ?? "ffmpeg";
        var channels = int.Parse(Environment.GetEnvironmentVariable("NITRATE_MIX_CHANNELS") ?? "6", System.Globalization.CultureInfo.InvariantCulture);
        var meter = await MixReader.ReadAsync(ffmpeg, path, channels, CancellationToken.None);
        Assert.NotNull(meter);
        // NITRATE_MIX_SRT: the film's subtitles, standing in for the server's line index.
        var srt = Environment.GetEnvironmentVariable("NITRATE_MIX_SRT");
        var lines = new List<(long, long)>();
        if (!string.IsNullOrEmpty(srt) && File.Exists(srt))
        {
            foreach (System.Text.RegularExpressions.Match m in System.Text.RegularExpressions.Regex.Matches(await File.ReadAllTextAsync(srt), @"(\d+):(\d+):(\d+)[,.](\d+) --> (\d+):(\d+):(\d+)[,.](\d+)"))
            {
                long Ms(int i) => (long.Parse(m.Groups[i].Value) * 3_600_000) + (long.Parse(m.Groups[i + 1].Value) * 60_000) + (long.Parse(m.Groups[i + 2].Value) * 1_000) + long.Parse(m.Groups[i + 3].Value);
                lines.Add((Ms(1), Ms(5)));
            }
        }

        var r = MixFinder.Find("real", meter!.Blocks, meter.Channels, lines, DateTimeOffset.UtcNow);
        var output = Environment.GetEnvironmentVariable("NITRATE_MIX_OUT");
        if (!string.IsNullOrEmpty(output))
        {
            await File.WriteAllTextAsync(output, System.Text.Json.JsonSerializer.Serialize(r));
        }

        Assert.True(r.Sure);
    }
}
