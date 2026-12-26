using System.Globalization;
using System.Text.RegularExpressions;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Unwanted;

/// <summary>Which audio and subtitle tracks an admin wants kept, besides those always kept (the server's language and each title's original).</summary>
/// <param name="Audio">Audio languages to keep (any code: "eng", "en").</param>
/// <param name="Subtitles">Subtitle languages to keep.</param>
/// <param name="KeepCommentary">Commentary in a kept language is kept.</param>
/// <param name="KeepSdh">Subtitles for the hearing-impaired in a kept language are kept.</param>
/// <param name="AllAudio">No audio goes for its language.</param>
/// <param name="AllSubtitles">No subtitles go for their language.</param>
public record TrackRules(IReadOnlyList<string> Audio, IReadOnlyList<string> Subtitles, bool KeepCommentary = true, bool KeepSdh = true, bool AllAudio = false, bool AllSubtitles = false)
{
    /// <summary>
    /// Gets what is shown before anyone has chosen: only the languages always kept. For looking
    /// only: nothing may be removed by rules nobody saved (<see cref="UnwantedTracks.Saved"/>).
    /// </summary>
    public static TrackRules Unset { get; } = new([], []);

    /// <summary>Whether these are the same rules as [other] (lists compared by what they hold).</summary>
    public bool Same(TrackRules other) =>
        Audio.ToHashSet().SetEquals(other.Audio) && Subtitles.ToHashSet().SetEquals(other.Subtitles)
        && KeepCommentary == other.KeepCommentary && KeepSdh == other.KeepSdh
        && AllAudio == other.AllAudio && AllSubtitles == other.AllSubtitles;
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
/// <param name="Full">Subtitles read as carrying the whole dialogue (false: only some lines; null: not read yet).</param>
/// <param name="SdhLikely">Picture subtitles with clearly more lines than others in the same language: probably for the hearing-impaired, which their words can't confirm.</param>
/// <param name="Assumed">The file doesn't say its language: <paramref name="Language"/> is only what the format says that means.</param>
/// <param name="Implied">Assumed, in a file that writes other languages and never English: its maker left English out because the format takes it as read (mkvmerge does), so it can be relied on.</param>
public record FileTrack(int Index, bool Audio, string? Language, string? Name = null, string? Codec = null, bool Forced = false, bool Sdh = false, bool Commentary = false, bool Described = false, bool Original = false, long? Bytes = null, bool Assumed = false, bool? Full = null, bool SdhLikely = false, bool Implied = false);

/// <summary>What the rules say of one track.</summary>
/// <param name="Track">The track, its language as a three-letter code (null: not known).</param>
/// <param name="Remove">It would be removed.</param>
/// <param name="Why">
/// Why, for the apps to word. Kept: "language", "all", "server", "original", "unknown_language", "unrecognized" (a code for no language known here, such as an invented one's), "last_audio",
/// "last_subtitles", "only_subtitles", "plain_unread", "plain_untagged", "sdh_likely", "unsure". Removed: "other_language", "commentary", "sdh".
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
    /// <summary>The code for a title whose original language isn't known.</summary>
    public const string OriginalUnknown = "unwanted_original_unknown";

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

    /// <summary>The share of lines describing sounds or naming speakers that makes full subtitles those for the hearing-impaired (the apps' too).</summary>
    private const double SdhSounds = 0.08;

    /// <summary>Picture subtitles with this many times another full track's lines in the same language are probably for the hearing-impaired.</summary>
    private const double SdhLines = 1.08;

    /// <summary>
    /// [tracks] with what the Companion [read] inside the subtitles added to their tags: which carry
    /// the whole dialogue (as the apps tell, core <c>TrackKinds</c>), and which are for the
    /// hearing-impaired whatever they are tagged. Picture subtitles' words aren't read, so those are
    /// only likely.
    /// </summary>
    public static IReadOnlyList<FileTrack> WithContents(IReadOnlyList<FileTrack> tracks, Nitrate.Companion.Tracks.TrackFactsResult? read)
    {
        if (read is not { RuntimeMs: > 0 })
        {
            return tracks;
        }

        var facts = read.Subtitles.GroupBy(f => f.Index).ToDictionary(g => g.Key, g => g.First());
        var fullest = facts.Values.Select(f => f.Lines).DefaultIfEmpty(0).Max();
        var told = tracks.Select(Named).Select(t =>
        {
            if (t.Audio || !facts.TryGetValue(t.Index, out var f))
            {
                return t;
            }

            var full = f.Spread >= 0.6 && f.SpokenMs >= read.RuntimeMs * 0.12 && f.Lines >= fullest * 0.35;
            return t with { Full = full, Sdh = t.Sdh || (full && !f.Picture && f.Sounds >= SdhSounds) };
        }).ToList();
        bool Plain(FileTrack t) => t is { Audio: false, Full: true, Sdh: false, Forced: false, Commentary: false } && facts[t.Index].Picture;
        return told.Select(t => Plain(t) && Language(t.Language) is { } language
            && told.Any(o => o.Index != t.Index && Plain(o) && Language(o.Language) == language && facts[t.Index].Lines >= facts[o.Index].Lines * SdhLines)
                ? t with { SdhLikely = true } : t).ToList();
    }

    /// <summary>
    /// What [rules] say of a file's [tracks], for a title originally in any of [original] (none: not known)
    /// on a server whose languages are [server]. Those two are kept whatever the rules say.
    /// </summary>
    public static TrackPlan Plan(TrackRules rules, IReadOnlyList<string?> server, IReadOnlyList<string?> original, IReadOnlyList<FileTrack> tracks)
    {
        rules = Tidy(rules);
        var originals = original.Select(Language).OfType<string>().ToHashSet();
        var always = server.Select(Language).OfType<string>().ToHashSet();
        // An assumed language can keep a track, never remove it.
        var known = tracks.Select(t => Named(t) with { Language = Language(t.Language) })
            .Select(t => t.Assumed && KeptFor(rules, always, originals, t) == null ? t with { Language = null } : t).ToList();
        var audio = KeepMainAudio(known.Where(t => t.Audio).Select(t => Audio(rules, always, originals, t)).ToList());
        var subtitles = KeepSomeSubtitles(known.Where(t => !t.Audio).Select(t => Subtitle(rules, always, originals, t, known)).ToList());

        // A track would go for its language: only when it is certain that it isn't one always kept.
        static bool ForLanguage(TrackVerdict v) => v is { Remove: true, Why: "other_language" };
        Said? unsure = null;
        if (audio.Concat(subtitles).Any(ForLanguage))
        {
            if (always.Count == 0)
            {
                unsure = Said.It("unwanted_no_server_language", "The server's preferred metadata language is not set. Set it in Jellyfin's Dashboard first.");
            }
            else if (originals.Count == 0)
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
    private static string? KeptFor(TrackRules rules, HashSet<string> always, HashSet<string> originals, FileTrack t)
    {
        var chosen = t.Audio ? rules.Audio : rules.Subtitles;
        return t.Language is not { } language ? null
        : chosen.Contains(language) ? "language"
        : always.Any(a => Family(a) == Family(language)) ? "server"
        : t.Original || originals.Any(o => Family(o) == Family(language)) ? "original"
        : chosen.Any(c => Family(c) == Family(language)) ? "language"
        : (t.Audio ? rules.AllAudio : rules.AllSubtitles) ? "all"
        : null;
    }

    private static TrackVerdict Audio(TrackRules rules, HashSet<string> always, HashSet<string> originals, FileTrack t)
    {
        if (t.Language == null)
        {
            return new(t, false, "unknown_language");
        }

        return KeptFor(rules, always, originals, t) is not { } kept ? new(t, true, "other_language")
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

    private static TrackVerdict Subtitle(TrackRules rules, HashSet<string> always, HashSet<string> originals, FileTrack t, IReadOnlyList<FileTrack> all)
    {
        if (t.Language == null)
        {
            return new(t, false, "unknown_language");
        }

        if (KeptFor(rules, always, originals, t) is not { } kept)
        {
            return new(t, true, "other_language");
        }

        if (t.Commentary && !rules.KeepCommentary)
        {
            return new(t, true, "commentary");
        }

        if (t.Sdh && !t.Forced && !rules.KeepSdh)
        {
            // Only where the same language has plain subtitles read as carrying the whole dialogue: an
            // untagged track of signs, or one not read yet, is nothing to use instead.
            var plain = all.Where(o => !o.Audio && o.Language == t.Language && !o.Sdh && !o.SdhLikely && !o.Forced && !o.Commentary).ToList();
            return plain.Any(o => o.Full == true && (!o.Assumed || o.Implied)) ? new(t, true, "sdh")
                : new(t, false, plain.Any(o => o.Full == true) ? "plain_untagged" : plain.Any(o => o.Full == null) ? "plain_unread" : "only_subtitles");
        }

        if (t.SdhLikely && !rules.KeepSdh)
        {
            return new(t, false, "sdh_likely");
        }

        return new(t, false, kept);
    }

    [GeneratedRegex(@"\b(commentary|commentaries|commentaire|kommentar|comentario)", RegexOptions.IgnoreCase)]
    private static partial Regex CommentaryName();

    [GeneratedRegex(@"\b(audio descri|descriptive|described|visually impaired)", RegexOptions.IgnoreCase)]
    private static partial Regex DescribedName();

    [GeneratedRegex(@"\bforced\b", RegexOptions.IgnoreCase)]
    private static partial Regex ForcedName();

    // "HI" and "CC" only as written in capitals: "Hi" may be a name or Hindi.
    [GeneratedRegex(@"(?<![A-Za-z])(HI|CC|(?i:sdh|hoh|hearing[ _-]?impaired|hard[ _-]of[ _-]hearing|deaf|closed[ _-]caption(s|ed)?|hörgeschädigte?|malentendants?|sordos|non[ _-]udenti))(?![A-Za-z])")]
    private static partial Regex SdhName();
}
