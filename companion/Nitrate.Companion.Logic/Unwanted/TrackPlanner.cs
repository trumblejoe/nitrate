using System.Globalization;
using System.Text.RegularExpressions;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Unwanted;

/// <summary>Which audio and subtitle tracks an admin wants kept. An empty language list leaves that kind of track alone.</summary>
/// <param name="Audio">Audio languages to keep (any code: "eng", "en").</param>
/// <param name="Subtitles">Subtitle languages to keep.</param>
/// <param name="KeepCommentary">Commentary in a kept language is kept.</param>
/// <param name="KeepSdh">Subtitles for the hearing-impaired in a kept language are kept.</param>
public record TrackRules(IReadOnlyList<string> Audio, IReadOnlyList<string> Subtitles, bool KeepCommentary = true, bool KeepSdh = true)
{
    /// <summary>Gets the rules before anyone has set them: nothing would be removed.</summary>
    public static TrackRules None { get; } = new([], []);

    /// <summary>Whether these are the same rules as [other] (lists compared by what they hold).</summary>
    public bool Same(TrackRules other) =>
        Audio.ToHashSet().SetEquals(other.Audio) && Subtitles.ToHashSet().SetEquals(other.Subtitles)
        && KeepCommentary == other.KeepCommentary && KeepSdh == other.KeepSdh;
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
/// <param name="Assumed">The file doesn't say its language: <paramref name="Language"/> is only what the format says that means.</param>
public record FileTrack(int Index, bool Audio, string? Language, string? Name = null, string? Codec = null, bool Forced = false, bool Sdh = false, bool Commentary = false, bool Described = false, bool Original = false, long? Bytes = null, bool Assumed = false);

/// <summary>What the rules say of one track.</summary>
/// <param name="Track">The track, its language as a three-letter code (null: not known).</param>
/// <param name="Remove">It would be removed.</param>
/// <param name="Why">
/// Why, for the apps to word. Kept: "language", "server", "original", "unknown_language", "unrecognized" (a code for no language known here, such as an invented one's), "last_audio",
/// "last_subtitles", "only_subtitles", "not_asked", "unsure". Removed: "other_language", "commentary", "sdh".
/// </param>
public record TrackVerdict(FileTrack Track, bool Remove, string Why);

/// <summary>What the rules say of one file's tracks.</summary>
/// <param name="Tracks">Every audio and subtitle track, in the file's order.</param>
/// <param name="Unsure">Why nothing would be removed although the rules ask for it; null otherwise.</param>
public record TrackPlan(IReadOnlyList<TrackVerdict> Tracks, Said? Unsure);

/// <summary>
/// Decides which tracks the rules would remove. Beneath the rules is a floor no setting can lower:
/// audio and subtitles in the server's languages and in the title's original language are never
/// removed for their language, and when either isn't known nothing is. It errs towards keeping: a
/// track whose language isn't known stays, a file always keeps its main audio and never loses all
/// its subtitles, and where the file or the title doesn't say enough to be sure, the whole file is
/// left as it is. Pure.
/// </summary>
public static partial class TrackPlanner
{
    private static readonly HashSet<string> NoLanguage = ["und", "unk", "mul", "zxx", "xx"];

    /// <summary>Codes for one language as people choose it (Norwegian's two written forms, Chinese's spoken ones, TMDB's "cn").</summary>
    private static readonly Dictionary<string, string> Together = new()
    {
        ["nob"] = "nor", ["nno"] = "nor", ["cn"] = "zho", ["yue"] = "zho", ["cmn"] = "zho", ["fil"] = "tgl",
        // Files' older codes for the same language.
        ["alb"] = "sqi", ["arm"] = "hye", ["baq"] = "eus", ["bur"] = "mya", ["geo"] = "kat", ["mac"] = "mkd", ["mao"] = "mri", ["tib"] = "bod", ["scr"] = "hrv", ["scc"] = "srp",
    };

    /// <summary>Codes metadata and files use for one another, so a title "in" one may be tagged with the next: together when deciding what is kept.</summary>
    private static readonly Dictionary<string, string> Families = new[]
    {
        "hbs srp hrv bos cnr", "ron mol", "msa ind zsm", "fas pes prs", "ara arb arz ary arq apc ajp afb acm aeb", "zho nan wuu hak", "est ekk", "lav lvs", "swa swh", "sqi als aln", "aze azj azb", "mon khk", "uzb uzn", "yid ydd", "ori ory", "nep npi", "ell grc", "sme smi smj sma",
    }.SelectMany(f => f.Split(' ').Select(c => (Code: c, First: f[..3]))).ToDictionary(p => p.Code, p => p.First);

    /// <summary>A language code as the rules compare it ("en-US" → "eng"); null when it names no language, or none that is recognised.</summary>
    public static string? Language(string? code)
    {
        var raw = code?.Trim().ToLowerInvariant().Split('-', '_')[0] ?? string.Empty;
        var c = Together.GetValueOrDefault(raw) ?? TrackFixer.Language3(raw);
        // .NET answers "" for a two-letter code it doesn't know: that is not a language found.
        return c is not { Length: 3 } || NoLanguage.Contains(c) ? null
            : Together.GetValueOrDefault(c, c) is var known && Recognized.Contains(known) ? known : null;
    }

    /// <summary>
    /// The languages a track may go for being in. Any other code (Klingon's, Elvish's, "art", the
    /// private ones, a typing mistake) may stand for a film's invented language: its track stays.
    /// </summary>
    private static readonly HashSet<string> Recognized = CultureInfo.GetCultures(CultureTypes.NeutralCultures).Select(c => c.ThreeLetterISOLanguageName)
        .Concat(Together.Values).Concat(Families.Keys).ToHashSet();

    private static string Family(string language) => Families.GetValueOrDefault(language, language);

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

    /// <summary>
    /// What [rules] say of a file's [tracks], for a title originally in [original] (null: not known)
    /// on a server whose languages are [server]. Those two are kept whatever the rules say.
    /// </summary>
    public static TrackPlan Plan(TrackRules rules, IReadOnlyList<string?> server, string? original, IReadOnlyList<FileTrack> tracks)
    {
        rules = Tidy(rules);
        original = Language(original);
        var always = server.Select(Language).OfType<string>().ToHashSet();
        // An assumed language can keep a track, never remove it.
        var known = tracks.Select(t => Named(t) with { Language = Language(t.Language) })
            .Select(t => t.Assumed && KeptFor(t.Audio ? rules.Audio : rules.Subtitles, always, original, t) == null ? t with { Language = null } : t).ToList();
        var audio = KeepMainAudio(known.Where(t => t.Audio).Select(t => Audio(rules, always, original, t)).ToList());
        var subtitles = KeepSomeSubtitles(known.Where(t => !t.Audio).Select(t => Subtitle(rules, always, original, t, known)).ToList());

        // A track would go for its language: only when it is certain that it isn't one always kept.
        static bool ForLanguage(TrackVerdict v) => v is { Remove: true, Why: "other_language" };
        Said? unsure = null;
        if (audio.Concat(subtitles).Any(ForLanguage))
        {
            if (always.Count == 0)
            {
                unsure = Said.It("unwanted_no_server_language", "The server's preferred metadata language is not set. Set it in Jellyfin's Dashboard first.");
            }
            else if (original == null)
            {
                unsure = Said.It("unwanted_original_unknown", "The title's original language is not known.");
            }
            else if (audio.Any(ForLanguage) && audio.Any(v => v.Track.Language == null))
            {
                unsure = Said.It("unwanted_audio_language_unknown", "The language of an audio track is not known.");
            }
        }

        // A code that isn't recognised is shown as it is written.
        var written = tracks.Where(t => !t.Assumed && !string.IsNullOrWhiteSpace(t.Language) && !NoLanguage.Contains(t.Language.Trim().ToLowerInvariant())).ToDictionary(t => t.Index, t => t.Language);
        var all = audio.Concat(subtitles).OrderBy(v => v.Track.Index)
            .Select(v => v.Track.Language == null && written.TryGetValue(v.Track.Index, out var code) ? v with { Track = v.Track with { Language = code }, Why = v.Why == "unknown_language" ? "unrecognized" : v.Why } : v);
        return new TrackPlan((unsure == null ? all : all.Select(v => v.Remove ? v with { Remove = false, Why = "unsure" } : v)).ToList(), unsure);
    }

    /// <summary>Why a track's language is kept: chosen, or the floor's ("server", "original"); null when it isn't.</summary>
    private static string? KeptFor(IReadOnlyList<string> chosen, HashSet<string> always, string? original, FileTrack t) =>
        t.Language is not { } language ? null
        : chosen.Contains(language) ? "language"
        : always.Any(a => Family(a) == Family(language)) ? "server"
        : t.Original || (original != null && Family(original) == Family(language)) ? "original"
        : chosen.Any(c => Family(c) == Family(language)) ? "language"
        : null;

    private static TrackVerdict Audio(TrackRules rules, HashSet<string> always, string? original, FileTrack t)
    {
        if (rules.Audio.Count == 0)
        {
            return new(t, false, "not_asked");
        }

        if (t.Language == null)
        {
            return new(t, false, "unknown_language");
        }

        return KeptFor(rules.Audio, always, original, t) is not { } kept ? new(t, true, "other_language")
            : t.Commentary && !rules.KeepCommentary ? new(t, true, "commentary")
            : new(t, false, kept);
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

    /// <summary>A file with subtitles is never left with none: when none would stay, all of them do.</summary>
    private static List<TrackVerdict> KeepSomeSubtitles(List<TrackVerdict> subtitles) =>
        subtitles.Any(v => !v.Remove) ? subtitles : subtitles.Select(v => v with { Remove = false, Why = "last_subtitles" }).ToList();

    private static TrackVerdict Subtitle(TrackRules rules, HashSet<string> always, string? original, FileTrack t, IReadOnlyList<FileTrack> all)
    {
        if (rules.Subtitles.Count == 0)
        {
            return new(t, false, "not_asked");
        }

        if (t.Language == null)
        {
            return new(t, false, "unknown_language");
        }

        if (KeptFor(rules.Subtitles, always, original, t) is not { } kept)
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
            var plain = all.Any(o => !o.Audio && o.Language == t.Language && !o.Assumed && !o.Sdh && !o.Forced && !o.Commentary);
            return plain ? new(t, true, "sdh") : new(t, false, "only_subtitles");
        }

        return new(t, false, kept);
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
