using System.Diagnostics;
using System.Globalization;
using System.Runtime.InteropServices;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.MediaSegments;
using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Intros;

/// <summary>
/// "Find intros" (Dashboard → Scheduled tasks, nightly): reads the opening minutes of every
/// episode's sound once through the server's own ffmpeg, compares each season's episodes
/// (<see cref="IntroFinder"/>) and hands what it finds to Jellyfin as Intro segments
/// (<see cref="Segments.CompanionSegmentProvider"/>), with any "Previously on…" recap
/// (<see cref="RecapFinder"/>), so Skip Intro and Skip Recap work in every app. A season is looked at
/// again only when one of its episodes is new or changed, the rules changed, or a logo in it was
/// learned (<see cref="LogoBook"/>); fingerprints are kept, so that costs only the new file's read.
/// </summary>
public class IntroScanJob : IScheduledTask
{
    private readonly IntroStore _store;
    private readonly ILibraryManager _library;
    private readonly IMediaEncoder _encoder;
    private readonly IMediaSegmentManager _segments;
    private readonly ILogger<IntroScanJob> _log;
    private readonly Nitrate.Companion.Scanning.ReadFailures _failures;

    /// <summary>Asked before a file is read, so it is read once for every task that goes through the whole of it (<see cref="Nitrate.Companion.Scanning.TogetherReader"/> sets it).</summary>
    public Func<BaseItem, Nitrate.Companion.Scanning.TogetherFor, CancellationToken, Task>? Together { get; set; }

    /// <summary>The services' and studios' logos learned from this library.</summary>
    public LogoBook Logos { get; }

    /// <summary>Initializes a new instance of the <see cref="IntroScanJob"/> class.</summary>
    public IntroScanJob(IntroStore store, ILibraryManager library, IMediaEncoder encoder, IMediaSegmentManager segments, ILogger<IntroScanJob> log, Nitrate.Companion.Storage.CompanionDb db)
    {
        _failures = new Nitrate.Companion.Scanning.ReadFailures(db, "intros");
        Logos = new LogoBook(db);
        _store = store;
        _library = library;
        _encoder = encoder;
        _segments = segments;
        _log = log;
    }

    /// <inheritdoc />
    public string Name => "Find intros";

    /// <inheritdoc />
    public string Key => "NitrateFindIntros";

    /// <inheritdoc />
    public string Description => "Compares the opening minutes of each season's episodes and marks the intro they share, so Skip Intro works in every app.";

    /// <inheritdoc />
    public string Category => "Nitrate Companion";

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => new[]
    {
        new TaskTriggerInfo { Type = TaskTriggerInfoType.DailyTrigger, TimeOfDayTicks = TimeSpan.FromHours(1.5).Ticks },
    };

    /// <summary>The version of an episode's file the results belong to.</summary>
    public static string VersionOf(BaseItem item) => item.Path + "|" + item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture);

    /// <summary>An episode as log lines and reports name it: <c>Westworld S01E02 "Chestnut"</c>.</summary>
    public static string Label(Episode e) =>
        $"{e.SeriesName} S{(e.ParentIndexNumber ?? 0).ToString("00", CultureInfo.InvariantCulture)}E{(e.IndexNumber ?? 0).ToString("00", CultureInfo.InvariantCulture)} \"{e.Name}\"";

    /// <summary>Shows being checked now at an admin's asking (<see cref="CheckShowSoon"/>).</summary>
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, bool> Checking = new();

    /// <summary>Whether [seriesId] is being checked now at an admin's asking.</summary>
    public static bool IsChecking(Guid seriesId) => Checking.ContainsKey(seriesId);

    /// <summary>Why [item]'s file couldn't be read last time (the file isn't on disk, ffmpeg's reason…), if it couldn't.</summary>
    public Nitrate.Companion.Scanning.ReadFailure? FailureOf(Guid item) => _failures.Get(item);

    /// <summary>
    /// Checks one show again now, in the background (an admin's Check now): earlier failures are
    /// forgotten, files not read yet are read (each going before the nightly tasks' next file), and
    /// every season with two or more episodes is compared again. False when it's already being checked.
    /// </summary>
    public bool CheckShowSoon(Guid seriesId)
    {
        if (!Checking.TryAdd(seriesId, true))
        {
            return false;
        }

        _ = Task.Run(async () =>
        {
            try
            {
                var episodes = Episodes(seriesId);
                episodes.ForEach(e => _failures.Forget(e.Id));
                var show = Nitrate.Companion.Partners.EpisodeOrder.ForScanning(episodes, Nitrate.Companion.Partners.EpisodeOrder.Of);
                var whole = new Dictionary<Guid, uint[]>();
                foreach (var season in show.Seasons.Where(s => s.Count >= 2))
                {
                    await ScanSeasonAsync(show.Order, season, whole, CancellationToken.None, priority: true).ConfigureAwait(false);
                }
            }
            catch (Exception e)
            {
                _log.LogWarning("Intros: couldn't check {Series} now: {Message}", _library.GetItemById(seriesId)?.Name, e.Message);
            }
            finally
            {
                Checking.TryRemove(seriesId, out _);
            }
        });
        return true;
    }

    private List<Episode> Episodes(Guid? seriesId) => _library.GetItemList(new InternalItemsQuery
    {
        IncludeItemTypes = new[] { BaseItemKind.Episode },
        Recursive = true,
        IsVirtualItem = false,
        AncestorIds = seriesId is { } id ? new[] { id } : Array.Empty<Guid>(),
    }).OfType<Episode>().Where(e => !string.IsNullOrEmpty(e.Path)).ToList();

    /// <summary>Whether [e] has no sound track by what Jellyfin found in it (nothing to fingerprint); false when it doesn't know.</summary>
    public static bool NoSound(BaseItem e)
    {
        try
        {
            var streams = e.GetMediaStreams();
            return streams.Count > 0 && !streams.Any(s => s.Type == MediaBrowser.Model.Entities.MediaStreamType.Audio);
        }
        catch (Exception)
        {
            return false;
        }
    }

    /// <inheritdoc />
    public Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken) =>
        // One file read at a time across the file-reading tasks: the gate is taken per file (FileReading.Gate).
        RunAsync(progress, cancellationToken);

    /// <summary>
    /// The same for the episodes among [ids] alone, just added (<see cref="Nitrate.Companion.Tracks.NewTitleWork"/>):
    /// each is read and its season compared; what is kept for other shows is left as it is.
    /// </summary>
    public Task ReadNewAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken) =>
        RunAsync(new Progress<double>(), cancellationToken, ids);

    /// <summary>An episode reading for longer than this (or longer still for a large file) is named as slow in the log.</summary>
    public static readonly TimeSpan SlowAfter = TimeSpan.FromMinutes(2);

    private async Task RunAsync(IProgress<double> progress, CancellationToken cancellationToken, IReadOnlyCollection<Guid>? only = null)
    {
        List<Episode> episodes;
        if (only == null)
        {
            episodes = Episodes(null);
            _store.KeepOnly(new HashSet<Guid>(episodes.Select(e => e.Id)));
        }
        else
        {
            // The new episodes' whole shows: their seasons are what they're compared with.
            var added = Nitrate.Companion.Tracks.NewTitleWork.Items(_library, only).OfType<Episode>().Where(e => e.SeriesId != Guid.Empty).ToList();
            if (added.Count == 0)
            {
                return;
            }

            episodes = added.Select(e => e.SeriesId).Distinct().SelectMany(id => Episodes(id)).ToList();
        }

        var run = new Nitrate.Companion.Scanning.TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Intros", only), _log, SlowAfter);
        // Files the library lists but that aren't on disk (moved or renamed, not rescanned yet; a
        // drive away) are left out and named once below, not one warning each.
        var missing = new List<Episode>();
        var wanted = new HashSet<Guid>();
        foreach (var e in episodes)
        {
            var version = VersionOf(e);
            if (only?.Contains(e.Id) == false || !_store.Needs(e.Id, version) || !_failures.MayRead(e.Id, version))
            {
                continue;
            }

            if (File.Exists(e.Path))
            {
                wanted.Add(e.Id);
            }
            else
            {
                _failures.Missing(e.Id, version);
                missing.Add(e);
            }
        }

        // Each show's episodes in viewing order (specials where they aired: what recaps look back
        // through), and the files compared with each other: each season with the specials that aired
        // in it, then the unplaced specials together (Partners/EpisodeOrder.ForScanning).
        var shows = episodes
            .GroupBy(e => e.SeriesId)
            .Select(g => Nitrate.Companion.Partners.EpisodeOrder.ForScanning(g.ToList(), Nitrate.Companion.Partners.EpisodeOrder.Of))
            .ToList();
        var work = shows
            .SelectMany(show => show.Seasons
                .Select(season => (Show: show.Order, Season: season))
                .Where(x => x.Season.Count >= 2 && x.Season.Any(e => wanted.Contains(e.Id) || Outdated(e))))
            .ToList();
        run.Looked = only == null ? episodes.Count : episodes.Count(e => only.Contains(e.Id));
        run.AlreadyDone = run.Looked - wanted.Count - missing.Count;
        await CompareAsync(work, progress, cancellationToken).ConfigureAwait(false);
        if (only == null)
        {
            LearnLogos(shows.SelectMany(show => show.Seasons), cancellationToken);
            // Seasons with a logo just learned, from the fingerprints kept.
            await CompareAsync(
                shows.SelectMany(show => show.Seasons.Select(season => (Show: show.Order, Season: season))).Where(x => x.Season.Count >= 2 && x.Season.Any(Outdated)).ToList(),
                null,
                cancellationToken).ConfigureAwait(false);
        }

        // Whole-sound fingerprints are kept only for each show's last few episodes: the ones the
        // next new episode's recap is compared with.
        if (only == null)
        {
            _store.KeepWholeOnly(new HashSet<Guid>(shows.SelectMany(show => show.Order.TakeLast(RecapFrom)).Select(e => e.Id)));
            _failures.KeepOnly(new HashSet<Guid>(episodes.Select(e => e.Id)));
        }

        if (missing.Count > 0)
        {
            _log.LogWarning(
                "Intros: {Count} episodes' files aren't on disk, so they were skipped: {Shows}. A library scan drops them (or finds them again if a drive was away).",
                missing.Count,
                MissingSummary(missing));
        }

        run.Finish();
        progress.Report(100);
    }

    /// <summary>Whether [e] was compared by older rules, or before a logo in it was known (its file unchanged, so its fingerprint is kept).</summary>
    private bool Outdated(Episode e) => _store.Outdated(e.Id) && !_store.Needs(e.Id, VersionOf(e));

    private async Task CompareAsync(List<(List<Episode> Show, List<Episode> Season)> work, IProgress<double>? progress, CancellationToken cancellationToken)
    {
        var done = 0;
        foreach (var group in work.GroupBy(w => w.Show))
        {
            // Whole-episode fingerprints for recaps, only while this show is being looked at.
            var whole = new Dictionary<Guid, uint[]>();
            foreach (var (show, season) in group)
            {
                cancellationToken.ThrowIfCancellationRequested();
                progress?.Report(100.0 * done++ / Math.Max(1, work.Count));
                try
                {
                    await ScanSeasonAsync(show, season, whole, cancellationToken).ConfigureAwait(false);
                }
                catch (Exception e) when (e is OperationCanceledException || cancellationToken.IsCancellationRequested)
                {
                    throw;
                }
                catch (Exception e)
                {
                    _log.LogWarning("Intros: couldn't check {Series} season {Season}: {Message}", season[0].SeriesName, season[0].ParentIndexNumber, e.Message);
                }
            }
        }
    }

    /// <summary>
    /// Learns logos (<see cref="LogoBook"/>) from the start of each season's second episode (a first
    /// one is often made differently) and of an intro the season shares; seasons one is found in are
    /// marked to be compared again. Only seasons new or changed since are compared with the others.
    /// </summary>
    private void LearnLogos(IEnumerable<List<Episode>> seasons, CancellationToken cancellationToken)
    {
        var places = new List<(string Key, string Signature, Episode Episode, long StartMs, List<Episode> Season)>();
        foreach (var season in seasons)
        {
            var read = season.Where(e => _store.Get(e.Id)?.Version == VersionOf(e)).ToList();
            if (read.Count < 2)
            {
                continue;
            }

            void Add(string part, Episode e, long startMs)
            {
                var key = string.Create(CultureInfo.InvariantCulture, $"{e.SeriesId:N}|{season.Max(s => s.ParentIndexNumber)}|{part}");
                places.Add((key, string.Create(CultureInfo.InvariantCulture, $"{VersionOf(e)}|{startMs}"), e, startMs, season));
            }

            Add("start", read[1], 0);
            if (read.Skip(1).Append(read[0]).FirstOrDefault(e => _store.Get(e.Id)!.Intro is { StartMs: > 0 }) is { } with)
            {
                Add("intro", with, _store.Get(with.Id)!.Intro!.StartMs);
            }
        }

        Logos.KeepOnly(places.Select(p => p.Key).ToHashSet());
        if (places.All(p => Logos.Compared(p.Key, p.Signature)))
        {
            return;
        }

        var heads = new List<LogoHead>();
        var seasonOf = new Dictionary<LogoHead, List<Episode>>(ReferenceEqualityComparer.Instance);
        foreach (var p in places)
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (_store.Print(p.Episode.Id, VersionOf(p.Episode)) is not { } print)
            {
                continue;
            }

            var from = Math.Min(print.Length, (int)(p.StartMs / AudioPrint.FrameMs));
            var to = Math.Min(print.Length, from + (int)(LogoFinder.HeadMs / AudioPrint.FrameMs));
            var head = new LogoHead(p.Key, p.Signature, p.Episode.SeriesId, p.Episode.SeriesName ?? string.Empty, print[from..to]);
            heads.Add(head);
            seasonOf[head] = p.Season;
        }

        var before = Logos.Prints.Count;
        Logos.Learn(heads, holding => holding.SelectMany(h => seasonOf[h]).Distinct().ToList().ForEach(e => _store.CompareAgain(e.Id)), cancellationToken);
        if (Logos.Prints.Count > before)
        {
            _log.LogInformation("Intros: {Count} new logos heard in different shows, told apart from their intros", Logos.Prints.Count - before);
        }
    }

    /// <summary>Missing files by show, most first: <c>Xena: Warrior Princess 134, Noir 26</c> (and how many shows more).</summary>
    public static string MissingSummary(IReadOnlyList<Episode> missing)
    {
        var shows = missing.GroupBy(e => e.SeriesName ?? "?").OrderByDescending(g => g.Count()).ThenBy(g => g.Key, StringComparer.Ordinal).ToList();
        var named = string.Join(", ", shows.Take(8).Select(g => g.Key + " " + g.Count().ToString(CultureInfo.InvariantCulture)));
        return shows.Count > 8 ? named + " and " + (shows.Count - 8).ToString(CultureInfo.InvariantCulture) + " shows more" : named;
    }

    /// <summary>How many episodes before one its recap is looked for in (the previous season's too).</summary>
    public const int RecapFrom = 3;

    private async Task ScanSeasonAsync(List<Episode> show, List<Episode> season, Dictionary<Guid, uint[]> whole, CancellationToken cancellationToken, bool priority = false)
    {
        var prints = new List<uint[]>();
        var kept = new List<Episode>();
        foreach (var e in season)
        {
            var version = VersionOf(e);
            var print = _store.Print(e.Id, version);
            if (print == null)
            {
                // A file that couldn't be read waits a while before it's tried again (ReadFailures).
                if (!_failures.MayRead(e.Id, version))
                {
                    continue;
                }

                if (!File.Exists(e.Path))
                {
                    _failures.Missing(e.Id, version);
                    continue;
                }

                if (NoSound(e))
                {
                    // Nothing to compare: said once, and not tried again until the file changes.
                    if (_failures.Get(e.Id) is not { Missing: false } f || f.Version != version)
                    {
                        _log.LogWarning("Intros: skipped {Episode} ({Path}): it has no sound track", Label(e), e.Path);
                    }

                    _failures.Failed(e.Id, version, why: Said.It("read_no_audio_track", "no audio track"));
                    continue;
                }

                if (Together != null)
                {
                    await Together(e, Nitrate.Companion.Scanning.TogetherFor.Opening, cancellationToken).ConfigureAwait(false);
                    if (_store.Print(e.Id, version) is { } read)
                    {
                        prints.Add(read);
                        kept.Add(e);
                        continue;
                    }
                }

                // In a night's run, the read is timed and limited (Scanning/TaskRun).
                var run = Nitrate.Companion.Scanning.TaskRun.Current;
                using var title = run?.Title(Label(e), e.Path, cancellationToken);
                var token = title?.Token ?? cancellationToken;
                try
                {
                    print = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => ReadAsync(e, opening: true, token), token, priority).ConfigureAwait(false);
                    _store.SavePrint(e.Id, version, print);
                    _failures.Succeeded(e.Id);
                    if (run != null)
                    {
                        run.Read++;
                    }
                }
                catch (OperationCanceledException) when (title?.TimedOut == true)
                {
                    // A file that hangs never holds up the night: it waits like one that couldn't be read.
                    _failures.Failed(e.Id, version, why: title.TimedOutWhy);
                    _log.LogWarning("Intros: {Episode} ({Path}) was {Why}", Label(e), e.Path, title.TimedOutWhy);
                    run!.Failed++;
                    continue;
                }
                catch (Exception ex) when (ex is not OperationCanceledException && !cancellationToken.IsCancellationRequested)
                {
                    // One unreadable file never stops the rest of the season.
                    _failures.Failed(e.Id, version, why: Nitrate.Companion.Scanning.ReadFailedException.Of(ex));
                    _log.LogWarning("Intros: couldn't read {Episode} ({Path}): {Why}", Label(e), e.Path, ex.Message);
                    if (run != null)
                    {
                        run.Failed++;
                    }

                    continue;
                }
            }

            prints.Add(print);
            kept.Add(e);
        }

        var found = IntroFinder.Find(prints, Logos.Prints);
        if (Nitrate.Companion.Scanning.TaskRun.Current is { } compared)
        {
            compared.Count("seasons compared");
            compared.Count("episodes with an intro", found.Count(f => f != null));
            compared.Count("episodes without one", found.Count(f => f == null));
        }

        for (var i = 0; i < kept.Count; i++)
        {
            var e = kept[i];
            var before = _store.Get(e.Id);
            // A recap only needs finding for a new or changed episode: the others keep theirs, so a
            // season gaining an episode never has its earlier episodes' sound read again.
            var recap = before == null || before.Version != VersionOf(e)
                ? await RecapAsync(show, e, prints[i], found[i], whole, cancellationToken).ConfigureAwait(false)
                : RecapFinder.Beside(before.Recap, found[i]);
            // What people rejected stays rejected until the file itself changes.
            var same = before?.Version == VersionOf(e);
            // An intro found elsewhere (a logo was reported, and this is the show's own) is not the one rejected.
            var elsewhere = found[i] is { } f && before?.Intro is { } b && (f.StartMs >= b.EndMs || f.EndMs <= b.StartMs);
            _store.Put(e.Id, new IntroResult(VersionOf(e), found[i], DateTimeOffset.UtcNow, recap, same && !elsewhere && before!.IntroRejected, same && before!.RecapRejected, IntroFinder.Rules));
            // What Jellyfin holds changes with the times alone, and also when an intro given before is none after all.
            var (was, wasRecap) = (before?.Intro, before?.Recap);
            if ((found[i] == null ? was != null : !found[i]!.SameTimes(was)) || (recap == null ? wasRecap != null : !recap.SameTimes(wasRecap)))
            {
                // Jellyfin asks every segment provider again (others' segments are made afresh too).
                await _segments.RunSegmentPluginProviders(e, _library.GetLibraryOptions(e), true, cancellationToken).ConfigureAwait(false);
            }
        }
    }

    /// <summary>[episode]'s recap, from the <see cref="RecapFrom"/> episodes before it (read whole, kept in [whole] meanwhile).</summary>
    private async Task<Intro?> RecapAsync(List<Episode> show, Episode episode, uint[] opening, Intro? intro, Dictionary<Guid, uint[]> whole, CancellationToken cancellationToken)
    {
        var at = show.IndexOf(episode);
        if (at <= 0)
        {
            return null;
        }

        var earlier = new List<RecapFinder.Earlier>();
        foreach (var e in show.Skip(Math.Max(0, at - RecapFrom)).Take(Math.Min(RecapFrom, at)))
        {
            if (!whole.TryGetValue(e.Id, out var print))
            {
                try
                {
                    // Kept for the last few episodes of a show (KeepWholeOnly), read once each.
                    print = _store.Print(e.Id, VersionOf(e), whole: true);
                    if (print == null && Together != null)
                    {
                        await Together(e, Nitrate.Companion.Scanning.TogetherFor.WholeSound, cancellationToken).ConfigureAwait(false);
                        print = _store.Print(e.Id, VersionOf(e), whole: true);
                    }

                    if (print == null && _failures.MayRead(e.Id, VersionOf(e), "whole") && File.Exists(e.Path))
                    {
                        using var title = Nitrate.Companion.Scanning.TaskRun.Current?.Title(Label(e) + " (whole, for recaps)", e.Path, cancellationToken);
                        var token = title?.Token ?? cancellationToken;
                        try
                        {
                            print = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => ReadAsync(e, opening: false, token), token).ConfigureAwait(false);
                        }
                        catch (OperationCanceledException) when (title?.TimedOut == true)
                        {
                            throw new Nitrate.Companion.Scanning.ReadFailedException(title.TimedOutWhy);
                        }

                        // Kept only for the show's last few episodes, the ones a new episode is compared with.
                        if (show.IndexOf(e) >= show.Count - RecapFrom)
                        {
                            _store.SavePrint(e.Id, VersionOf(e), print, whole: true);
                        }

                        _failures.Succeeded(e.Id, "whole");
                    }

                    if (print == null)
                    {
                        continue;
                    }

                    whole[e.Id] = print;
                }
                catch (Exception ex) when (ex is not OperationCanceledException && !cancellationToken.IsCancellationRequested)
                {
                    _failures.Failed(e.Id, VersionOf(e), "whole", Nitrate.Companion.Scanning.ReadFailedException.Of(ex));
                    _log.LogWarning("Intros: couldn't read {Episode} ({Path}) for recaps: {Why}", Label(e), e.Path, ex.Message);
                    continue;
                }
            }

            earlier.Add(new RecapFinder.Earlier(print, _store.Get(e.Id)?.Intro));
        }

        return RecapFinder.Find(opening, intro, earlier);
    }

    private static long OpeningMs(Episode episode) =>
        IntroFinder.SearchMs(episode.RunTimeTicks is > 0 and var ticks ? ticks / TimeSpan.TicksPerMillisecond : 30 * 60_000);

    /// <summary>Whether [episode]'s sound is to be read whole for recaps (it has some, and no fingerprint of it is kept).</summary>
    public bool WholeSoundDue(Episode episode) =>
        !NoSound(episode) && _store.Print(episode.Id, VersionOf(episode), whole: true) == null && _failures.MayRead(episode.Id, VersionOf(episode), "whole");

    /// <summary>Keeps the fingerprints of [episode]'s sound, read whole ([samples], <see cref="AudioPrint.SampleRate"/> a second), and of its opening.</summary>
    public void KeepWholeSound(Episode episode, ReadOnlySpan<short> samples)
    {
        if (samples.Length == 0)
        {
            return;
        }

        var version = VersionOf(episode);
        if (_store.Print(episode.Id, version) == null)
        {
            _store.SavePrint(episode.Id, version, AudioPrint.Of(samples[..(int)Math.Min(samples.Length, OpeningMs(episode) * AudioPrint.SampleRate / 1000)]));
            _failures.Succeeded(episode.Id);
        }

        _store.SavePrint(episode.Id, version, AudioPrint.Of(samples), whole: true);
        _failures.Succeeded(episode.Id, "whole");
    }

    /// <summary>The fingerprint of [episode]'s sound: its opening (<see cref="IntroFinder.SearchMs"/>), or all of it.</summary>
    private async Task<uint[]> ReadAsync(Episode episode, bool opening, CancellationToken cancellationToken)
    {
        var runtimeMs = (episode.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var searchMs = opening ? OpeningMs(episode) : (runtimeMs > 0 ? runtimeMs + 60_000 : 4 * 60 * 60_000);
        var info = new ProcessStartInfo(_encoder.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[]
        {
            // Errors only on stderr: the reason, not the banner and stream lists.
            "-hide_banner", "-nostdin", "-loglevel", "error",
            "-t", (searchMs / 1000.0).ToString("0.###", CultureInfo.InvariantCulture),
            "-i", episode.Path,
            "-vn", "-sn", "-dn",
            "-ac", "1", "-ar", AudioPrint.SampleRate.ToString(CultureInfo.InvariantCulture),
            "-f", "s16le", "-",
        })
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
        var errors = process.StandardError.ReadToEndAsync(cancellationToken);
        using var output = new MemoryStream();
        await process.StandardOutput.BaseStream.CopyToAsync(output, cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        var log = await errors.ConfigureAwait(false);
        if (process.ExitCode != 0)
        {
            throw new Nitrate.Companion.Scanning.ReadFailedException(Nitrate.Companion.Scanning.FfmpegErrors.Said(new[] { log }, process.ExitCode, "audio"));
        }

        var bytes = output.ToArray();
        if (bytes.Length == 0)
        {
            throw new InvalidOperationException("no audio could be read from the file" + (log.Trim().Length > 0 ? " (ffmpeg: " + log.Trim().Split('\n')[0].Trim() + ")" : string.Empty));
        }

        return AudioPrint.Of(MemoryMarshal.Cast<byte, short>(bytes.AsSpan(0, bytes.Length & ~1)));
    }
}
