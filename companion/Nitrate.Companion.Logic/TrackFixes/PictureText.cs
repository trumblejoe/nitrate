namespace Nitrate.Companion.TrackFixes;

/// <summary>
/// Writing found in a frame: its centre ([X], [Y], shares of the frame's width and height), how long
/// and tall the text runs ([Length] a share of the width, [Thick] of the height), its angle in
/// degrees (clockwise on screen), the writing's colour and the colour around it (0xRRGGBB), and how
/// strongly it reads as writing.
/// </summary>
public record TextBox(double X, double Y, double Length, double Thick, double Angle, int Ink, int Back, double Score);

/// <summary>
/// Finds writing in a small frame for smart subtitle styling (pure): crisp edges in both directions,
/// packed in cells the way letters are, the strongest group taken; its colours split by brightness
/// (the smaller part is the writing) and its slant from the writing's spread. Either light writing
/// on dark or dark on light.
/// </summary>
public static class PictureText
{
    /// <summary>Frames for signs are read at this width.</summary>
    public const int Width = 480;

    /// <summary>Frames for signs are read at this height.</summary>
    public const int Height = 270;

    /// <summary>Cells are this many pixels square.</summary>
    public const int Cell = 8;

    /// <summary>A crisp edge: neighbouring pixels differ by at least this much brightness.</summary>
    public const int EdgeJump = 48;

    /// <summary>A cell holds writing with at least this share of its pixels on edges.</summary>
    public const double CellDensity = 0.10;

    /// <summary>Writing covers at most this share of the frame (more is texture: leaves, brickwork, crowds).</summary>
    public const double MaxShare = 0.30;

    /// <summary>The writing and the colour around it differ by at least this much brightness.</summary>
    public const int MinContrast = 40;

    /// <summary>Slants steeper than this are not trusted (vertical text, a wrong reading): drawn level.</summary>
    public const double MaxAngle = 35;

    /// <summary>
    /// The strongest writing in [rgb] (width×height, three bytes a pixel) or, without colour, in
    /// [luma] (one byte a pixel); null when none is there. [aspect] is the picture's shape as shown
    /// (16/9), so a slant is measured as seen. [maxShare] and [maxTall] bound the writing's box (shares
    /// of the frame's area and height): a narrow band of the picture allows a larger share.
    /// </summary>
    public static TextBox? Find(byte[]? rgb, byte[]? luma, int width, int height, double aspect = 16.0 / 9.0, double maxShare = MaxShare, double maxTall = 0.45)
    {
        var n = width * height;
        var y = luma ?? new byte[n];
        if (luma == null)
        {
            if (rgb == null || rgb.Length < n * 3)
            {
                return null;
            }

            for (var i = 0; i < n; i++)
            {
                y[i] = (byte)(((77 * rgb[i * 3]) + (150 * rgb[(i * 3) + 1]) + (29 * rgb[(i * 3) + 2])) >> 8);
            }
        }
        else if (luma.Length < n)
        {
            return null;
        }

        var cw = width / Cell;
        var ch = height / Cell;
        if (cw < 2 || ch < 1)
        {
            return null;
        }

        var density = new double[cw * ch];
        var text = new bool[cw * ch];
        for (var cy = 0; cy < ch; cy++)
        {
            for (var cx = 0; cx < cw; cx++)
            {
                int edgesAcross = 0, edgesDown = 0;
                for (var py = cy * Cell; py < (cy + 1) * Cell; py++)
                {
                    for (var px = cx * Cell; px < (cx + 1) * Cell; px++)
                    {
                        var v = y[(py * width) + px];
                        if (px + 1 < width && Math.Abs(v - y[(py * width) + px + 1]) >= EdgeJump)
                        {
                            edgesAcross++;
                        }

                        if (py + 1 < height && Math.Abs(v - y[((py + 1) * width) + px]) >= EdgeJump)
                        {
                            edgesDown++;
                        }
                    }
                }

                var d = (edgesAcross + edgesDown) / (double)(Cell * Cell);
                density[(cy * cw) + cx] = d;
                text[(cy * cw) + cx] = d >= CellDensity && edgesAcross >= 3 && edgesDown >= 3;
            }
        }

        // Groups of writing cells: neighbours, and across a one-cell gap between words.
        var group = new int[cw * ch];
        Array.Fill(group, -1);
        (List<int> Cells, double Score, int X0, int Y0, int X1, int Y1)? best = null;
        var queue = new Queue<int>();
        var groups = 0;
        for (var start = 0; start < cw * ch; start++)
        {
            if (!text[start] || group[start] >= 0)
            {
                continue;
            }

            var cells = new List<int>();
            group[start] = groups;
            queue.Enqueue(start);
            while (queue.Count > 0)
            {
                var c = queue.Dequeue();
                cells.Add(c);
                var (x, yy) = (c % cw, c / cw);
                for (var dy = -1; dy <= 1; dy++)
                {
                    for (var dx = -2; dx <= 2; dx++)
                    {
                        if ((dx == 0 && dy == 0) || (Math.Abs(dx) == 2 && dy != 0))
                        {
                            continue;
                        }

                        var (nx, ny) = (x + dx, yy + dy);
                        if (nx < 0 || ny < 0 || nx >= cw || ny >= ch)
                        {
                            continue;
                        }

                        var o = (ny * cw) + nx;
                        if (text[o] && group[o] < 0)
                        {
                            group[o] = groups;
                            queue.Enqueue(o);
                        }
                    }
                }
            }

            groups++;
            if (cells.Count < 4)
            {
                continue;
            }

            int x0 = cw, y0 = ch, x1 = 0, y1 = 0;
            double sum = 0;
            foreach (var c in cells)
            {
                x0 = Math.Min(x0, c % cw);
                x1 = Math.Max(x1, c % cw);
                y0 = Math.Min(y0, c / cw);
                y1 = Math.Max(y1, c / cw);
                sum += density[c];
            }

            var boxCells = (x1 - x0 + 1) * (y1 - y0 + 1);
            var fill = cells.Count / (double)boxCells;
            if (fill < 0.3 || boxCells > maxShare * cw * ch || (y1 - y0 + 1) > maxTall * ch)
            {
                continue;
            }

            var score = cells.Count * (sum / cells.Count) * fill;
            if (best == null || score > best.Value.Score)
            {
                best = (cells, score, x0, y0, x1, y1);
            }
        }

        if (best is not { } b)
        {
            return null;
        }

        // The colours: the group's pixels split by brightness; the smaller part is the writing.
        var histogram = new int[256];
        foreach (var c in b.Cells)
        {
            for (var py = (c / cw) * Cell; py < ((c / cw) + 1) * Cell; py++)
            {
                for (var px = (c % cw) * Cell; px < ((c % cw) + 1) * Cell; px++)
                {
                    histogram[y[(py * width) + px]]++;
                }
            }
        }

        var cut = Otsu(histogram);
        long below = 0, above = 0, belowSum = 0, aboveSum = 0;
        for (var v = 0; v < 256; v++)
        {
            if (v <= cut)
            {
                below += histogram[v];
                belowSum += (long)histogram[v] * v;
            }
            else
            {
                above += histogram[v];
                aboveSum += (long)histogram[v] * v;
            }
        }

        if (below == 0 || above == 0 || (aboveSum / (double)above) - (belowSum / (double)below) < MinContrast)
        {
            return null;
        }

        var inkIsLight = above <= below;
        bool IsInk(int v) => inkIsLight ? v > cut : v <= cut;

        // Colours from the strokes' cores and the clear background, not the soft edges between them.
        var inkMean = inkIsLight ? aboveSum / (double)above : belowSum / (double)below;
        var backMean = inkIsLight ? belowSum / (double)below : aboveSum / (double)above;
        bool PureInk(int v) => Math.Abs(v - cut) >= Math.Abs(inkMean - cut) * 0.6;
        bool PureBack(int v) => Math.Abs(v - cut) >= Math.Abs(backMean - cut) * 0.6;
        long pureInk = 0, pureBack = 0;

        // Where the writing is and how it slants: the spread of its pixels, measured as shown.
        var k = aspect * height / width;
        double sx = 0, sy = 0;
        long count = 0;
        long[] inkRgb = new long[3], backRgb = new long[3];
        long backCount = 0;
        var points = new List<(double X, double Y)>();
        foreach (var c in b.Cells)
        {
            for (var py = (c / cw) * Cell; py < ((c / cw) + 1) * Cell; py++)
            {
                for (var px = (c % cw) * Cell; px < ((c % cw) + 1) * Cell; px++)
                {
                    var i = (py * width) + px;
                    if (IsInk(y[i]))
                    {
                        points.Add((px * k, py));
                        sx += px * k;
                        sy += py;
                        count++;
                        if (rgb != null && PureInk(y[i]))
                        {
                            pureInk++;
                            inkRgb[0] += rgb[i * 3];
                            inkRgb[1] += rgb[(i * 3) + 1];
                            inkRgb[2] += rgb[(i * 3) + 2];
                        }
                    }
                    else
                    {
                        backCount++;
                        if (rgb != null && PureBack(y[i]))
                        {
                            pureBack++;
                            backRgb[0] += rgb[i * 3];
                            backRgb[1] += rgb[(i * 3) + 1];
                            backRgb[2] += rgb[(i * 3) + 2];
                        }
                    }
                }
            }
        }

        if (count < 8 || backCount == 0)
        {
            return null;
        }

        var (mx, my) = (sx / count, sy / count);
        double cxx = 0, cyy = 0, cxy = 0;
        foreach (var (px, py) in points)
        {
            cxx += (px - mx) * (px - mx);
            cyy += (py - my) * (py - my);
            cxy += (px - mx) * (py - my);
        }

        var theta = 0.5 * Math.Atan2(2 * cxy, cxx - cyy);
        var trace = cxx + cyy;
        var gap = Math.Sqrt(Math.Max(0, ((cxx - cyy) * (cxx - cyy)) + (4 * cxy * cxy)));
        var l1 = (trace + gap) / 2;
        var l2 = Math.Max(1e-9, (trace - gap) / 2);
        var degrees = theta * 180 / Math.PI;
        if (Math.Sqrt(l1 / l2) < 2.0 || Math.Abs(degrees) > MaxAngle)
        {
            theta = 0;
            degrees = 0;
        }

        // Its length along the slant and its height across it, the outer 2% left out.
        var (ax, ay) = (Math.Cos(theta), Math.Sin(theta));
        var along = points.Select(p => ((p.X - mx) * ax) + ((p.Y - my) * ay)).OrderBy(v => v).ToList();
        var across = points.Select(p => (-(p.X - mx) * ay) + ((p.Y - my) * ax)).OrderBy(v => v).ToList();
        double Pick(List<double> v, double q) => v[(int)Math.Clamp(Math.Round(q * (v.Count - 1)), 0, v.Count - 1)];
        var (t0, t1) = (Pick(along, 0.02), Pick(along, 0.98));
        var (s0, s1) = (Pick(across, 0.02), Pick(across, 0.98));
        var (tm, sm) = ((t0 + t1) / 2, (s0 + s1) / 2);
        var cxShown = mx + (tm * ax) - (sm * ay);
        var cyShown = my + (tm * ay) + (sm * ax);

        int Colour(long[] sum, long n) => rgb == null || n == 0 ? 0 : (int)((sum[0] / n) << 16 | (sum[1] / n) << 8 | (sum[2] / n));
        int Grey(bool ink)
        {
            var v = (int)(ink ? (inkIsLight ? aboveSum / above : belowSum / below) : (inkIsLight ? belowSum / below : aboveSum / above));
            return (v << 16) | (v << 8) | v;
        }

        return new TextBox(
            X: Math.Clamp(cxShown / k / width, 0, 1),
            Y: Math.Clamp(cyShown / height, 0, 1),
            Length: Math.Clamp((t1 - t0 + 1) / k / width, 0, 1),
            Thick: Math.Clamp((s1 - s0 + 1) / height, 0, 1),
            Angle: Math.Round(degrees, 1),
            Ink: rgb != null ? Colour(inkRgb, pureInk) : Grey(true),
            Back: rgb != null ? Colour(backRgb, pureBack) : Grey(false),
            Score: b.Score);
    }

    /// <summary>The brightness splitting [histogram] best into two parts (Otsu's method).</summary>
    public static int Otsu(int[] histogram)
    {
        long total = 0, sum = 0;
        for (var v = 0; v < histogram.Length; v++)
        {
            total += histogram[v];
            sum += (long)v * histogram[v];
        }

        long weightB = 0, sumB = 0;
        double bestVar = -1;
        var best = 127;
        for (var t = 0; t < histogram.Length; t++)
        {
            weightB += histogram[t];
            if (weightB == 0)
            {
                continue;
            }

            var weightF = total - weightB;
            if (weightF == 0)
            {
                break;
            }

            sumB += (long)t * histogram[t];
            var meanB = sumB / (double)weightB;
            var meanF = (sum - sumB) / (double)weightF;
            var between = weightB * (double)weightF * (meanB - meanF) * (meanB - meanF);
            if (between > bestVar)
            {
                bestVar = between;
                best = t;
            }
        }

        return best;
    }
}

/// <summary>
/// Where a sign line's translation is drawn: on its sign, from the writing found at a few moments of
/// the line (pure). [X], [Y] the sign's centre at the line's start (shares of the frame) and, when it
/// moves with a slow pan, [X2], [Y2] at its end; [Length] and [Thick] the writing's size; [Angle] its
/// slant (degrees, clockwise); [Ink] and [Back] its colours ("#RRGGBB").
/// </summary>
public record SignPlaceOut(long StartMs, long EndMs, double X, double Y, double Length, double Thick, double Angle, string Ink, string Back, double? X2 = null, double? Y2 = null);

/// <summary>Turns the writing found at moments of a sign line into its placement, only when the moments agree.</summary>
public static class SignPlacing
{
    /// <summary>The moments looked at, as shares of the line's time (clear of cuts at its start and end).</summary>
    public static readonly double[] Moments = { 0.15, 0.5, 0.85 };

    /// <summary>Still: the writing's centre moves at most this share of the frame.</summary>
    public const double Still = 0.03;

    /// <summary>A pan moves the writing at most this share of the frame over the line.</summary>
    public const double MaxPan = 0.35;

    /// <summary>
    /// The placement for the line [startMs]–[endMs] from what was found at each of <see cref="Moments"/>
    /// (null: no writing then); null when not sure (too few moments found, sizes or slants that
    /// disagree, or the writing jumping about), so the line keeps its plain place at the top.
    /// </summary>
    public static SignPlaceOut? Place(long startMs, long endMs, IReadOnlyList<TextBox?> found)
    {
        var seen = found.Select((box, i) => (Box: box, At: Moments[Math.Min(i, Moments.Length - 1)])).Where(f => f.Box != null).Select(f => (Box: f.Box!, f.At)).ToList();
        if (seen.Count < 2)
        {
            return null;
        }

        var thick = seen.Select(s => s.Box.Thick).ToList();
        var angles = seen.Select(s => s.Box.Angle).ToList();
        if (thick.Max() > thick.Min() * 1.4 || angles.Max() - angles.Min() > 8)
        {
            return null;
        }

        static double Distance(TextBox a, TextBox b) => Math.Sqrt(((a.X - b.X) * (a.X - b.X)) + ((a.Y - b.Y) * (a.Y - b.Y)));
        var first = seen[0].Box;
        var last = seen[^1].Box;
        var angle = Math.Round(angles.Average(), 1);
        var length = seen.Average(s => s.Box.Length);
        var thickness = thick.Average();
        var ink = Hex(seen.OrderByDescending(s => s.Box.Score).First().Box.Ink);
        var back = Hex(seen.OrderByDescending(s => s.Box.Score).First().Box.Back);
        if (seen.All(s => Distance(s.Box, first) <= Still))
        {
            return new SignPlaceOut(startMs, endMs, Math.Round(seen.Average(s => s.Box.X), 4), Math.Round(seen.Average(s => s.Box.Y), 4), Math.Round(length, 4), Math.Round(thickness, 4), angle, ink, back);
        }

        // A slow pan: three moments on one line, evenly; drawn moving from the line's start to its end.
        if (seen.Count < 3 || Distance(first, last) > MaxPan)
        {
            return null;
        }

        var middle = seen[1].Box;
        var (midX, midY) = ((first.X + last.X) / 2, (first.Y + last.Y) / 2);
        if (Math.Sqrt(((middle.X - midX) * (middle.X - midX)) + ((middle.Y - midY) * (middle.Y - midY))) > Still)
        {
            return null;
        }

        var span = seen[^1].At - seen[0].At;
        double At(double share, double a, double z) => a + ((z - a) * (share - seen[0].At) / span);
        return new SignPlaceOut(
            startMs, endMs,
            Math.Round(Math.Clamp(At(0, first.X, last.X), 0, 1), 4), Math.Round(Math.Clamp(At(0, first.Y, last.Y), 0, 1), 4),
            Math.Round(length, 4), Math.Round(thickness, 4), angle, ink, back,
            Math.Round(Math.Clamp(At(1, first.X, last.X), 0, 1), 4), Math.Round(Math.Clamp(At(1, first.Y, last.Y), 0, 1), 4));
    }

    /// <summary>0xRRGGBB as "#RRGGBB".</summary>
    public static string Hex(int rgb) => "#" + (rgb & 0xFFFFFF).ToString("X6", System.Globalization.CultureInfo.InvariantCulture);
}

/// <summary>
/// Writing low in the picture (burned-in captions, name cards, a scoreboard) where subtitles are
/// drawn, from the keyframes' bottom band (pure): the stretches it shows, so smart styling puts the
/// subtitles at the top then.
/// </summary>
public static class LowText
{
    /// <summary>The band read: this share of the height down to <see cref="BandBottom"/>.</summary>
    public const double BandTop = 0.72;

    /// <summary>The band's lower edge (the last few rows left out: encoding noise, logos at the edge).</summary>
    public const double BandBottom = 0.97;

    /// <summary>The band is read at this width.</summary>
    public const int Width = 320;

    /// <summary>The band is read at this height.</summary>
    public const int Height = 56;

    /// <summary>Writing seen past a keyframe is taken to last at most this long (keyframes are seconds apart).</summary>
    public const long MaxAfterMs = 4_000;

    /// <summary>Writing there for more than this share of the title is part of the picture (a ticker, a frame): ignored.</summary>
    public const double MaxShare = 0.4;

    /// <summary>Whether a band [luma] (<see cref="Width"/>×<see cref="Height"/>) shows writing.</summary>
    public static bool HasWriting(byte[] luma) => PictureText.Find(null, luma, Width, Height, maxShare: 0.8, maxTall: 1.0) is { } box && box.Score >= 2.0;

    /// <summary>
    /// The stretches (ms) with writing low in the picture from each keyframe's time and whether its
    /// band shows writing, for a title [runtimeMs] long; none when writing is there most of the time.
    /// </summary>
    public static IReadOnlyList<(long StartMs, long EndMs)> Spans(IReadOnlyList<(long AtMs, bool Writing)> keyframes, long runtimeMs)
    {
        var spans = new List<(long StartMs, long EndMs)>();
        for (var i = 0; i < keyframes.Count; i++)
        {
            if (!keyframes[i].Writing)
            {
                continue;
            }

            var start = i > 0 && !keyframes[i - 1].Writing ? Math.Max(keyframes[i - 1].AtMs, keyframes[i].AtMs - 1_000) : keyframes[i].AtMs;
            var j = i;
            while (j + 1 < keyframes.Count && keyframes[j + 1].Writing)
            {
                j++;
            }

            var end = j + 1 < keyframes.Count ? Math.Min(keyframes[j + 1].AtMs, keyframes[j].AtMs + MaxAfterMs) : keyframes[j].AtMs + MaxAfterMs;
            if (spans.Count > 0 && start - spans[^1].EndMs <= 1_500)
            {
                spans[^1] = (spans[^1].StartMs, end);
            }
            else
            {
                spans.Add((start, end));
            }

            i = j;
        }

        var total = spans.Sum(s => s.EndMs - s.StartMs);
        return runtimeMs > 0 && total > runtimeMs * MaxShare ? Array.Empty<(long, long)>() : spans;
    }
}
