using System.Diagnostics;
using System.Globalization;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Credits;

/// <summary>
/// "Find scenes in the credits" (Dashboard → Scheduled tasks, nightly): reads the end of every
/// film and episode (films and episodes tagged as having a scene in the credits first, then the
/// other episodes newest first, up to <see cref="EpisodeBudget"/> of them a night) through the server's own ffmpeg
/// as 320×180 frames with colour, one per keyframe, backwards from the end until it's clearly back
/// in the film, then each boundary closer (<see cref="CreditReader"/>), in hardware when Jellyfin
/// decodes that codec in hardware (<see cref="HardwareDecoding"/>), measuring each frame as it
/// arrives (<see cref="CreditFeatureReader"/>: only the features are kept, never the pictures), and
/// keeps what <see cref="CreditFinder"/> decides, with the title's subtitle lines (the spoken-line
/// index) voting when it has them. Titles are checked once (again when their file changes), one file
/// read at a time across the file-reading tasks (<see cref="Nitrate.Companion.Scanning.FileReading"/>).
/// </summary>
public class CreditScanJob : IScheduledTask
{
    /// <summary>The frames' width.</summary>
    public const int Width = 320;

    /// <summary>The frames' height.</summary>
    public const int Height = 180;

    /// <summary>One frame every this long in readings kept from before keyframes (and in reports with nothing read yet).</summary>
    public const long IntervalMs = 1_000;

    /// <summary>Titles shorter than this have no credits worth reading.</summary>
    public const long MinRuntimeMs = 10 * 60_000;

    private static readonly string[] Stingers = { "aftercreditsstinger", "duringcreditsstinger" };
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, bool> Reading = new();
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, (DateTimeOffset At, Said Why)> Failed = new();
    private readonly CreditStore _store;
    private readonly ILibraryManager _library;
    private readonly IMediaEncoder _encoder;
    private readonly IMediaSourceManager? _sources;
    private readonly MediaBrowser.Controller.Configuration.IServerConfigurationManager? _config;
    private readonly MediaBrowser.Controller.MediaSegments.IMediaSegmentManager _segments;
    private readonly Nitrate.Companion.Lines.LineIndex _lines;
    private readonly ILogger<CreditScanJob> _log;
    private readonly Nitrate.Companion.Bars.BarStore _bars;
    private readonly Nitrate.Companion.Mix.MixStore _mix;

    private readonly Nitrate.Companion.Scanning.ReadFailures _failures;

    /// <summary>Asked before a file is read, so it is read once for every task that goes through the whole of it (<see cref="Nitrate.Companion.Scanning.TogetherReader"/> sets it).</summary>
    public Func<BaseItem, Nitrate.Companion.Scanning.TogetherFor, CancellationToken, Task>? Together { get; set; }

    /// <summary>Initializes a new instance of the <see cref="CreditScanJob"/> class.</summary>
    public CreditScanJob(CreditStore store, ILibraryManager library, IMediaEncoder encoder, MediaBrowser.Controller.MediaSegments.IMediaSegmentManager segments, Nitrate.Companion.Lines.LineIndex lines, ILogger<CreditScanJob> log, Nitrate.Companion.Storage.CompanionDb db, Nitrate.Companion.Bars.BarStore bars, Nitrate.Companion.Mix.MixStore mix, IMediaSourceManager? sources = null, MediaBrowser.Controller.Configuration.IServerConfigurationManager? config = null)
    {
        _bars = bars;
        _mix = mix;
        _sources = sources;
        _config = config;
        _failures = new Nitrate.Companion.Scanning.ReadFailures(db, "credits");
        _store = store;
        _library = library;
        _encoder = encoder;
        _segments = segments;
        _lines = lines;
        _log = log;
    }

    /// <inheritdoc />
    public string Name => "Find scenes in the credits";

    /// <inheritdoc />
    public string Key => "NitrateFindCreditScenes";

    /// <inheritdoc />
    public string Description => "Reads the end of films and episodes so every app can skip the final credits, and Nitrate can skip to scenes during and after them. Also measures the black bars inside each video, so Nitrate's subtitles sit in them from the first frame, and how each film's dialogue sits in its mix, for Nitrate's Mix panel and Fuller dialogue.";

    /// <inheritdoc />
    public string Category => "Nitrate Companion";

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => new[]
    {
        new TaskTriggerInfo { Type = TaskTriggerInfoType.DailyTrigger, TimeOfDayTicks = TimeSpan.FromHours(4).Ticks },
    };

    /// <summary>Whether [item] is read first: every film, and episodes tagged as having a scene.</summary>
    public static bool Wanted(BaseItem item) =>
        item is MediaBrowser.Controller.Entities.Movies.Movie ||
        item.Tags.Any(t => Stingers.Contains(t.Replace(" ", string.Empty, StringComparison.Ordinal).ToLowerInvariant()));

    /// <summary>
    /// How long a night's run spends on the other episodes (newest first): a library's episodes are
    /// read over several nights the first time, then only new ones. An admin's Check now on a show
    /// doesn't wait for it.
    /// </summary>
    public static readonly TimeSpan EpisodeBudget = TimeSpan.FromHours(2);

    /// <summary>The order a night's run reads [items] in: films and tagged episodes, then the other episodes newest first.</summary>
    public static IReadOnlyList<BaseItem> InReadingOrder(IEnumerable<BaseItem> items)
    {
        var list = items.ToList();
        return list.Where(Wanted)
            .Concat(list.Where(i => !Wanted(i) && i is MediaBrowser.Controller.Entities.TV.Episode).OrderByDescending(i => i.DateCreated))
            .ToList();
    }

    /// <summary>A title as log lines name it: an episode as <c>Westworld S01E02 "Chestnut"</c>, a film by its name.</summary>
    public static string Label(BaseItem item) => item is MediaBrowser.Controller.Entities.TV.Episode e
        ? Nitrate.Companion.Intros.IntroScanJob.Label(e)
        : item.Name + (item.ProductionYear is { } y ? " (" + y.ToString(CultureInfo.InvariantCulture) + ")" : string.Empty);

    /// <summary>Why [item]'s file couldn't be read last time, if it couldn't.</summary>
    public Nitrate.Companion.Scanning.ReadFailure? FailureOf(Guid item) => _failures.Get(item);

    /// <summary>Shows whose credits are being read now at an admin's asking.</summary>
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, bool> CheckingShows = new();

    /// <summary>Whether [seriesId]'s credits are being read now at an admin's asking.</summary>
    public static bool IsCheckingShow(Guid seriesId) => CheckingShows.ContainsKey(seriesId);

    /// <summary>
    /// Reads the credits of one show's episodes not read yet, now, in the background (an admin's
    /// Check now), each going before the nightly tasks' next file; earlier failures are forgotten.
    /// False when it's already being read.
    /// </summary>
    public bool CheckShowSoon(Guid seriesId)
    {
        if (!CheckingShows.TryAdd(seriesId, true))
        {
            return false;
        }

        _ = Task.Run(async () =>
        {
            try
            {
                var episodes = _library.GetItemList(new InternalItemsQuery
                {
                    AncestorIds = new[] { seriesId },
                    IncludeItemTypes = new[] { BaseItemKind.Episode },
                    Recursive = true,
                    IsVirtualItem = false,
                }).Where(e => !string.IsNullOrEmpty(e.Path)).OrderBy(e => e.ParentIndexNumber).ThenBy(e => e.IndexNumber).ToList();
                foreach (var e in episodes)
                {
                    _failures.Forget(e.Id);
                    var version = VersionOf(e);
                    if (!_store.Needs(e.Id, version) || (e.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond < MinRuntimeMs)
                    {
                        continue;
                    }

                    await ReadNightlyAsync(e, version, CancellationToken.None, priority: true).ConfigureAwait(false);
                }
            }
            catch (Exception e)
            {
                _log.LogWarning("Credit scenes: couldn't check {Series} now: {Message}", _library.GetItemById(seriesId)?.Name, e.Message);
            }
            finally
            {
                CheckingShows.TryRemove(seriesId, out _);
            }
        });
        return true;
    }

    /// <summary>A title reading for longer than this (or longer still for a large file) is named as slow in the log.</summary>
    public static readonly TimeSpan SlowAfter = TimeSpan.FromMinutes(5);

    /// <summary>What reading one title came to.</summary>
    private enum ReadOutcome
    {
        Read,
        Missing,
        Failed,
    }

    /// <summary>
    /// Reads one title the way a night's run does: a missing file noted (not a failure), a failed
    /// read remembered with why, as is one [title] stopped for reading too long.
    /// </summary>
    private async Task<ReadOutcome> ReadNightlyAsync(BaseItem item, string version, CancellationToken cancellationToken, Nitrate.Companion.Scanning.TitleRead? title = null, bool priority = false)
    {
        if (!File.Exists(item.Path))
        {
            _failures.Missing(item.Id, version);
            return ReadOutcome.Missing;
        }

        try
        {
            await ReadOneAsync(item, version, cancellationToken, priority).ConfigureAwait(false);
            _failures.Succeeded(item.Id);
            return ReadOutcome.Read;
        }
        catch (OperationCanceledException) when (title?.TimedOut == true)
        {
            // A file that hangs never holds up the night: it waits like one that couldn't be read.
            _failures.Failed(item.Id, version, why: title.TimedOutWhy);
            _log.LogWarning("Credit scenes: {Title} ({Path}) was {Why}", Label(item), item.Path, title.TimedOutWhy);
            Nitrate.Companion.Scanning.TaskLog.Write("Credit scenes", Label(item) + " was " + title.TimedOutWhy, warning: true);
            return ReadOutcome.Failed;
        }
        catch (Exception e) when (e is OperationCanceledException || (cancellationToken.IsCancellationRequested && title?.TimedOut != true))
        {
            throw;
        }
        catch (Exception e)
        {
            // One unreadable file never stops the rest; it waits a day, a week, then a month before another try.
            _failures.Failed(item.Id, version, why: Nitrate.Companion.Scanning.ReadFailedException.Of(e));
            _log.LogWarning("Credit scenes: couldn't read {Title} ({Path}): {Why}", Label(item), item.Path, e.Message);
            Nitrate.Companion.Scanning.TaskLog.Write("Credit scenes", "couldn't read " + Label(item) + ": " + e.Message, warning: true);
            return ReadOutcome.Failed;
        }
    }

    /// <summary>The file version a result is kept against.</summary>
    public static string VersionOf(BaseItem item) => item.Path + "|" + item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture);

    /// <summary>Whether [itemId] is being read for a report right now.</summary>
    public static bool IsReading(Guid itemId) => Reading.ContainsKey(itemId);

    /// <summary>Why a read for a report failed in the last 10 minutes (not tried again meanwhile), if it did.</summary>
    public static Said? RecentFailure(Guid itemId) =>
        Failed.TryGetValue(itemId, out var f) && DateTimeOffset.UtcNow - f.At < TimeSpan.FromMinutes(10) ? f.Why : null;

    /// <inheritdoc />
    public Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken) =>
        // One file read at a time across the file-reading tasks: the gate is taken per file (FileReading.Gate).
        RunAsync(progress, cancellationToken);

    /// <summary>
    /// The credits of [ids] alone, just added (<see cref="Nitrate.Companion.Tracks.NewTitleWork"/>):
    /// what is kept for other titles is left as it is.
    /// </summary>
    public Task ReadNewAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken) =>
        ReadCreditsAsync(Nitrate.Companion.Tracks.NewTitleWork.Items(_library, ids), new Progress<double>(), cancellationToken, ids);

    /// <summary>Measures the black bars of [ids], just added.</summary>
    public Task MeasureNewBarsAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken) =>
        MeasureBarsAsync(ForBars(Nitrate.Companion.Tracks.NewTitleWork.Items(_library, ids)), cancellationToken, ids);

    /// <summary>Measures how the dialogue of [ids], just added, sits in its mix.</summary>
    public Task MeasureNewMixAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken) =>
        MeasureMixAsync(ForMix(Nitrate.Companion.Tracks.NewTitleWork.Items(_library, ids)), cancellationToken, ids);

    private static IReadOnlyList<BaseItem> ForBars(IEnumerable<BaseItem> items) =>
        InReadingOrder(items.Where(i => !string.IsNullOrEmpty(i.Path) && (i.RunTimeTicks ?? 0) > 0));

    private static IReadOnlyList<BaseItem> ForMix(IEnumerable<BaseItem> items) =>
        InReadingOrder(items.Where(i => !string.IsNullOrEmpty(i.Path) && (i.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond >= MinRuntimeMs));

    /// <summary>
    /// Reads one title now, in the background (an admin's Credits check when its features aren't
    /// kept yet), as soon as the file being read now is done: it goes before the nightly tasks'
    /// next file; false when it's already being read.
    /// </summary>
    public bool ReadSoon(BaseItem item)
    {
        if (!Reading.TryAdd(item.Id, true))
        {
            return false;
        }

        _ = Task.Run(async () =>
        {
            try
            {
                await ReadOneAsync(item, VersionOf(item), CancellationToken.None, priority: true).ConfigureAwait(false);
                Failed.TryRemove(item.Id, out _);
            }
            catch (Exception e)
            {
                Failed[item.Id] = (DateTimeOffset.UtcNow, Nitrate.Companion.Scanning.ReadFailedException.Of(e));
                _log.LogWarning("Credit scenes: couldn't read {Name}: {Message}", item.Name, e.Message);
            }
            finally
            {
                Reading.TryRemove(item.Id, out _);
            }
        });
        return true;
    }

    /// <summary>[item]'s subtitle lines from [fromMs] as the dialogue vote takes them; null when none are indexed.</summary>
    public IReadOnlyList<DialogueLine>? Dialogue(Guid item, long fromMs, long toMs)
    {
        if (!(Plugin.Instance?.Configuration.EnableLines ?? true) || !_lines.Indexed(item))
        {
            return null;
        }

        return _lines.Cues(item, fromMs, toMs)
            .Select(c => new DialogueLine(c.Cue.StartMs, c.Cue.EndMs, c.Cue.Marks.HasFlag(Nitrate.Companion.Lines.CueMarks.Sung), c.Cue.Marks.HasFlag(Nitrate.Companion.Lines.CueMarks.Italic)))
            .ToList();
    }

    private async Task RunAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        var all = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
        });
        _store.KeepOnly(new HashSet<Guid>(all.Select(i => i.Id)));
        _failures.KeepOnly(new HashSet<Guid>(all.Select(i => i.Id)));
        await ReadCreditsAsync(all, progress, cancellationToken).ConfigureAwait(false);
        // Then the black bars inside each video, as their own run in the log.
        await MeasureBarsAsync(ForBars(all), cancellationToken).ConfigureAwait(false);
        // Then how each title's dialogue sits in its mix (films first), as its own run in the log.
        await MeasureMixAsync(ForMix(all), cancellationToken).ConfigureAwait(false);
        progress.Report(100);
    }

    private async Task ReadCreditsAsync(IReadOnlyList<BaseItem> all, IProgress<double> progress, CancellationToken cancellationToken, IReadOnlyCollection<Guid>? only = null)
    {
        var items = InReadingOrder(all.Where(i => !string.IsNullOrEmpty(i.Path) && (i.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond >= MinRuntimeMs)).ToList();
        var run = new Nitrate.Companion.Scanning.TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Credit scenes", only), _log, SlowAfter);
        // Only the titles not read for their current file count towards the progress shown.
        var work = items.Where(i => _store.Needs(i.Id, VersionOf(i)) && _failures.MayRead(i.Id, VersionOf(i))).ToList();
        run.Looked = items.Count;
        run.AlreadyDone = items.Count - work.Count;
        var missing = new List<BaseItem>();
        // Only time spent reading counts towards the episodes' allowance, not time waiting for other tasks.
        var onEpisodes = TimeSpan.Zero;
        var done = 0;
        foreach (var item in work)
        {
            cancellationToken.ThrowIfCancellationRequested();
            progress.Report(100.0 * done++ / Math.Max(1, work.Count));
            var version = VersionOf(item);
            if (!_store.Needs(item.Id, version) || !_failures.MayRead(item.Id, version))
            {
                // Read meanwhile, as a new title or at an admin's asking.
                run.AlreadyDone++;
                continue;
            }

            var episode = !Wanted(item);
            if (episode && onEpisodes >= EpisodeBudget)
            {
                // The rest wait for the next nights (newest first each night).
                run.Later++;
                continue;
            }

            using var title = run.Title(Label(item), item.Path, cancellationToken);
            var outcome = await ReadNightlyAsync(item, version, title.Token, title).ConfigureAwait(false);
            if (outcome == ReadOutcome.Missing)
            {
                missing.Add(item);
            }
            else if (outcome == ReadOutcome.Read)
            {
                run.Read++;
            }
            else
            {
                run.Failed++;
            }

            onEpisodes += episode ? title.Held : TimeSpan.Zero;
        }

        if (missing.Count > 0)
        {
            _log.LogWarning(
                "Credit scenes: {Count} titles' files aren't on disk, so they were skipped: {Titles}. A library scan drops them (or finds them again if a drive was away).",
                missing.Count,
                string.Join(", ", missing.GroupBy(i => i is MediaBrowser.Controller.Entities.TV.Episode e ? e.SeriesName ?? "?" : i.Name).OrderByDescending(g => g.Count()).Take(8).Select(g => g.Key + (g.Count() > 1 ? " " + g.Count().ToString(CultureInfo.InvariantCulture) : string.Empty))));
        }

        if (run.Later > 0)
        {
            _log.LogInformation("Credit scenes: {Left} episodes wait for the next nights ({Hours} h a night reading episodes)", run.Later, EpisodeBudget.TotalHours);
        }

        run.Finish();
    }

    /// <summary>
    /// How long a night's run spends measuring mixes: each title's sound is decoded whole (minutes a
    /// film, mostly reading the file), so a library is done over many nights the first time, films
    /// first, then only new files.
    /// </summary>
    public static readonly TimeSpan MixBudget = TimeSpan.FromHours(2);

    /// <summary>[item]'s mix, when measured for its current file (<see cref="Nitrate.Companion.Mix.MixResult.Sure"/> or not).</summary>
    public Nitrate.Companion.Mix.MixResult? MixOf(BaseItem item) =>
        _mix.Get(item.Id) is { } r && r.Version == VersionOf(item) ? r : null;

    private async Task MeasureMixAsync(IReadOnlyList<BaseItem> items, CancellationToken cancellationToken, IReadOnlyCollection<Guid>? only = null)
    {
        if (only == null)
        {
            _mix.KeepOnly(new HashSet<Guid>(items.Select(i => i.Id)));
        }

        var run = new Nitrate.Companion.Scanning.TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Dialogue mix", only), _log, SlowAfter);
        var work = items.Where(i => _mix.Needs(i.Id, VersionOf(i))).ToList();
        run.Looked = items.Count;
        run.AlreadyDone = items.Count - work.Count;
        var clock = Stopwatch.StartNew();
        foreach (var item in work)
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (!_mix.Needs(item.Id, VersionOf(item)))
            {
                // Measured meanwhile, as a new title.
                run.AlreadyDone++;
                continue;
            }

            if (clock.Elapsed >= MixBudget)
            {
                run.Later++;
                continue;
            }

            if (Together != null)
            {
                await Together(item, Nitrate.Companion.Scanning.TogetherFor.Whole, cancellationToken).ConfigureAwait(false);
                if (!_mix.Needs(item.Id, VersionOf(item)))
                {
                    run.Read++;
                    continue;
                }
            }

            try
            {
                using var title = run.Title(Label(item), item.Path, cancellationToken);
                var result = await MeasureMixAsync(item, title.Token).ConfigureAwait(false);
                run.Read++;
                run.Note(Label(item) + ": " + MixSaid(result));
            }
            catch (Exception e) when (e is not OperationCanceledException || !cancellationToken.IsCancellationRequested)
            {
                run.Failed++;
                run.Note("couldn't measure " + Label(item) + ": " + e.Message, warning: true);
            }
        }

        run.Finish();
    }

    /// <summary>A measurement as the log says it: "dialogue -20.9 LUFS, 8.1 dB under the title (subtitles)".</summary>
    public static string MixSaid(Nitrate.Companion.Mix.MixResult? result) => result switch
    {
        null => "file not found, or its sound couldn't be decoded",
        { Sure: false } => "too little speech to say",
        _ => string.Format(
            CultureInfo.InvariantCulture,
            "dialogue {0:0.0} LUFS, {1:0.0} dB under the title, {2:0.0} dB between quiet and loud conversations ({3})",
            result.DialogueLufs,
            result.TitleLufs - result.DialogueLufs,
            result.SpreadDb,
            result.SpeechFromSubtitles ? "speech from the subtitles" : "speech from the sound"),
    };

    private async Task<Nitrate.Companion.Mix.MixResult?> MeasureMixAsync(BaseItem item, CancellationToken cancellationToken)
    {
        if (!File.Exists(item.Path))
        {
            return null;
        }

        var channels = item.GetMediaStreams().FirstOrDefault(s => s.Type == MediaBrowser.Model.Entities.MediaStreamType.Audio)?.Channels ?? 2;
        var meter = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
            () => Nitrate.Companion.Mix.MixReader.ReadAsync(_encoder.EncoderPath, item.Path, channels, cancellationToken),
            cancellationToken).ConfigureAwait(false);
        return meter == null ? null : KeepMix(item, meter);
    }

    /// <summary>Whether [item]'s mix is to be measured (long enough, and not measured for its current file).</summary>
    public bool MixDue(BaseItem item) => ForMix(new[] { item }).Count > 0 && _mix.Needs(item.Id, VersionOf(item));

    /// <summary>Works out and keeps how [item]'s dialogue sits in its mix, from its sound as measured by [meter].</summary>
    public Nitrate.Companion.Mix.MixResult KeepMix(BaseItem item, Nitrate.Companion.Mix.MixMeter meter)
    {
        var lines = (Dialogue(item.Id, 0, long.MaxValue) ?? new List<DialogueLine>())
            .Where(l => !l.Sung)
            .Select(l => (l.StartMs, l.EndMs))
            .ToList();
        var result = Nitrate.Companion.Mix.MixFinder.Find(VersionOf(item), meter.Blocks, meter.Channels, lines, DateTimeOffset.UtcNow);
        _mix.Put(item.Id, result);
        return result;
    }

    /// <summary>
    /// How long a night's run spends measuring black bars (a few seconds a title: a library is done
    /// over a night or two the first time, then only new files).
    /// </summary>
    public static readonly TimeSpan BarBudget = TimeSpan.FromHours(1);

    private static readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, bool> MeasuringBars = new();

    /// <summary>[item]'s black bars, when measured for its current file (<see cref="Nitrate.Companion.Bars.BarResult.Sure"/> or not).</summary>
    public Nitrate.Companion.Bars.BarResult? BarsOf(BaseItem item) =>
        _bars.Get(item.Id) is { } r && r.Version == VersionOf(item) ? r : null;

    /// <summary>
    /// Measures [item]'s black bars now, in the background (it was played before the night got to
    /// it), going before the nightly tasks' next file; false when it's already being measured or can't be.
    /// </summary>
    public bool MeasureBarsSoon(BaseItem item)
    {
        if (string.IsNullOrEmpty(item.Path) || (item.RunTimeTicks ?? 0) <= 0 || !MeasuringBars.TryAdd(item.Id, true))
        {
            return false;
        }

        _ = Task.Run(async () =>
        {
            try
            {
                var result = await MeasureBarsAsync(item, CancellationToken.None, priority: true).ConfigureAwait(false);
                _log.LogInformation("Black bars: {Name} (played before the night got to it): {Said}", Label(item), BarsSaid(result));
                Nitrate.Companion.Scanning.TaskLog.Write("Black bars", Label(item) + " (played before the night got to it): " + BarsSaid(result));
            }
            catch (Exception e)
            {
                _log.LogWarning("Black bars: couldn't measure {Name}: {Message}", item.Name, e.Message);
            }
            finally
            {
                MeasuringBars.TryRemove(item.Id, out _);
            }
        });
        return true;
    }

    private async Task MeasureBarsAsync(IReadOnlyList<BaseItem> items, CancellationToken cancellationToken, IReadOnlyCollection<Guid>? only = null)
    {
        if (only == null)
        {
            _bars.KeepOnly(new HashSet<Guid>(items.Select(i => i.Id)));
        }

        var run = new Nitrate.Companion.Scanning.TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Black bars", only), _log, SlowAfter);
        var work = items.Where(i => _bars.Needs(i.Id, VersionOf(i))).ToList();
        run.Looked = items.Count;
        run.AlreadyDone = items.Count - work.Count;
        var clock = Stopwatch.StartNew();
        foreach (var item in work)
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (!_bars.Needs(item.Id, VersionOf(item)))
            {
                // Measured meanwhile, as a new title or when it was played.
                run.AlreadyDone++;
                continue;
            }

            if (clock.Elapsed >= BarBudget)
            {
                // The rest wait for the next nights (newest first each night).
                run.Later++;
                continue;
            }

            if (!MeasuringBars.TryAdd(item.Id, true))
            {
                continue;
            }

            try
            {
                using var title = run.Title(Label(item), item.Path, cancellationToken);
                var result = await MeasureBarsAsync(item, title.Token).ConfigureAwait(false);
                run.Read++;
                run.Note(Label(item) + ": " + BarsSaid(result));
                if (result is { Sure: true } r && (r.Top > 0 || r.Bottom > 0))
                {
                    run.Count("with bars inside the picture");
                }
            }
            catch (Exception e) when (e is not OperationCanceledException || !cancellationToken.IsCancellationRequested)
            {
                run.Failed++;
                run.Note("couldn't measure " + Label(item) + ": " + e.Message, warning: true);
            }
            finally
            {
                MeasuringBars.TryRemove(item.Id, out _);
            }
        }

        run.Finish();
    }

    /// <summary>A measurement as the log says it: "bars 12.8% above and 12.8% below", "no bars", "too dark to say".</summary>
    public static string BarsSaid(Nitrate.Companion.Bars.BarResult? result) => result switch
    {
        null => "file not found",
        { Sure: false } => "too dark to say",
        { Top: <= 0, Bottom: <= 0 } => "no bars",
        _ => string.Format(CultureInfo.InvariantCulture, "bars {0:0.0}% above and {1:0.0}% below", result.Top * 100, result.Bottom * 100),
    };

    private async Task<Nitrate.Companion.Bars.BarResult?> MeasureBarsAsync(BaseItem item, CancellationToken cancellationToken, bool priority = false)
    {
        var version = VersionOf(item);
        if (!File.Exists(item.Path))
        {
            return null;
        }

        var runtimeMs = (item.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var finder = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
            () => Nitrate.Companion.Bars.BarReader.ReadAsync(_encoder.EncoderPath, item.Path, runtimeMs, cancellationToken),
            cancellationToken,
            priority).ConfigureAwait(false);
        var bars = finder.Bars;
        var result = new Nitrate.Companion.Bars.BarResult(version, bars?.Top ?? 0, bars?.Bottom ?? 0, finder.Sure, DateTimeOffset.UtcNow);
        _bars.Put(item.Id, result);
        return result;
    }

    private async Task ReadOneAsync(BaseItem item, string version, CancellationToken cancellationToken, bool priority = false)
    {
        var before = _store.Get(item.Id)?.OutroStartMs;
        // One file read at a time; a requested read goes next.
        var result = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => FindAsync(item, version, cancellationToken), cancellationToken, priority).ConfigureAwait(false);
        // Rejected final credits stay rejected until the file itself changes.
        if (_store.Get(item.Id) is { OutroRejected: true } old && old.Version == version)
        {
            result = result with { OutroRejected = true };
        }

        _store.Put(item.Id, result);
        if (result.OutroStartMs != null && result.OutroStartMs != before)
        {
            // The final credits go to Jellyfin as an Outro segment (Segments/CompanionSegmentProvider).
            await _segments.RunSegmentPluginProviders(item, _library.GetLibraryOptions(item), true, cancellationToken).ConfigureAwait(false);
        }
    }

    private async Task<CreditResult> FindAsync(BaseItem item, string version, CancellationToken cancellationToken)
    {
        var runtimeMs = (item.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        if (runtimeMs < MinRuntimeMs || string.IsNullOrEmpty(item.Path) || !File.Exists(item.Path))
        {
            return new CreditResult(version, Array.Empty<CreditSkip>(), DateTimeOffset.UtcNow, Format: CreditResult.CurrentFormat);
        }

        var hardware = HardwareFor(item);
        var clock = Stopwatch.StartNew();
        var runs = 0;
        var inHardware = 0;
        var read = await CreditReader.ReadAsync(
            runtimeMs,
            async (request, ct) =>
            {
                var (run, used) = await HardwareDecoding.RunAsync(
                    hardware,
                    hw => DecodeAsync(item.Path, request, hw, ct),
                    r => r.Count,
                    why => _log.LogWarning("Credit scenes: {Name}: {Why}", item.Name, why)).ConfigureAwait(false);
                runs++;
                inHardware += used == null ? 0 : 1;
                return run;
            },
            from => Dialogue(item.Id, from, runtimeMs),
            cancellationToken).ConfigureAwait(false);
        clock.Stop();
        // Stopped part-way: what was read says nothing about the title.
        cancellationToken.ThrowIfCancellationRequested();
        var usedHardware = runs > 0 && inHardware == runs ? hardware?.Name : null;
        _log.LogInformation(
            "Credit scenes: {Name}: read {Back:0.0} min back in {Seconds:0.0} s, {Frames} frames decoded, {How}",
            item.Name,
            (runtimeMs - read.ReadFromMs) / 60_000.0,
            clock.Elapsed.TotalSeconds,
            read.Decoded,
            usedHardware ?? (hardware != null ? "software (" + hardware.Name + " failed)" : "software"));
        Nitrate.Companion.Scanning.TaskLog.Write(
            "Credit scenes",
            string.Format(CultureInfo.InvariantCulture, "{0}: read {1:0.0} min back in {2:0.0} s, {3} frames decoded", Label(item), (runtimeMs - read.ReadFromMs) / 60_000.0, clock.Elapsed.TotalSeconds, read.Decoded));
        _store.PutFrames(item.Id, CreditFrameSet.Of(version, read.ReadFromMs, read.Frames, read.Timeline, clock.ElapsedMilliseconds, read.Decoded, usedHardware));
        var decision = read.Decision;
        return new CreditResult(version, decision.Skips, DateTimeOffset.UtcNow, decision.OutroStartMs, decision.OutroStartMs == null ? null : runtimeMs, CreditResult.CurrentFormat);
    }

    /// <summary>How [item]'s video is decoded in hardware, by Jellyfin's settings; null for software.</summary>
    private HardwareChoice? HardwareFor(BaseItem item)
    {
        try
        {
            if (_config == null || _sources == null)
            {
                return null;
            }

            var options = MediaBrowser.Common.Configuration.EncodingConfigurationExtensions.GetEncodingOptions(_config);
            var video = _sources.GetMediaStreams(item.Id).FirstOrDefault(s => s.Type == MediaBrowser.Model.Entities.MediaStreamType.Video);
            return options == null || video == null
                ? null
                : HardwareDecoding.From(options).For(video.Codec, video.BitDepth, video.PixelFormat, OperatingSystem.IsWindows(), _encoder.SupportsHwaccel);
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogDebug("Credit scenes: no hardware decoding for {Name}: {Message}", item.Name, e.Message);
            return null;
        }
    }

    /// <summary>
    /// Decodes [request] of the file at [path] with the server's ffmpeg ([hardware] or software) and
    /// measures the frames as they arrive (320×180 yuv420p, one frame's bytes held at a time), each
    /// at its time from ffmpeg's <c>showinfo</c>.
    /// </summary>
    private async Task<CreditRun> DecodeAsync(string path, CreditDecodeRequest request, HardwareChoice? hardware, CancellationToken cancellationToken)
    {
        var info = new ProcessStartInfo(_encoder.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in Arguments(path, request, hardware))
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info) ?? throw new InvalidOperationException("ffmpeg didn't start");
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
        var times = System.Threading.Channels.Channel.CreateUnbounded<double>();
        var errors = new List<string>();
        var stderr = Task.Run(
            async () =>
            {
                try
                {
                    while (await process.StandardError.ReadLineAsync(cancellationToken).ConfigureAwait(false) is { } line)
                    {
                        if (ShowInfoTime(line) is { } t)
                        {
                            times.Writer.TryWrite(t);
                        }
                        else if (!line.Contains("Parsed_showinfo", StringComparison.Ordinal) && line.Length > 0)
                        {
                            lock (errors)
                            {
                                errors.Add(line);
                                if (errors.Count > 20)
                                {
                                    errors.RemoveAt(0);
                                }
                            }
                        }
                    }
                }
                finally
                {
                    times.Writer.TryComplete();
                }
            },
            CancellationToken.None);
        var builder = new CreditRunBuilder(Width, Height, request.FromMs, request.ToMs, request.MaxShift);
        await ReadFramesAsync(process.StandardOutput.BaseStream, Width, Height, async ct =>
        {
            // Frame k's time is showinfo's k-th line (written before the frame leaves the filters).
            return await times.Reader.WaitToReadAsync(ct).ConfigureAwait(false) && times.Reader.TryRead(out var t) ? request.FromMs + (long)Math.Round(t * 1000) : null;
        }, builder.Add, cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await stderr.ConfigureAwait(false);
        if (process.ExitCode != 0)
        {
            lock (errors)
            {
                throw new Nitrate.Companion.Scanning.ReadFailedException(Nitrate.Companion.Scanning.FfmpegErrors.Said(errors, process.ExitCode, "picture"));
            }
        }

        return builder.Build();
    }

    /// <summary>The time (s, from where decoding started) in one line of ffmpeg's <c>showinfo</c>; null for other lines.</summary>
    public static double? ShowInfoTime(string line)
    {
        var at = line.IndexOf(" pts_time:", StringComparison.Ordinal);
        if (at < 0 || !line.Contains("n:", StringComparison.Ordinal))
        {
            return null;
        }

        var start = at + " pts_time:".Length;
        var end = start;
        while (end < line.Length && !char.IsWhiteSpace(line[end]))
        {
            end++;
        }

        return double.TryParse(line.AsSpan(start, end - start), NumberStyles.Float, CultureInfo.InvariantCulture, out var t) ? t : null;
    }

    /// <summary>
    /// ffmpeg's arguments for [request] of [path]: [hardware]'s input arguments (frames come back
    /// in system memory), then either only keyframes (<c>-skip_frame nokey</c>, each frame passed
    /// through as decoded) or every frame (references only) thinned to <see cref="CreditDecodeRequest.Fps"/>;
    /// no deblocking (nothing a 320×180 frame shows); from <see cref="CreditDecodeRequest.FromMs"/>
    /// for as long as asked (to the end without <see cref="CreditDecodeRequest.ToMs"/>); each frame's
    /// time logged by <c>showinfo</c>; scaled by area averaging, as yuv420p.
    /// </summary>
    public static IReadOnlyList<string> Arguments(string path, CreditDecodeRequest request, HardwareChoice? hardware = null)
    {
        var args = new List<string> { "-hide_banner", "-nostdin", "-nostats", "-loglevel", "info" };
        if (hardware != null)
        {
            args.AddRange(hardware.Arguments);
        }

        args.AddRange(new[] { "-skip_frame", request.Fps <= 0 ? "nokey" : "noref", "-skip_loop_filter", "all" });
        args.AddRange(new[] { "-ss", Seconds(request.FromMs) });
        if (request.ToMs is { } to)
        {
            // A little past the end: keyframes are cut by their own times here, not by ffmpeg.
            args.AddRange(new[] { "-t", Seconds(Math.Max(1, to - request.FromMs) + 1_000) });
        }

        args.AddRange(new[] { "-i", path, "-an", "-sn", "-dn", "-fps_mode", "passthrough" });
        var thin = request.Fps > 0 ? $"fps={request.Fps.ToString(CultureInfo.InvariantCulture)}," : string.Empty;
        args.AddRange(new[] { "-vf", $"{thin}showinfo,scale={Width}:{Height}:flags=area,format=yuv420p", "-f", "rawvideo", "-pix_fmt", "yuv420p", "-" });
        return args;
    }

    private static string Seconds(long ms) => (ms / 1000.0).ToString("0.###", CultureInfo.InvariantCulture);

    /// <summary>
    /// Hands each yuv420p frame [width]×[height] read from [stream] to [frame] with its time from
    /// [timeOf] (asked as each frame arrives; null: no time for it, so it's left out), until the
    /// stream ends. One frame's bytes are held at a time.
    /// </summary>
    public static async Task ReadFramesAsync(Stream stream, int width, int height, Func<CancellationToken, Task<long?>> timeOf, CreditFrameSink frame, CancellationToken cancellationToken)
    {
        var buffer = new byte[(width * height) + (2 * (width / 2) * (height / 2))];
        while (true)
        {
            var read = 0;
            while (read < buffer.Length)
            {
                var n = await stream.ReadAsync(buffer.AsMemory(read), cancellationToken).ConfigureAwait(false);
                if (n == 0)
                {
                    return;
                }

                read += n;
            }

            if (await timeOf(cancellationToken).ConfigureAwait(false) is { } at)
            {
                frame(at, buffer);
            }
        }
    }

    /// <summary>Measures yuv420p frames [width]×[height] read from [stream] until it ends.</summary>
    public static async Task<IReadOnlyList<CreditFeatures>> ReadFramesAsync(Stream stream, int width, int height, double maxShift, CancellationToken cancellationToken)
    {
        var lumaSize = width * height;
        var chromaSize = (width / 2) * (height / 2);
        var buffer = new byte[lumaSize + (2 * chromaSize)];
        var reader = new CreditFeatureReader(width, height, maxShift);
        var frames = new List<CreditFeatures>();
        while (true)
        {
            var read = 0;
            while (read < buffer.Length)
            {
                var n = await stream.ReadAsync(buffer.AsMemory(read), cancellationToken).ConfigureAwait(false);
                if (n == 0)
                {
                    return frames;
                }

                read += n;
            }

            frames.Add(reader.Next(buffer.AsSpan(0, lumaSize), buffer.AsSpan(lumaSize, chromaSize), buffer.AsSpan(lumaSize + chromaSize, chromaSize)));
        }
    }
}

/// <summary>Takes one frame (its time, its yuv420p bytes, valid only during the call).</summary>
public delegate void CreditFrameSink(long atMs, ReadOnlySpan<byte> frame);
