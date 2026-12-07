using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

public class PictureTextTests
{
    private const int W = PictureText.Width;
    private const int H = PictureText.Height;

    /// <summary>A frame of [back] with a row of [letters] letter-like shapes in [ink], centred at (cx, cy), slanted [angle] degrees clockwise; a soft gradient behind.</summary>
    private static byte[] Frame((int R, int G, int B) back, (int R, int G, int B) ink, double cx, double cy, int letters, double angle = 0, int glyph = 12, (int X0, int Y0, int X1, int Y1)? sign = null, (int R, int G, int B)? signColour = null)
    {
        var rgb = new byte[W * H * 3];
        var a = angle * Math.PI / 180;
        var width = letters * glyph * 0.8;
        for (var y = 0; y < H; y++)
        {
            for (var x = 0; x < W; x++)
            {
                var c = back;
                c = (Math.Clamp(c.R + (y / 30), 0, 255), c.G, c.B);
                if (sign is { } s && x >= s.X0 && x < s.X1 && y >= s.Y0 && y < s.Y1)
                {
                    c = signColour!.Value;
                }

                // Into the writing's own frame: along u, across v.
                var (dx, dy) = (x - cx, y - cy);
                var u = (dx * Math.Cos(a)) + (dy * Math.Sin(a)) + (width / 2);
                var v = (-dx * Math.Sin(a)) + (dy * Math.Cos(a)) + (glyph / 2.0);
                if (u >= 0 && u < width && v >= 0 && v < glyph)
                {
                    var gu = u % (glyph * 0.8);
                    // Each letter: a box outline two pixels thick, with a bar down its middle on every other one.
                    var inBox = gu < glyph * 0.6 && (gu < 2 || gu > (glyph * 0.6) - 2 || v < 2 || v > glyph - 2 || ((int)(u / (glyph * 0.8)) % 2 == 0 && Math.Abs(gu - (glyph * 0.3)) < 1));
                    if (inBox)
                    {
                        c = ink;
                    }
                }

                var i = ((y * W) + x) * 3;
                rgb[i] = (byte)c.R;
                rgb[i + 1] = (byte)c.G;
                rgb[i + 2] = (byte)c.B;
            }
        }

        return rgb;
    }

    [Fact]
    public void LevelWritingIsFoundWithItsPlaceAndColours()
    {
        var frame = Frame((30, 40, 60), (250, 250, 250), 300, 90, 8, sign: (220, 70, 380, 112), signColour: (196, 22, 63));
        var box = PictureText.Find(frame, null, W, H);
        Assert.NotNull(box);
        Assert.InRange(box!.X, 290.0 / W, 310.0 / W);
        Assert.InRange(box.Y, 84.0 / H, 96.0 / H);
        Assert.InRange(box.Angle, -3, 3);
        // White writing on the red sign: the writing is the smaller, lighter part.
        Assert.True(((box.Ink >> 16) & 0xFF) > 200 && (box.Ink & 0xFF) > 200);
        Assert.True(((box.Back >> 16) & 0xFF) > 150 && (box.Back & 0xFF) < 100);
    }

    [Fact]
    public void ASlantedSignIsMeasuredAsShown()
    {
        var box = PictureText.Find(Frame((20, 20, 30), (255, 230, 120), 240, 140, 10, angle: -8), null, W, H);
        Assert.NotNull(box);
        Assert.InRange(box!.Angle, -12, -4);
    }

    [Fact]
    public void DarkWritingOnALightSignIsFoundToo()
    {
        var box = PictureText.Find(Frame((235, 235, 225), (20, 20, 20), 200, 120, 7), null, W, H);
        Assert.NotNull(box);
        Assert.True((box!.Ink & 0xFF) < 80);
    }

    [Fact]
    public void APlainPictureHasNoWriting()
    {
        var rgb = new byte[W * H * 3];
        for (var i = 0; i < W * H; i++)
        {
            rgb[i * 3] = (byte)(40 + (i / W / 3));
            rgb[(i * 3) + 1] = 60;
            rgb[(i * 3) + 2] = 90;
        }

        Assert.Null(PictureText.Find(rgb, null, W, H));
    }

    [Fact]
    public void AStillSignIsPlacedWhereTheMomentsAgree()
    {
        TextBox Box(double x) => new(x, 0.3, 0.2, 0.05, 2, 0xFFFFFF, 0xC4163F, 3);
        var place = SignPlacing.Place(1_000, 4_000, new TextBox?[] { Box(0.50), Box(0.51), null });
        Assert.NotNull(place);
        Assert.Equal("#FFFFFF", place!.Ink);
        Assert.Equal("#C4163F", place.Back);
        Assert.Null(place.X2);
        Assert.InRange(place.X, 0.50, 0.51);
    }

    [Fact]
    public void ASlowPanIsFollowedFromTheLinesStartToItsEnd()
    {
        TextBox Box(double x) => new(x, 0.3, 0.2, 0.05, 0, 0xFFFFFF, 0, 3);
        var place = SignPlacing.Place(0, 1_000, new TextBox?[] { Box(0.40), Box(0.50), Box(0.60) });
        Assert.NotNull(place);
        Assert.Equal(0.3571, place!.X, 3);
        Assert.Equal(0.6429, place.X2!.Value, 3);
    }

    [Fact]
    public void WritingThatJumpsAboutOrChangesSizeIsNotPlaced()
    {
        TextBox Box(double x, double thick = 0.05) => new(x, 0.3, 0.2, thick, 0, 0xFFFFFF, 0, 3);
        Assert.Null(SignPlacing.Place(0, 1_000, new TextBox?[] { Box(0.2), Box(0.7), Box(0.4) }));
        Assert.Null(SignPlacing.Place(0, 1_000, new TextBox?[] { Box(0.5), Box(0.5, 0.12), null }));
        Assert.Null(SignPlacing.Place(0, 1_000, new TextBox?[] { Box(0.5), null, null }));
    }

    [Fact]
    public void TheTranslationMatchesTheWritingsSoftnessWeightAndTurn()
    {
        // Measured on libass-drawn signs: crisp regular type, bold, a strong blur, turned 20 degrees.
        Assert.Equal(0.6, SignPlacing.BlurFor(0.714));
        Assert.InRange(SignPlacing.BlurFor(0.352), 3.5, 4.5);
        Assert.Equal(0, SignPlacing.YawFor(0.94));
        Assert.InRange(SignPlacing.YawFor(0.543), 15, 25);
        Assert.InRange(SignPlacing.YawFor(1.77), -25, -15);
        // A taper too large to trust is drawn flat.
        Assert.Equal(0, SignPlacing.YawFor(3.4));

        TextBox Box(double sharp, double cover, double taper) => new(0.5, 0.3, 0.2, 0.05, 0, 0xFFFFFF, 0, 3, sharp, cover, taper);
        var bold = SignPlacing.Place(0, 1_000, new TextBox?[] { Box(0.68, 0.45, 0.55), Box(0.69, 0.46, 0.54), null })!;
        Assert.True(bold.Bold);
        Assert.InRange(bold.Yaw, 15, 25);
        // Moments disagreeing on the turn, or blurred writing: drawn flat.
        Assert.Equal(0, SignPlacing.Place(0, 1_000, new TextBox?[] { Box(0.7, 0.3, 0.55), Box(0.7, 0.3, 1.8), null })!.Yaw);
        Assert.Equal(0, SignPlacing.Place(0, 1_000, new TextBox?[] { Box(0.35, 0.3, 0.55), Box(0.35, 0.3, 0.55), null })!.Yaw);
    }

    [Fact]
    public void ASignMovingAlongACurveIsFollowed()
    {
        var moments = SignPlacing.TrackMoments(0, 3_000);
        Assert.Equal(9, moments.Count);
        TextBox At(double x, double y, double thick = 0.05) => new(x, y, 0.2, thick, 0, 0xFFFFFF, 0, 3);
        // The sign arcs across; another piece of writing (a poster) sits still nearby.
        var found = moments.Select((m, i) => (IReadOnlyList<TextBox>)new List<TextBox>
        {
            At(0.3 + (0.05 * i), 0.4 - (0.12 * Math.Sin(i / 8.0 * Math.PI))),
            At(0.85, 0.8, 0.02),
        }).ToList();
        found[4] = Array.Empty<TextBox>(); // Lost for a moment (a passer-by in front).
        var place = SignPlacing.Track(0, 3_000, moments, found);
        Assert.NotNull(place);
        Assert.Equal(10, place!.Path!.Count);
        Assert.Equal(0, place.Path[0][0]);
        Assert.Equal(3_000, place.Path[^1][0]);
        Assert.True(place.Path.All(p => p[1] < 0.8));

        // One wobbly reading is smoothed out: the path never runs backwards.
        var wobbly = moments.Select((m, i) => (IReadOnlyList<TextBox>)new List<TextBox> { At(i == 5 ? 0.3 + (0.05 * 3) : 0.3 + (0.05 * i), 0.4) }).ToList();
        var smoothed = SignPlacing.Track(0, 3_000, moments, wobbly)!.Path!.Select(p => p[1]).ToList();
        Assert.True(smoothed.Zip(smoothed.Skip(1)).All(p => p.Second >= p.First), string.Join(", ", smoothed));

        // Writing jumping about isn't followed.
        var jumping = moments.Select((m, i) => (IReadOnlyList<TextBox>)new List<TextBox> { At(i % 2 == 0 ? 0.2 : 0.8, 0.4) }).ToList();
        Assert.Null(SignPlacing.Track(0, 3_000, moments, jumping));
    }

    [Fact]
    public void CutsCloseTogetherAreOne()
    {
        Assert.Equal(new long[] { 4_000, 8_000 }, SceneCuts.Tidy(new long[] { 8_000, 4_000, 4_100, 0 }));
        Assert.Contains("select='gt(scene\\,0.32)'", string.Join(" ", SceneCuts.Arguments("a.mkv")).Replace("scale=160:90:flags=fast_bilinear,", string.Empty));
    }

    [Fact]
    public void BurnedInCaptionsLowInThePictureAreSeen()
    {
        var w = LowText.Width;
        var h = LowText.Height;
        var luma = new byte[w * h];
        for (var i = 0; i < luma.Length; i++)
        {
            luma[i] = 35;
        }

        // A caption: white letters, 10 high, across the middle.
        for (var x = 60; x < 260; x++)
        {
            for (var y = 22; y < 32; y++)
            {
                var gx = (x - 60) % 9;
                if (gx < 7 && (gx < 2 || gx > 4 || y < 24 || y > 29))
                {
                    luma[(y * w) + x] = 240;
                }
            }
        }

        Assert.True(LowText.HasWriting(luma));
        Assert.False(LowText.HasWriting(new byte[w * h]));
    }

    [Fact]
    public void LowWritingBecomesStretchesUnlessItIsAlwaysThere()
    {
        var keyframes = new List<(long, bool)> { (0, false), (2_000, true), (4_000, true), (6_000, false), (20_000, true), (40_000, false) };
        var spans = LowText.Spans(keyframes, 600_000);
        Assert.Equal(new[] { (1_000L, 6_000L), (19_000L, 24_000L) }, spans);
        Assert.Empty(LowText.Spans(keyframes, 20_000));
    }

    [Fact]
    public void SignLinesAreThoseAtTheTopOrReadingLikeASign()
    {
        var cues = new List<RawCue>
        {
            new(0, 2_000, "Then we leave tonight."),
            new(3_000, 5_000, "{\\an8}CLOSED"),
            new(6_000, 8_000, "DOCKING BAY 3"),
            new(9_000, 9_300, "EXIT"),
            new(10_000, 12_000, "♪ Over the hills ♪"),
        };
        Assert.Equal(new long[] { 3_000, 6_000 }, PictureLines.SignLines(cues).Select(c => c.StartMs));
    }
    /// <summary>[rgb] with a rectangle's outline, two pixels wide, in [colour] (a message bubble's edge).</summary>
    private static byte[] Outline(byte[] rgb, int x0, int y0, int x1, int y1, (int R, int G, int B) colour)
    {
        for (var y = y0; y <= y1; y++)
        {
            for (var x = x0; x <= x1; x++)
            {
                if (y - y0 < 2 || y1 - y < 2 || x - x0 < 2 || x1 - x < 2)
                {
                    var i = ((y * W) + x) * 3;
                    (rgb[i], rgb[i + 1], rgb[i + 2]) = ((byte)colour.R, (byte)colour.G, (byte)colour.B);
                }
            }
        }

        return rgb;
    }

    [Fact]
    public void WritingInABubbleIsToldFromWritingStandingFree()
    {
        var free = Frame((30, 30, 30), (240, 240, 240), 240, 150, 8);
        var box = PictureText.Find(free, null, W, H)!;
        Assert.Null(PictureText.Bubble(free, W, H, box));

        // The same message inside a bubble's outline, a little above and below it.
        var bubble = Outline(Frame((30, 30, 30), (240, 240, 240), 240, 150, 8), 180, 134, 300, 166, (240, 240, 240));
        var inBubble = PictureText.Find(bubble, null, W, H)!;
        var edges = PictureText.Bubble(bubble, W, H, inBubble);
        Assert.NotNull(edges);
        Assert.InRange(edges!.Value.Top, 0.48, 0.51);
        Assert.InRange(edges.Value.Bottom, 0.60, 0.63);
    }

    [Fact]
    public void TheWritingThatAppearedWithTheLineIsTheOneItTranslates()
    {
        // Three chat messages already on screen at the left; Karube's new one appears at the right with the line.
        var old1 = new TextBox(0.25, 0.30, 0.15, 0.05, 0, 0xFFFFFF, 0x202020, 9);
        var old2 = new TextBox(0.25, 0.45, 0.20, 0.05, 0, 0xFFFFFF, 0x202020, 8);
        var old3 = new TextBox(0.25, 0.60, 0.22, 0.05, 0, 0xFFFFFF, 0x202020, 7);
        var fresh = new TextBox(0.78, 0.62, 0.20, 0.05, 0, 0xFFFFFF, 0x202020, 5);
        IReadOnlyList<TextBox> moment = new[] { old1, old2, old3, fresh };
        var picks = SignPlacing.Appeared(new[] { old1, old2, old3 }, new[] { moment, moment, moment });
        Assert.NotNull(picks);
        Assert.All(picks!, p => Assert.Equal(fresh, p));
        Assert.NotNull(SignPlacing.Place(0, 3000, picks!));

        // Nothing new: no pick, so the strongest writing is used as before.
        Assert.Null(SignPlacing.Appeared(new[] { old1, old2, old3, fresh }, new[] { moment, moment, moment }));
    }
}

/// <summary>
/// The picture reading's ffmpeg commands against a real video (runs with NITRATE_PICTURE_VIDEO naming
/// a video with a white sign 2–6 s and a caption low in the picture 7–11 s, and ffmpeg on the path).
/// </summary>
public class PictureLinesFfmpegTests
{
    private static byte[] Run(IReadOnlyList<string> args, List<string>? log = null)
    {
        var info = new System.Diagnostics.ProcessStartInfo("ffmpeg") { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false };
        foreach (var a in args)
        {
            info.ArgumentList.Add(a);
        }

        using var p = System.Diagnostics.Process.Start(info)!;
        var err = Task.Run(() => p.StandardError.ReadToEnd());
        using var m = new MemoryStream();
        p.StandardOutput.BaseStream.CopyTo(m);
        p.WaitForExit();
        log?.AddRange(err.Result.Split('\n'));
        return m.ToArray();
    }

    [Fact]
    public void ASignAndALowCaptionAreFoundInARealVideo()
    {
        var video = Environment.GetEnvironmentVariable("NITRATE_PICTURE_VIDEO");
        if (string.IsNullOrEmpty(video) || !File.Exists(video))
        {
            return;
        }

        var frame = Run(PictureLines.FrameArguments(video, 4_000));
        Assert.Equal(PictureText.Width * PictureText.Height * 3, frame.Length);
        var box = PictureText.Find(frame, null, PictureText.Width, PictureText.Height);
        Assert.NotNull(box);
        Assert.InRange(box!.Y, 0.2, 0.45);
        // White writing, edged with the red sign.
        Assert.True(((box.Ink >> 16) & 0xFF) > 235 && ((box.Ink >> 8) & 0xFF) > 225 && (box.Ink & 0xFF) > 225, box.Ink.ToString("X6"));
        Assert.True(((box.Back >> 16) & 0xFF) > 150 && ((box.Back >> 8) & 0xFF) < 80, box.Back.ToString("X6"));

        var log = new List<string>();
        var bands = Run(PictureLines.LowBandArguments(video), log);
        var times = log.Select(Nitrate.Companion.Credits.CreditScanJob.ShowInfoTime).Where(t => t != null).Select(t => (long)(t!.Value * 1000)).ToList();
        var size = LowText.Width * LowText.Height;
        Assert.Equal(times.Count, bands.Length / size);
        var keyframes = times.Select((t, i) => (t, LowText.HasWriting(bands.AsSpan(i * size, size).ToArray()))).ToList();
        // As in an episode: a 12 s clip with 4 s of captions would count as captions most of the time.
        var spans = LowText.Spans(keyframes, 600_000);
        Assert.Contains(spans, s => s.StartMs <= 8_000 && s.EndMs >= 10_000);
        Assert.DoesNotContain(spans, s => s.EndMs < 6_000);
    }

    [Fact]
    public void CutsAreFoundOnTheirOwnFrame()
    {
        var video = Environment.GetEnvironmentVariable("NITRATE_CUTS_VIDEO");
        if (string.IsNullOrEmpty(video) || !File.Exists(video))
        {
            return;
        }

        var log = new List<string>();
        Run(SceneCuts.Arguments(video), log);
        var cuts = SceneCuts.Tidy(log.Select(Nitrate.Companion.Credits.CreditScanJob.ShowInfoTime).Where(t => t != null).Select(t => (long)Math.Round(t!.Value * 1000)));
        Assert.Equal(new long[] { 4_000, 8_000 }, cuts);
    }

}
