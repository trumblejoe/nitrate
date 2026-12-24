using System.Numerics;

namespace Nitrate.Companion.Intros;

/// <summary>
/// Tells a service's or studio's logo (its short sound before a show) from the show's own intro:
/// a theme is one show's, a logo is heard in several. No list of services is kept: a short stretch
/// of sound that openings of different shows share is a logo (<see cref="Shared"/>), and where one
/// starts a stretch the season shares, <see cref="Front"/> says how long it lasts.
/// </summary>
public static class LogoFinder
{
    /// <summary>A sound shared by different shows is a logo from this long...</summary>
    public const long MinMs = 2_500;

    /// <summary>...to this long (longer: a theme they share, a spin-off's or the same show listed twice).</summary>
    public const long MaxMs = 15_000;

    /// <summary>How much of an opening, and of a stretch a season shares, is compared with other shows'.</summary>
    public const long HeadMs = 20_000;

    /// <summary>How far into a shared stretch logos are looked for (several may follow one another).</summary>
    public const long FrontMs = 30_000;

    /// <summary>A known logo is recognised from this much of it.</summary>
    private const long HeardMs = 1_900;

    /// <summary>A logo starts this soon in a shared stretch, and the next one this soon after it (silence apart).</summary>
    private const long GapMs = 2_000;

    /// <summary>One recording encoded twice, the frames up to half a step apart, differs in 1 to 9 of 32 bits on average; unrelated sound in 16.</summary>
    private const double MaxMeanErrors = 10;

    private static int Frames(long ms) => (int)(ms / AudioPrint.FrameMs);

    /// <summary>
    /// Whether two shows may share a theme, so what they share proves nothing: the same name, one
    /// name starting with the other ("Show" and "Show Z"), or the same name before a colon.
    /// </summary>
    public static bool SameFamily(string a, string b)
    {
        static string Main(string name) => name.Split(':')[0].Trim();
        static bool Starts(string longer, string shorter) =>
            shorter.Length > 0 && longer.StartsWith(shorter, StringComparison.OrdinalIgnoreCase) && (longer.Length == shorter.Length || !char.IsLetterOrDigit(longer[shorter.Length]));
        var (x, y) = (Main(a), Main(b));
        return Starts(x, y) || Starts(y, x);
    }

    /// <summary>The logos two different shows' heads ([a], [b]: at most <see cref="HeadMs"/> of sound) share, as pieces of [a].</summary>
    public static List<uint[]> Shared(uint[] a, uint[] b)
    {
        var logos = new List<uint[]>();
        // One running into the end of what was compared may be the start of a longer theme they share.
        var margin = AudioPrint.MaxGap;
        foreach (var run in AudioPrint.SharedRuns(a, b, Frames(MinMs)))
        {
            var length = run.AEnd - run.AStart;
            if (length > Frames(MaxMs) || run.AEnd > a.Length - margin || run.BEnd > b.Length - margin || !Same(a, b, run))
            {
                continue;
            }

            var piece = a[run.AStart..run.AEnd];
            if (piece.Count(f => f != 0) >= Frames(MinMs))
            {
                logos.Add(piece);
            }
        }

        return logos;
    }

    /// <summary>Which of [region]'s frames are one of [logos].</summary>
    public static bool[] Covered(uint[] region, IReadOnlyList<uint[]> logos)
    {
        var covered = new bool[region.Length];
        foreach (var logo in logos)
        {
            foreach (var run in AudioPrint.SharedRuns(region, logo, Frames(HeardMs)))
            {
                if (Same(region, logo, run))
                {
                    Array.Fill(covered, true, run.AStart, run.AEnd - run.AStart);
                }
            }
        }

        return covered;
    }

    /// <summary>How many of [stretch]'s first frames are logos (and the silence after them); 0 when it starts with none.</summary>
    public static int Front(uint[] stretch, IReadOnlyList<uint[]> logos)
    {
        if (logos.Count == 0)
        {
            return 0;
        }

        var region = stretch[..Math.Min(stretch.Length, Frames(FrontMs))];
        var covered = Covered(region, logos);
        var (end, gap) = (0, 0);
        for (var k = 0; k < region.Length && gap <= Frames(GapMs); k++)
        {
            if (covered[k])
            {
                (end, gap) = (k + 1, 0);
            }
            else if (region[k] != 0)
            {
                gap++;
            }
        }

        while (end > 0 && end < stretch.Length && stretch[end] == 0)
        {
            end++;
        }

        return end;
    }

    /// <summary>Where the logos right before frame [at] of [print] start; [at] itself when there are none.</summary>
    public static int StartBefore(uint[] print, int at, IReadOnlyList<uint[]> logos)
    {
        if (logos.Count == 0)
        {
            return at;
        }

        var from = Math.Max(0, at - Frames(FrontMs));
        var covered = Covered(print[from..at], logos);
        var (start, gap) = (at, 0);
        for (var k = covered.Length - 1; k >= 0 && gap <= Frames(GapMs); k--)
        {
            if (covered[k])
            {
                (start, gap) = (from + k, 0);
            }
            else if (print[from + k] != 0)
            {
                gap++;
            }
        }

        return start;
    }

    private static bool Same(uint[] a, uint[] b, (int AStart, int AEnd, int BStart, int BEnd) run)
    {
        long errors = 0;
        for (var k = 0; k < run.AEnd - run.AStart; k++)
        {
            errors += BitOperations.PopCount(a[run.AStart + k] ^ b[run.BStart + k]);
        }

        return errors <= MaxMeanErrors * (run.AEnd - run.AStart);
    }
}
