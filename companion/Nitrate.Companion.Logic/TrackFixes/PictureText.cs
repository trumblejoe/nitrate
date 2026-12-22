namespace Nitrate.Companion.TrackFixes;

/// <summary>
/// Writing found in a frame: its centre ([X], [Y], shares of the frame's width and height), how long
/// and tall the text runs ([Length] a share of the width, [Thick] of the height), its angle in
/// degrees (clockwise on screen), the writing's colour and the colour around it (0xRRGGBB), and how
/// strongly it reads as writing.
/// </summary>
/// [Sharp] is how crisp its edges are (strong edges among all edges: soft, blurred or glowing writing
/// is lower), [Cover] how much of its box the strokes fill (bold writing is higher), and [Taper] how
/// much taller its right end is than its left (above 1: turned towards the viewer on the right).
public record TextBox(double X, double Y, double Length, double Thick, double Angle, int Ink, int Back, double Score, double Sharp = 1, double Cover = 0.25, double Taper = 1);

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

    /// <summary>A box or bubble's edge runs along at least this share of the writing's length, above and below it.</summary>
    public const double BubbleEdge = 0.75;

    /// <summary>
    /// The box or speech bubble [box]'s writing sits in, if it does (pure): a crisp edge running
    /// across nearly the writing's whole length both a little above and a little below it, as a
    /// message bubble or a caption card has. Its top and bottom (shares of the frame's height), or
    /// null for writing standing free on a sign or a wall.
    /// </summary>
    public static (double Top, double Bottom)? Bubble(byte[] rgb, int width, int height, TextBox box)
    {
        if (rgb.Length < width * height * 3 || Math.Abs(box.Angle) > 3)
        {
            return null;
        }

        int Luma(int x, int y) => ((77 * rgb[((y * width) + x) * 3]) + (150 * rgb[(((y * width) + x) * 3) + 1]) + (29 * rgb[(((y * width) + x) * 3) + 2])) >> 8;
        var left = (int)Math.Clamp((box.X - (box.Length / 2)) * width, 0, width - 1);
        var right = (int)Math.Clamp((box.X + (box.Length / 2)) * width, 0, width - 1);
        var centre = box.Y * height;
        var half = box.Thick * height / 2;
        if (right - left < 8 || half < 1)
        {
            return null;
        }

        // The first row (looking outwards from the writing, up to its own height away) where an edge
        // runs along nearly all of the writing's length.
        int? EdgeRow(int direction)
        {
            for (var step = (int)Math.Ceiling(half * 1.1); step <= (int)Math.Ceiling(half * 3.2); step++)
            {
                var y = (int)Math.Round(centre + (direction * step));
                if (y < 1 || y >= height - 1)
                {
                    return null;
                }

                var across = 0;
                for (var x = left; x <= right; x++)
                {
                    if (Math.Abs(Luma(x, y) - Luma(x, y + direction)) >= EdgeJump || Math.Abs(Luma(x, y) - Luma(x, y - direction)) >= EdgeJump)
                    {
                        across++;
                    }
                }

                if (across >= BubbleEdge * (right - left + 1))
                {
                    return y;
                }
            }

            return null;
        }

        return EdgeRow(-1) is { } top && EdgeRow(1) is { } bottom
            ? (Math.Round((double)top / height, 4), Math.Round((double)bottom / height, 4))
            : null;
    }

    /// <summary>
    /// The strongest writing in [rgb] (width×height, three bytes a pixel) or, without colour, in
    /// [luma] (one byte a pixel); null when none is there. [aspect] is the picture's shape as shown
    /// (16/9), so a slant is measured as seen. [maxShare] and [maxTall] bound the writing's box (shares
    /// of the frame's area and height): a narrow band of the picture allows a larger share.
    /// </summary>
    public static TextBox? Find(byte[]? rgb, byte[]? luma, int width, int height, double aspect = 16.0 / 9.0, double maxShare = MaxShare, double maxTall = 0.45) =>
        FindAll(rgb, luma, width, height, aspect, maxShare, maxTall, 1).FirstOrDefault();

    /// <summary>The strongest pieces of writing in a frame, strongest first, at most [most] (as <see cref="Find"/>).</summary>
    public static IReadOnlyList<TextBox> FindAll(byte[]? rgb, byte[]? luma, int width, int height, double aspect = 16.0 / 9.0, double maxShare = MaxShare, double maxTall = 0.45, int most = 4)
    {
        var none = Array.Empty<TextBox>();
        var n = width * height;
        var y = luma ?? new byte[n];
        if (luma == null)
        {
            if (rgb == null || rgb.Length < n * 3)
            {
                return none;
            }

            for (var i = 0; i < n; i++)
            {
                y[i] = (byte)(((77 * rgb[i * 3]) + (150 * rgb[(i * 3) + 1]) + (29 * rgb[(i * 3) + 2])) >> 8);
            }
        }
        else if (luma.Length < n)
        {
            return none;
        }

        var cw = width / Cell;
        var ch = height / Cell;
        if (cw < 2 || ch < 1)
        {
            return none;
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
        var found = new List<(List<int> Cells, double Score)>();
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

            found.Add((cells, cells.Count * (sum / cells.Count) * fill));
        }

        return found.OrderByDescending(f => f.Score).Take(most)
            .Select(f => Measure(f.Cells, f.Score, rgb, y, width, height, cw, aspect))
            .Where(t => t != null).Select(t => t!).ToList();
    }

    /// <summary>One group of writing cells measured: where, how big, its slant, colours, sharpness, weight and taper; null when it isn't clearly writing.</summary>
    private static TextBox? Measure(List<int> cells, double score, byte[]? rgb, byte[] y, int width, int height, int cw, double aspect)
    {
        var b = (Cells: cells, Score: score);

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

        // Sharpness: of the brightness steps across the writing, how many are strong (crisp text) rather
        // than gentle (blurred or glowing text spreads its edge over several pixels).
        long strong = 0, gentle = 0;
        foreach (var c in b.Cells)
        {
            for (var py = (c / cw) * Cell; py < ((c / cw) + 1) * Cell; py++)
            {
                for (var px = (c % cw) * Cell; px + 1 < Math.Min(width, ((c % cw) + 1) * Cell + 1); px++)
                {
                    var step = Math.Abs(y[(py * width) + px] - y[(py * width) + px + 1]);
                    if (step >= EdgeJump)
                    {
                        strong++;
                    }
                    else if (step >= EdgeJump / 4)
                    {
                        gentle++;
                    }
                }
            }
        }

        var sharp = strong / (double)Math.Max(1, strong + gentle);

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

        // Weight: how much of the writing's box its strokes fill (each pixel is k wide, measured as shown).
        var cover = count * k / Math.Max(1, (t1 - t0 + 1) * (s1 - s0 + 1));

        // Taper: the writing's height at its right end over its height at its left (a sign turned in depth).
        double EndHeight(bool right)
        {
            var edge = t0 + ((t1 - t0) * (right ? 0.75 : 0.25));
            var side = points.Select(p => (Along: ((p.X - mx) * ax) + ((p.Y - my) * ay), Across: (-(p.X - mx) * ay) + ((p.Y - my) * ax)))
                .Where(p => right ? p.Along >= edge : p.Along <= edge).Select(p => p.Across).OrderBy(v => v).ToList();
            return side.Count < 4 ? 0 : Pick(side, 0.97) - Pick(side, 0.03) + 1;
        }

        var (leftHeight, rightHeight) = (EndHeight(false), EndHeight(true));
        var taper = leftHeight > 0 && rightHeight > 0 ? rightHeight / leftHeight : 1;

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
            Score: b.Score,
            Sharp: Math.Round(sharp, 3),
            Cover: Math.Round(cover, 3),
            Taper: Math.Round(taper, 3));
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
/// slant (degrees, clockwise); [Ink] and [Back] its colours ("#RRGGBB"); [Blur] how soft to draw the
/// translation to match the writing (on a 1080-line picture); [Bold] when the writing is heavy; [Yaw]
/// how far the sign is turned in depth (degrees, as ASS's \fry: positive turns the right side away);
/// [Path] for a sign followed along a curving move, or partly hidden for a while: each point's time
/// from the line's start (ms), the sign's centre then and, when something passes in front of it, the
/// part still seen (from, to: shares of its length, left to right); [Face] the lettering's style for
/// the translation's typeface ("mono", "serif", "condensed", "sans"; null: the show's); [Sag] how
/// deep the lettering curves (a share of the frame's height; above 0 the middle sits lower);
/// [BubbleTop] and [BubbleBottom] when the writing sits in a box or speech bubble (a message on a
/// phone, a caption card; shares of the frame's height): the translation is drawn beside it in a
/// like box rather than over it; [Near] when the line's writing couldn't be placed for sure, only
/// where the clearest writing was ([X], [Y], [Thick]), so the line is drawn on that side.
/// </summary>
public record SignPlaceOut(
    long StartMs,
    long EndMs,
    double X,
    double Y,
    double Length,
    double Thick,
    double Angle,
    string Ink,
    string Back,
    double? X2 = null,
    double? Y2 = null,
    double Blur = 0.6,
    bool Bold = false,
    double Yaw = 0,
    IReadOnlyList<double[]>? Path = null,
    string? Face = null,
    double Sag = 0,
    double? BubbleTop = null,
    double? BubbleBottom = null,
    bool Near = false);

/// <summary>Turns the writing found at moments of a sign line into its placement, only when the moments agree.</summary>
public static class SignPlacing
{
    /// <summary>The moments looked at, as shares of the line's time (clear of cuts at its start and end).</summary>
    public static readonly double[] Moments = { 0.15, 0.5, 0.85 };

    /// <summary>Still: the writing's centre moves at most this share of the frame.</summary>
    public const double Still = 0.03;

    /// <summary>A pan moves the writing at most this share of the frame over the line.</summary>
    public const double MaxPan = 0.35;

    /// <summary>Writing filling more of its box than this is bold (regular type about 0.32, bold about 0.45).</summary>
    public const double BoldCover = 0.39;

    /// <summary>A sign followed along a move is looked at about this often (ms), at most <see cref="MaxSamples"/> times.</summary>
    public const long TrackEveryMs = 333;

    /// <summary>Writing shorter than this share of its full length at a moment is partly hidden then.</summary>
    public const double HiddenBelow = 0.85;

    /// <summary>The moments of a still sign disagreeing on its length by more than this (longest over shortest): something passes in front, so it's followed closely.</summary>
    public const double LengthsDisagree = 1.18;

    /// <summary>The most moments looked at to follow one moving sign.</summary>
    public const int MaxSamples = 16;

    /// <summary>Between two moments a followed sign moves at most this share of the frame.</summary>
    public const double MaxStep = 0.12;

    /// <summary>
    /// How soft to draw the translation (ASS \blur on a 1080-line picture) for writing of [sharp]ness:
    /// crisp writing (about 0.7) gets the usual slight softening, blurred writing more.
    /// </summary>
    public static double BlurFor(double sharp) => Math.Round(Math.Clamp(0.6 + (Math.Max(0, 0.68 - sharp) * 11), 0.6, 5), 1);

    /// <summary>
    /// How far a sign is turned in depth (ASS \fry, degrees) from its [taper] (right end's height over
    /// the left's), as libass draws a turn: about 33 degrees per unit of the taper's logarithm, nothing
    /// for a slight taper, at most 25 degrees. Only for crisp writing, as blur spreads the ends.
    /// </summary>
    public static double YawFor(double taper)
    {
        var l = Math.Log(Math.Clamp(taper, 0.2, 5));
        return Math.Abs(l) < 0.15 || Math.Abs(l) > 0.8 ? 0 : Math.Round(Math.Clamp(-33 * l, -25, 25));
    }

    /// <summary>The finish shared by every moment's reading: softness, weight, turn (the turn only when the moments agree on it).</summary>
    private static (double Blur, bool Bold, double Yaw) Finish(IReadOnlyList<TextBox> boxes)
    {
        var blur = BlurFor(boxes.Average(b => b.Sharp));
        var bold = boxes.Average(b => b.Cover) > BoldCover;
        var logs = boxes.Select(b => Math.Log(Math.Clamp(b.Taper, 0.2, 5))).ToList();
        var yaw = boxes.All(b => b.Sharp >= 0.5) && logs.Max() - logs.Min() <= 0.25 ? YawFor(Math.Exp(logs.Average())) : 0;
        return (blur, bold, yaw);
    }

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
        var (blur, bold, yaw) = Finish(seen.Select(s => s.Box).ToList());
        if (seen.All(s => Distance(s.Box, first) <= Still))
        {
            return new SignPlaceOut(startMs, endMs, Math.Round(seen.Average(s => s.Box.X), 4), Math.Round(seen.Average(s => s.Box.Y), 4), Math.Round(length, 4), Math.Round(thickness, 4), angle, ink, back, Blur: blur, Bold: bold, Yaw: yaw);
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
            Math.Round(Math.Clamp(At(1, first.X, last.X), 0, 1), 4), Math.Round(Math.Clamp(At(1, first.Y, last.Y), 0, 1), 4),
            Blur: blur, Bold: bold, Yaw: yaw);
    }

    /// <summary>How long before a line starts the picture is looked at, to tell writing that came with the line from writing already there.</summary>
    public const long BeforeMs = 400;

    /// <summary>
    /// With several pieces of writing on screen (chat messages, a wall of signs), the one the line
    /// translates is the one that appeared with it: at each moment of the line ([found], all writing
    /// then), the piece not already there just before the line began ([before]); then, moment to
    /// moment, the piece nearest the last of a like size. Null for a moment where it isn't seen; null
    /// altogether when nothing appeared with the line (writing already there throughout, or none),
    /// so the caller falls back to the strongest writing.
    /// </summary>
    public static IReadOnlyList<TextBox?>? Appeared(IReadOnlyList<TextBox> before, IReadOnlyList<IReadOnlyList<TextBox>> found)
    {
        static double Distance(TextBox a, TextBox b) => Math.Sqrt(((a.X - b.X) * (a.X - b.X)) + ((a.Y - b.Y) * (a.Y - b.Y)));
        static bool Like(TextBox a, TextBox b) => a.Thick <= b.Thick * 1.4 && a.Thick >= b.Thick / 1.4;
        bool WasThere(TextBox b) => before.Any(o => Distance(o, b) <= Still * 2 && Like(o, b) && o.Length <= b.Length * 1.3 && b.Length <= o.Length * 1.3);
        var picks = new TextBox?[found.Count];
        TextBox? last = null;
        for (var i = 0; i < found.Count; i++)
        {
            if (last == null)
            {
                last = found[i].Where(b => !WasThere(b)).OrderByDescending(b => b.Score).FirstOrDefault();
                picks[i] = last;
                continue;
            }

            var keep = last;
            picks[i] = found[i].Where(b => Like(b, keep) && Distance(b, keep) <= MaxStep).OrderBy(b => Distance(b, keep)).FirstOrDefault();
            last = picks[i] ?? last;
        }

        return picks.Any(p => p != null) ? picks : null;
    }

    /// <summary>When to look at a moving sign's line, as shares of its time: about every <see cref="TrackEveryMs"/>, at most <see cref="MaxSamples"/>, clear of its first and last 5%.</summary>
    public static IReadOnlyList<double> TrackMoments(long startMs, long endMs)
    {
        var count = (int)Math.Clamp((endMs - startMs) / TrackEveryMs, 4, MaxSamples);
        return Enumerable.Range(0, count).Select(i => 0.05 + (0.9 * i / (count - 1))).ToList();
    }

    /// <summary>
    /// A sign followed along a move that isn't a straight pan (motion tracking): at each of [moments]
    /// (shares of the line's time) the pieces of writing found, the sign being the one nearest where
    /// it last was, of a like size. Null when it can't be followed: lost for more than a quarter of
    /// the moments, or jumping more than <see cref="MaxStep"/> between two.
    /// </summary>
    public static SignPlaceOut? Track(long startMs, long endMs, IReadOnlyList<double> moments, IReadOnlyList<IReadOnlyList<TextBox>> found)
    {
        static double Distance(TextBox a, TextBox b) => Math.Sqrt(((a.X - b.X) * (a.X - b.X)) + ((a.Y - b.Y) * (a.Y - b.Y)));
        var start = Enumerable.Range(0, found.Count).FirstOrDefault(i => found[i].Count > 0, -1);
        if (start < 0)
        {
            return null;
        }

        var path = new List<(double At, TextBox Box)> { (moments[start], found[start][0]) };
        var lost = start;
        var lastSeen = start;
        for (var i = start + 1; i < found.Count; i++)
        {
            var last = path[^1].Box;
            // Further allowed after moments where it was lost.
            var reach = MaxStep * (i - lastSeen);
            var next = found[i]
                .Where(b => b.Thick <= last.Thick * 1.4 && b.Thick >= last.Thick / 1.4 && Distance(b, last) <= reach)
                .OrderBy(b => Distance(b, last))
                .FirstOrDefault();
            if (next == null)
            {
                lost++;
                continue;
            }

            path.Add((moments[i], next));
            lastSeen = i;
        }

        if (path.Count < 4 || lost > found.Count / 4)
        {
            return null;
        }

        var boxes = path.Select(p => p.Box).ToList();
        if (boxes.Max(b => b.Angle) - boxes.Min(b => b.Angle) > 12)
        {
            return null;
        }

        var best = boxes.OrderByDescending(b => b.Score).First();
        var (blur, bold, yaw) = Finish(boxes);
        var span = endMs - startMs;

        // Something passing in front: a moment where the writing is much shorter than its full
        // length is partly hidden. Its true centre is the one its unhidden edge gives (the edge that
        // agrees with where the moments around it put the sign), and the part seen is kept.
        var full = boxes.Select(b => b.Length).OrderBy(l => l).ElementAt((int)Math.Floor(0.9 * (boxes.Count - 1)));
        var hidden = boxes.Select(b => b.Length < full * HiddenBelow).ToList();
        var centres = new List<(double X, double Y)>();
        var seenPart = new List<(double From, double To)>();
        for (var i = 0; i < boxes.Count; i++)
        {
            var b = boxes[i];
            if (!hidden[i])
            {
                centres.Add((b.X, b.Y));
                seenPart.Add((0, 1));
                continue;
            }

            var before = Enumerable.Range(0, i).Reverse().FirstOrDefault(j => !hidden[j], -1);
            var after = Enumerable.Range(i + 1, boxes.Count - i - 1).FirstOrDefault(j => !hidden[j], -1);
            double predicted = (before, after) switch
            {
                (>= 0, >= 0) => boxes[before].X + ((boxes[after].X - boxes[before].X) * (path[i].At - path[before].At) / Math.Max(1e-9, path[after].At - path[before].At)),
                (>= 0, _) => boxes[before].X,
                (_, >= 0) => boxes[after].X,
                _ => b.X,
            };
            var (left, right) = (b.X - (b.Length / 2), b.X + (b.Length / 2));
            var fromLeft = left + (full / 2);
            var fromRight = right - (full / 2);
            var centre = Math.Abs(fromLeft - predicted) <= Math.Abs(fromRight - predicted) ? fromLeft : fromRight;
            centres.Add((centre, b.Y));
            var signStart = centre - (full / 2);
            seenPart.Add((Math.Round(Math.Clamp((left - signStart) / full, 0, 1), 3), Math.Round(Math.Clamp((right - signStart) / full, 0, 1), 3)));
        }

        // Smoothed as a typesetter smooths a track: each point the middle of itself and its neighbours,
        // so one wobbly reading doesn't send the translation backwards for a moment.
        static double Middle(double a, double b, double c) => Math.Max(Math.Min(a, b), Math.Min(Math.Max(a, b), c));
        var xs = centres.Select(c => c.X).ToList();
        var ys = centres.Select(c => c.Y).ToList();
        var smoothX = xs.Select((x, i) => i == 0 || i == xs.Count - 1 ? x : Middle(xs[i - 1], x, xs[i + 1])).ToList();
        var smoothY = ys.Select((y, i) => i == 0 || i == ys.Count - 1 ? y : Middle(ys[i - 1], y, ys[i + 1])).ToList();
        var points = path.Select((p, i) => hidden[i]
            ? new[] { Math.Round(p.At * span), Math.Round(smoothX[i], 4), Math.Round(smoothY[i], 4), seenPart[i].From, seenPart[i].To }
            : new[] { Math.Round(p.At * span), Math.Round(smoothX[i], 4), Math.Round(smoothY[i], 4) }).ToList();

        // Held from the line's start to the first point, and from the last point to its end.
        points.Insert(0, points[0].ToArray());
        points[0][0] = 0;
        points.Add(points[^1].ToArray());
        points[^1][0] = span;
        return new SignPlaceOut(
            startMs, endMs, points[0][1], points[0][2], Math.Round(full, 4), Math.Round(boxes.Average(b => b.Thick), 4),
            Math.Round(boxes.Average(b => b.Angle), 1), Hex(best.Ink), Hex(best.Back), points[^1][1], points[^1][2], blur, bold, yaw, points);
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

/// <summary>
/// Scene cuts, for timing subtitles to them as fansubs do (pure but for ffmpeg's arguments): one run
/// over every frame of the title (so a cut is found on its own frame; no deblocking, scaled small first),
/// ffmpeg's scene change score picking the cuts.
/// </summary>
public static class SceneCuts
{
    /// <summary>A frame this different from the one before (ffmpeg's scene score, 0 to 1) starts a new shot.</summary>
    public const double Threshold = 0.32;

    /// <summary>Cuts closer together than this are one (a flash, a flicker).</summary>
    public const long MinApartMs = 250;

    /// <summary>ffmpeg's arguments: each cut's frame logged by <c>showinfo</c>, nothing written.</summary>
    public static IReadOnlyList<string> Arguments(string path) => new[]
    {
        "-hide_banner", "-nostdin", "-nostats", "-loglevel", "info", "-skip_loop_filter", "all",
        "-i", path, "-an", "-sn", "-dn", "-map", "0:v:0", "-fps_mode", "passthrough",
        "-vf", Filter("showinfo"), "-f", "null", "-",
    };

    /// <summary>The filters that keep only the frames starting a new shot, each one's time logged by [showinfo] (a name of its own where several log); [first]: the first frame too, whatever it is.</summary>
    public static string Filter(string showinfo, bool first = false) => FormattableString.Invariant($"scale=160:90:flags=fast_bilinear,select='gt(scene\\,{Threshold}){(first ? "+eq(n\\,0)" : string.Empty)}',{showinfo}");

    /// <summary>[times] (ms) in order, those closer than <see cref="MinApartMs"/> to the one before dropped.</summary>
    public static IReadOnlyList<long> Tidy(IEnumerable<long> times)
    {
        var output = new List<long>();
        foreach (var t in times.Where(t => t > 0).OrderBy(t => t))
        {
            if (output.Count == 0 || t - output[^1] >= MinApartMs)
            {
                output.Add(t);
            }
        }

        return output;
    }
}
