using System.Text.RegularExpressions;
using Nitrate.Companion.Lines;

namespace Nitrate.Companion.Stills;

/// <summary>A stretch of a title marked on the server (<c>Intro</c>, <c>Outro</c>, <c>Recap</c>…).</summary>
/// <param name="Type">Jellyfin's name for it.</param>
/// <param name="StartMs">Where it starts.</param>
/// <param name="EndMs">Where it ends.</param>
public record StillSegment(string Type, long StartMs, long EndMs);

/// <summary>
/// Which pictures of a title are kept for Catch up. The same choice the apps make for themselves when
/// none are kept (core <c>recap/CatchUp</c>: <c>endOf</c>, <c>moments</c>, <c>line</c>, <c>worth</c>); change both together.
/// </summary>
public static partial class StillMoments
{
    /// <summary>How many pictures a title gets.</summary>
    public const int Count = 20;

    /// <summary>A title left sooner than this gets none.</summary>
    public const long PartWatchedMs = 5 * 60_000;

    private const long CreditsGuessMs = 60_000;

    /// <summary>Where the pictures end: before the credits and any look ahead, and never past [untilMs], where it was left (null: watched to its end).</summary>
    public static long End(long runtimeMs, long? untilMs, IReadOnlyCollection<StillSegment> segments)
    {
        var marked = segments.Where(s => s.Type is "Outro" or "Preview" && s.StartMs > runtimeMs / 2).Select(s => (long?)s.StartMs).Min() ?? runtimeMs - CreditsGuessMs;
        return Math.Clamp(Math.Min(marked, untilMs ?? long.MaxValue), 0, runtimeMs);
    }

    /// <summary>The moments up to [endMs]: evenly spread, each at the best line said around there, the last at the last line; openings, recaps and adverts left out.</summary>
    public static IReadOnlyList<long> Pick(long endMs, IReadOnlyCollection<StillSegment> segments, IReadOnlyList<LineCue> cues)
    {
        if (endMs < Count * 1000L)
        {
            return Array.Empty<long>();
        }

        var skipped = segments.Where(s => s.Type is not ("Outro" or "Unknown")).ToList();
        bool Out(long ms) => skipped.Any(s => ms >= s.StartMs && ms < s.EndMs);
        var lines = cues.Select(c => (At: c.StartMs, Text: Line(c.Text))).Where(l => l.Text != null && l.At < endMs && !Out(l.At)).ToList();
        var slot = endMs / Count;
        var picked = new List<long>();
        for (var i = 0; i < Count; i++)
        {
            var from = i * slot;
            var here = lines.Where(l => l.At >= from && l.At < from + slot).ToList();
            if (here.Count > 0)
            {
                picked.Add(i == Count - 1 ? here[^1].At : here.MaxBy(l => Worth(l.Text!)).At);
            }
            else if (!Out(from + (slot / 2)))
            {
                picked.Add(from + (slot / 2));
            }
        }

        return picked;
    }

    /// <summary>A subtitle line as something said, or null for songs, sounds, signs, scraps and two people at once.</summary>
    public static string? Line(string text)
    {
        var one = Spaces().Replace(text, " ").Trim();
        if (one.IndexOfAny("♪♫[]()#".ToCharArray()) >= 0 || Dashes().Count(one) > 1)
        {
            return null;
        }

        var said = Speaker().Replace(LeadingDash().Replace(one, string.Empty), string.Empty).Trim();
        var letters = said.Where(char.IsLetter).ToList();
        var capitals = letters.Count > 6 && letters.Any(char.IsUpper) && !letters.Any(char.IsLower);
        return letters.Count < 4 || said.Length > 110 || capitals ? null : said;
    }

    private static int Worth(string line)
    {
        var whole = ".!?。！？…\"”".Contains(line[^1], StringComparison.Ordinal) ? 40 : 0;
        var begins = char.IsLower(line[0]) || line.StartsWith("...", StringComparison.Ordinal) || line[0] == '…' ? -30 : 0;
        return whole + begins - Math.Abs(line.Length - 45);
    }

    [GeneratedRegex(@"\s+")]
    private static partial Regex Spaces();

    [GeneratedRegex(@"(^|\s)[-–—]\s?(?=\S)")]
    private static partial Regex Dashes();

    [GeneratedRegex(@"^[-–—]\s?")]
    private static partial Regex LeadingDash();

    [GeneratedRegex(@"^\p{Lu}[\p{Lu}\d .'’-]*:\s*")]
    private static partial Regex Speaker();
}
