namespace Nitrate.Companion.Cutouts;

/// <summary>Where a mask's subject stands, in the mask's own pixels.</summary>
/// <param name="Left">First column.</param>
/// <param name="Top">First row.</param>
/// <param name="Right">Last column, exclusive.</param>
/// <param name="Bottom">Last row, exclusive.</param>
public readonly record struct MaskBox(int Left, int Top, int Right, int Bottom)
{
    /// <summary>Columns.</summary>
    public int Width => Right - Left;

    /// <summary>Rows.</summary>
    public int Height => Bottom - Top;
}

/// <summary>What a mask says of its picture, and whether it's worth a cutout.</summary>
/// <param name="Box">Where the subject stands.</param>
/// <param name="Coverage">How much of the picture it covers, 0 to 1.</param>
/// <param name="Unsure">How much of its edge the model was unsure of, against its own size.</param>
/// <param name="Keep">Whether it makes a cutout.</param>
/// <param name="Why">Why not, for the log ("too small", "most of the picture", "unsure", "too short").</param>
public sealed record MaskReading(MaskBox Box, double Coverage, double Unsure, bool Keep, string? Why)
{
    /// <summary>How good a cutout it makes, to keep the best ones: a clear figure taking a fair part of the picture.</summary>
    public double Score => Keep ? (1 - Math.Abs(Coverage - 0.22)) * (1 - Unsure) : 0;
}

/// <summary>
/// Reads a segmentation mask (0 to 255 per pixel, row by row): the subject's box, how much of the
/// picture it takes and how sure the model was, and whether that's a cutout worth showing beside a
/// title (a figure, not a speck, a background or a blur).
/// </summary>
public static class CutoutShape
{
    /// <summary>A subject covering less than this of the picture is a speck.</summary>
    public const double MinCoverage = 0.04;

    /// <summary>…and more than this is the picture itself, not something standing in it.</summary>
    public const double MaxCoverage = 0.6;

    /// <summary>The model unsure of more than this (pixels between <see cref="UnsureLow"/> and <see cref="UnsureHigh"/>, against the subject's size).</summary>
    public const double MaxUnsure = 0.35;

    /// <summary>Unsure from…</summary>
    public const int UnsureLow = 48;

    /// <summary>…to.</summary>
    public const int UnsureHigh = 208;

    /// <summary>The subject must stand at least this share of the picture's height.</summary>
    public const double MinHeight = 0.35;

    /// <summary>A row or column counts toward the box with at least this share of its pixels in the subject (no stray specks).</summary>
    public const double LineShare = 0.004;

    /// <summary>Reads <paramref name="mask"/>, <paramref name="width"/> by <paramref name="height"/>.</summary>
    public static MaskReading Read(byte[] mask, int width, int height)
    {
        var rows = new int[height];
        var columns = new int[width];
        long inside = 0;
        long unsure = 0;
        for (var y = 0; y < height; y++)
        {
            var row = y * width;
            for (var x = 0; x < width; x++)
            {
                var v = mask[row + x];
                if (v >= 128)
                {
                    inside++;
                    rows[y]++;
                    columns[x]++;
                }

                if (v > UnsureLow && v < UnsureHigh)
                {
                    unsure++;
                }
            }
        }

        var coverage = inside / (double)(width * height);
        var unsureShare = inside == 0 ? 1 : Math.Min(1, unsure / (double)inside);
        var box = new MaskBox(
            First(columns, height), First(rows, width),
            Last(columns, height) + 1, Last(rows, width) + 1);
        if (box.Width <= 0 || box.Height <= 0 || coverage < MinCoverage)
        {
            return new MaskReading(box, coverage, unsureShare, false, "too small");
        }

        if (coverage > MaxCoverage)
        {
            return new MaskReading(box, coverage, unsureShare, false, "most of the picture");
        }

        if (unsureShare > MaxUnsure)
        {
            return new MaskReading(box, coverage, unsureShare, false, "unsure");
        }

        if (box.Height < height * MinHeight)
        {
            return new MaskReading(box, coverage, unsureShare, false, "too short");
        }

        return new MaskReading(box, coverage, unsureShare, true, null);

        int First(int[] counts, int across)
        {
            for (var i = 0; i < counts.Length; i++)
            {
                if (counts[i] >= Math.Max(1, across * LineShare))
                {
                    return i;
                }
            }

            return counts.Length;
        }

        int Last(int[] counts, int across)
        {
            for (var i = counts.Length - 1; i >= 0; i--)
            {
                if (counts[i] >= Math.Max(1, across * LineShare))
                {
                    return i;
                }
            }

            return -1;
        }
    }

    /// <summary>
    /// The cutout: <paramref name="rgb"/> (<paramref name="width"/> by <paramref name="height"/>, 8-bit
    /// RGB) inside <paramref name="box"/> (in the mask's <paramref name="maskSize"/> square, which was
    /// read from the same picture stretched to a square), with a margin, as RGBA whose transparency
    /// follows the mask; its size, and where it was cut from in the picture.
    /// </summary>
    public static (byte[] Rgba, int Width, int Height, int Left, int Top) Cut(byte[] rgb, int width, int height, byte[] mask, int maskSize, MaskBox box, double margin = 0.02)
    {
        var sx = width / (double)maskSize;
        var sy = height / (double)maskSize;
        var left = Math.Clamp((int)Math.Floor((box.Left - (maskSize * margin)) * sx), 0, width - 1);
        var top = Math.Clamp((int)Math.Floor((box.Top - (maskSize * margin)) * sy), 0, height - 1);
        var right = Math.Clamp((int)Math.Ceiling((box.Right + (maskSize * margin)) * sx), left + 1, width);
        var bottom = Math.Clamp((int)Math.Ceiling((box.Bottom + (maskSize * margin)) * sy), top + 1, height);
        // Even sizes, for the encoders.
        if ((right - left) % 2 == 1)
        {
            right = right < width ? right + 1 : right - 1;
        }

        if ((bottom - top) % 2 == 1)
        {
            bottom = bottom < height ? bottom + 1 : bottom - 1;
        }

        var w = right - left;
        var h = bottom - top;
        var rgba = new byte[w * h * 4];
        for (var y = 0; y < h; y++)
        {
            var my = ((top + y + 0.5) / sy) - 0.5;
            for (var x = 0; x < w; x++)
            {
                var mx = ((left + x + 0.5) / sx) - 0.5;
                var src = (((top + y) * width) + left + x) * 3;
                var dst = ((y * w) + x) * 4;
                rgba[dst] = rgb[src];
                rgba[dst + 1] = rgb[src + 1];
                rgba[dst + 2] = rgb[src + 2];
                rgba[dst + 3] = Sample(mask, maskSize, mx, my);
            }
        }

        return (rgba, w, h, left, top);
    }

    /// <summary>The mask between its pixels (bilinear), at mask coordinates <paramref name="x"/>, <paramref name="y"/>.</summary>
    public static byte Sample(byte[] mask, int size, double x, double y)
    {
        x = Math.Clamp(x, 0, size - 1);
        y = Math.Clamp(y, 0, size - 1);
        var x0 = (int)x;
        var y0 = (int)y;
        var x1 = Math.Min(x0 + 1, size - 1);
        var y1 = Math.Min(y0 + 1, size - 1);
        var fx = x - x0;
        var fy = y - y0;
        var top = (mask[(y0 * size) + x0] * (1 - fx)) + (mask[(y0 * size) + x1] * fx);
        var bottom = (mask[(y1 * size) + x0] * (1 - fx)) + (mask[(y1 * size) + x1] * fx);
        return (byte)Math.Clamp((int)Math.Round((top * (1 - fy)) + (bottom * fy)), 0, 255);
    }

    /// <summary>
    /// The episodes to take frames from, spread through the show: at most <paramref name="count"/> of
    /// <paramref name="total"/> (in order), from first to last.
    /// </summary>
    public static IReadOnlyList<int> Spread(int total, int count)
    {
        if (total <= 0 || count <= 0)
        {
            return Array.Empty<int>();
        }

        if (count == 1)
        {
            return new[] { total / 2 };
        }

        if (total <= count)
        {
            return Enumerable.Range(0, total).ToList();
        }

        return Enumerable.Range(0, count).Select(i => (int)Math.Round(i * (total - 1) / (double)(count - 1))).Distinct().ToList();
    }
}
