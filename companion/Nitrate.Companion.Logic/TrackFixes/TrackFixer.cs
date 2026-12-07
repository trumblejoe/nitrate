using System.Globalization;
using System.Text.Json;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Providers;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.IO;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.TrackFixes;

/// <summary>One track's tags before and after a fix.</summary>
/// <param name="Index">The server's stream index.</param>
/// <param name="DefaultBefore">Default tag before.</param>
/// <param name="ForcedBefore">Forced tag before.</param>
/// <param name="DefaultAfter">Default tag after.</param>
/// <param name="ForcedAfter">Forced tag after.</param>
public record TagChangeOut(int Index, bool DefaultBefore, bool ForcedBefore, bool DefaultAfter, bool ForcedAfter);

/// <summary>A change an admin made to a file or beside it, kept so it can be undone.</summary>
/// <param name="Id">The change.</param>
/// <param name="At">When (Unix ms).</param>
/// <param name="User">The admin's name.</param>
/// <param name="ItemId">The title (dashless id).</param>
/// <param name="Kind">"tags", "signs" or "foreign".</param>
/// <param name="Path">The video file.</param>
/// <param name="Changes">For tags: each track's before and after.</param>
/// <param name="MadeFile">For a made track: the subtitle file written beside the video.</param>
/// <param name="Lines">For a made track: how many lines it holds.</param>
/// <param name="Evidence">For a made track: why its lines were chosen, with counts.</param>
/// <param name="FileLength">The video file's length after the change (an undo checks the file is unchanged since).</param>
/// <param name="FileWritten">The video file's last write after the change (Unix ms).</param>
/// <param name="Undone">Undone since.</param>
/// <param name="SourceLines">For a made track: how many lines the full track it was made from has.</param>
/// <param name="Copies">For a made track: the same track beside the title's other versions (those with the same running time).</param>
/// <param name="Problems">For a made track still there, when listed: what is wrong with it ("gone": the file is no longer there; "copy": it holds most of the full track's lines; "duplicate": a newer one of the same kind and language is beside it).</param>
public record TrackFixOut(
    string Id,
    long At,
    string User,
    string ItemId,
    string Kind,
    string Path,
    IReadOnlyList<TagChangeOut> Changes,
    string? MadeFile = null,
    int Lines = 0,
    IReadOnlyDictionary<string, int>? Evidence = null,
    long FileLength = 0,
    long FileWritten = 0,
    bool Undone = false,
    int SourceLines = 0,
    IReadOnlyList<string>? Problems = null,
    IReadOnlyList<string>? Copies = null);

/// <summary>
/// A run of tracks made for many titles at once (a season or a show), one title at a time on the
/// server: how far it has got, which title it is on, and each title refused with why.
/// </summary>
public record TrackBatchOut(bool Running, string Kind, string? Language, int Total, int Done, int Made, string? Current, IReadOnlyList<BatchRefusalOut> Refused, long StartedAt);

/// <summary>A title a batch made no track for, and why (as the admin is told).</summary>
public record BatchRefusalOut(string ItemId, string Message);

/// <summary>A subtitle track of a title that Nitrate made: its stream index, kind ("signs", "foreign" or "styled"), and the change that made it (null for a file known only by its name; undoing the change removes it).</summary>
public record MadeTrackOut(int Index, string Kind, string? FixId = null);

/// <summary>One line a track would have: when it shows, its words (styling removed) and why it was picked.</summary>
public record PreviewLineOut(long StartMs, long EndMs, string Text, string Why);

/// <summary>
/// The lines a track would have, before anything is written: its id makes the track from these
/// same lines (kept an hour), with how many lines each reason gave and anything the admin should
/// know (lines left out as untranslated, audio that could not be listened to).
/// </summary>
public record TrackPreviewOut(string Id, IReadOnlyList<PreviewLineOut> Lines, IReadOnlyDictionary<string, int> Evidence, string? Note);

/// <summary>Why a fix could not be made: shown to the admin as it is.</summary>
public class TrackFixException : Exception
{
    /// <summary>Initializes a new instance of the <see cref="TrackFixException"/> class.</summary>
    public TrackFixException(string message)
        : base(message)
    {
    }

    /// <summary>Initializes a new instance of the <see cref="TrackFixException"/> class.</summary>
    public TrackFixException()
    {
    }

    /// <summary>Initializes a new instance of the <see cref="TrackFixException"/> class.</summary>
    public TrackFixException(string message, Exception innerException)
        : base(message, innerException)
    {
    }
}

/// <summary>
/// The admin tools that change files (feature <c>trackfixes</c>): fixing a Matroska file's default
/// and forced tags in place (<see cref="MkvTags"/>), and making a signs and songs track or a
/// foreign-language lines track from a full one, written as a new subtitle file beside the video
/// whose name tells Jellyfin it's forced. Every change is kept (companion.db, records kind
/// <c>trackfixes</c>) with what it replaced, so it can be undone; the title is rescanned after each.
/// </summary>
public class TrackFixer
{
    /// <summary>At most this many lines are checked against the picture per track made.</summary>
    public const int MaxPictureChecks = 200;

    /// <summary>The longest a track may take to make (listening to a long film's audio included).</summary>
    public static readonly TimeSpan MakeTrackLimit = TimeSpan.FromMinutes(30);

    private const string Kind = "trackfixes";
    private const string Owner = "server";
    private static readonly JsonSerializerOptions Json = new();

    private readonly Nitrate.Companion.Storage.CompanionDb _db;
    private readonly ILibraryManager _library;
    private readonly IMediaSourceManager _sources;
    private readonly Nitrate.Companion.Lines.LineIndexJob _subtitles;
    private readonly IProviderManager? _providers;
    private readonly IFileSystem? _fileSystem;
    private readonly IMediaEncoder? _encoder;
    private readonly Nitrate.Companion.Hosting.IListening? _listening;
    private readonly Nitrate.Companion.Tracks.TrackFactsStore? _facts;
    private readonly System.Collections.Concurrent.ConcurrentDictionary<string, Picking> _previews = new();
    private readonly TimeProvider _time;
    private readonly ILogger<TrackFixer> _log;

    /// <summary>Initializes a new instance of the <see cref="TrackFixer"/> class.</summary>
    public TrackFixer(
        Nitrate.Companion.Storage.CompanionDb db,
        ILibraryManager library,
        IMediaSourceManager sources,
        Nitrate.Companion.Lines.LineIndexJob subtitles,
        TimeProvider time,
        ILogger<TrackFixer> log,
        IProviderManager? providers = null,
        IFileSystem? fileSystem = null,
        IMediaEncoder? encoder = null,
        Nitrate.Companion.Hosting.IListening? listening = null,
        Nitrate.Companion.Tracks.TrackFactsStore? facts = null)
    {
        _facts = facts;
        _db = db;
        _library = library;
        _sources = sources;
        _subtitles = subtitles;
        _time = time;
        _log = log;
        _providers = providers;
        _fileSystem = fileSystem;
        _encoder = encoder;
        _listening = listening;
    }

    private readonly object _batchLock = new();
    private TrackBatchOut? _batch;

    /// <summary>The last batch started (running or finished), or null.</summary>
    public TrackBatchOut? Batch()
    {
        lock (_batchLock)
        {
            return _batch;
        }
    }

    /// <summary>
    /// Starts making a [kind] track ("signs" or "foreign") for each of [items] from its full text
    /// subtitle track in [language] (the fullest one not for the hearing-impaired; null: any), one
    /// at a time, in the background; a title with a track made already, or none to make it from,
    /// is refused and the batch goes on. One batch at a time.
    /// </summary>
    public TrackBatchOut StartBatch(string user, IReadOnlyList<Guid> items, string kind, string? language)
    {
        if (kind is not ("signs" or "foreign"))
        {
            throw new TrackFixException("Unknown kind of track.");
        }

        lock (_batchLock)
        {
            if (_batch is { Running: true })
            {
                throw new TrackFixException("Tracks are already being made for other titles. Wait for those to finish first.");
            }

            _batch = new TrackBatchOut(true, kind, language, items.Count, 0, 0, null, Array.Empty<BatchRefusalOut>(), _time.GetUtcNow().ToUnixTimeMilliseconds());
        }

        _ = Task.Run(async () =>
        {
            foreach (var itemId in items)
            {
                var id = itemId.ToString("N", CultureInfo.InvariantCulture);
                Update(b => b with { Current = id });
                string? refused = null;
                try
                {
                    var source = SourceFor(itemId, language) ?? throw new TrackFixException("It has no full text subtitle track in that language.");
                    using var limit = new CancellationTokenSource(MakeTrackLimit);
                    await MakeTrackAsync(user, itemId, kind, source, limit.Token).ConfigureAwait(false);
                }
                catch (TrackFixException e)
                {
                    refused = e.Message;
                }
                catch (Exception e) when (e is not OutOfMemoryException)
                {
                    refused = e.Message;
                    _log.LogWarning("Track fixes: a batch could not make a track for {Id}: {Message}", id, e.Message);
                }

                Update(b => b with
                {
                    Done = b.Done + 1,
                    Made = refused == null ? b.Made + 1 : b.Made,
                    Refused = refused == null ? b.Refused : b.Refused.Append(new BatchRefusalOut(id, refused)).ToList(),
                });
            }

            Update(b => b with { Running = false, Current = null });
        });
        return Batch()!;
    }

    private void Update(Func<TrackBatchOut, TrackBatchOut> change)
    {
        lock (_batchLock)
        {
            if (_batch != null)
            {
                _batch = change(_batch);
            }
        }
    }

    /// <summary>The full text subtitle track of [itemId] to make from: in [language], not forced or made by Nitrate, plain before hearing-impaired, the fullest first.</summary>
    private int? SourceFor(Guid itemId, string? language)
    {
        var lines = _facts?.Get(itemId)?.Subtitles.ToDictionary(f => f.Index, f => f.Lines);
        return _sources.GetMediaStreams(itemId)
            .Where(s => s.Type == MediaStreamType.Subtitle && s.IsTextSubtitleStream && !s.IsForced && !IsMade(s) && (language == null || Language3(s.Language) == Language3(language)))
            .OrderBy(s => s.IsHearingImpaired)
            .ThenByDescending(s => lines != null && lines.TryGetValue(s.Index, out var n) ? n : 0)
            .Select(s => (int?)s.Index)
            .FirstOrDefault();
    }

    /// <summary>Every change kept, newest first.</summary>
    public IReadOnlyList<TrackFixOut> All() =>
        _db.Records(Kind, Owner).Select(r => JsonSerializer.Deserialize<TrackFixOut>(r.Value, Json)!).OrderByDescending(f => f.At).ToList();

    /// <summary>Every change kept, newest first, each made track still in place marked with what is wrong with it (<see cref="TrackFixOut.Problems"/>).</summary>
    public IReadOnlyList<TrackFixOut> Listed()
    {
        var all = All();
        var live = all.Where(f => !f.Undone && f.MadeFile != null).ToList();
        return all.Select(f => f.Undone || f.MadeFile == null ? f : f with { Problems = ProblemsOf(f, live) }).ToList();
    }

    private IReadOnlyList<string>? ProblemsOf(TrackFixOut fix, IReadOnlyList<TrackFixOut> live)
    {
        var problems = new List<string>();
        if (!File.Exists(fix.MadeFile))
        {
            problems.Add("gone");
        }
        else
        {
            if (fix.Kind is "signs" or "foreign" or "forced" && (fix.SourceLines > 0 ? fix.SourceLines : FullLinesBeside(fix)) is var full && full > 0 && !TrackPicking.Partial(fix.Lines, full))
            {
                problems.Add("copy");
            }

            if (live.Any(o => o.Id != fix.Id && o.ItemId == fix.ItemId && o.Kind == fix.Kind && o.At > fix.At && LanguageOfMade(o.MadeFile) == LanguageOfMade(fix.MadeFile) && File.Exists(o.MadeFile)))
            {
                problems.Add("duplicate");
            }
        }

        return problems.Count == 0 ? null : problems;
    }

    /// <summary>The language a made track's file name gives ("…Episode 1.eng.Nitrate foreign lines.forced.srt" → "eng").</summary>
    private static string? LanguageOfMade(string? path)
    {
        var name = System.IO.Path.GetFileName(path ?? string.Empty);
        var at = name.IndexOf(".forced.", StringComparison.OrdinalIgnoreCase);
        var parts = (at < 0 ? name : name[..at]).Split('.');
        return parts.Length >= 3 ? parts[^2].ToLowerInvariant() : null;
    }

    /// <summary>The most lines of the title's own text tracks in a made track's language (read nightly), or 0 when not known.</summary>
    private int FullLinesBeside(TrackFixOut fix)
    {
        if (_facts == null || !Guid.TryParse(fix.ItemId, out var itemId) || _facts.Get(itemId) is not { } facts)
        {
            return 0;
        }

        var language = Language3(LanguageOfMade(fix.MadeFile));
        var own = _sources.GetMediaStreams(itemId)
            .Where(s => s.Type == MediaStreamType.Subtitle && s.IsTextSubtitleStream && !IsMade(s) && Language3(s.Language) == language)
            .Select(s => s.Index).ToHashSet();
        return facts.Subtitles.Where(f => own.Contains(f.Index)).Select(f => f.Lines).DefaultIfEmpty(0).Max();
    }

    /// <summary>
    /// [itemId]'s subtitle tracks that Nitrate made: from the changes kept (a track saved by an app
    /// as well), and files named as made tracks are named, earlier releases' names included.
    /// </summary>
    public IReadOnlyList<MadeTrackOut> MadeIn(Guid itemId)
    {
        var kept = All().Where(f => !f.Undone && f.MadeFile != null)
            .SelectMany(f => new[] { f.MadeFile! }.Concat(f.Copies ?? Array.Empty<string>()).Select(path => (path, f)))
            .GroupBy(p => p.path, StringComparer.Ordinal).ToDictionary(g => g.Key, g => g.First().f, StringComparer.Ordinal);
        return _sources.GetMediaStreams(itemId)
            .Where(s => s.Type == MediaStreamType.Subtitle && s.IsExternal && !string.IsNullOrEmpty(s.Path))
            .Select(s => kept.TryGetValue(s.Path!, out var f) ? new MadeTrackOut(s.Index, f.Kind, f.Id) : TrackPicking.MadeKind(s.Path) is { } k ? new MadeTrackOut(s.Index, k) : null)
            .OfType<MadeTrackOut>()
            .ToList();
    }

    /// <summary>Whether [stream] is a track Nitrate made (by its file's name; <see cref="MadeIn"/> also knows saved styled tracks).</summary>
    private static bool IsMade(MediaStream stream) => stream.IsExternal && TrackPicking.MadeKind(stream.Path) != null;

    /// <summary>
    /// The forced tracks among [sameLanguage] that say which lines are foreign to audio in their own
    /// language: those holding only part of what the full track [fullLines] has. One holding most
    /// lines translates everything, for audio in another language (a film with only foreign audio),
    /// so it is no sign that every line is foreign. Tracks Nitrate made are never evidence.
    /// </summary>
    private async Task<List<IReadOnlyList<RawCue>>> PartialForcedAsync(BaseItem item, IEnumerable<MediaStream> sameLanguage, int fullLines, bool priority, CancellationToken cancellationToken)
    {
        var forced = new List<IReadOnlyList<RawCue>>();
        foreach (var f in sameLanguage.Where(s => s.IsForced && !IsMade(s)))
        {
            var (t, e) = await _subtitles.ReadSubtitleTextAsync(item, f, cancellationToken, priority).ConfigureAwait(false);
            var cues = TrackPicking.Read(t, e).Cues;
            if (TrackPicking.Partial(cues.Count, fullLines))
            {
                forced.Add(cues);
            }
        }

        return forced;
    }

    /// <summary>
    /// Sets the default and forced tags of [itemId]'s tracks ([changes]: stream index, new default
    /// and forced, null to leave) in its Matroska file, in place.
    /// </summary>
    public async Task<TrackFixOut> FixTagsAsync(string user, Guid itemId, IReadOnlyList<(int Index, bool? Default, bool? Forced)> changes, CancellationToken cancellationToken)
    {
        var (item, path) = VideoOf(itemId);
        if (!path.EndsWith(".mkv", StringComparison.OrdinalIgnoreCase))
        {
            throw new TrackFixException("Only MKV files can be changed in place.");
        }

        if (changes.Count == 0)
        {
            throw new TrackFixException("No changes were asked for.");
        }

        var streams = _sources.GetMediaStreams(itemId).Where(s => !s.IsExternal).ToList();
        var mkv = Guard(() => MkvTags.Read(path));
        foreach (var change in changes)
        {
            var stream = streams.FirstOrDefault(s => s.Index == change.Index) ?? throw new TrackFixException($"The title has no track {change.Index} inside its file.");
            if (change.Index >= mkv.Count || !SameTrack(stream, mkv[change.Index]))
            {
                throw new TrackFixException("The file's tracks do not match what the server lists. Scan the library, then try again.");
            }
        }

        IReadOnlyList<MkvTrack> before = Array.Empty<MkvTrack>();
        await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
            () =>
            {
                before = Guard(() => MkvTags.Apply(path, changes.Select(c => new MkvTagChange(c.Index, c.Default, c.Forced)).ToList()));
                return Task.CompletedTask;
            },
            cancellationToken,
            priority: true).ConfigureAwait(false);

        var info = new FileInfo(path);
        var fix = new TrackFixOut(
            Guid.NewGuid().ToString("N"),
            _time.GetUtcNow().ToUnixTimeMilliseconds(),
            user,
            itemId.ToString("N", CultureInfo.InvariantCulture),
            "tags",
            path,
            changes.Select(c =>
            {
                var b = before[c.Index];
                return new TagChangeOut(c.Index, b.Default, b.Forced, c.Default ?? b.Default, c.Forced ?? b.Forced);
            }).ToList(),
            FileLength: info.Length,
            FileWritten: new DateTimeOffset(info.LastWriteTimeUtc).ToUnixTimeMilliseconds());
        Keep(fix);
        Rescan(item);
        _log.LogInformation("Track fixes: {User} changed the tags of {Path}", user, path);
        return fix;
    }

    /// <summary>How long a preview's lines are kept for making the track from them.</summary>
    public static readonly TimeSpan PreviewKept = TimeSpan.FromHours(1);

    /// <summary>
    /// Finds the lines a [kind] track ("signs" or "foreign") made from [itemId]'s full subtitle
    /// track [sourceIndex] would have, without writing anything: shown to the admin first, then
    /// made from these same lines (<see cref="MakeTrackAsync"/> with the preview's id), so listening
    /// runs once. Throws when no lines could be identified.
    /// </summary>
    public async Task<TrackPreviewOut> PreviewTrackAsync(Guid itemId, string kind, int sourceIndex, CancellationToken cancellationToken)
    {
        var picking = await PickAsync(itemId, kind, sourceIndex, cancellationToken).ConfigureAwait(false);
        var id = Guid.NewGuid().ToString("N");
        foreach (var old in _previews.Where(p => _time.GetUtcNow() - p.Value.At > PreviewKept).Select(p => p.Key).ToList())
        {
            _previews.TryRemove(old, out _);
        }

        _previews[id] = picking;
        return new TrackPreviewOut(
            id,
            picking.Picked.Select(p => new PreviewLineOut(p.Cue.StartMs, p.Cue.EndMs, TrackPicking.Plain(p.Cue.Text), p.Why)).ToList(),
            picking.Picked.GroupBy(p => p.Why).ToDictionary(g => g.Key, g => g.Count()),
            picking.Note);
    }

    /// <summary>
    /// Makes a [kind] track ("signs" or "foreign") from [itemId]'s full subtitle track [sourceIndex]
    /// and writes it beside the video: from a preview's lines when [previewId] names one for the same
    /// title, track and kind, else picked now. Throws when no lines could be identified.
    /// </summary>
    public async Task<TrackFixOut> MakeTrackAsync(string user, Guid itemId, string kind, int sourceIndex, CancellationToken cancellationToken, string? previewId = null)
    {
        var picking = previewId != null && _previews.TryRemove(previewId, out var kept) && kept.ItemId == itemId && kept.Kind == kind && kept.SourceIndex == sourceIndex
            ? kept
            : await PickAsync(itemId, kind, sourceIndex, cancellationToken).ConfigureAwait(false);
        var (item, path, full, picked, listeningNote) = (picking.Item, picking.Path, picking.Full, picking.Picked, picking.Note);
        var made = picking.Sup != null
            ? TrackPicking.MadeNames(path, MadeLanguage(picking.SourceLanguage), kind, "sup")[0]
            : MadePath(path, picking.SourceLanguage, kind, full.IsAss);
        if (MadeAlready(path, picking.SourceLanguage, kind))
        {
            throw new TrackFixException("A track made earlier is already beside this video. Undo it first to make it again.");
        }

        try
        {
            if (picking.Sup is { } sup)
            {
                await File.WriteAllBytesAsync(made, sup, cancellationToken).ConfigureAwait(false);
            }
            else
            {
            await using var file = new FileStream(made, FileMode.CreateNew, FileAccess.Write);
            await using var writer = new StreamWriter(file, new System.Text.UTF8Encoding(false));
            var script = TrackPicking.Write(full, picked.Select(p => p.Cue));
            await writer.WriteAsync(full.IsAss ? TrackPicking.MarkMade(script, kind == "signs" ? TrackPicking.MadeSigns : TrackPicking.MadeForeign) : script).ConfigureAwait(false);
            }
        }
        catch (UnauthorizedAccessException)
        {
            throw new TrackFixException("Jellyfin does not have permission to write to this title's folder.");
        }

        var (copies, copyNote) = CopyToVersions(item, path, made, picking.SourceLanguage, kind);
        var evidence = picked.GroupBy(p => p.Why).ToDictionary(g => g.Key, g => g.Count());
        var fix = new TrackFixOut(
            Guid.NewGuid().ToString("N"),
            _time.GetUtcNow().ToUnixTimeMilliseconds(),
            user,
            itemId.ToString("N", CultureInfo.InvariantCulture),
            kind,
            path,
            Array.Empty<TagChangeOut>(),
            MadeFile: made,
            Lines: picked.Count,
            Evidence: evidence,
            SourceLines: picking.SourceLines,
            Copies: copies.Count == 0 ? null : copies);
        Keep(fix);
        Rescan(item);
        RereadAfterRescan(item.Id, made, present: true);
        _log.LogInformation("Track fixes: {User} made {Made} ({Lines} lines){Listening}{Copies}", user, made, picked.Count, listeningNote == null ? string.Empty : "; " + listeningNote, copyNote == null ? string.Empty : "; " + copyNote);
        return fix;
    }


    /// <summary>The record kind holding each track's foreign-language stretches, for smart subtitle styling.</summary>
    public const string LinesKind = "linekinds";

    /// <summary>One stretch of a subtitle track that is another language (the apps style those lines their own way).</summary>
    public record LineSpanOut(long StartMs, long EndMs, string Kind);

    private record LinesRecord(string Version, IReadOnlyList<LineSpanOut> Spans, bool Heard);

    /// <summary>
    /// The stretches of [itemId]'s text subtitle track [index] spoken in another language: from the
    /// same-language hearing-impaired track's marks and any forced track (read from the server's
    /// copies, not the video), joined by what listening found when an admin made or previewed a
    /// foreign-lines track. Kept per file version and reused.
    /// </summary>
    public async Task<IReadOnlyList<LineSpanOut>> ForeignSpansAsync(Guid itemId, int index, CancellationToken cancellationToken)
    {
        var (item, _) = VideoOf(itemId);
        var streams = _sources.GetMediaStreams(itemId).ToList();
        var source = streams.FirstOrDefault(s => s.Index == index && s.Type == MediaStreamType.Subtitle && s.IsTextSubtitleStream)
            ?? throw new TrackFixException("The title has no such text subtitle track.");
        var key = $"{itemId:N}:{index}";
        var version = string.Join(';', new[] { item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture) }.Concat(streams.Select(s => $"{s.Index}:{s.Codec}:{s.Path}")));
        var kept = _db.Record(LinesKind, Owner, key) is { } json ? JsonSerializer.Deserialize<LinesRecord>(json, Json) : null;
        if (kept?.Version == version)
        {
            return kept.Spans;
        }

        var (text, extension) = await _subtitles.ReadSubtitleTextAsync(item, source, cancellationToken).ConfigureAwait(false);
        var full = TrackPicking.Read(text, extension);
        var sameLanguage = streams.Where(s => s.Type == MediaStreamType.Subtitle && s.Index != index && s.IsTextSubtitleStream && !IsMade(s) && Language3(s.Language) == Language3(source.Language)).ToList();
        IReadOnlyList<RawCue>? hearingImpaired = null;
        if (sameLanguage.FirstOrDefault(s => s.IsHearingImpaired || (s.Title ?? string.Empty).Contains("SDH", StringComparison.OrdinalIgnoreCase)) is { } hi)
        {
            var (t, e) = await _subtitles.ReadSubtitleTextAsync(item, hi, cancellationToken).ConfigureAwait(false);
            hearingImpaired = TrackPicking.Read(t, e).Cues;
        }

        var forced = await PartialForcedAsync(item, sameLanguage, full.Cues.Count, priority: false, cancellationToken).ConfigureAwait(false);

        var spans = TrackPicking.Foreign(full.Cues, hearingImpaired, forced, EnglishName(source.Language))
            .Select(p => new LineSpanOut(p.Cue.StartMs, p.Cue.EndMs, "foreign")).ToList();
        PutSpans(key, version, spans, heard: false);
        return spans;
    }

    /// <summary>Keeps what listening found for a track (from a preview or a made track), so smart styling shows those lines too.</summary>
    private void KeepHeard(Guid itemId, int index, IReadOnlyList<PickedCue> picked)
    {
        var (item, _) = VideoOf(itemId);
        var streams = _sources.GetMediaStreams(itemId).ToList();
        var key = $"{itemId:N}:{index}";
        var version = string.Join(';', new[] { item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture) }.Concat(streams.Select(s => $"{s.Index}:{s.Codec}:{s.Path}")));
        PutSpans(key, version, picked.Select(p => new LineSpanOut(p.Cue.StartMs, p.Cue.EndMs, "foreign")).ToList(), heard: true);
    }

    private void PutSpans(string key, string version, IReadOnlyList<LineSpanOut> spans, bool heard)
    {
        // What listening found outranks the subtitles-only reading of the same file version.
        if (!heard && _db.Record(LinesKind, Owner, key) is { } json && JsonSerializer.Deserialize<LinesRecord>(json, Json) is { Heard: true } earlier && earlier.Version == version)
        {
            return;
        }

        _db.PutRecord(LinesKind, Owner, key, JsonSerializer.Serialize(new LinesRecord(version, spans, heard), Json), _time.GetUtcNow().ToUnixTimeMilliseconds());
    }

    /// <summary>Where a made track goes: beside the video, named so Jellyfin reads its language, kind and forced flag.</summary>
    private static string MadePath(string video, string? language, string kind, bool ass)
    {
        return TrackPicking.MadeNames(video, MadeLanguage(language), kind, ass ? "ass" : "srt")[0];
    }

    private static string MadeLanguage(string? language) => string.IsNullOrWhiteSpace(language) ? "und" : language.ToLowerInvariant();

    /// <summary>Whether a [kind] track in [language] made earlier (under any name it has had, SRT or ASS) is beside [video].</summary>
    private static bool MadeAlready(string video, string? language, string kind) =>
        TrackPicking.MadeNames(video, MadeLanguage(language), kind, kind == "forced" ? "sup" : "srt").Any(File.Exists);

    /// <summary>The lines picked for a track, kept between a preview and making it.</summary>
    private sealed record Picking(Guid ItemId, string Kind, int SourceIndex, BaseItem Item, string Path, RawSubtitles Full, IReadOnlyList<PickedCue> Picked, string? Note, string? SourceLanguage, DateTimeOffset At, int SourceLines, byte[]? Sup = null);

    /// <summary>Picture subtitle codecs a forced track can be taken from (Blu-ray PGS).</summary>
    private static readonly HashSet<string> PgsCodecs = new(StringComparer.OrdinalIgnoreCase) { "pgssub", "hdmv_pgs_subtitle", "pgs", "sup" };

    /// <summary>The words a made forced track's lines have in the preview (pictures, not text).</summary>
    public const string ForcedPicture = "marked forced in the track";

    /// <summary>
    /// A forced track from [source], a Blu-ray picture track that marks its own forced subtitles:
    /// only those, as a <c>.sup</c> of their own (<see cref="PgsForced.ForcedOnly"/>).
    /// </summary>
    private async Task<Picking> PickForcedAsync(Guid itemId, BaseItem item, string path, MediaStream source, CancellationToken cancellationToken)
    {
        if (!PgsCodecs.Contains(source.Codec ?? string.Empty))
        {
            throw new TrackFixException("Forced subtitles can only be taken from a Blu-ray picture track (PGS).");
        }

        if (MadeAlready(path, source.Language, "forced"))
        {
            throw new TrackFixException("A track made earlier is already beside this video. Undo it first to make it again.");
        }

        byte[] sup;
        if (source.IsExternal && !string.IsNullOrEmpty(source.Path) && File.Exists(source.Path))
        {
            sup = await File.ReadAllBytesAsync(source.Path, cancellationToken).ConfigureAwait(false);
        }
        else
        {
            sup = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => ExtractSupAsync(path, source.Index, cancellationToken), cancellationToken, priority: true).ConfigureAwait(false)
                ?? throw new TrackFixException("The picture subtitles could not be read from the file.");
        }

        var (forced, shown) = PgsForced.ForcedOnly(sup);
        if (shown.Count == 0)
        {
            throw new TrackFixException("This track marks none of its subtitles as forced.");
        }

        var all = PgsForced.Read(sup).Count(s => s.Type == PgsForced.Pcs && PgsForced.Objects(s.Payload).Count > 0);
        var picked = shown.Select(s => new PickedCue(new RawCue(s.StartMs, s.EndMs, string.Empty), ForcedPicture)).ToList();
        var note = TrackPicking.Partial(picked.Count, all)
            ? null
            : $"The track marks {(int)Math.Round(100.0 * picked.Count / Math.Max(1, all))}% of its subtitles as forced, so this is close to a copy of it. Check it before making it.";
        return new Picking(itemId, "forced", source.Index, item, path, new RawSubtitles(Array.Empty<RawCue>(), null), picked, note, source.Language, _time.GetUtcNow(), all, forced);
    }

    /// <summary>Picture subtitle stream [index] of [path] as a <c>.sup</c> (copied, not converted).</summary>
    private async Task<byte[]?> ExtractSupAsync(string path, int index, CancellationToken cancellationToken)
    {
        if (_encoder == null)
        {
            return null;
        }

        var info = new System.Diagnostics.ProcessStartInfo(_encoder.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[] { "-v", "error", "-i", path, "-map", "0:" + index.ToString(CultureInfo.InvariantCulture), "-c", "copy", "-f", "sup", "-" })
        {
            info.ArgumentList.Add(arg);
        }

        using var process = System.Diagnostics.Process.Start(info) ?? throw new InvalidOperationException("ffmpeg did not start");
        _ = process.StandardError.ReadToEndAsync(cancellationToken);
        using var memory = new MemoryStream();
        await process.StandardOutput.BaseStream.CopyToAsync(memory, cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        return process.ExitCode == 0 && memory.Length > 0 ? memory.ToArray() : null;
    }

    private async Task<Picking> PickAsync(Guid itemId, string kind, int sourceIndex, CancellationToken cancellationToken)
    {
        if (kind is not ("signs" or "foreign" or "forced"))
        {
            throw new TrackFixException("Unknown kind of track.");
        }

        var (item, path) = VideoOf(itemId);
        var streams = _sources.GetMediaStreams(itemId).ToList();
        var source = streams.FirstOrDefault(s => s.Index == sourceIndex && s.Type == MediaStreamType.Subtitle)
            ?? throw new TrackFixException("The title has no such subtitle track.");
        if (kind == "forced")
        {
            return await PickForcedAsync(itemId, item, path, source, cancellationToken).ConfigureAwait(false);
        }
        if (!source.IsTextSubtitleStream)
        {
            throw new TrackFixException("Tracks can only be made from text subtitles, not picture-based ones.");
        }

        if (IsMade(source) || All().Any(f => !f.Undone && f.MadeFile != null && string.Equals(f.MadeFile, source.Path, StringComparison.Ordinal)))
        {
            throw new TrackFixException("This track was made by Nitrate. Make tracks from the title's own full subtitle track.");
        }

        var (text, extension) = await _subtitles.ReadSubtitleTextAsync(item, source, cancellationToken, priority: true).ConfigureAwait(false);
        var full = TrackPicking.Read(text, extension);
        if (MadeAlready(path, source.Language, kind))
        {
            throw new TrackFixException("A track made earlier is already beside this video. Undo it first to make it again.");
        }

        IReadOnlyList<PickedCue> picked;
        string? listeningNote = null;
        var untranslated = 0;
        if (kind == "signs")
        {
            var candidates = TrackPicking.Signs(full.Cues);
            var checks = 0;
            var kept = new List<PickedCue>();
            var unsure = new List<PickedCue>();
            foreach (var p in candidates)
            {
                if (!p.NeedsPicture)
                {
                    kept.Add(p);
                }
                else if (checks++ < MaxPictureChecks && await WritingOnScreenAsync(path, (p.Cue.StartMs + p.Cue.EndMs) / 2, cancellationToken).ConfigureAwait(false))
                {
                    kept.Add(p with { Why = p.Why + ", with writing on screen" });
                }
                else
                {
                    unsure.Add(p);
                }
            }

            // Those the picture didn't settle: a line with nobody speaking under it is not dialogue.
            if (unsure.Count > 0)
            {
                var audio = streams.Where(s => s.Type == MediaStreamType.Audio).OrderByDescending(s => s.IsDefault).FirstOrDefault();
                var heard = audio == null ? null : await ListenAsync(path, audio, unsure.Select(p => p.Cue).ToList(), Language1(audio.Language) ?? "en", cancellationToken).ConfigureAwait(false);
                if (heard?.Heard is { } lines)
                {
                    kept.AddRange(lines.Where(l => !l.Heard.Voice).Select(l => new PickedCue(l.Cue, unsure.First(p => p.Cue == l.Cue).Why + ", " + TrackPicking.NoVoice)));
                }
            }

            picked = kept.OrderBy(p => p.Cue.StartMs).ToList();
        }
        else
        {
            var language = source.Language;
            var audio = streams.Where(s => s.Type == MediaStreamType.Audio && Language3(s.Language) != null && Language3(s.Language) == Language3(language))
                .OrderByDescending(s => s.IsDefault).FirstOrDefault();
            var audioKnown = streams.Where(s => s.Type == MediaStreamType.Audio).All(s => Language3(s.Language) != null);
            if (Language3(language) != null && audio == null && audioKnown)
            {
                // Foreign lines go with audio in the subtitles' own language; with only other audio,
                // every line is foreign, and the full track (forced or not) is the one to show.
                throw new TrackFixException($"This title has no {EnglishName(language)} audio track, so a foreign-lines track would have nothing to go with. With its other audio, the full {EnglishName(language)} track is the one to use.");
            }

            var sameLanguage = streams.Where(s => s.Type == MediaStreamType.Subtitle && s.Index != sourceIndex && s.IsTextSubtitleStream && !IsMade(s) && Language3(s.Language) == Language3(language)).ToList();
            IReadOnlyList<RawCue>? hearingImpaired = null;
            var hi = sameLanguage.FirstOrDefault(s => s.IsHearingImpaired || (s.Title ?? string.Empty).Contains("SDH", StringComparison.OrdinalIgnoreCase));
            if (hi != null)
            {
                var (t, e) = await _subtitles.ReadSubtitleTextAsync(item, hi, cancellationToken, priority: true).ConfigureAwait(false);
                hearingImpaired = TrackPicking.Read(t, e).Cues;
            }

            var forced = await PartialForcedAsync(item, sameLanguage, full.Cues.Count, priority: true, cancellationToken).ConfigureAwait(false);

            picked = TrackPicking.Foreign(full.Cues, hearingImpaired, forced, EnglishName(source.Language));

            // Filling the gaps the subtitles leave by listening: lines spoken in a language other
            // than the audio track's own, in the audio track these subtitles follow (same language).
            var own = Language1(language);
            if (own == null || audio == null)
            {
                listeningNote = $"The audio was not listened to: this title has no {EnglishName(language)} audio track.";
            }
            else
            {
                var toListen = TrackPicking.ToListen(full.Cues, picked);
                var heard = await ListenAsync(path, audio, toListen, own, cancellationToken).ConfigureAwait(false);
                listeningNote = heard.Note;
                if (heard.Heard is { } lines)
                {
                    picked = picked.Concat(TrackPicking.ForeignByListening(lines)).OrderBy(p => p.Cue.StartMs).ToList();
                }
            }

            // Translated lines only: a line the full track shows as spoken, or only describes, is
            // meant to be understood by no one, so a forced track would add nothing (an existing
            // forced track's lines are kept as they are: someone chose them).
            var before = picked.Count;
            picked = picked.Where(p => p.Why == TrackPicking.FromForcedTrack || SubtitleLanguage.ReadsAs(p.Cue.Text, Language3(language)) != false).ToList();
            untranslated = before - picked.Count;
        }

        var note = string.Join(" ", new[]
        {
            untranslated switch
            {
                0 => null,
                1 => "1 line in another language was left out: the subtitles show it untranslated, so it is not meant to be understood.",
                _ => $"{untranslated} lines in another language were left out: the subtitles show them untranslated, so they are not meant to be understood.",
            },
            listeningNote,
            TrackPicking.Partial(picked.Count, full.Cues.Count) || picked.Count == 0
                ? null
                : $"This keeps {(int)Math.Round(100.0 * picked.Count / Math.Max(1, full.Cues.Count))}% of the full track's lines, so it is close to a copy of it. Check the lines before making it.",
        }.Where(n => n != null));
        if (picked.Count == 0)
        {
            throw new TrackFixException((kind == "signs"
                ? "No signs or songs could be identified in this subtitle track."
                : "No foreign-language lines could be identified from this title's subtitles or by listening to its audio.") + (note.Length == 0 ? string.Empty : " " + note));
        }

        if (kind == "foreign")
        {
            KeepHeard(itemId, sourceIndex, picked);
        }

        return new Picking(itemId, kind, sourceIndex, item, path, full, picked, note.Length == 0 ? null : note, source.Language, _time.GetUtcNow(), full.Cues.Count);
    }

    /// <summary>The longest styled script accepted from an app (a feature film's is well under a megabyte).</summary>
    public const int MaxStyledScript = 8 * 1024 * 1024;

    /// <summary>
    /// Saves an app's smart-styled script for [itemId]'s text subtitle track [sourceIndex] beside the
    /// video as <c>&lt;name&gt;.&lt;lang&gt;.Styled.ass</c>, for players other than Nitrate's: a new file
    /// (never over one), listed with the changes and removed again by Undo.
    /// </summary>
    public Task<TrackFixOut> SaveStyledAsync(string user, Guid itemId, int sourceIndex, string script)
    {
        if (string.IsNullOrWhiteSpace(script) || !script.TrimStart().StartsWith("[Script Info]", StringComparison.OrdinalIgnoreCase))
        {
            throw new TrackFixException("That is not a subtitle script.");
        }

        if (script.Length > MaxStyledScript)
        {
            throw new TrackFixException("The subtitle script is too large.");
        }

        var (item, path) = VideoOf(itemId);
        var source = _sources.GetMediaStreams(itemId).FirstOrDefault(s => s.Index == sourceIndex && s.Type == MediaStreamType.Subtitle)
            ?? throw new TrackFixException("The title has no such subtitle track.");
        var language3 = string.IsNullOrWhiteSpace(source.Language) ? "und" : source.Language.ToLowerInvariant();
        var made = System.IO.Path.Combine(System.IO.Path.GetDirectoryName(path)!, $"{System.IO.Path.GetFileNameWithoutExtension(path)}.{language3}.Styled.ass");
        if (File.Exists(made))
        {
            throw new TrackFixException("A styled track made earlier is already beside this video. Undo it first to save it again.");
        }

        try
        {
            File.WriteAllText(made, script, new System.Text.UTF8Encoding(false));
        }
        catch (UnauthorizedAccessException)
        {
            throw new TrackFixException("Jellyfin does not have permission to write to this title's folder.");
        }

        var lines = script.Split('\n').Count(l => l.StartsWith("Dialogue:", StringComparison.Ordinal));
        var fix = new TrackFixOut(Guid.NewGuid().ToString("N"), _time.GetUtcNow().ToUnixTimeMilliseconds(), user, itemId.ToString("N", CultureInfo.InvariantCulture),
            "styled", path, Array.Empty<TagChangeOut>(), MadeFile: made, Lines: lines);
        Keep(fix);
        Rescan(item);
        RereadAfterRescan(item.Id, made, present: true);
        _log.LogInformation("Track fixes: {User} saved a styled track {Made} ({Lines} lines)", user, made, lines);
        return Task.FromResult(fix);
    }

    /// <summary>Undoes change [id]: puts the tags back (only if the file is unchanged since), or removes the made track.</summary>
    public async Task<TrackFixOut> UndoAsync(string user, string id, CancellationToken cancellationToken)
    {
        var fix = All().FirstOrDefault(f => f.Id == id) ?? throw new TrackFixException("No such change.");
        if (fix.Undone)
        {
            throw new TrackFixException("This change has already been undone.");
        }

        if (fix.Kind == "tags")
        {
            if (!File.Exists(fix.Path))
            {
                throw new TrackFixException("The file is no longer there.");
            }

            var info = new FileInfo(fix.Path);
            if (info.Length != fix.FileLength || new DateTimeOffset(info.LastWriteTimeUtc).ToUnixTimeMilliseconds() != fix.FileWritten)
            {
                throw new TrackFixException("The file has changed since, so the earlier tags cannot be put back safely.");
            }

            await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
                () =>
                {
                    Guard(() => MkvTags.Apply(fix.Path, fix.Changes.Select(c => new MkvTagChange(c.Index, c.DefaultBefore, c.ForcedBefore)).ToList()));
                    return Task.CompletedTask;
                },
                cancellationToken,
                priority: true).ConfigureAwait(false);
        }
        else if (fix.MadeFile != null)
        {
            try
            {
                foreach (var file in new[] { fix.MadeFile }.Concat(fix.Copies ?? Array.Empty<string>()).Where(File.Exists))
                {
                    File.Delete(file);
                }
            }
            catch (UnauthorizedAccessException)
            {
                throw new TrackFixException("Jellyfin does not have permission to remove the track.");
            }
        }

        var undone = fix with { Undone = true };
        Keep(undone);
        if (Guid.TryParse(fix.ItemId, out var itemId) && _library.GetItemById(itemId) is { } item)
        {
            Rescan(item);
            if (fix.MadeFile != null)
            {
                RereadAfterRescan(itemId, fix.MadeFile, present: false);
            }

            // The copies beside the title's other versions: each version is rescanned and read again.
            if (fix.Copies is { Count: > 0 } copies)
            {
                foreach (var (version, versionPath) in OtherVersions(item, fix.Path))
                {
                    var stem = System.IO.Path.GetFileNameWithoutExtension(versionPath) + ".";
                    if (copies.FirstOrDefault(c => System.IO.Path.GetFileName(c).StartsWith(stem, StringComparison.Ordinal)) is { } copy)
                    {
                        Rescan(version);
                        RereadAfterRescan(version.Id, copy, present: false);
                    }
                }
            }
        }

        _log.LogInformation("Track fixes: {User} undid change {Id}", user, id);
        return undone;
    }

    private (BaseItem Item, string Path) VideoOf(Guid itemId)
    {
        var item = _library.GetItemById(itemId) ?? throw new TrackFixException("No such title.");
        if (item is not Video || string.IsNullOrEmpty(item.Path) || !File.Exists(item.Path))
        {
            throw new TrackFixException("The title's file could not be found on the server.");
        }

        return (item, item.Path);
    }

    /// <summary>Whether a server stream and a Matroska track are the same track (type, and language where both say).</summary>
    public static bool SameTrack(MediaStream stream, MkvTrack track)
    {
        var type = stream.Type switch
        {
            MediaStreamType.Video => 1,
            MediaStreamType.Audio => 2,
            MediaStreamType.Subtitle => 17,
            _ => -1,
        };
        if (type != track.Type)
        {
            return false;
        }

        var a = Language3(stream.Language);
        var b = Language3(track.Language);
        return a == null || b == null || a == b;
    }

    private static readonly Dictionary<string, string> Bibliographic = new(StringComparer.OrdinalIgnoreCase)
    {
        ["fre"] = "fra", ["ger"] = "deu", ["chi"] = "zho", ["dut"] = "nld", ["cze"] = "ces", ["gre"] = "ell", ["rum"] = "ron", ["may"] = "msa", ["per"] = "fas", ["ice"] = "isl", ["slo"] = "slk", ["wel"] = "cym",
    };

    /// <summary>A language code as ISO 639-1 ("eng" → "en"), as the speech model names languages; null when unknown.</summary>
    public static string? Language1(string? code)
    {
        var c = Language3(code);
        var culture = c == null ? null : CultureInfo.GetCultures(CultureTypes.NeutralCultures).FirstOrDefault(x => x.ThreeLetterISOLanguageName == c);
        return culture?.TwoLetterISOLanguageName is { Length: 2 } two ? two : null;
    }

    /// <summary>What listening gave: each line with what was heard under it, or why nothing was heard.</summary>
    private sealed record Listened(IReadOnlyList<(RawCue Cue, Nitrate.Companion.Hosting.Heard Heard)>? Heard, string? Note);

    /// <summary>Listens to <paramref name="lines"/> in <paramref name="audio"/> (the shell's speech models; one ffmpeg read of the track).</summary>
    private async Task<Listened> ListenAsync(string path, MediaStream audio, IReadOnlyList<RawCue> lines, string ownLanguage, CancellationToken cancellationToken)
    {
        if (lines.Count == 0)
        {
            return new Listened([], null);
        }

        if (_listening == null || _encoder == null)
        {
            return new Listened(null, "The audio was not listened to: this server's Companion needs a plugin update and a restart first.");
        }

        var why = await _listening.PrepareAsync(cancellationToken).ConfigureAwait(false);
        if (why != null)
        {
            return new Listened(null, "The audio was not listened to. " + why);
        }

        // Only the stretches under the lines are kept (a whole film's audio would be hundreds of MB).
        var wanted = lines.Select(c => (Start: Nitrate.Companion.Hosting.Listening.Sample(c.StartMs), End: Nitrate.Companion.Hosting.Listening.Sample(c.EndMs))).ToList();
        var pieces = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => AudioPiecesAsync(path, audio.Index, wanted, cancellationToken), cancellationToken, priority: true).ConfigureAwait(false);
        if (pieces == null)
        {
            return new Listened(null, "The audio could not be read.");
        }

        var heard = await _listening.HearAsync(pieces.Samples, pieces.Stretches, ownLanguage, cancellationToken).ConfigureAwait(false);
        return new Listened(lines.Zip(heard, (c, h) => (c, h)).ToList(), null);
    }

    /// <summary>The audio under each stretch, side by side in one array (16 kHz mono floats), with where each now starts and ends.</summary>
    private sealed record AudioPieces(float[] Samples, IReadOnlyList<(int Start, int End)> Stretches);

    private async Task<AudioPieces?> AudioPiecesAsync(string path, int streamIndex, IReadOnlyList<(int Start, int End)> wanted, CancellationToken cancellationToken)
    {
        var info = new System.Diagnostics.ProcessStartInfo(_encoder!.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[] { "-v", "error", "-i", path, "-map", "0:" + streamIndex.ToString(CultureInfo.InvariantCulture), "-ac", "1", "-ar", "16000", "-f", "f32le", "-" })
        {
            info.ArgumentList.Add(arg);
        }

        using var process = System.Diagnostics.Process.Start(info) ?? throw new InvalidOperationException("ffmpeg did not start");
        await using var registration = cancellationToken.Register(() =>
        {
            try
            {
                process.Kill(true);
            }
            catch (InvalidOperationException)
            {
            }
        });
        _ = process.StandardError.ReadToEndAsync(cancellationToken);
        var collected = AudioCollector.For(wanted);
        var buffer = new byte[1 << 16];
        var carry = 0;
        long position = 0;
        var stream = process.StandardOutput.BaseStream;
        int read;
        while ((read = await stream.ReadAsync(buffer.AsMemory(carry, buffer.Length - carry), cancellationToken).ConfigureAwait(false)) > 0)
        {
            var total = carry + read;
            var whole = total / 4;
            var floats = System.Runtime.InteropServices.MemoryMarshal.Cast<byte, float>(buffer.AsSpan(0, whole * 4));
            collected.Add(position, floats);
            position += whole;
            carry = total - (whole * 4);
            if (carry > 0)
            {
                Array.Copy(buffer, whole * 4, buffer, 0, carry);
            }

            if (collected.Done(position))
            {
                break;
            }
        }

        try
        {
            process.Kill(true);
        }
        catch (InvalidOperationException)
        {
        }

        return position == 0 ? null : new AudioPieces(collected.Samples, collected.Stretches);
    }

    /// <summary>A language code as ISO 639-2/T ("ja", "ja-JP", "jpn" → "jpn"); null for none or undetermined.</summary>
    public static string? Language3(string? code)
    {
        var c = code?.Trim().ToLowerInvariant().Split('-', '_')[0];
        if (string.IsNullOrEmpty(c) || c == "und")
        {
            return null;
        }

        if (c.Length == 2)
        {
            try
            {
                c = CultureInfo.GetCultureInfo(c).ThreeLetterISOLanguageName;
            }
            catch (CultureNotFoundException)
            {
                return c;
            }
        }

        return Bibliographic.TryGetValue(c, out var t) ? t : c;
    }

    /// <summary>A language's English name from its code ("eng" → "English"), for reading "[in English]" marks; English when unknown.</summary>
    public static string EnglishName(string? code)
    {
        var c = Language3(code);
        var culture = c == null ? null : CultureInfo.GetCultures(CultureTypes.NeutralCultures).FirstOrDefault(x => x.ThreeLetterISOLanguageName == c);
        return culture?.EnglishName ?? "English";
    }

    private static T Guard<T>(Func<T> run)
    {
        try
        {
            return run();
        }
        catch (MkvTagException e)
        {
            throw new TrackFixException(e.Message);
        }
        catch (UnauthorizedAccessException)
        {
            throw new TrackFixException("Jellyfin does not have permission to change this file.");
        }
        catch (IOException e)
        {
            throw new TrackFixException("The file could not be changed: " + e.Message);
        }
    }

    private void Keep(TrackFixOut fix) => _db.PutRecord(Kind, Owner, fix.Id, JsonSerializer.Serialize(fix, Json), fix.At);

    /// <summary>[item]'s other versions (other files of the same title) and their files, apart from [path].</summary>
    private IEnumerable<(BaseItem Item, string Path)> OtherVersions(BaseItem item, string path)
    {
        IReadOnlyList<MediaBrowser.Model.Dto.MediaSourceInfo> versions;
        try
        {
            versions = _sources.GetStaticMediaSources(item, false, null);
        }
        catch (Exception e) when (e is InvalidOperationException or ArgumentException)
        {
            yield break;
        }

        foreach (var v in versions.Where(v => !string.IsNullOrEmpty(v.Path) && !string.Equals(v.Path, path, StringComparison.Ordinal)))
        {
            if (Guid.TryParse(v.Id, out var id) && _library.GetItemById(id) is { } versionItem)
            {
                yield return (versionItem, v.Path!);
            }
        }
    }

    /// <summary>At most this many titles wait to be read on request; more wait for the nightly read.</summary>
    public const int MaxReadsWaiting = 200;

    private readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, byte> _toRead = new();
    private int _reading;

    /// <summary>
    /// Reads [itemId]'s subtitles soon, in the background, one title at a time: asked when an app
    /// wants a title not read yet, or read before its tracks changed, so its labels come from what
    /// the tracks hold within a minute or two rather than after the next nightly read.
    /// </summary>
    public void ReadSoon(Guid itemId)
    {
        if (_toRead.Count >= MaxReadsWaiting || !_toRead.TryAdd(itemId, 0))
        {
            return;
        }

        if (Interlocked.Exchange(ref _reading, 1) == 0)
        {
            _ = Task.Run(ReadWaitingAsync);
        }
    }

    private async Task ReadWaitingAsync()
    {
        try
        {
            while (_toRead.Keys.FirstOrDefault() is var next && next != Guid.Empty)
            {
                try
                {
                    if (_library.GetItemById(next) is { } item)
                    {
                        await _subtitles.MeasureTracksAsync(item, CancellationToken.None).ConfigureAwait(false);
                    }
                }
                catch (Exception e) when (e is not OutOfMemoryException)
                {
                    _log.LogInformation("Track kinds: could not read {Id}'s subtitles on request: {Message}", next, e.Message);
                }
                finally
                {
                    _toRead.TryRemove(next, out _);
                }
            }
        }
        finally
        {
            Interlocked.Exchange(ref _reading, 0);
            // One asked for while the last was finishing.
            if (!_toRead.IsEmpty && Interlocked.Exchange(ref _reading, 1) == 0)
            {
                _ = Task.Run(ReadWaitingAsync);
            }
        }
    }

    /// <summary>The longest two versions' running times may differ for a made track to be copied between them.</summary>
    public static readonly TimeSpan SameCut = TimeSpan.FromSeconds(2);

    /// <summary>
    /// Copies [made] beside [item]'s other versions (another file of the same title, a 4K copy say)
    /// whose running time matches within <see cref="SameCut"/>, so each version has the track; a
    /// version of another length (another cut) is left out, said in the returned note.
    /// </summary>
    private (List<string> Copies, string? Note) CopyToVersions(BaseItem item, string path, string made, string? language, string kind)
    {
        var copies = new List<string>();
        var skipped = new List<string>();
        IReadOnlyList<MediaBrowser.Model.Dto.MediaSourceInfo> versions;
        try
        {
            versions = _sources.GetStaticMediaSources(item, false, null);
        }
        catch (Exception e) when (e is InvalidOperationException or ArgumentException)
        {
            return (copies, null);
        }

        var own = versions.FirstOrDefault(v => string.Equals(v.Path, path, StringComparison.Ordinal));
        foreach (var version in versions.Where(v => !string.IsNullOrEmpty(v.Path) && !string.Equals(v.Path, path, StringComparison.Ordinal) && File.Exists(v.Path)))
        {
            if (own?.RunTimeTicks is not { } mine || version.RunTimeTicks is not { } theirs || Math.Abs(mine - theirs) > SameCut.Ticks)
            {
                skipped.Add(System.IO.Path.GetFileName(version.Path!));
                continue;
            }

            var copy = TrackPicking.MadeNames(version.Path!, MadeLanguage(language), kind, System.IO.Path.GetExtension(made).TrimStart('.'))[0];
            if (File.Exists(copy))
            {
                continue;
            }

            try
            {
                File.Copy(made, copy);
                copies.Add(copy);
                if (Guid.TryParse(version.Id, out var versionId) && _library.GetItemById(versionId) is { } versionItem)
                {
                    Rescan(versionItem);
                    RereadAfterRescan(versionId, copy, present: true);
                }
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                skipped.Add(System.IO.Path.GetFileName(version.Path!));
            }
        }

        return (copies, skipped.Count == 0 ? null : $"not copied beside {string.Join(", ", skipped)} (another length, or not writable)");
    }

    /// <summary>
    /// Whether [facts] still describe [itemId]'s subtitle streams: a track made or removed beside the
    /// video moves the others' indexes, so older readings would name the wrong tracks.
    /// </summary>
    public bool FactsCurrent(Guid itemId, Nitrate.Companion.Tracks.TrackFactsResult facts) =>
        _library.GetItemById(itemId) is not { } item || _subtitles.FactsVersion(item) is not { } now || now.Version == facts.Version;

    /// <summary>How long a title's rescan is waited for before its subtitles are read again.</summary>
    public static readonly TimeSpan RereadWait = TimeSpan.FromMinutes(3);

    /// <summary>
    /// Once Jellyfin's rescan has [madeFile] among the title's streams ([present]) or gone from them,
    /// reads the title's subtitles again, so its readings name the right tracks that minute, not the
    /// next night.
    /// </summary>
    private void RereadAfterRescan(Guid itemId, string? madeFile, bool present)
    {
        _ = Task.Run(async () =>
        {
            try
            {
                var until = _time.GetUtcNow() + RereadWait;
                while (_time.GetUtcNow() < until)
                {
                    await Task.Delay(TimeSpan.FromSeconds(3)).ConfigureAwait(false);
                    var there = _sources.GetMediaStreams(itemId).Any(s => s.IsExternal && string.Equals(s.Path, madeFile, StringComparison.Ordinal));
                    if (there == present && _library.GetItemById(itemId) is { } item)
                    {
                        await _subtitles.MeasureTracksAsync(item, CancellationToken.None).ConfigureAwait(false);
                        return;
                    }
                }

                _log.LogInformation("Track fixes: the rescan of {Id} did not finish in time; its subtitles are read again tonight", itemId);
            }
            catch (Exception e) when (e is not OutOfMemoryException)
            {
                _log.LogWarning("Track fixes: could not read {Id}'s subtitles again: {Message}", itemId, e.Message);
            }
        });
    }

    private void Rescan(BaseItem item)
    {
        if (_providers == null || _fileSystem == null)
        {
            return;
        }

        try
        {
            _providers.QueueRefresh(
                item.Id,
                new MetadataRefreshOptions(new DirectoryService(_fileSystem)) { MetadataRefreshMode = MetadataRefreshMode.Default, ImageRefreshMode = MetadataRefreshMode.None, ReplaceAllMetadata = false, ReplaceAllImages = false },
                RefreshPriority.High);
        }
        catch (Exception e) when (e is InvalidOperationException or ArgumentException)
        {
            _log.LogWarning("Track fixes: could not queue a rescan of {Name}: {Message}", item.Name, e.Message);
        }
    }

    private async Task<bool> WritingOnScreenAsync(string path, long atMs, CancellationToken cancellationToken)
    {
        if (_encoder == null)
        {
            return false;
        }

        var luma = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => FrameAsync(path, atMs, cancellationToken), cancellationToken, priority: true).ConfigureAwait(false);
        return luma != null && FrameText.HasWriting(luma, FrameText.Width, FrameText.Height);
    }

    private async Task<byte[]?> FrameAsync(string path, long atMs, CancellationToken cancellationToken)
    {
        var info = new System.Diagnostics.ProcessStartInfo(_encoder!.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[]
        {
            "-v", "error", "-ss", (atMs / 1000.0).ToString("0.###", CultureInfo.InvariantCulture), "-i", path,
            "-frames:v", "1", "-vf", $"scale={FrameText.Width}:{FrameText.Height},format=gray", "-f", "rawvideo", "-",
        })
        {
            info.ArgumentList.Add(arg);
        }

        using var process = System.Diagnostics.Process.Start(info) ?? throw new InvalidOperationException("ffmpeg did not start");
        await using var registration = cancellationToken.Register(() =>
        {
            try
            {
                process.Kill(true);
            }
            catch (InvalidOperationException)
            {
            }
        });
        using var memory = new MemoryStream();
        var errors = process.StandardError.ReadToEndAsync(cancellationToken);
        await process.StandardOutput.BaseStream.CopyToAsync(memory, cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        return memory.Length == FrameText.Width * FrameText.Height ? memory.ToArray() : null;
    }
}

/// <summary>Whether a small grey frame shows writing: the credits reader's marks and sharp edges, as text has.</summary>
public static class FrameText
{
    /// <summary>Frames are read at this width.</summary>
    public const int Width = 320;

    /// <summary>Frames are read at this height.</summary>
    public const int Height = 180;

    /// <summary>At least this share of the frame in bright marks.</summary>
    public const double MinMarks = 0.002;

    /// <summary>At least this share of mark edges crisp, as text is (glow and fire are soft).</summary>
    public const double MinSharp = 0.35;

    /// <summary>Whether [luma] (one byte per pixel) shows writing.</summary>
    public static bool HasWriting(byte[] luma, int width, int height)
    {
        var features = new Nitrate.Companion.Credits.CreditFeatureReader(width, height).Next(luma);
        return features.Marks >= MinMarks && features.Sharp >= MinSharp && features.Lines >= 1;
    }
}
