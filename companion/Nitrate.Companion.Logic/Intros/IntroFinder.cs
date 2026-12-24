namespace Nitrate.Companion.Intros;

/// <summary>Where an episode's intro is, in milliseconds from its start.</summary>
/// <param name="StartMs">Where it starts, with any service's logo right before it.</param>
/// <param name="EndMs">Where it ends.</param>
/// <param name="LogoMs">How long the logos it starts with last, before the show's own music (0: none).</param>
public record Intro(long StartMs, long EndMs, long LogoMs = 0)
{
    /// <summary>Whether [other] is the same stretch, whatever is known of its logos.</summary>
    public bool SameTimes(Intro? other) => other != null && other.StartMs == StartMs && other.EndMs == EndMs;
}

/// <summary>
/// Finds each episode's intro from the opening minutes of a season's episodes: the longest
/// stretch of sound it shares with a neighbouring episode, with at least <see cref="MinMs"/> of
/// the show's own sound (silence and logos (<see cref="LogoFinder"/>) don't count) and at most
/// <see cref="MaxMs"/> long. Episodes are compared with the next and previous ones (and the one
/// after next when those find nothing), so one odd episode doesn't spoil the rest. Where most of
/// a season has none that long, a shorter one (<see cref="ShortMinMs"/>) that most of it shares is taken.
/// </summary>
public static class IntroFinder
{
    /// <summary>Which rules results were found by: seasons compared by older ones are compared again, from the fingerprints kept.</summary>
    public const int Rules = 1;

    /// <summary>Shorter shared stretches are logos or stings, not intros...</summary>
    public const long MinMs = 15_000;

    /// <summary>...unless most of the season shares them: then from this long.</summary>
    public const long ShortMinMs = 8_000;

    /// <summary>Longer ones are shared footage (a two-parter, a recap), not intros.</summary>
    public const long MaxMs = 150_000;

    /// <summary>A short stretch starting this soon in most episodes is more likely a logo no other show here has than an intro.</summary>
    private const long AtStartMs = 2_000;

    /// <summary>How many short stretches are tried for a season.</summary>
    private const int MaxTries = 8;

    /// <summary>
    /// How much of each episode to read: 30% of it, at least 3 minutes and at most 10 (and never
    /// past its end).
    /// </summary>
    public static long SearchMs(long runtimeMs) => Math.Min(runtimeMs, Math.Clamp((long)(runtimeMs * 0.3), 3 * 60_000, 10 * 60_000));

    /// <summary>Each episode's intro (null: none found), by its place in [prints], in episode order; [logos]: those known.</summary>
    public static IReadOnlyList<Intro?> Find(IReadOnlyList<uint[]> prints, IReadOnlyList<uint[]>? logos = null)
    {
        logos ??= Array.Empty<uint[]>();
        var found = new Intro?[prints.Count];
        var pairs = new Dictionary<(int, int), List<(int AStart, int AEnd, int BStart, int BEnd)>>();
        var brief = new List<(int Episode, int Start, int End)>();

        // What i shares with j, in i's own frames, longest first.
        IEnumerable<(int Start, int End)> Shared(int i, int j)
        {
            var key = (Math.Min(i, j), Math.Max(i, j));
            if (!pairs.TryGetValue(key, out var runs))
            {
                runs = AudioPrint.SharedRuns(prints[key.Item1], prints[key.Item2], Frames(ShortMinMs)).OrderByDescending(r => r.AEnd - r.AStart).ToList();
                pairs[key] = runs;
            }

            return runs.Select(r => i == key.Item1 ? (r.AStart, r.AEnd) : (r.BStart, r.BEnd));
        }

        for (var i = 0; i < prints.Count; i++)
        {
            Intro? best = null;
            foreach (var j in new[] { i + 1, i - 1, i + 2, i - 2 })
            {
                if (j < 0 || j >= prints.Count || (best != null && Math.Abs(j - i) > 1))
                {
                    continue;
                }

                var footage = new List<(int Start, int End)>();
                foreach (var (start, end) in Shared(i, j))
                {
                    if (Ms(end) - Ms(start) > MaxMs)
                    {
                        footage.Add((start, end));
                        continue;
                    }

                    // The next longest counts when the longest is no intro, but not another piece of the same footage.
                    if (footage.Any(f => start < f.End && end > f.Start))
                    {
                        continue;
                    }

                    var (logo, own) = Parts(prints[i][start..end], logos);
                    if (own < MinMs)
                    {
                        if (own >= ShortMinMs)
                        {
                            brief.Add((i, start + logo, end));
                        }

                        continue;
                    }

                    if (best == null || Ms(end) - Ms(start) > best.EndMs - best.StartMs)
                    {
                        best = new Intro(Ms(start), Ms(end), Ms(start + logo) - Ms(start));
                    }

                    break;
                }
            }

            found[i] = best;
        }

        FindShort(prints, logos, brief, found);
        return found;
    }

    /// <summary>
    /// Fills in [found] with a stretch of 8 to 15 s where most of the season has no longer intro but
    /// more than half of its episodes (at least three) have this one.
    /// </summary>
    private static void FindShort(IReadOnlyList<uint[]> prints, IReadOnlyList<uint[]> logos, List<(int Episode, int Start, int End)> candidates, Intro?[] found)
    {
        if (prints.Count < 3 || found.Count(f => f != null) * 2 >= prints.Count)
        {
            return;
        }

        var tried = new List<(int Start, int End)?[]>();
        foreach (var c in candidates.OrderByDescending(c => c.End - c.Start).ThenBy(c => c.Start))
        {
            if (tried.Any(t => t[c.Episode] is { } p && c.Start < p.End && c.End > p.Start))
            {
                continue;
            }

            if (tried.Count == MaxTries)
            {
                return;
            }

            var piece = prints[c.Episode][c.Start..c.End];
            var places = prints
                .Select((p, k) => k == c.Episode
                    ? (c.Start, c.End)
                    : AudioPrint.LongestShared(p, piece, Math.Max(Frames(ShortMinMs * 3 / 4), piece.Length * 2 / 3)) is { } m ? (m.AStart, m.AEnd) : ((int Start, int End)?)null)
                .ToArray();
            tried.Add(places);
            var with = places.Count(p => p != null);
            // From the very start in most: a logo's place rather than a theme's.
            var atStart = places.Count(p => p is { } x && Ms(x.Start) < AtStartMs);
            if (with < 3 || with * 2 <= prints.Count || atStart * 2 > with)
            {
                continue;
            }

            for (var k = 0; k < prints.Count; k++)
            {
                if (found[k] == null && places[k] is { } at)
                {
                    var from = LogoFinder.StartBefore(prints[k], at.Start, logos);
                    // The piece may itself start within the logo: how long that lasts is asked of the whole.
                    var own = from + LogoFinder.Front(prints[k][from..at.End], logos);
                    found[k] = new Intro(Ms(from), Ms(at.End), Ms(own) - Ms(from));
                }
            }

            return;
        }
    }

    /// <summary>
    /// What a shared [stretch] is made of: how many frames the logos it starts with take, and how
    /// many milliseconds of the show's own sound follow (silence matches any silence, so it isn't counted).
    /// </summary>
    public static (int LogoFrames, long OwnMs) Parts(uint[] stretch, IReadOnlyList<uint[]> logos)
    {
        var logo = LogoFinder.Front(stretch, logos);
        return (logo, Ms(stretch.Skip(logo).Count(f => f != 0)));
    }

    private static long Ms(int frames) => (long)(frames * AudioPrint.FrameMs);

    private static int Frames(long ms) => (int)(ms / AudioPrint.FrameMs);

    /// <summary>
    /// The longest stretch of sound [print] shares with any of [neighbours], however short (from 2 s):
    /// why an episode has no intro (too short a match, or none in what was read); null when none.
    /// </summary>
    public static (long StartMs, long LengthMs)? Closest(uint[] print, IEnumerable<uint[]> neighbours)
    {
        var minFrames = (int)(2_000 / AudioPrint.FrameMs);
        (long, long)? best = null;
        foreach (var other in neighbours)
        {
            if (AudioPrint.LongestShared(print, other, minFrames) is not { } m)
            {
                continue;
            }

            var length = (long)((m.AEnd - m.AStart) * AudioPrint.FrameMs);
            if (best is not { } b || length > b.Item2)
            {
                best = ((long)(m.AStart * AudioPrint.FrameMs), length);
            }
        }

        return best;
    }
}
