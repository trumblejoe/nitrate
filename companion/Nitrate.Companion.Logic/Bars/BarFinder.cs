namespace Nitrate.Companion.Bars;

/// <summary>Black bars inside a video's own frame, as shares of its height (0 and 0: none).</summary>
/// <param name="Top">The bar above the picture.</param>
/// <param name="Bottom">The bar below it.</param>
public record BarShares(double Top, double Bottom);

/// <summary>
/// Finds the black bars a video carries inside its frame (a scope film encoded 16:9) from small
/// frames taken through it (<see cref="Add"/>: each row's brightest pixel, 0–255, top to bottom).
/// A row is bar only while it has been dark in every frame with something to see; dark frames
/// count for nothing. The same rules as the apps' own finder (core <c>playback/LetterboxFinder</c>),
/// so both find the same bars.
/// </summary>
public class BarFinder
{
    /// <summary>Brightest a bar's row may be (compression noise in black; limited-range black is 16).</summary>
    public const int Dark = 40;

    /// <summary>Frames with something to see before anything is said.</summary>
    public const int MinFrames = 4;

    /// <summary>The least bar worth placing subtitles in, as a share of the frame's height.</summary>
    public const double MinShare = 0.04;

    /// <summary>How much the two bars may differ, as a share of the frame's height.</summary>
    public const double UnevenShare = 0.03;

    private readonly bool[] _dark;

    /// <summary>Initializes a new instance of the <see cref="BarFinder"/> class for frames [rows] high.</summary>
    public BarFinder(int rows)
    {
        _dark = Enumerable.Repeat(true, rows).ToArray();
    }

    /// <summary>Gets the frames that had something to see.</summary>
    public int Frames { get; private set; }

    /// <summary>Gets a value indicating whether enough frames were seen to say (bars or none).</summary>
    public bool Sure => Frames >= MinFrames;

    /// <summary>Gets the bars found: null when not <see cref="Sure"/>; 0 and 0 when there are none (or not an even pair).</summary>
    public BarShares? Bars
    {
        get
        {
            if (!Sure)
            {
                return null;
            }

            var rows = _dark.Length;
            var top = Array.IndexOf(_dark, false);
            if (top < 0)
            {
                return new BarShares(0, 0);
            }

            var bottom = rows - 1 - Array.LastIndexOf(_dark, false);
            var least = (int)(rows * MinShare);
            if (top < least || bottom < least || Math.Abs(top - bottom) > Math.Max(2, (int)(rows * UnevenShare)))
            {
                return new BarShares(0, 0);
            }

            // The row where picture meets bar is blended in a small frame: counted as picture.
            return new BarShares((double)top / rows, (double)bottom / rows);
        }
    }

    /// <summary>Adds one frame's rows (their brightest pixel each); one with too little to see is skipped.</summary>
    public void Add(IReadOnlyList<int> brightest)
    {
        if (brightest.Count != _dark.Length || brightest.Count(b => b > Dark) < _dark.Length / 3)
        {
            return;
        }

        Frames++;
        for (var i = 0; i < _dark.Length; i++)
        {
            if (brightest[i] > Dark)
            {
                _dark[i] = false;
            }
        }
    }

    /// <summary>Each row's brightest pixel of a [width]×[height] grey frame.</summary>
    public static int[] Brightest(ReadOnlySpan<byte> grey, int width, int height)
    {
        var rows = new int[height];
        for (var y = 0; y < height; y++)
        {
            var most = 0;
            foreach (var b in grey.Slice(y * width, width))
            {
                most = Math.Max(most, b);
            }

            rows[y] = most;
        }

        return rows;
    }

    /// <summary>
    /// Where a title [runtimeMs] long is looked at: [count] points from a tenth of the way in to
    /// 85% (past opening titles, before the credits).
    /// </summary>
    public static IReadOnlyList<long> Points(long runtimeMs, int count) =>
        Enumerable.Range(0, count).Select(i => runtimeMs * (100 + (i * 750 / Math.Max(1, count - 1))) / 1000).ToList();
}
