using System.Globalization;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.IO;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Lines;

/// <summary>
/// "Index spoken lines" (Dashboard → Scheduled tasks, nightly): reads the text subtitles of every
/// film and episode into the <see cref="LineIndex"/>, up to two languages per title. Only titles
/// new or changed since the last run are read; ones gone from the library are forgotten.
/// External subtitle files are read as they are. Embedded ones are read from the copy the server
/// already extracted (<see cref="IPathManager.GetSubtitlePath"/>, the folder Jellyfin keeps them in)
/// when there is one; only without one does the server extract them, reading the whole file, and
/// only then is the file-reading gate taken, so the first run over a large library takes a while.
/// It also measures every subtitle track of each new or changed file (lines, how they spread, how
/// long they're on screen; picture tracks from their packets) into the <see cref="Tracks.TrackFactsStore"/>,
/// so the apps can tell full subtitles from signs and songs by what they hold, not their labels.
/// </summary>
public class LineIndexJob : IScheduledTask
{
    /// <summary>Languages read per title.</summary>
    public const int MaxLanguages = 2;

    private readonly LineIndex _index;
    private readonly ILibraryManager _library;
    private readonly IMediaSourceManager _sources;
    private readonly ISubtitleEncoder _subtitles;
    private readonly IPathManager? _paths;
    private readonly ILogger<LineIndexJob> _log;

    private readonly Nitrate.Companion.Scanning.ReadFailures _failures;
    private readonly Nitrate.Companion.Scanning.ReadFailures _trackFailures;
    private readonly Nitrate.Companion.Tracks.TrackFactsStore? _facts;
    private readonly IMediaEncoder? _encoder;
    private readonly Nitrate.Companion.Storage.CompanionDb _db;

    /// <summary>Asked before a file is read, so it is read once for every task that goes through the whole of it (<see cref="Nitrate.Companion.Scanning.TogetherReader"/> sets it).</summary>
    public Func<BaseItem, Nitrate.Companion.Scanning.TogetherFor, CancellationToken, Task>? Together { get; set; }

    /// <summary>Initializes a new instance of the <see cref="LineIndexJob"/> class.</summary>
    public LineIndexJob(LineIndex index, ILibraryManager library, IMediaSourceManager sources, ISubtitleEncoder subtitles, ILogger<LineIndexJob> log, Nitrate.Companion.Storage.CompanionDb db, IPathManager? paths = null, Nitrate.Companion.Tracks.TrackFactsStore? facts = null, IMediaEncoder? encoder = null)
    {
        _paths = paths;
        _facts = facts;
        _encoder = encoder;
        _db = db;
        _failures = new Nitrate.Companion.Scanning.ReadFailures(db, "lines");
        _trackFailures = new Nitrate.Companion.Scanning.ReadFailures(db, "trackfacts");
        _index = index;
        _library = library;
        _sources = sources;
        _subtitles = subtitles;
        _log = log;
    }

    /// <inheritdoc />
    public string Name => "Index spoken lines";

    /// <inheritdoc />
    public string Key => "NitrateIndexSpokenLines";

    /// <inheritdoc />
    public string Description => "Reads the subtitles of films and episodes so Nitrate can search what people say and identify each subtitle track's kind (full, signs and songs, hearing-impaired) from its content.";

    /// <inheritdoc />
    public string Category => "Nitrate Companion";

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => new[]
    {
        new TaskTriggerInfo { Type = TaskTriggerInfoType.DailyTrigger, TimeOfDayTicks = TimeSpan.FromHours(3).Ticks },
    };

    /// <inheritdoc />
    public Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken) =>
        // One file read at a time across the file-reading tasks: the gate is taken per file (FileReading.Gate).
        RunAsync(progress, cancellationToken);

    /// <summary>
    /// The same for [ids] alone, just added (<see cref="Nitrate.Companion.Tracks.NewTitleWork"/>):
    /// what is kept for other titles is left as it is.
    /// </summary>
    public Task ReadNewAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken) =>
        RunAsync(new Progress<double>(), cancellationToken, ids);

    private async Task RunAsync(IProgress<double> progress, CancellationToken cancellationToken, IReadOnlyCollection<Guid>? only = null)
    {
        // Track kinds are read even with spoken lines switched off.
        var lines = Plugin.Instance?.Configuration.EnableLines ?? true;

        var items = only != null ? Nitrate.Companion.Tracks.NewTitleWork.Items(_library, only) : _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
        });
        if (only == null)
        {
            var present = new HashSet<Guid>(items.Select(i => i.Id));
            foreach (var gone in _index.Items().Where(id => !present.Contains(id)))
            {
                _index.Remove(gone);
            }

            _failures.KeepOnly(present);
            _trackFailures.KeepOnly(present);
            _facts?.KeepOnly(present);
        }

        var run = new Nitrate.Companion.Scanning.TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Spoken lines", only), _log, SlowAfter);
        // Only the titles with something to do count towards the progress shown.
        var work = items.Where(i => NeedsWork(i, lines)).ToList();
        run.Looked = items.Count;
        run.AlreadyDone = items.Count - work.Count;
        var done = 0;
        var copiesRedone = 0;
        foreach (var item in work)
        {
            cancellationToken.ThrowIfCancellationRequested();
            progress.Report(100.0 * done++ / Math.Max(1, work.Count));
            if (Together != null)
            {
                await Together(item, Nitrate.Companion.Scanning.TogetherFor.Whole, cancellationToken).ConfigureAwait(false);
            }

            using var title = run.Title(item.Name, item.Path, cancellationToken);
            var token = title.Token;
            var failed = false;

            // Each step: one that fails, or a title stopped for reading too long, never stops the rest.
            async Task Step(Func<Task> step, string what)
            {
                if (title.TimedOut)
                {
                    return;
                }

                try
                {
                    await step().ConfigureAwait(false);
                }
                catch (Exception) when (title.TimedOut)
                {
                    // It waits a day, a week, then a month, like a file that couldn't be read.
                    failed = true;
                    if (ToIndex(item) is { } index)
                    {
                        _failures.Failed(item.Id, index.Version, why: title.TimedOutWhy);
                    }

                    if (ToMeasure(item) && FactsVersion(item) is { } facts)
                    {
                        _trackFailures.Failed(item.Id, facts.Version, why: title.TimedOutWhy);
                    }

                    _log.LogWarning("Spoken lines: {Name} ({Path}) was {Why}", item.Name, item.Path, title.TimedOutWhy);
                }
                catch (Exception e) when (e is OperationCanceledException || cancellationToken.IsCancellationRequested)
                {
                    // Stopped (the server's own extraction says so with an error of its own), not a file that can't be read.
                    throw;
                }
                catch (Exception e)
                {
                    failed = true;
                    _log.LogWarning("{What} {Name}'s subtitles: {Message}", what, item.Name, e.Message);
                }
            }

            await Step(
                async () =>
                {
                    if (copiesRedone < MaxCopiesRedonePerNight && await TidyCopiesAsync(item, token).ConfigureAwait(false))
                    {
                        copiesRedone++;
                    }
                },
                "Subtitle copies: couldn't tidy").ConfigureAwait(false);
            if (lines)
            {
                await Step(() => IndexAsync(item, token), "Spoken lines: couldn't read").ConfigureAwait(false);
            }

            await Step(() => MeasureTracksAsync(item, token), "Track kinds: couldn't measure").ConfigureAwait(false);
            if (failed)
            {
                run.Failed++;
            }
            else if (title.Reads > 0)
            {
                run.Read++;
            }
            else
            {
                // Nothing needed reading after all (copies only recorded, say).
                run.AlreadyDone++;
            }
        }

        if (only == null)
        {
            await CatchUpAsync(items, cancellationToken).ConfigureAwait(false);
        }

        run.Finish();
        progress.Report(100);
    }

    /// <summary>The record that <see cref="CatchUpAsync"/> has been done on this server.</summary>
    public const string CatchUpKind = "trackfactscatchup";

    /// <summary>A track read with fewer lines than this is read again by the catch-up (what the apps call empty).</summary>
    public const int NearlyNoLines = 3;

    /// <summary>
    /// Once per server: subtitle files beside a video that were read as holding (nearly) nothing are read
    /// again, in case they were filled in since under the same name, which the library doesn't tell. Goes
    /// by the kept readings, so only those few files are opened and no other disk is woken.
    /// </summary>
    private async Task CatchUpAsync(IReadOnlyList<BaseItem> items, CancellationToken cancellationToken)
    {
        if (_facts == null || _db.Record(CatchUpKind, "server", "done") != null)
        {
            return;
        }

        var changed = 0;
        foreach (var item in items)
        {
            // Readings of another version are read again anyway.
            if (_facts.Get(item.Id) is not { } kept || !kept.Subtitles.Any(f => f.Lines < NearlyNoLines)
                || FactsVersion(item, onDisk: false) is not { } listed || listed.Version != kept.Version)
            {
                continue;
            }

            var again = new List<Tracks.SubtitleFacts>();
            foreach (var f in kept.Subtitles)
            {
                cancellationToken.ThrowIfCancellationRequested();
                var stream = f.Lines < NearlyNoLines ? listed.Streams.FirstOrDefault(s => s.Index == f.Index && s.IsExternal) : null;
                try
                {
                    again.Add(stream != null && File.Exists(stream.Path) && await MeasureBesideAsync(item, stream, kept.RuntimeMs, cancellationToken).ConfigureAwait(false) is { } now ? now : f);
                }
                catch (Exception e) when (e is not OperationCanceledException && !cancellationToken.IsCancellationRequested)
                {
                    _log.LogWarning("Track kinds: couldn't read {Name}'s {Path} again: {Message}", item.Name, stream?.Path, e.Message);
                    again.Add(f);
                }
            }

            if (!again.SequenceEqual(kept.Subtitles))
            {
                _facts.Put(item.Id, kept with { Subtitles = again, Checked = DateTimeOffset.UtcNow });
                changed++;
            }
        }

        _db.PutRecord(CatchUpKind, "server", "done", "true", DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
        _log.LogInformation("Track kinds: subtitle files once read as empty were read again; {Count} titles had changed", changed);
    }

    /// <summary>Measures one subtitle file beside the video; null when it can't be measured.</summary>
    private async Task<Tracks.SubtitleFacts?> MeasureBesideAsync(BaseItem item, MediaStream s, long runtimeMs, CancellationToken cancellationToken)
    {
        if (PictureCodecs.Contains(s.Codec ?? string.Empty))
        {
            // A picture subtitle file (.sup, .idx/.sub): small, its only stream read.
            return _encoder != null && !string.IsNullOrEmpty(s.Path) && File.Exists(s.Path)
                ? Tracks.TrackMeasure.FromPackets(s.Index, PacketsOf(await PacketsAsync(s.Path, cancellationToken).ConfigureAwait(false), 0), runtimeMs)
                : null;
        }

        return s.IsTextSubtitleStream
            ? Tracks.TrackMeasure.FromCues(s.Index, await ServerSrtAsync(item, s, cancellationToken, keepAll: true).ConfigureAwait(false), runtimeMs)
            : null;
    }

    /// <summary>A title reading for longer than this (or longer still for a large file) is named as slow in the log.</summary>
    public static readonly TimeSpan SlowAfter = TimeSpan.FromMinutes(2);

    /// <summary>At most this many titles a night have an ASS track read again to replace an SRT copy (the first nights after the change).</summary>
    public const int MaxCopiesRedonePerNight = 100;

    /// <summary>The record of which format each embedded text track of a title is kept in.</summary>
    public const string CopiesKind = "subtitlecopies";

    /// <summary>A title's kept copies, as recorded: the version they're for, and each track's format by stream index.</summary>
    public record CopiesRecord(string Version, IReadOnlyDictionary<int, string> Formats);

    /// <summary>
    /// The embedded ASS tracks of a title whose server copy is SRT only (made before tracks were kept
    /// in their own format): [hasCopy] says whether a copy in a format exists for a stream index.
    /// </summary>
    public static IReadOnlyList<int> SrtOnlyAss(IEnumerable<(int Index, string? Codec)> embeddedText, Func<int, string, bool> hasCopy) =>
        embeddedText.Where(s => NativeFormat(s.Codec) == "ass" && hasCopy(s.Index, "srt") && !hasCopy(s.Index, "ass") && !hasCopy(s.Index, "ssa"))
            .Select(s => s.Index).ToList();

    /// <summary>
    /// Once per title (and again when its file changes): an embedded ASS track whose server copy is
    /// SRT only gets an ASS copy (the media file read once more), and the SRT copy, which has lost the
    /// styles, is removed once the ASS copy is there; then the format of each track's copy is recorded.
    /// True when the media file was read.
    /// </summary>
    public async Task<bool> TidyCopiesAsync(BaseItem item, CancellationToken cancellationToken)
    {
        if (CopiesToTidy(item) is not { } tidy || _paths == null)
        {
            return false;
        }

        var (key, embedded, version) = tidy;

        string? Copy(int index, string ext) => CachedCandidates(_paths, key, index, new[] { ext }).FirstOrDefault(File.Exists);
        var redo = SrtOnlyAss(embedded.Select(s => (s.Index, (string?)s.Codec)), (i, ext) => Copy(i, ext) != null);
        foreach (var index in redo)
        {
            // The server makes and keeps the ASS copy as it extracts it.
            await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
                async () =>
                {
                    var made = await _subtitles.GetSubtitles(item, key, index, "ass", 0, 0, false, cancellationToken).ConfigureAwait(false);
                    await made.DisposeAsync().ConfigureAwait(false);
                    return true;
                },
                cancellationToken).ConfigureAwait(false);
            if (Copy(index, "ass") != null && Copy(index, "srt") is { } srt)
            {
                File.Delete(srt);
                File.Delete(srt + ".meta");
                _log.LogInformation("Subtitle copies: {Name} track {Index} kept as ASS (its SRT copy had lost the styling)", item.Name, index);
            }
        }

        var formats = embedded.ToDictionary(s => s.Index, s => NativeFormat(s.Codec));
        _db.PutRecord(CopiesKind, "server", key, System.Text.Json.JsonSerializer.Serialize(new CopiesRecord(version, formats)), DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
        return redo.Count > 0;
    }

    /// <summary>
    /// [item]'s copies to tidy (its id as the copies are kept, its embedded text tracks, their
    /// version), or null when there's nothing to do: done for this version already, or no file.
    /// </summary>
    private (string Key, List<MediaStream> Embedded, string Version)? CopiesToTidy(BaseItem item)
    {
        if (_paths == null || string.IsNullOrEmpty(item.Path))
        {
            return null;
        }

        var key = item.Id.ToString("N", CultureInfo.InvariantCulture);
        var embedded = _sources.GetMediaStreams(item.Id).Where(s => s.Type == MediaStreamType.Subtitle && s.IsTextSubtitleStream && !s.IsExternal).ToList();
        var version = string.Join(';', new[] { item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture) }.Concat(embedded.Select(s => $"{s.Index}:{s.Codec}")));
        return _db.Record(CopiesKind, "server", key) is { } kept && System.Text.Json.JsonSerializer.Deserialize<CopiesRecord>(kept)?.Version == version
            // The disk is asked last: a title already done never wakes it.
            || !File.Exists(item.Path)
            ? null
            : (key, embedded, version);
    }

    /// <summary>[item]'s subtitle tracks to index and their version, or null when they're indexed for this version already (or can't be read).</summary>
    private (IReadOnlyList<MediaStream> Streams, string Version)? ToIndex(BaseItem item)
    {
        // From what the library lists first, so a title already done never wakes its disk.
        return ToIndex(item, Listed) == null ? null : ToIndex(item, File.Exists);
    }

    private (IReadOnlyList<MediaStream> Streams, string Version)? ToIndex(BaseItem item, Func<string, bool> exists)
    {
        // A file the library still lists but that's gone from disk (renamed or replaced, not yet
        // rescanned) isn't asked about: the server's extraction would only fail on it.
        if (Readable(item.Path, Pick(_sources.GetMediaStreams(item.Id)), exists) is not { } streams)
        {
            return null;
        }

        var version = string.Join(
            ';',
            new[] { item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture) }.Concat(streams.Select(s => $"{s.Index}:{s.Language}:{s.Path}")));
        return !_index.NeedsIndex(item.Id, version) || !_failures.MayRead(item.Id, version) ? null : (streams, version);
    }

    /// <summary>Whether [item]'s tracks need measuring for their current version.</summary>
    private bool ToMeasure(BaseItem item) =>
        // From what the library lists first, so a title already done never wakes its disk.
        ToMeasure(item, onDisk: false) && ToMeasure(item, onDisk: true);

    private bool ToMeasure(BaseItem item, bool onDisk) =>
        _facts != null && FactsVersion(item, onDisk) is { } read && _facts.Needs(item.Id, read.Version) && _trackFailures.MayRead(item.Id, read.Version);

    /// <summary>Takes every file the library lists to be there, without asking (and so waking) its disk.</summary>
    private static bool Listed(string path) => true;

    /// <summary>Whether a night's run has anything to do for [item] (its copies, its spoken lines when [lines], its track kinds).</summary>
    private bool NeedsWork(BaseItem item, bool lines) => CopiesToTidy(item) != null || (lines && ToIndex(item) != null) || ToMeasure(item);

    /// <summary>Whether [item]'s own file has to be gone through for its text tracks (no copy of one kept yet), and for its picture tracks' packets.</summary>
    public (bool Text, bool Packets) WholeDue(BaseItem item)
    {
        var index = (Plugin.Instance?.Configuration.EnableLines ?? true) && ToIndex(item) is { } i ? i.Streams : Array.Empty<MediaStream>();
        var measure = ToMeasure(item) && FactsVersion(item) is { } f ? f.Streams : Array.Empty<MediaStream>();
        return (
            index.Concat(measure).Any(s => !s.IsExternal && s.IsTextSubtitleStream && Cached(item, s) == null),
            _encoder != null && measure.Any(s => !s.IsExternal && PictureCodecs.Contains(s.Codec ?? string.Empty)));
    }

    /// <summary>
    /// Indexes and measures [item] after its file was read for everything at once: its text tracks'
    /// copies are kept by then, and [packets] are its picture tracks'. One that can't be read has been
    /// noted as a failure, as on any night.
    /// </summary>
    public async Task KeepWholeAsync(BaseItem item, IReadOnlyDictionary<int, List<SubtitlePacket>>? packets, CancellationToken cancellationToken)
    {
        var index = (Plugin.Instance?.Configuration.EnableLines ?? true) ? IndexAsync : (Func<BaseItem, CancellationToken, Task>)((_, _) => Task.CompletedTask);
        foreach (var step in new[] { index, (i, token) => MeasureTracksAsync(i, token, packets) })
        {
            try
            {
                await step(item, cancellationToken).ConfigureAwait(false);
            }
            catch (Exception e) when (e is not OperationCanceledException && !cancellationToken.IsCancellationRequested)
            {
                _log.LogWarning("Spoken lines: couldn't read {Name}'s subtitles: {Message}", item.Name, e.Message);
            }
        }
    }

    /// <summary>Reads one title's subtitles, unless they're unchanged since last time.</summary>
    public async Task IndexAsync(BaseItem item, CancellationToken cancellationToken)
    {
        if (ToIndex(item) is not { } wanted)
        {
            return;
        }

        var (streams, version) = wanted;

        try
        {
            await ReadAsync(item, streams, version, cancellationToken).ConfigureAwait(false);
            _failures.Succeeded(item.Id);
        }
        catch (Exception e) when (e is not OperationCanceledException && !cancellationToken.IsCancellationRequested)
        {
            // Waits a day, a week, then a month before another try (or until the file changes).
            _failures.Failed(item.Id, version);
            throw;
        }
    }

    private async Task ReadAsync(BaseItem item, IReadOnlyList<MediaStream> streams, string version, CancellationToken cancellationToken)
    {
        var tracks = new List<(string? Language, IReadOnlyList<LineCue> Cues)>();
        foreach (var s in streams)
        {
            IReadOnlyList<LineCue> cues;
            if (!s.IsExternal && Cached(item, s) is { } cached)
            {
                // The server's own extracted copy: no need to read the media file.
                cues = SubtitleText.ParseAny(await File.ReadAllTextAsync(cached, cancellationToken).ConfigureAwait(false), Path.GetExtension(cached));
            }
            else if (s.IsExternal)
            {
                // A file beside the media: read as it is (the server converts it to SRT).
                cues = await ServerSrtAsync(item, s, cancellationToken).ConfigureAwait(false);
            }
            else
            {
                // Extracting reads the whole media file: one file read at a time (FileReading.Gate).
                cues = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => ServerSrtAsync(item, s, cancellationToken), cancellationToken).ConfigureAwait(false);
            }

            if (cues.Count > 0)
            {
                tracks.Add((s.Language, cues));
            }
        }

        _index.Replace(item.Id, version, tracks);
    }

    /// <summary>The codecs of picture-based subtitles, measured from their packets.</summary>
    public static readonly IReadOnlySet<string> PictureCodecs = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
    {
        "pgssub", "hdmv_pgs_subtitle", "pgs", "dvdsub", "dvd_subtitle", "vobsub", "dvbsub", "dvb_subtitle",
    };

    /// <summary>
    /// The version [item]'s subtitle readings are kept under (the file's date and running time, and
    /// each subtitle stream's index, codec and file) with the streams there are to read; null when
    /// the media file is gone. Readings of another version describe other stream indexes. Without
    /// [onDisk] the files the library lists are taken to be there, so no sleeping disk is woken.
    /// </summary>
    public (string Version, IReadOnlyList<MediaStream> Streams)? FactsVersion(BaseItem item, bool onDisk = true)
    {
        var all = _sources.GetMediaStreams(item.Id).Where(s => s.Type == MediaStreamType.Subtitle).ToList();
        if (Readable(item.Path, all, onDisk ? File.Exists : Listed) is not { } streams)
        {
            return null;
        }

        var runtimeMs = (item.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var version = string.Join(
            ';',
            new[] { item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture), runtimeMs.ToString(CultureInfo.InvariantCulture) }
                .Concat(streams.Select(s => $"{s.Index}:{s.Codec}:{s.Path}")));
        return (version, streams);
    }

    /// <summary>Measures every subtitle track of [item]'s file, unless unchanged since last time ([inside]: its own picture tracks' packets, when read already).</summary>
    public async Task MeasureTracksAsync(BaseItem item, CancellationToken cancellationToken, IReadOnlyDictionary<int, List<SubtitlePacket>>? inside = null)
    {
        // Already read (or nothing to read it with): told without waking the disk.
        if (_facts == null || !ToMeasure(item, onDisk: false))
        {
            return;
        }

        if (FactsVersion(item) is not { } read)
        {
            return;
        }

        var (version, streams) = read;
        var runtimeMs = (item.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        if (!_facts.Needs(item.Id, version) || !_trackFailures.MayRead(item.Id, version))
        {
            return;
        }

        try
        {
            var measured = new List<Tracks.SubtitleFacts>();
            // The video's own picture tracks, all listed in one read of the file when the first is met.
            foreach (var s in streams)
            {
                if (s.IsExternal)
                {
                    if (await MeasureBesideAsync(item, s, runtimeMs, cancellationToken).ConfigureAwait(false) is { } beside)
                    {
                        measured.Add(beside);
                    }

                    continue;
                }

                if (PictureCodecs.Contains(s.Codec ?? string.Empty))
                {
                    if (_encoder != null && !string.IsNullOrEmpty(item.Path))
                    {
                        inside ??= await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => PacketsAsync(item.Path, cancellationToken), cancellationToken).ConfigureAwait(false);
                        measured.Add(Tracks.TrackMeasure.FromPackets(s.Index, PacketsOf(inside, s.Index), runtimeMs));
                    }

                    continue;
                }

                if (!s.IsTextSubtitleStream)
                {
                    continue;
                }

                IReadOnlyList<LineCue> cues;
                if (Cached(item, s) is { } cached)
                {
                    cues = SubtitleText.ParseAny(await File.ReadAllTextAsync(cached, cancellationToken).ConfigureAwait(false), Path.GetExtension(cached), keepAll: true);
                }
                else
                {
                    cues = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => ServerSrtAsync(item, s, cancellationToken, keepAll: true), cancellationToken).ConfigureAwait(false);
                }

                measured.Add(Tracks.TrackMeasure.FromCues(s.Index, cues, runtimeMs));
            }

            _facts.Put(item.Id, new Tracks.TrackFactsResult(version, runtimeMs, measured, DateTimeOffset.UtcNow));
            _trackFailures.Succeeded(item.Id);
        }
        catch (Exception e) when (e is not OperationCanceledException && !cancellationToken.IsCancellationRequested)
        {
            _trackFailures.Failed(item.Id, version);
            throw;
        }
    }

    /// <summary>
    /// The raw text of a text subtitle stream of [item] and its kind ("ass" or "srt"), styling kept:
    /// an external file as it is, an embedded track from the server's extracted copy, else extracted
    /// by the server (ASS kept as ASS) under the file-reading gate ([priority]: before the nightly tasks).
    /// </summary>
    public async Task<(string Text, string Extension)> ReadSubtitleTextAsync(BaseItem item, MediaStream stream, CancellationToken cancellationToken, bool priority = false)
    {
        if (stream.IsExternal && !string.IsNullOrEmpty(stream.Path) && File.Exists(stream.Path))
        {
            var ext = Path.GetExtension(stream.Path).TrimStart('.').ToLowerInvariant();
            return (await File.ReadAllTextAsync(stream.Path, cancellationToken).ConfigureAwait(false), ext is "ass" or "ssa" ? "ass" : "srt");
        }

        if (!stream.IsExternal && Cached(item, stream, styled: true) is { } cached)
        {
            var ext = Path.GetExtension(cached).TrimStart('.').ToLowerInvariant();
            return (await File.ReadAllTextAsync(cached, cancellationToken).ConfigureAwait(false), ext is "ass" or "ssa" ? "ass" : "srt");
        }

        var format = NativeFormat(stream.Codec);
        return await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
            async () =>
            {
                var extracted = await _subtitles.GetSubtitles(item, item.Id.ToString("N", CultureInfo.InvariantCulture), stream.Index, format, 0, 0, false, cancellationToken).ConfigureAwait(false);
                await using (extracted.ConfigureAwait(false))
                {
                    using var reader = new StreamReader(extracted);
                    return (await reader.ReadToEndAsync(cancellationToken).ConfigureAwait(false), format);
                }
            },
            cancellationToken,
            priority).ConfigureAwait(false);
    }

    /// <summary>One subtitle packet: its stream's index in the file, start, duration and size.</summary>
    public readonly record struct SubtitlePacket(int Stream, long StartMs, long? DurationMs, int Bytes);

    private static List<(long StartMs, long? DurationMs, int Bytes)> PacketsOf(IReadOnlyDictionary<int, List<SubtitlePacket>> packets, int index) =>
        packets.TryGetValue(index, out var found) ? found.Select(p => (p.StartMs, p.DurationMs, p.Bytes)).ToList() : new();

    /// <summary>
    /// The packets of every subtitle stream in the file at [path], by stream index, from the server's
    /// ffprobe: no decoding. Listing any one stream goes through the whole file, so all are listed at once.
    /// </summary>
    private async Task<IReadOnlyDictionary<int, List<SubtitlePacket>>> PacketsAsync(string path, CancellationToken cancellationToken)
    {
        var info = new System.Diagnostics.ProcessStartInfo(_encoder!.ProbePath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[] { "-v", "error", "-select_streams", "s", "-show_entries", "packet=stream_index,pts_time,duration_time,size", "-of", "csv=p=0", path })
        {
            info.ArgumentList.Add(arg);
        }

        using var process = System.Diagnostics.Process.Start(info) ?? throw new InvalidOperationException("ffprobe didn't start");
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
        var errors = process.StandardError.ReadToEndAsync(cancellationToken);
        var packets = new Dictionary<int, List<SubtitlePacket>>();
        while (await process.StandardOutput.ReadLineAsync(cancellationToken).ConfigureAwait(false) is { } line)
        {
            if (ParsePacket(line) is { } p)
            {
                if (!packets.TryGetValue(p.Stream, out var stream))
                {
                    packets[p.Stream] = stream = new();
                }

                stream.Add(p);
            }
        }

        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        if (process.ExitCode != 0)
        {
            throw new InvalidOperationException("ffprobe: " + (await errors.ConfigureAwait(false)).Trim().Split('\n').LastOrDefault());
        }

        return packets;
    }

    /// <summary>One "stream_index,pts_time,duration_time,size" line of ffprobe's packet list; null when unreadable.</summary>
    public static SubtitlePacket? ParsePacket(string line)
    {
        var parts = line.Split(',');
        if (parts.Length < 4 || !int.TryParse(parts[0], NumberStyles.Integer, CultureInfo.InvariantCulture, out var stream)
            || !double.TryParse(parts[1], NumberStyles.Float, CultureInfo.InvariantCulture, out var start)
            || !int.TryParse(parts[3], NumberStyles.Integer, CultureInfo.InvariantCulture, out var size))
        {
            return null;
        }

        long? duration = double.TryParse(parts[2], NumberStyles.Float, CultureInfo.InvariantCulture, out var d) ? (long)(d * 1000) : null;
        return new(stream, (long)(start * 1000), duration, size);
    }

    /// <summary>
    /// [s]'s lines as the server extracts them, in the track's own format (<see cref="NativeFormat"/>):
    /// the server keeps that copy, so Make a track later reads the same copy, styling and all, without
    /// reading the media file again.
    /// </summary>
    private async Task<IReadOnlyList<LineCue>> ServerSrtAsync(BaseItem item, MediaStream s, CancellationToken cancellationToken, bool keepAll = false)
    {
        var format = s.IsExternal ? "srt" : NativeFormat(s.Codec);
        var stream = await _subtitles.GetSubtitles(item, item.Id.ToString("N", CultureInfo.InvariantCulture), s.Index, format, 0, 0, false, cancellationToken).ConfigureAwait(false);
        await using (stream.ConfigureAwait(false))
        {
            using var reader = new StreamReader(stream);
            return SubtitleText.ParseAny(await reader.ReadToEndAsync(cancellationToken).ConfigureAwait(false), "." + format, keepAll);
        }
    }

    /// <summary>The format a text subtitle codec keeps its styling in: "ass" for ASS/SSA, else "srt".</summary>
    public static string NativeFormat(string? codec) => (codec ?? string.Empty).ToLowerInvariant() is "ass" or "ssa" ? "ass" : "srt";

    /// <summary>
    /// The extensions of the server's extracted copies worth using for a track of [codec], best first:
    /// its own format first; for [styled] reading (Make a track) an ASS track only from an ASS copy,
    /// since an SRT copy has lost the styles and positions that tell signs from dialogue.
    /// </summary>
    public static IReadOnlyList<string> CachedExtensionsFor(string? codec, bool styled)
    {
        var native = NativeFormat(codec);
        if (native == "ass")
        {
            return styled ? new[] { "ass", "ssa" } : new[] { "ass", "ssa", "srt", "vtt" };
        }

        return SubtitleText.CachedExtensions;
    }

    /// <summary>
    /// The copy of embedded subtitle [stream] the server already extracted, if there is one and it's
    /// no older than the file: never asks for an extraction.
    /// </summary>
    private string? Cached(BaseItem item, MediaStream stream, bool styled = false)
    {
        if (_paths == null)
        {
            return null;
        }

        try
        {
            var extensions = CachedExtensionsFor(stream.Codec, styled);
            return CachedCopy(i => CachedCandidates(_paths, item.Id.ToString("N", CultureInfo.InvariantCulture), i, extensions), stream.Index, item.DateModified);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or ArgumentException or NotSupportedException)
        {
            return null;
        }
    }

    private static IEnumerable<string> CachedCandidates(IPathManager paths, string mediaSourceId, int index, IReadOnlyList<string> extensions)
    {
        foreach (var ext in extensions)
        {
            // Jellyfin passes the extension with its dot; without is tried too, in case that changes.
            foreach (var e in new[] { "." + ext, ext })
            {
                if (paths.GetSubtitlePath(mediaSourceId, index, e) is { Length: > 0 } path)
                {
                    yield return path;
                }
            }
        }
    }

    /// <summary>
    /// The first of [candidates] (for stream [index]) that exists, isn't empty and was written no
    /// earlier than the media file changed ([modified]); null when none.
    /// </summary>
    public static string? CachedCopy(Func<int, IEnumerable<string>> candidates, int index, DateTime modified) =>
        candidates(index).FirstOrDefault(p => File.Exists(p) && new FileInfo(p).Length > 0 && File.GetLastWriteTimeUtc(p) >= (modified.Kind == DateTimeKind.Local ? modified.ToUniversalTime() : modified));

    /// <summary>
    /// Of [streams], the ones there's something to read for: none (null) when the media file at
    /// [mediaPath] is gone, and a subtitle file beside it only while that file is there.
    /// </summary>
    public static IReadOnlyList<MediaStream>? Readable(string? mediaPath, IReadOnlyList<MediaStream> streams, Func<string, bool> exists)
    {
        if (string.IsNullOrEmpty(mediaPath) || !exists(mediaPath))
        {
            return null;
        }

        return streams.Where(s => !s.IsExternal || (!string.IsNullOrEmpty(s.Path) && exists(s.Path))).ToList();
    }

    /// <summary>
    /// Which subtitles to read: text ones (not forced, which hold only a few lines), one per
    /// language, plain before hearing-impaired, at most <see cref="MaxLanguages"/>.
    /// </summary>
    public static IReadOnlyList<MediaStream> Pick(IEnumerable<MediaStream> streams) =>
        streams
            .Where(s => s.Type == MediaStreamType.Subtitle && s.IsTextSubtitleStream && !s.IsForced)
            .OrderBy(s => s.IsHearingImpaired)
            .ThenBy(s => s.Index)
            .GroupBy(s => (s.Language ?? "und").ToLowerInvariant())
            .Select(g => g.First())
            .Take(MaxLanguages)
            .ToList();
}
