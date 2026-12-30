using System.Globalization;
using System.Numerics;
using System.Text;

namespace Raven.Companion.Search;

/// <summary>
/// A name as close matches compare it: small letters without accents, apostrophes or marks, "&amp;" as "and" and
/// Roman numerals as numbers ("Rocky II" is "rocky 2"), so only the spelling is left to differ.
/// </summary>
public sealed class CloseName
{
    private static readonly Dictionary<string, string> Numerals = new(StringComparer.Ordinal)
    {
        ["ii"] = "2", ["iii"] = "3", ["iv"] = "4", ["vi"] = "6", ["vii"] = "7", ["viii"] = "8", ["ix"] = "9",
    };

    private CloseName(string[] words)
    {
        Words = words;
        Joined = string.Concat(words);
        Starts = new int[words.Length];
        for (int i = 0, at = 0; i < words.Length; at += words[i].Length, i++)
        {
            Starts[i] = at;
        }

        Initials = string.Concat(words.Select(w => w[0]));
        Letters = CloseMatch.LettersOf(Joined);
    }

    /// <summary>Gets its words.</summary>
    public string[] Words { get; }

    /// <summary>Gets its words run together.</summary>
    public string Joined { get; }

    /// <summary>Gets where each word starts in <see cref="Joined"/>.</summary>
    public int[] Starts { get; }

    /// <summary>Gets the first letter of each word.</summary>
    public string Initials { get; }

    /// <summary>Gets which letters and digits it has at all, a bit for each.</summary>
    public ulong Letters { get; }

    /// <summary>The name to compare, or null when nothing of it can be (only marks).</summary>
    public static CloseName? Of(string? name)
    {
        var text = new StringBuilder();
        foreach (var c in (name ?? string.Empty).Normalize(NormalizationForm.FormD))
        {
            if (CharUnicodeInfo.GetUnicodeCategory(c) == UnicodeCategory.NonSpacingMark || c is '\'' or '’' or '‘' or '`')
            {
                continue;
            }

            _ = char.ToLowerInvariant(c) switch
            {
                'ß' => text.Append("ss"),
                'æ' => text.Append("ae"),
                'œ' => text.Append("oe"),
                'ø' => text.Append('o'),
                'đ' or 'ð' => text.Append('d'),
                'ł' => text.Append('l'),
                '&' => text.Append(" and "),
                var l when char.IsLetterOrDigit(l) => text.Append(l),
                _ => text.Append(' '),
            };
        }

        var words = text.ToString().Split(' ', StringSplitOptions.RemoveEmptyEntries);
        for (var i = 1; i < words.Length; i++)
        {
            words[i] = Numerals.GetValueOrDefault(words[i], words[i]);
        }

        return words.Length == 0 ? null : new CloseName(words);
    }
}

/// <summary>
/// How close what someone typed is to a name, for search's close matches (feature `closematches`): letters swapped,
/// missing, doubled or wrong, words joined or split ("spiderman", "Spider-Man"), words in any order, and a name's
/// initials ("lotr"). The last word may still be being typed.
/// </summary>
public static class CloseMatch
{
    /// <summary>The fewest letters worth guessing from.</summary>
    public const int FewestLetters = 3;

    /// <summary>The most mistakes in all, however long what's typed is.</summary>
    private const int MostMistakes = 3;

    /// <summary>Longer than any name anyone types; the rest is left out.</summary>
    private const int LongestQuery = 60;

    private static readonly HashSet<string> Small = new(StringComparer.Ordinal) { "a", "an", "the", "of", "and", "in", "on", "to" };

    /// <summary>What's typed, ready to compare; null when there's too little to go by.</summary>
    public static CloseName? Query(string? typed)
    {
        var text = (typed ?? string.Empty).Trim();
        var name = CloseName.Of(text.Length > LongestQuery ? text[..LongestQuery] : text);
        return name is null || name.Joined.Length < FewestLetters ? null : name;
    }

    /// <summary>
    /// From just above 0 to 1 (the name itself), or 0 when it isn't close. <paramref name="initials"/>: whether the
    /// name's initials count (titles, not people).
    /// </summary>
    public static double Score(CloseName query, CloseName name, bool initials)
    {
        var fromInitials = initials ? Initials(query, name) : 0;

        // Each mistake can bring in one letter the name doesn't have at all: most names are put aside by this alone.
        if (BitOperations.PopCount(query.Letters & ~name.Letters) > MostMistakes)
        {
            return fromInitials;
        }

        var run = Run(query.Joined, name);
        var words = run > 0.95 ? 0 : ByWords(query, name);
        var best = Math.Max(run, words);
        if (best > 0)
        {
            // Of names as close, the one with least left over comes first.
            best -= 0.08 * (1 - ((double)Math.Min(query.Joined.Length, name.Joined.Length) / Math.Max(query.Joined.Length, name.Joined.Length)));
        }

        return Math.Max(best, fromInitials);
    }

    /// <summary>A bit for each letter and digit in <paramref name="text"/>; other alphabets share the last.</summary>
    internal static ulong LettersOf(string text)
    {
        var bits = 0UL;
        foreach (var c in text)
        {
            bits |= 1UL << (c is >= 'a' and <= 'z' ? c - 'a' : c is >= '0' and <= '9' ? 26 + c - '0' : 36);
        }

        return bits;
    }

    /// <summary>
    /// Mistakes between <paramref name="a"/> and <paramref name="b"/> (a letter wrong, missing, extra, or two swapped),
    /// or with <paramref name="start"/> the beginning of <paramref name="b"/> closest to it; more than <paramref name="most"/> is <paramref name="most"/> + 1.
    /// </summary>
    public static int Mistakes(ReadOnlySpan<char> a, ReadOnlySpan<char> b, int most, bool start)
    {
        if (start && b.Length > a.Length + most)
        {
            b = b[..(a.Length + most)];
        }

        if (a.Length - b.Length > most || (!start && b.Length - a.Length > most))
        {
            return most + 1;
        }

        var width = b.Length + 1;
        Span<int> rows = stackalloc int[width * 3];
        Span<int> two = rows[..width], one = rows.Slice(width, width), now = rows.Slice(width * 2, width);
        for (var j = 0; j < width; j++)
        {
            one[j] = j;
        }

        for (var i = 1; i <= a.Length; i++)
        {
            now[0] = i;
            var least = i;
            for (var j = 1; j < width; j++)
            {
                var d = Math.Min(Math.Min(one[j] + 1, now[j - 1] + 1), one[j - 1] + (a[i - 1] == b[j - 1] ? 0 : 1));
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1])
                {
                    d = Math.Min(d, two[j - 2] + 1);
                }

                now[j] = d;
                least = Math.Min(least, d);
            }

            if (least > most)
            {
                return most + 1;
            }

            var spare = two;
            two = one;
            one = now;
            now = spare;
        }

        var found = one[b.Length];
        if (start)
        {
            foreach (var d in one)
            {
                found = Math.Min(found, d);
            }
        }

        return Math.Min(found, most + 1);
    }

    /// <summary>The mistakes a word of this length may have: none in a short one, where another word is a letter away.</summary>
    private static int Allowed(int length) => length switch { < 4 => 0, < 7 => 1, < 10 => 2, _ => MostMistakes };

    /// <summary>In a short word the first letter is right, or swapped with the second: else "rave" is close to "have" and "gave".</summary>
    private static bool Begins(ReadOnlySpan<char> a, ReadOnlySpan<char> b) =>
        a.Length > 6 || a[0] == b[0] || (a.Length > 1 && b.Length > 1 && a[0] == b[1] && a[1] == b[0]);

    /// <summary>All of it as one run of letters, from the start of one of the name's words: spaces and hyphens don't matter.</summary>
    private static double Run(string typed, CloseName name)
    {
        var most = Allowed(typed.Length);
        var best = 0.0;
        foreach (var at in name.Starts)
        {
            var rest = name.Joined.AsSpan(at);
            if (!Begins(typed, rest))
            {
                continue;
            }

            var wrong = Mistakes(typed, rest, most, start: true);
            if (wrong <= most)
            {
                best = Math.Max(best, (at == 0 ? 1 : 0.96) - ((double)wrong / typed.Length));
            }
        }

        return best;
    }

    /// <summary>Word by word, in any order: every word typed is one of the name's, bar the small ones, and the last may be only begun.</summary>
    private static double ByWords(CloseName query, CloseName name)
    {
        if (query.Words.Length < 2)
        {
            return 0;
        }

        var used = new bool[name.Words.Length];
        var wrong = 0;
        var matched = 0;
        for (var q = 0; q < query.Words.Length; q++)
        {
            var word = query.Words[q];
            var last = q == query.Words.Length - 1;
            var most = Allowed(word.Length);
            var (at, least) = (-1, most + 1);
            for (var n = 0; n < name.Words.Length && least > 0; n++)
            {
                if (used[n] || !Begins(word, name.Words[n]))
                {
                    continue;
                }

                var d = Mistakes(word, name.Words[n], most, start: last);
                if (d < least)
                {
                    (at, least) = (n, d);
                }
            }

            if (at < 0)
            {
                if (Small.Contains(word))
                {
                    continue;
                }

                return 0;
            }

            used[at] = true;
            wrong += least;
            matched += Small.Contains(word) ? 0 : 1;
        }

        return matched == 0 || wrong > MostMistakes ? 0 : 0.94 - ((double)wrong / query.Joined.Length);
    }

    /// <summary>"lotr": the first letters of a name of three words or more, with or without the "The" it starts with; four letters may be the beginning of them.</summary>
    private static double Initials(CloseName query, CloseName name)
    {
        if (query.Words.Length != 1 || name.Words.Length < 3)
        {
            return 0;
        }

        var best = 0.0;
        for (var skip = 0; skip <= (name.Words[0] is "the" or "a" or "an" ? 1 : 0); skip++)
        {
            var letters = name.Initials.AsSpan(skip);
            if (letters.StartsWith(query.Joined, StringComparison.Ordinal) && (query.Joined.Length > 3 || letters.Length == query.Joined.Length))
            {
                best = Math.Max(best, letters.Length == query.Joined.Length ? 0.9 : 0.85);
            }
        }

        return best;
    }
}
