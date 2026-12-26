using System.Text.RegularExpressions;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Unwanted;

/// <summary>Which audio and subtitle tracks an admin wants kept. An empty language list leaves that kind of track alone.</summary>
/// <param name="Audio">Audio languages to keep (any code: "eng", "en").</param>
/// <param name="Subtitles">Subtitle languages to keep.</param>
/// <param name="KeepOriginal">Audio in the title's original language is kept too, whatever it is.</param>
/// <param name="KeepCommentary">Commentary in a kept language is kept.</param>
/// <param name="KeepSdh">Subtitles for the hearing-impaired in a kept language are kept.</param>
public record TrackRules(IReadOnlyList<string> Audio, IReadOnlyList<string> Subtitles, bool KeepOriginal = true, bool KeepCommentary = true, bool KeepSdh = true)
{
    /// <summary>Gets the rules before anyone has set them: nothing would be removed.</summary>
    public static TrackRules None { get; } = new([], []);

    /// <summary>Whether these are the same rules as [other] (lists compared by what they hold).</summary>
    public bool Same(TrackRules other) =>
        Audio.ToHashSet().SetEquals(other.Audio) && Subtitles.ToHashSet().SetEquals(other.Subtitles)
        && KeepOriginal == other.KeepOriginal && KeepCommentary == other.KeepCommentary && KeepSdh == other.KeepSdh;
}

/// <summary>An audio or subtitle track inside a file.</summary>
/// <param name="Index">Its place in the file.</param>
/// <param name="Audio">Audio (else subtitles).</param>
/// <param name="Language">Its language as tagged; null when it isn't.</param>
/// <param name="Name">Its own name.</param>
/// <param name="Codec">Its format.</param>
/// <param name="Forced">Forced subtitles.</param>
/// <param name="Sdh">Subtitles for the hearing-impaired.</param>
/// <param name="Commentary">Commentary.</param>
/// <param name="Described">Audio describing the picture.</param>
/// <param name="Original">Tagged as the original language.</param>
/// <param name="Bytes">About how much of the file it takes; null when not known.</param>
public record FileTrack(int Index, bool Audio, string? Language, string? Name = null, string? Codec = null, bool Forced = false, bool Sdh = false, bool Commentary = false, bool Described = false, bool Original = false, long? Bytes = null);

/// <summary>What the rules say of one track.</summary>
/// <param name="Track">The track, its language as a three-letter code (null: not known).</param>
/// <param name="Remove">It would be removed.</param>
/// <param name="Why">
/// Why, for the apps to word. Kept: "language", "original", "unknown_language", "last_audio",
/// "only_subtitles", "not_asked", "unsure". Removed: "other_language", "commentary", "sdh".
/// </param>
public record TrackVerdict(FileTrack Track, bool Remove, string Why);

/// <summary>What the rules say of one file's tracks.</summary>
/// <param name="Tracks">Every audio and subtitle track, in the file's order.</param>
/// <param name="Unsure">Why nothing would be removed although the rules ask for it; null otherwise.</param>
public record TrackPlan(IReadOnlyList<TrackVerdict> Tracks, Said? Unsure);

/// <summary>
/// Decides which tracks the rules would remove. It errs towards keeping: a track whose language
/// isn't known stays, a file always keeps its main audio, and where audio would go while the file
/// or the title doesn't say enough to be sure, the whole file is left as it is. Pure.
/// </summary>
public static partial class TrackPlanner
{
    private static readonly HashSet<string> NoLanguage = ["und", "unk", "mis", "mul", "zxx", "xx", "qaa"];

    /// <summary>Codes for one language as people choose it (Norwegian's two written forms, Chinese's spoken ones, TMDB's "cn").</summary>
    private static readonly Dictionary<string, string> Together = new() { ["nob"] = "nor", ["nno"] = "nor", ["cn"] = "zho", ["yue"] = "zho", ["cmn"] = "zho", ["fil"] = "tgl" };

    /// <summary>A language code as the rules compare it ("en-US" → "eng"); null when it names no language.</summary>
    public static string? Language(string? code)
    {
        var c = TrackFixer.Language3(code);
        return c == null || NoLanguage.Contains(c) ? null : Together.GetValueOrDefault(c, c);
    }

    /// <summary>The rules with their languages as compared, each once.</summary>
    public static TrackRules Tidy(TrackRules rules)
    {
        static List<string> Codes(IReadOnlyList<string>? list) => (list ?? []).Select(Language).OfType<string>().Distinct().Take(50).ToList();
        return rules with { Audio = Codes(rules.Audio), Subtitles = Codes(rules.Subtitles) };
    }

    /// <summary>A track with what its name says added to its tags.</summary>
    public static FileTrack Named(FileTrack t)
    {
        var name = t.Name ?? string.Empty;
        return t with
        {
            Commentary = t.Commentary || CommentaryName().IsMatch(name),
            Described = t.Audio && (t.Described || DescribedName().IsMatch(name)),
            Forced = !t.Audio && (t.Forced || ForcedName().IsMatch(name)),
            Sdh = !t.Audio && (t.Sdh || SdhName().IsMatch(name)),
        };
    }

    /// <summary>What [rules] say of a file's [tracks], for a title originally in [original] (null: not known).</summary>
    public static TrackPlan Plan(TrackRules rules, string? original, IReadOnlyList<FileTrack> tracks)
    {
        rules = Tidy(rules);
        original = Language(original);
        var known = tracks.Select(t => Named(t) with { Language = Language(t.Language) }).ToList();
        var audio = KeepMainAudio(known.Where(t => t.Audio).Select(t => Audio(rules, original, t)).ToList());
        var subtitles = known.Where(t => !t.Audio).Select(t => Subtitle(rules, t, known)).ToList();

        // Audio in another language would go: only when it is certain that it isn't what the rules keep.
        Said? unsure = null;
        if (audio.Any(v => v is { Remove: true, Why: "other_language" }))
        {
            if (audio.Any(v => v.Track.Language == null))
            {
                unsure = Said.It("unwanted_audio_language_unknown", "An audio track does not say which language it is in.");
            }
            else if (rules.KeepOriginal && original == null && !audio.Any(v => v.Track.Original))
            {
                unsure = Said.It("unwanted_original_unknown", "The title's original language is not known.");
            }
        }

        var all = audio.Concat(subtitles).OrderBy(v => v.Track.Index);
        return new TrackPlan((unsure == null ? all : all.Select(v => v.Remove ? v with { Remove = false, Why = "unsure" } : v)).ToList(), unsure);
    }

    private static TrackVerdict Audio(TrackRules rules, string? original, FileTrack t)
    {
        if (rules.Audio.Count == 0)
        {
            return new(t, false, "not_asked");
        }

        if (t.Language == null)
        {
            return new(t, false, "unknown_language");
        }

        var isOriginal = rules.KeepOriginal && (t.Original || t.Language == original);
        if (!rules.Audio.Contains(t.Language) && !isOriginal)
        {
            return new(t, true, "other_language");
        }

        return t.Commentary && !rules.KeepCommentary
            ? new(t, true, "commentary")
            : new(t, false, rules.Audio.Contains(t.Language) ? "language" : "original");
    }

    /// <summary>A file is never left without its main audio: when none of it would stay, all of it does.</summary>
    private static List<TrackVerdict> KeepMainAudio(List<TrackVerdict> audio)
    {
        static bool Main(TrackVerdict v) => !v.Track.Commentary && !v.Track.Described;
        if (audio.Any(v => !v.Remove && Main(v)))
        {
            return audio;
        }

        var anyMain = audio.Any(Main);
        return audio.Select(v => v.Remove && (!anyMain || Main(v)) ? v with { Remove = false, Why = "last_audio" } : v).ToList();
    }

    private static TrackVerdict Subtitle(TrackRules rules, FileTrack t, IReadOnlyList<FileTrack> all)
    {
        if (rules.Subtitles.Count == 0)
        {
            return new(t, false, "not_asked");
        }

        if (t.Language == null)
        {
            return new(t, false, "unknown_language");
        }

        if (!rules.Subtitles.Contains(t.Language))
        {
            return new(t, true, "other_language");
        }

        if (t.Commentary && !rules.KeepCommentary)
        {
            return new(t, true, "commentary");
        }

        if (t.Sdh && !t.Forced && !rules.KeepSdh)
        {
            // Only where the same language has plain full subtitles to use instead.
            var plain = all.Any(o => !o.Audio && o.Language == t.Language && !o.Sdh && !o.Forced && !o.Commentary);
            return plain ? new(t, true, "sdh") : new(t, false, "only_subtitles");
        }

        return new(t, false, "language");
    }

    [GeneratedRegex(@"\b(commentary|commentaries|commentaire|kommentar|comentario)", RegexOptions.IgnoreCase)]
    private static partial Regex CommentaryName();

    [GeneratedRegex(@"\b(audio descri|descriptive|described|visually impaired)", RegexOptions.IgnoreCase)]
    private static partial Regex DescribedName();

    [GeneratedRegex(@"\bforced\b", RegexOptions.IgnoreCase)]
    private static partial Regex ForcedName();

    [GeneratedRegex(@"\b(SDH|CC|HOH|HI|hearing[ -]impaired|hard of hearing)\b")]
    private static partial Regex SdhName();
}
