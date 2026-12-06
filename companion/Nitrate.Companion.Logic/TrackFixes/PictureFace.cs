namespace Nitrate.Companion.TrackFixes;

/// <summary>
/// What a sign's lettering looks like, read from a level, close crop of it (pure): [Contrast] the
/// thickness of its upright strokes over its crossbars (serif type has thick uprights and thin
/// crossbars), [Feet] how far its strokes spread along the baseline (serif feet), [Narrow] a letter's
/// width over the lettering's height (condensed type is narrow), [Spread] how unevenly the letters
/// are spaced (a typewriter's are even), [Letters] how many letters were found, [Keystone] the
/// lettering's width along its foot over its width along its top (above 1: leaning back, as a sign
/// seen from below), and [Bend] how far the middle letters sit below the end ones, as a share of
/// the lettering's height (above 0: curving like a smile, below: like an arch).
/// </summary>
public record FaceReading(double Contrast, double Feet, double Narrow, double Spread, int Letters, double Keystone, double Bend);

/// <summary>Reads a sign's lettering (pure): its style, for the typeface to draw its translation in, and how it leans and curves.</summary>
public static class PictureFace
{
    /// <summary>The crop's height: the sign's writing is scaled to about this many rows.</summary>
    public const int Height = 96;

    /// <summary>
    /// Letters spaced this evenly (spread of their spacing) are a typewriter's. Calibrated on libass-drawn
    /// signs in 18 typefaces: monospaced at most 0.06, every other at least 0.17.
    /// </summary>
    public const double MonoSpread = 0.10;

    /// <summary>
    /// Contrast plus half the feet at least this is serif type (serif faces at least 2.33, sans at most
    /// 1.95 on the same signs).
    /// </summary>
    public const double SerifScore = 2.15;

    /// <summary>Letters narrower than this (width over height) are condensed type (mixed-case condensed 0.58, regular sans 0.67 and wider).</summary>
    public const double CondensedBelow = 0.62;

    /// <summary>A bend smaller than this is flat lettering (flat signs read about 0.01).</summary>
    public const double FlatBend = 0.08;

    /// <summary>
    /// How deep a curve is on screen (its sag, a share of the frame's height) per unit of bend and of the
    /// writing's height (a share of the frame's): calibrated on letters set along arcs, 6.3 to 6.7.
    /// </summary>
    public const double SagPerBend = 6.4;

    /// <summary>The lettering's style for the translation's typeface: "mono", "serif", "condensed" or "sans"; null with too few letters to tell.</summary>
    public static string? Style(FaceReading reading)
    {
        if (reading.Letters < 5)
        {
            return null;
        }

        if (reading.Spread <= MonoSpread)
        {
            return "mono";
        }

        if (reading.Contrast + (reading.Feet / 2) >= SerifScore)
        {
            return "serif";
        }

        return reading.Narrow < CondensedBelow ? "condensed" : "sans";
    }

    /// <summary>The curve's sag on screen (share of the frame's height; above 0 the middle sits lower) for writing [thick] high; 0 when flat.</summary>
    public static double Sag(FaceReading reading, double thick) =>
        reading.Letters < 5 || Math.Abs(reading.Bend) < FlatBend ? 0 : Math.Round(SagPerBend * reading.Bend * thick, 4);

    /// <summary>
    /// The lettering in a level grey crop [luma] ([width]×[height], the writing roughly filling it);
    /// null when too few letters can be told apart.
    /// </summary>
    public static FaceReading? Read(byte[] luma, int width, int height)
    {
        if (luma.Length < width * height || width < 8 || height < 8)
        {
            return null;
        }

        var histogram = new int[256];
        foreach (var v in luma.AsSpan(0, width * height))
        {
            histogram[v]++;
        }

        var cut = PictureText.Otsu(histogram);
        long below = histogram.Take(cut + 1).Sum(), above = (width * height) - below;
        var inkIsLight = above <= below;
        var ink = new bool[width * height];
        for (var i = 0; i < width * height; i++)
        {
            ink[i] = inkIsLight ? luma[i] > cut : luma[i] <= cut;
        }

        // The writing's rows: where most of its ink is (the outer 3% left out).
        var rowInk = new int[height];
        for (var y = 0; y < height; y++)
        {
            for (var x = 0; x < width; x++)
            {
                if (ink[(y * width) + x])
                {
                    rowInk[y]++;
                }
            }
        }

        var total = rowInk.Sum();
        if (total < 50)
        {
            return null;
        }

        int Row(double share)
        {
            var seen = 0;
            for (var y = 0; y < height; y++)
            {
                seen += rowInk[y];
                if (seen >= total * share)
                {
                    return y;
                }
            }

            return height - 1;
        }

        var (top, bottom) = (Row(0.03), Row(0.97));
        var tall = bottom - top + 1;
        if (tall < 6)
        {
            return null;
        }

        // Letters: runs of columns holding ink within the writing's rows.
        var letters = new List<(int X0, int X1)>();
        var start = -1;
        for (var x = 0; x <= width; x++)
        {
            var has = false;
            if (x < width)
            {
                for (var y = top; y <= bottom && !has; y++)
                {
                    has = ink[(y * width) + x];
                }
            }

            if (has && start < 0)
            {
                start = x;
            }
            else if (!has && start >= 0)
            {
                if (x - start >= 2)
                {
                    letters.Add((start, x - 1));
                }

                start = -1;
            }
        }

        if (letters.Count < 3)
        {
            return null;
        }

        // Upright strokes: ink runs across the middle rows; crossbars: ink runs down each column that
        // are shorter than half the height (not the uprights themselves).
        var across = new List<int>();
        for (var y = top + (tall * 3 / 10); y <= top + (tall * 7 / 10); y++)
        {
            var run = 0;
            for (var x = 0; x <= width; x++)
            {
                if (x < width && ink[(y * width) + x])
                {
                    run++;
                }
                else if (run > 0)
                {
                    across.Add(run);
                    run = 0;
                }
            }
        }

        var down = new List<int>();
        for (var x = 0; x < width; x++)
        {
            var run = 0;
            for (var y = top; y <= bottom + 1; y++)
            {
                if (y <= bottom && ink[(y * width) + x])
                {
                    run++;
                }
                else if (run > 0)
                {
                    if (run < tall / 2)
                    {
                        down.Add(run);
                    }

                    run = 0;
                }
            }
        }

        static double Median(List<int> v) => v.Count == 0 ? 0 : v.OrderBy(a => a).ElementAt(v.Count / 2);
        var upright = Median(across);
        var crossbar = Median(down);

        // Feet: the ink runs along the bottom rows, against an upright's thickness.
        var feet = new List<int>();
        for (var y = bottom - Math.Max(1, tall / 12); y <= bottom; y++)
        {
            var run = 0;
            for (var x = 0; x <= width; x++)
            {
                if (x < width && ink[(y * width) + x])
                {
                    run++;
                }
                else if (run > 0)
                {
                    feet.Add(run);
                    run = 0;
                }
            }
        }

        // Spacing: each letter's start to the next one's, within words (a gap wider than half the height is a space).
        var advances = new List<int>();
        for (var i = 1; i < letters.Count; i++)
        {
            if (letters[i].X0 - letters[i - 1].X1 <= tall / 2)
            {
                advances.Add(letters[i].X0 - letters[i - 1].X0);
            }
        }

        var meanAdvance = advances.Count == 0 ? 0 : advances.Average();
        var spread = advances.Count < 3 || meanAdvance <= 0 ? 1 : Math.Sqrt(advances.Average(a => (a - meanAdvance) * (a - meanAdvance))) / meanAdvance;
        var narrow = letters.Select(l => l.X1 - l.X0 + 1).OrderBy(w => w).ElementAt(letters.Count / 2) / (double)tall;

        // Lean: the writing's width along its foot over its width along its top.
        (int From, int To) Extent(int y0, int y1)
        {
            int from = width, to = -1;
            for (var y = y0; y <= y1; y++)
            {
                for (var x = 0; x < width; x++)
                {
                    if (ink[(y * width) + x])
                    {
                        from = Math.Min(from, x);
                        to = Math.Max(to, x);
                    }
                }
            }

            return (from, to);
        }

        var topBand = Extent(top, top + (tall / 4));
        var footBand = Extent(bottom - (tall / 4), bottom);
        var keystone = topBand.To > topBand.From && footBand.To > footBand.From ? (footBand.To - footBand.From + 1) / (double)(topBand.To - topBand.From + 1) : 1;

        // Curve: each letter's middle height against where it sits along the writing, a parabola fitted.
        var centres = new List<(double U, double V)>();
        foreach (var (x0, x1) in letters)
        {
            int lo = height, hi = -1;
            for (var x = x0; x <= x1; x++)
            {
                for (var y = 0; y < height; y++)
                {
                    if (ink[(y * width) + x])
                    {
                        lo = Math.Min(lo, y);
                        hi = Math.Max(hi, y);
                    }
                }
            }

            if (hi >= lo)
            {
                centres.Add(((x0 + x1) / 2.0, (lo + hi) / 2.0));
            }
        }

        var bend = 0.0;
        if (centres.Count >= 5)
        {
            var (a, b, c) = Parabola(centres);
            var (u0, u1) = (centres[0].U, centres[^1].U);
            var mid = (u0 + u1) / 2;
            double At(double u) => (a * u * u) + (b * u) + c;
            bend = (At(mid) - ((At(u0) + At(u1)) / 2)) / tall;
        }

        return new FaceReading(
            Contrast: crossbar > 0 ? Math.Round(upright / crossbar, 3) : 1,
            Feet: upright > 0 ? Math.Round(Median(feet) / upright, 3) : 1,
            Narrow: Math.Round(narrow, 3),
            Spread: Math.Round(spread, 3),
            Letters: letters.Count,
            Keystone: Math.Round(keystone, 3),
            Bend: Math.Round(bend, 3));
    }

    /// <summary>
    /// ffmpeg's arguments for a level, close crop of the writing [box] found at [atMs] in [path]
    /// (a [sourceWidth]×[sourceHeight] video): cut out around it at full size (padded, so a sign at
    /// the edge is fine), turned level, cut to the writing with a margin, scaled to
    /// <see cref="Height"/> rows, grey; the crop's width in [width].
    /// </summary>
    public static IReadOnlyList<string> CropArguments(string path, long atMs, TextBox box, int sourceWidth, int sourceHeight, out int width)
    {
        static int Even(double v) => Math.Max(2, (int)Math.Round(v / 2) * 2);
        var (cx, cy) = (box.X * sourceWidth, box.Y * sourceHeight);
        var (length, thick) = (Math.Max(4, box.Length * sourceWidth), Math.Max(4, box.Thick * sourceHeight));
        var side = Even((Math.Max(length, thick) * 1.25) + 8);
        var (outWidth, outHeight) = (Even(length * 1.08), Even(thick * 1.5));
        width = Even(outWidth * (double)Height / outHeight);
        var filter = FormattableString.Invariant(
            $"pad=iw+{2 * side}:ih+{2 * side}:{side}:{side},crop={side}:{side}:{Even(cx + side - (side / 2.0))}:{Even(cy + side - (side / 2.0))},rotate={-box.Angle * Math.PI / 180:0.#####},crop={Math.Min(outWidth, side)}:{Math.Min(outHeight, side)},scale={width}:{Height}:flags=area,format=gray");
        return new[]
        {
            "-v", "error", "-ss", (atMs / 1000.0).ToString("0.###", System.Globalization.CultureInfo.InvariantCulture), "-i", path,
            "-frames:v", "1", "-vf", filter, "-f", "rawvideo", "-",
        };
    }

    /// <summary>The least-squares parabola v = a·u² + b·u + c through [points].</summary>
    public static (double A, double B, double C) Parabola(IReadOnlyList<(double U, double V)> points)
    {
        // Centred on the mean u so the sums stay well-conditioned.
        var mu = points.Average(p => p.U);
        double s0 = points.Count, s1 = 0, s2 = 0, s3 = 0, s4 = 0, t0 = 0, t1 = 0, t2 = 0;
        foreach (var (u0, v) in points)
        {
            var u = u0 - mu;
            s1 += u;
            s2 += u * u;
            s3 += u * u * u;
            s4 += u * u * u * u;
            t0 += v;
            t1 += u * v;
            t2 += u * u * v;
        }

        // Solving [[s4 s3 s2][s3 s2 s1][s2 s1 s0]]·[a b c] = [t2 t1 t0] by Cramer's rule.
        static double Det(double a, double b, double c, double d, double e, double f, double g, double h, double i) =>
            (a * ((e * i) - (f * h))) - (b * ((d * i) - (f * g))) + (c * ((d * h) - (e * g)));
        var det = Det(s4, s3, s2, s3, s2, s1, s2, s1, s0);
        if (Math.Abs(det) < 1e-9)
        {
            return (0, 0, t0 / s0);
        }

        var a = Det(t2, s3, s2, t1, s2, s1, t0, s1, s0) / det;
        var b = Det(s4, t2, s2, s3, t1, s1, s2, t0, s0) / det;
        var c = Det(s4, s3, t2, s3, s2, t1, s2, s1, t0) / det;

        // Back from centred u.
        return (a, b - (2 * a * mu), (a * mu * mu) - (b * mu) + c);
    }
}
