using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace Nitrate.Companion.TrackFixes;

/// <summary>One subtitle line as written, styling kept.</summary>
/// <param name="StartMs">When it appears.</param>
/// <param name="EndMs">When it goes.</param>
/// <param name="Text">Its text with any styling tags.</param>
/// <param name="Style">Its ASS style name, if any.</param>
/// <param name="AssLine">The whole ASS Dialogue line, to write it back unchanged.</param>
public record RawCue(long StartMs, long EndMs, string Text, string? Style = null, string? AssLine = null);

/// <summary>A subtitle file read whole: its lines, and for ASS the script's header (styles) to write a new script with.</summary>
/// <param name="Cues">The lines in time order.</param>
/// <param name="AssHeader">Everything before the first Dialogue line of an ASS script; null for SRT.</param>
public record RawSubtitles(IReadOnlyList<RawCue> Cues, string? AssHeader)
{
    /// <summary>Whether this is an ASS script.</summary>
    public bool IsAss => AssHeader != null;
}

/// <summary>A line chosen for a new track, and why.</summary>
/// <param name="Cue">The line.</param>
/// <param name="Why">The evidence, in words.</param>
/// <param name="NeedsPicture">Chosen only if the picture at that moment shows writing.</param>
/// <param name="Group">What the line is (<see cref="TrackPicking.GroupSign"/>, <see cref="TrackPicking.GroupSong"/>, <see cref="TrackPicking.GroupForeign"/>, <see cref="TrackPicking.GroupForced"/>): the apps let the admin leave out a whole group.</param>
public record PickedCue(RawCue Cue, string Why, bool NeedsPicture = false, string Group = TrackPicking.GroupSign);

/// <summary>
/// Reads subtitle files with their styling, writes new ones, and picks the lines of a new track
/// from a full one: signs and songs by their styles, positions, music marks and how they sit beside
/// the dialogue; foreign-language lines from other subtitles' evidence (a hearing-impaired track's
/// "[speaking Dothraki]" marks, an existing forced track). Pure: no files or server.
/// </summary>
public static partial class TrackPicking
{
    /// <summary>A sign or other writing on screen.</summary>
    public const string GroupSign = "sign";

    /// <summary>A song's lyrics.</summary>
    public const string GroupSong = "song";

    /// <summary>A line spoken in another language than the audio's.</summary>
    public const string GroupForeign = "foreign";

    /// <summary>A Blu-ray picture track's own forced subtitle.</summary>
    public const string GroupForced = "forced";

    /// <summary>A song is left out when the audio's own language is at least this likely under it (sung in the audio's language, as a dub often sings its songs).</summary>
    public const float SungOwnAtLeast = 0.5f;

    /// <summary>Why a song is kept although it could not be listened to.</summary>
    public const string SongNotHeard = "song";

    /// <summary>A line overlapping another by at least this long sits beside the dialogue (a sign shown while someone speaks).</summary>
    public const long OverlapMs = 300;

    /// <summary>A line overlapping a forced line for at least this share of its own time is the same line.</summary>
    public const double SameLineShare = 0.5;

    /// <summary>
    /// A track holding fewer than this share of a full track's lines (same language) is partial, as
    /// the apps judge tracks: a forced track that short goes with audio in its own language (the few
    /// lines that aren't), one holding more translates everything, for audio in another language.
    /// </summary>
    public const double PartialShare = 0.35;

    /// <summary>The words in a made track's file name: Jellyfin shows them as its title, so it is plain where it came from.</summary>
    public const string MadeSigns = "Raven signs and songs";

    /// <summary>See <see cref="MadeSigns"/>.</summary>
    public const string MadeForeign = "Raven foreign lines";

    /// <summary>See <see cref="MadeSigns"/>: the forced subtitles a picture track marks inside itself.</summary>
    public const string MadeForced = "Raven forced subtitles";

    /// <summary>What earlier releases named made tracks (still found as made, never made twice).</summary>
    private static readonly string[] EarlierMade = ["Signs and songs", "Foreign lines", "Nitrate signs and songs", "Nitrate foreign lines", "Nitrate forced subtitles"];

    /// <summary>Whether a track of [lines] lines is partial beside a full one of [fullLines] (<see cref="PartialShare"/>).</summary>
    /// <summary>
    /// A picked line's reason (<see cref="PickedCue.Why"/>, kept as English for the evidence counts
    /// and logs) coded for the apps: one Said per part ("reads like a sign, no voice under it").
    /// </summary>
    public static IReadOnlyList<Said> SaidOf(string why) => why.Split(", ").Select(PartSaid).ToList();

    private static Said PartSaid(string part) => part switch
    {
        "song" => Said.It("pick_song", "song"),
        "sign style" => Said.It("pick_sign_style", "sign style"),
        "placed on screen" => Said.It("pick_placed", "placed on screen"),
        "placed at the top" => Said.It("pick_placed_top", "placed at the top"),
        "shown beside another line" => Said.It("pick_beside", "shown beside another line"),
        "reads like a sign" => Said.It("pick_reads_like_sign", "reads like a sign"),
        "with writing on screen" => Said.It("pick_with_writing", "with writing on screen"),
        FromForcedTrack => Said.It("pick_from_forced", "matches an existing forced track"),
        HeardForeign => Said.It("pick_heard_foreign", "heard as another language"),
        NoVoice => Said.It("pick_no_voice", "no voice under it"),
        SdhUntranslated => Said.It("pick_sdh_untranslated", "untranslated in the hearing-impaired track"),
        "marked forced in the track" => Said.It("pick_marked_forced", "marked forced in the track"),
        _ when MarkedAs().Match(part) is { Success: true } m => Said.It("pick_marked_as", part, m.Groups[1].Value),
        _ => Said.It("pick_other", part, part),
    };

    [System.Text.RegularExpressions.GeneratedRegex("^marked as (.+) in the hearing-impaired track$")]
    private static partial System.Text.RegularExpressions.Regex MarkedAs();

    public static bool Partial(int lines, int fullLines) => fullLines > 0 && lines < fullLines * PartialShare;

    /// <summary>
    /// The kind of track Nitrate made at [path] ("signs" or "foreign"), read from its file name, or
    /// null when it isn't one: "&lt;video&gt;.&lt;lang&gt;.Raven foreign lines.forced.srt", and the
    /// names earlier releases gave ("…eng.Foreign lines.forced.srt").
    /// </summary>
    public static string? MadeKind(string? path)
    {
        var name = System.IO.Path.GetFileName(path ?? string.Empty);
        foreach (var (label, kind) in new[] { (MadeSigns, "signs"), (MadeForeign, "foreign"), (MadeForced, "forced"), (EarlierMade[0], "signs"), (EarlierMade[1], "foreign"), (EarlierMade[2], "signs"), (EarlierMade[3], "foreign"), (EarlierMade[4], "forced") })
        {
            if (name.Contains("." + label + ".forced.", StringComparison.OrdinalIgnoreCase))
            {
                return kind;
            }
        }

        return null;
    }

    /// <summary>Every name a made [kind] track of [video] in [language3] has had ([ext] "srt" or "ass"): the current one first.</summary>
    public static IReadOnlyList<string> MadeNames(string video, string language3, string kind, string ext)
    {
        var folder = System.IO.Path.GetDirectoryName(video) ?? string.Empty;
        var stem = System.IO.Path.GetFileNameWithoutExtension(video);
        var labels = kind switch
        {
            "signs" => new[] { MadeSigns, EarlierMade[2], EarlierMade[0] },
            "forced" => new[] { MadeForced, EarlierMade[4] },
            _ => new[] { MadeForeign, EarlierMade[3], EarlierMade[1] },
        };
        var exts = ext == "sup" ? new[] { "sup" } : new[] { ext, ext == "ass" ? "srt" : "ass" };
        return labels.SelectMany(l => exts.Select(e => System.IO.Path.Combine(folder, $"{stem}.{language3}.{l}.forced.{e}"))).ToList();
    }

    /// <summary>A made ASS script marked as Nitrate's in its header (a comment line other programs skip); SRT has no place for one.</summary>
    public static string MarkMade(string script, string label)
    {
        var at = script.IndexOf("[Script Info]", StringComparison.OrdinalIgnoreCase);
        if (at < 0)
        {
            return script;
        }

        var end = script.IndexOf('\n', at);
        return end < 0 ? script : script.Insert(end + 1, $"; Made by Raven: {label}\n");
    }

    /// <summary>After a hearing-impaired "[in Dothraki]" mark, lines continue in that language while the gaps between them stay under this.</summary>
    public const long ConversationGapMs = 1500;

    /// <summary>Invented and real language names that hearing-impaired tracks mark lines with in brackets on their own.</summary>
    public static readonly IReadOnlySet<string> LanguageNames = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
    {
        "Dothraki", "Valyrian", "High Valyrian", "Low Valyrian", "Klingon", "Elvish", "Sindarin", "Quenya", "Na'vi", "Huttese",
        "Spanish", "French", "German", "Italian", "Russian", "Japanese", "Korean", "Mandarin", "Cantonese", "Chinese", "Arabic",
        "Hindi", "Portuguese", "Latin", "Greek", "Hebrew", "Turkish", "Polish", "Swedish", "Norwegian", "Danish", "Dutch",
        "Vietnamese", "Thai", "Persian", "Farsi", "Urdu", "Punjabi", "Swahili", "Ukrainian", "Czech", "Hungarian", "Romanian",
        "Serbian", "Croatian", "Irish", "Gaelic", "Welsh", "Sign language",
    };

    /// <summary>Reads an SRT file or an ASS script (by [extension]).</summary>
    public static RawSubtitles Read(string text, string extension) =>
        extension.TrimStart('.').ToLowerInvariant() is "ass" or "ssa" ? ReadAss(text) : new RawSubtitles(ReadSrt(text), null);

    private static List<RawCue> ReadSrt(string srt)
    {
        var cues = new List<RawCue>();
        var lines = srt.Replace("\r\n", "\n", StringComparison.Ordinal).Replace('\r', '\n').Split('\n');
        for (var i = 0; i < lines.Length; i++)
        {
            var m = SrtTimes().Match(lines[i]);
            if (!m.Success)
            {
                continue;
            }

            var body = new List<string>();
            while (i + 1 < lines.Length && !string.IsNullOrWhiteSpace(lines[i + 1]))
            {
                body.Add(lines[++i]);
            }

            if (body.Count > 0)
            {
                cues.Add(new RawCue(SrtMs(m, 1), SrtMs(m, 5), string.Join('\n', body)));
            }
        }

        return cues.OrderBy(c => c.StartMs).ToList();
    }

    private static long SrtMs(Match m, int g)
    {
        long P(int k) => m.Groups[k].Success && m.Groups[k].Value.Length > 0 ? long.Parse(m.Groups[k].Value, CultureInfo.InvariantCulture) : 0;
        return (P(g) * 3_600_000) + (P(g + 1) * 60_000) + (P(g + 2) * 1000) + P(g + 3);
    }

    private static RawSubtitles ReadAss(string script)
    {
        var cues = new List<RawCue>();
        var header = new StringBuilder();
        int start = 1, end = 2, style = 3, text = 9;
        var inEvents = false;
        var seenDialogue = false;
        foreach (var rawLine in script.Replace("\r\n", "\n", StringComparison.Ordinal).Split('\n'))
        {
            var line = rawLine.TrimEnd();
            var trimmed = line.Trim();
            if (trimmed.StartsWith('['))
            {
                inEvents = trimmed.Equals("[Events]", StringComparison.OrdinalIgnoreCase);
            }
            else if (inEvents && trimmed.StartsWith("Format:", StringComparison.OrdinalIgnoreCase))
            {
                var names = trimmed["Format:".Length..].Split(',').Select(n => n.Trim().ToLowerInvariant()).ToList();
                start = names.IndexOf("start");
                end = names.IndexOf("end");
                style = names.IndexOf("style");
                text = names.IndexOf("text");
            }
            else if (inEvents && trimmed.StartsWith("Dialogue:", StringComparison.OrdinalIgnoreCase) && start >= 0 && end >= 0 && text >= 0)
            {
                seenDialogue = true;
                var fields = trimmed["Dialogue:".Length..].Split(',', text + 1);
                if (fields.Length > text && AssMs(fields[start]) is { } s && AssMs(fields[end]) is { } e)
                {
                    cues.Add(new RawCue(s, e, fields[text], style >= 0 ? fields[style].Trim() : null, trimmed));
                }

                continue;
            }

            if (!seenDialogue && !(inEvents && trimmed.StartsWith("Comment:", StringComparison.OrdinalIgnoreCase)))
            {
                header.Append(line).Append('\n');
            }
        }

        return new RawSubtitles(cues.OrderBy(c => c.StartMs).ToList(), header.ToString());
    }

    private static long? AssMs(string s)
    {
        var m = AssTime().Match(s.Trim());
        if (!m.Success)
        {
            return null;
        }

        long P(int g) => long.Parse(m.Groups[g].Value, CultureInfo.InvariantCulture);
        var fraction = m.Groups[4].Value;
        return (P(1) * 3_600_000) + (P(2) * 60_000) + (P(3) * 1000) + (long.Parse(fraction, CultureInfo.InvariantCulture) * (fraction.Length switch { 1 => 100, 2 => 10, _ => 1 }));
    }

    /// <summary>Writes [cues] as a new file in the source's own kind: an ASS script keeps its header and styles, else SRT.</summary>
    public static string Write(RawSubtitles source, IEnumerable<RawCue> cues)
    {
        var sb = new StringBuilder();
        if (source.IsAss)
        {
            sb.Append(source.AssHeader);
            foreach (var c in cues.OrderBy(c => c.StartMs))
            {
                sb.Append(c.AssLine).Append('\n');
            }

            return sb.ToString();
        }

        var n = 1;
        foreach (var c in cues.OrderBy(c => c.StartMs))
        {
            sb.Append(n++).Append('\n').Append(SrtTime(c.StartMs)).Append(" --> ").Append(SrtTime(c.EndMs)).Append('\n').Append(c.Text).Append("\n\n");
        }

        return sb.ToString();
    }

    private static string SrtTime(long ms) =>
        string.Format(CultureInfo.InvariantCulture, "{0:00}:{1:00}:{2:00},{3:000}", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000);

    /// <summary>
    /// The signs and songs among a full track's lines. Certain: lines marked as music (♪), ASS
    /// lines in a sign or song style, or placed by position tags. Possible, kept only if the picture
    /// shows writing at that moment: lines shown beside another line, lines placed at the top in an
    /// SRT file, and short lines in capitals.
    /// </summary>
    public static IReadOnlyList<PickedCue> Signs(IReadOnlyList<RawCue> cues)
    {
        string? Certain(RawCue c)
        {
            if (c.Text.Contains('♪', StringComparison.Ordinal) || c.Text.Contains('♫', StringComparison.Ordinal) || (c.Style != null && SongStyle().IsMatch(c.Style)))
            {
                return "song";
            }

            if (c.Style != null && SignStyle().IsMatch(c.Style))
            {
                return "sign style";
            }

            return c.AssLine != null && Placed().IsMatch(c.Text) ? "placed on screen" : null;
        }

        var certain = cues.Select(Certain).ToList();
        var picked = new List<PickedCue>();
        for (var i = 0; i < cues.Count; i++)
        {
            var c = cues[i];
            var plain = Plain(c.Text);
            if (plain.Length == 0)
            {
                continue;
            }

            if (certain[i] is { } why)
            {
                picked.Add(new PickedCue(c, why, Group: why == "song" ? GroupSong : GroupSign));
            }
            else if (c.AssLine == null && Top().IsMatch(c.Text))
            {
                picked.Add(new PickedCue(c, "placed at the top", NeedsPicture: true));
            }
            else if (BesideAnother(cues, i, j => certain[j] == null))
            {
                picked.Add(new PickedCue(c, "shown beside another line", NeedsPicture: true));
            }
            else if (ReadsLikeASign(plain))
            {
                picked.Add(new PickedCue(c, "reads like a sign", NeedsPicture: true));
            }
        }

        return picked;
    }

    /// <summary>
    /// The foreign-language lines of a full track, from other subtitles' evidence: lines matching an
    /// existing forced track (another version's, or this file's own partial one), and lines spoken
    /// where a hearing-impaired track marks another language ("[speaking Dothraki]", "[in Valyrian]",
    /// "[Dothraki]"), with the conversation that follows the mark.
    /// </summary>
    public static IReadOnlyList<PickedCue> Foreign(IReadOnlyList<RawCue> full, IReadOnlyList<RawCue>? hearingImpaired, IReadOnlyList<IReadOnlyList<RawCue>> forcedTracks, string ownLanguage = "English")
    {
        var windows = new List<(long Start, long End, string Why)>();
        foreach (var forced in forcedTracks)
        {
            windows.AddRange(forced.Where(c => Plain(c.Text).Length > 0).Select(c => (c.StartMs, c.EndMs, FromForcedTrack)));
        }

        if (hearingImpaired != null)
        {
            var sorted = hearingImpaired.OrderBy(c => c.StartMs).ToList();
            var named = NamedLanguages(sorted);
            for (var i = 0; i < sorted.Count; i++)
            {
                if (LanguageMark(sorted[i].Text, named) is not { } language || language.Equals(ownLanguage, StringComparison.OrdinalIgnoreCase))
                {
                    continue;
                }

                var start = sorted[i].StartMs;
                var end = sorted[i].EndMs;
                // The conversation goes on in that language until a pause or a line marking otherwise.
                for (var j = i + 1; j < sorted.Count && sorted[j].StartMs - end <= ConversationGapMs && !string.Equals(LanguageMark(sorted[j].Text, named), ownLanguage, StringComparison.OrdinalIgnoreCase); j++)
                {
                    if (LanguageMark(sorted[j].Text, named) is { } other && !other.Equals(language, StringComparison.OrdinalIgnoreCase))
                    {
                        break;
                    }

                    end = sorted[j].EndMs;
                }

                windows.Add((start, end, $"marked as {language} in the hearing-impaired track"));
            }
        }

        var picked = new List<PickedCue>();
        foreach (var c in full)
        {
            var length = Math.Max(1, c.EndMs - c.StartMs);
            var hit = windows.FirstOrDefault(w => Math.Min(w.End, c.EndMs) - Math.Max(w.Start, c.StartMs) >= SameLineShare * length);
            if (hit.Why != null && Plain(c.Text).Length > 0)
            {
                picked.Add(new PickedCue(c, hit.Why, Group: GroupForeign));
            }
        }

        return picked;
    }

    /// <summary>A line is listened to only when it is shown at least this long (shorter ones are too little to tell a language by).</summary>
    public const long ListenMinMs = 700;

    /// <summary>A line counts as another language when the audio track's own language is at most this likely.</summary>
    public const float OwnAtMost = 0.15f;

    /// <summary>
    /// More than this share of the lines heard as another language means the wrong audio was heard
    /// (another dub, music over everything): listening is then not used for the track at all.
    /// </summary>
    public const double ListenedTooMany = 0.6;

    /// <summary>Why a line was picked from an existing forced track of the same language.</summary>
    public const string FromForcedTrack = "matches an existing forced track";

    /// <summary>Why a line was picked by listening, as the apps show it beside the other reasons.</summary>
    public const string HeardForeign = "heard as another language";

    /// <summary>Why a sign was kept by listening.</summary>
    public const string NoVoice = "no voice under it";

    /// <summary>The lines worth listening to for foreign-language lines: shown long enough, with words, and not already picked.</summary>
    public static IReadOnlyList<RawCue> ToListen(IReadOnlyList<RawCue> full, IReadOnlyList<PickedCue> already)
    {
        var taken = already.Select(p => p.Cue).ToHashSet();
        return full.Where(c => !taken.Contains(c) && c.EndMs - c.StartMs >= ListenMinMs && Plain(c.Text).Length > 0 && !IsSoundOnly(c.Text)).ToList();
    }

    /// <summary>
    /// Filling the gaps the subtitles leave: of <paramref name="listened"/> (the lines, with what was
    /// heard under each), those spoken with a voice in a language other than the audio track's own
    /// (the one it was heard against). Nothing when most lines came out as another language, which
    /// means the audio heard was not the one these subtitles follow.
    /// </summary>
    public static IReadOnlyList<PickedCue> ForeignByListening(IReadOnlyList<(RawCue Cue, Nitrate.Companion.Hosting.Heard Heard)> listened)
    {
        var foreign = listened.Where(l => l.Heard.Voice && l.Heard.Own <= OwnAtMost).ToList();
        var voiced = listened.Count(l => l.Heard.Voice);
        if (voiced == 0 || foreign.Count > ListenedTooMany * voiced)
        {
            return [];
        }

        return foreign.Select(l => new PickedCue(l.Cue, HeardForeign, Group: GroupForeign)).ToList();
    }

    /// <summary>
    /// Of <paramref name="songs"/>, those a viewer of the audio heard against needs: songs not sung
    /// in its language (a Japanese opening the English dub leaves in Japanese), and songs that could
    /// not be heard (<paramref name="listened"/> null, or nothing heard under one: music over
    /// everything). A song sung in the audio's own language is left out, with how many.
    /// </summary>
    public static (IReadOnlyList<PickedCue> Kept, int LeftOut) SongsToKeep(IReadOnlyList<PickedCue> songs, IReadOnlyList<(RawCue Cue, Nitrate.Companion.Hosting.Heard Heard)>? listened)
    {
        if (listened == null)
        {
            return (songs, 0);
        }

        var heard = listened.GroupBy(l => l.Cue).ToDictionary(g => g.Key, g => g.First().Heard);
        var kept = songs.Where(p => !(heard.TryGetValue(p.Cue, out var h) && h.Voice && h.Own >= SungOwnAtLeast)).ToList();
        return (kept, songs.Count - kept.Count);
    }

    /// <summary>
    /// Of <paramref name="foreign"/>, the lines with writing low in the picture for at least half their
    /// time (<paramref name="low"/>: subtitles burned into the video, shown with subtitles off) are left
    /// out: the translation is already on screen, and a forced track would lay a second copy over it.
    /// That says nothing about whether the line is meant to be understood. Lines from an existing
    /// forced track are kept (someone chose them).
    /// </summary>
    public static (IReadOnlyList<PickedCue> Kept, int LeftOut) BurnedIn(IReadOnlyList<PickedCue> foreign, IReadOnlyList<(long StartMs, long EndMs)>? low)
    {
        if (low == null || low.Count == 0)
        {
            return (foreign, 0);
        }

        var kept = foreign.Where(p =>
        {
            if (p.Why == FromForcedTrack)
            {
                return true;
            }

            var length = Math.Max(1, p.Cue.EndMs - p.Cue.StartMs);
            var covered = low.Sum(w => Math.Max(0, Math.Min(w.EndMs, p.Cue.EndMs) - Math.Max(w.StartMs, p.Cue.StartMs)));
            return covered < SameLineShare * length;
        }).ToList();
        return (kept, foreign.Count - kept.Count);
    }

    /// <summary>Why a foreign line was left out by the hearing-impaired track.</summary>
    public const string SdhUntranslated = "untranslated in the hearing-impaired track";

    /// <summary>
    /// The hearing-impaired track decides whether the audience is meant to understand a foreign line:
    /// a studio's SDH track translates a foreign line only when the viewer is meant to follow it, and
    /// otherwise writes the speech as spoken or only describes it ("[speaking Spanish]"). Of
    /// <paramref name="foreign"/>, a line the SDH track shows untranslated at the same moment is left
    /// out, even where the full track translates it; a line the SDH track has nothing for, or
    /// translates, is kept, as is a line from an existing forced track (someone chose it). Only an SDH
    /// track that translates some foreign line in the episode is listened to (<c>Judged</c>): one that
    /// only ever describes foreign speech, or describes it because the translation is burned into the
    /// picture, says nothing about intent, and every line is kept.
    /// </summary>
    public static (IReadOnlyList<PickedCue> Kept, int LeftOut, bool Judged) SdhDecides(IReadOnlyList<PickedCue> foreign, IReadOnlyList<RawCue>? sdh, string? language3, string ownLanguage = "English")
    {
        if (sdh == null || sdh.Count == 0)
        {
            return (foreign, 0, false);
        }

        string Words(IEnumerable<RawCue> under) => Spaces().Replace(Speaker().Replace(Marks().Replace(string.Join(" ", under.Select(s => Plain(s.Text))), " "), " "), " ").Trim();
        bool Translated(string words) => words.Length > 0 && SubtitleLanguage.ReadsAs(words, language3) != false;
        List<RawCue> Under(PickedCue p)
        {
            var length = Math.Max(1, p.Cue.EndMs - p.Cue.StartMs);
            return sdh.Where(s => Math.Min(s.EndMs, p.Cue.EndMs) - Math.Max(s.StartMs, p.Cue.StartMs) >= SameLineShare * Math.Min(length, Math.Max(1, s.EndMs - s.StartMs))).ToList();
        }

        // Does this SDH track ever translate foreign speech? A marked line with words in the track's
        // language ("[in Irathient] Put it down."), or a foreign line the SDH track gives in that language.
        var named = NamedLanguages(sdh);
        var translates = sdh.Any(s => LanguageMark(s.Text, named) is { } m && !m.Equals(ownLanguage, StringComparison.OrdinalIgnoreCase) && Translated(Words(new[] { s })))
            || foreign.Any(p => p.Why != FromForcedTrack && Under(p) is { Count: > 0 } u && Translated(Words(u)));
        if (!translates)
        {
            return (foreign, 0, false);
        }

        var kept = new List<PickedCue>();
        foreach (var p in foreign)
        {
            if (p.Why == FromForcedTrack)
            {
                kept.Add(p);
                continue;
            }

            var under = Under(p);
            if (under.Count == 0 || Translated(Words(under)))
            {
                kept.Add(p);
            }
        }

        return (kept, foreign.Count - kept.Count, true);
    }

    /// <summary>Whether a line has nothing spoken to listen for: only a sound description ("[door slams]"), or a song (♪).</summary>
    public static bool IsSoundOnly(string text)
    {
        var plain = Plain(text);
        if (plain.Contains('♪') || plain.Contains('♫'))
        {
            return true;
        }

        var withoutMarks = Regex.Replace(plain, @"\[[^\]]*\]|\([^)]*\)|[♪♫#]", string.Empty).Trim();
        return withoutMarks.Length == 0;
    }

    /// <summary>
    /// The languages a hearing-impaired track names in full marks anywhere ("[speaking Irathient]",
    /// "[in Castithan]"), so a bare "[Irathient]" elsewhere in it is read as that language too: an
    /// invented language needs no list of its own.
    /// </summary>
    public static IReadOnlySet<string> NamedLanguages(IEnumerable<RawCue> hearingImpaired) =>
        hearingImpaired.Select(c => SpeakingMark().Match(Tags().Replace(c.Text, string.Empty)))
            .Where(m => m.Success).Select(m => m.Groups[1].Value.Trim())
            .ToHashSet(StringComparer.OrdinalIgnoreCase);

    /// <summary>The language a hearing-impaired line marks ("[speaking Dothraki]" → Dothraki), or null; a bare "[Dothraki]" counts when it is a known name or one of [alsoNamed].</summary>
    public static string? LanguageMark(string text, IReadOnlySet<string>? alsoNamed = null)
    {
        var plain = Tags().Replace(text, string.Empty);
        var m = SpeakingMark().Match(plain);
        if (m.Success)
        {
            return m.Groups[1].Value.Trim();
        }

        foreach (Match bare in BareMark().Matches(plain))
        {
            var word = bare.Groups[1].Value.Trim();
            if (LanguageNames.Contains(word) || alsoNamed?.Contains(word) == true)
            {
                return word;
            }
        }

        return null;
    }

    private static bool BesideAnother(IReadOnlyList<RawCue> cues, int i, Func<int, bool> counts)
    {
        var c = cues[i];
        for (var j = Math.Max(0, i - 3); j < Math.Min(cues.Count, i + 4); j++)
        {
            if (j != i && counts(j) && Math.Min(cues[j].EndMs, c.EndMs) - Math.Max(cues[j].StartMs, c.StartMs) >= OverlapMs)
            {
                return true;
            }
        }

        return false;
    }

    private static bool ReadsLikeASign(string plain)
    {
        var letters = plain.Where(char.IsLetter).ToList();
        var words = plain.Split(' ', StringSplitOptions.RemoveEmptyEntries).Length;
        return letters.Count >= 2 && letters.All(char.IsUpper) && words <= 8;
    }

    /// <summary>A line's words without styling tags or line breaks.</summary>
    public static string Plain(string text) =>
        Spaces().Replace(Tags().Replace(text, " ").Replace("\\N", " ", StringComparison.Ordinal).Replace("\\n", " ", StringComparison.Ordinal).Replace('\n', ' '), " ").Trim();

    [GeneratedRegex(@"(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})")]
    private static partial Regex SrtTimes();

    [GeneratedRegex(@"^(\d+):(\d{2}):(\d{2})[.,](\d{1,3})$")]
    private static partial Regex AssTime();

    [GeneratedRegex(@"<[^>]+>|\{[^}]*\}")]
    private static partial Regex Tags();

    [GeneratedRegex(@"\s+")]
    private static partial Regex Spaces();

    [GeneratedRegex(@"\[[^\]]*\]|\([^)]*\)|[♪♫#]")]
    private static partial Regex Marks();

    [GeneratedRegex(@"(?:^|\s|-)[A-Z][A-Z .'’-]{1,30}:")]
    private static partial Regex Speaker();

    [GeneratedRegex(@"(?i)\b(song|lyrics?|karaoke|op|ed|opening|ending|insert ?song)\b")]
    private static partial Regex SongStyle();

    [GeneratedRegex(@"(?i)\b(signs?|typeset|ts|title|screen|on-?screen|text|note|caption|card)\b")]
    private static partial Regex SignStyle();

    [GeneratedRegex(@"\\(pos|move)\s*\(|\\an[1345679]\b")]
    private static partial Regex Placed();

    [GeneratedRegex(@"\{\\an[789]\}")]
    private static partial Regex Top();

    [GeneratedRegex(@"[\[(]\s*(?:speaking|speaks|spoken in|in|continues in|singing in)\s+([A-Z][\p{L}'’ -]{2,30}?)\s*[\])]")]
    private static partial Regex SpeakingMark();

    [GeneratedRegex(@"[\[(]\s*([A-Z][\p{L}'’ -]{2,30}?)\s*[\])]")]
    private static partial Regex BareMark();
}
