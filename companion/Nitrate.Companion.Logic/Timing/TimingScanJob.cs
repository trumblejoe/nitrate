using System.Diagnostics;
using System.Globalization;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Timing;

/// <summary>
/// "Check file timing" (Dashboard → Scheduled tasks, nightly): asks the server's own ffprobe
/// about the start of every film and episode (its streams' start times and the packets of the
/// first five minutes, no decoding) and keeps what <see cref="TimingFinder"/> finds, for Library
/// health. Each file is checked once (again when it changes), so later runs only look at new ones.
/// </summary>
public class TimingScanJob : IScheduledTask
{
    private readonly TimingStore _store;
    private readonly ILibraryManager _library;
    private readonly IMediaEncoder _encoder;
    private readonly ILogger<TimingScanJob> _log;

    private readonly Nitrate.Companion.Scanning.ReadFailures _failures;

    /// <summary>Initializes a new instance of the <see cref="TimingScanJob"/> class.</summary>
    public TimingScanJob(TimingStore store, ILibraryManager library, IMediaEncoder encoder, ILogger<TimingScanJob> log, Nitrate.Companion.Storage.CompanionDb db)
    {
        _failures = new Nitrate.Companion.Scanning.ReadFailures(db, "timing");
        _store = store;
        _library = library;
        _encoder = encoder;
        _log = log;
    }

    /// <inheritdoc />
    public string Name => "Check file timing";

    /// <inheritdoc />
    public string Key => "NitrateCheckTiming";

    /// <inheritdoc />
    public string Description => "Checks how each film and episode was made for problems that put audio and picture out of step (an offset at the start, gaps, faulty timestamps, a changing frame rate) or prevent players from skipping through it (no index), and lists them in Nitrate's Library health. It also measures the peak bitrate of large files for the apps' network check.";

    /// <inheritdoc />
    public string Category => "Nitrate Companion";

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => new[]
    {
        new TaskTriggerInfo { Type = TaskTriggerInfoType.DailyTrigger, TimeOfDayTicks = TimeSpan.FromHours(4.5).Ticks },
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

    /// <summary>A title reading for longer than this (or longer still for a large file) is named as slow in the log.</summary>
    public static readonly TimeSpan SlowAfter = TimeSpan.FromMinutes(2);

    private async Task RunAsync(IProgress<double> progress, CancellationToken cancellationToken, IReadOnlyCollection<Guid>? only = null)
    {
        var items = only != null ? Nitrate.Companion.Tracks.NewTitleWork.Items(_library, only) : _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
        });
        if (only == null)
        {
            _store.KeepOnly(new HashSet<Guid>(items.Select(i => i.Id)));
            _failures.KeepOnly(new HashSet<Guid>(items.Select(i => i.Id)));
        }

        var run = new Nitrate.Companion.Scanning.TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Timing check", only), _log, SlowAfter);
        static string VersionOf(BaseItem item) => item.Path + "|" + item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture);
        // Only the titles not checked for their current file count towards the progress shown. The disk
        // is asked last, so one holding only titles already checked is left asleep.
        var work = items.Where(i => !string.IsNullOrEmpty(i.Path) && _store.Needs(i.Id, VersionOf(i)) && _failures.MayRead(i.Id, VersionOf(i)) && File.Exists(i.Path)).ToList();
        run.Looked = items.Count;
        run.AlreadyDone = items.Count - work.Count;
        var done = 0;
        foreach (var item in work)
        {
            cancellationToken.ThrowIfCancellationRequested();
            progress.Report(100.0 * done++ / Math.Max(1, work.Count));
            var version = VersionOf(item);
            if (!_store.Needs(item.Id, version) || !_failures.MayRead(item.Id, version))
            {
                // Checked meanwhile, as a new title.
                run.AlreadyDone++;
                continue;
            }

            using var title = run.Title(item.Name, item.Path, cancellationToken);
            var token = title.Token;
            try
            {
                var probe = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => ProbeAsync(item.Path, token), token).ConfigureAwait(false);
                var (streams, packets) = TimingFinder.Parse(probe);
                var issues = TimingFinder.Find(streams, packets).ToList();
                if (MatroskaIndex.Seekable(item.Path) == false)
                {
                    issues.Add(new TimingIssue(
                        "no-seek-index", null, null,
                        "The file has no index for skipping where players look for one, so skipping back or forward restarts it or does nothing on Android. Nitrate offers to have the server repackage it during playback; remuxing the file (with mkvmerge) fixes it permanently."));
                }

                BitratePeaks? peaks = null;
                try
                {
                    peaks = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => PeaksAsync(item, token), token).ConfigureAwait(false);
                }
                catch (Exception e) when (e is not OperationCanceledException && !cancellationToken.IsCancellationRequested)
                {
                    _log.LogInformation("Timing check: couldn't measure the bitrate of {Name}: {Message}", item.Name, e.Message);
                }

                _store.Put(item.Id, new TimingResult(version, issues, DateTimeOffset.UtcNow, TimingResult.CurrentFormat, peaks));
                run.Read++;
            }
            catch (OperationCanceledException) when (title.TimedOut)
            {
                // A file that hangs never holds up the night: it waits like one that couldn't be read.
                _failures.Failed(item.Id, version);
                _log.LogWarning("Timing check: {Name} ({Path}) was {Why}", item.Name, item.Path, title.TimedOutWhy);
                run.Failed++;
            }
            catch (Exception e) when (e is OperationCanceledException || cancellationToken.IsCancellationRequested)
            {
                throw;
            }
            catch (Exception e)
            {
                // One unreadable file never stops the rest; it waits a day, a week, then a month before another try.
                _failures.Failed(item.Id, version);
                _log.LogWarning("Timing check: couldn't read {Name}: {Message}", item.Name, e.Message);
                run.Failed++;
            }
        }

        run.Finish();
        progress.Report(100);
    }

    /// <summary>Files under this average aren't worth a whole read for their peaks (Matroska's are measured anyway: it's cheap).</summary>
    private const long PacketReadFromBps = 20_000_000;

    /// <summary>
    /// [item]'s peak bitrate: a Matroska file from its cluster sizes (a few bytes read per cluster),
    /// another file of <see cref="PacketReadFromBps"/> or more from ffprobe's packet list (the whole
    /// file read once, then kept per version); null for smaller files.
    /// </summary>
    private async Task<BitratePeaks?> PeaksAsync(BaseItem item, CancellationToken cancellationToken)
    {
        var path = item.Path;
        var ext = Path.GetExtension(path).ToLowerInvariant();
        if (ext is ".mkv" or ".webm" or ".mk3d")
        {
            await using var file = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite, 4096, FileOptions.RandomAccess);
            return BitrateReader.FromMatroska(file);
        }

        var bps = item.GetMediaStreams().Sum(s => (long)(s.BitRate ?? 0));
        if (bps < PacketReadFromBps)
        {
            return null;
        }

        var info = new ProcessStartInfo(_encoder.ProbePath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[] { "-v", "error", "-show_entries", "packet=pts_time,dts_time,size", "-of", "csv=p=0", path })
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info) ?? throw new InvalidOperationException("ffprobe didn't start");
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
        var tally = new BitrateReader.PacketTally();
        while (await process.StandardOutput.ReadLineAsync(cancellationToken).ConfigureAwait(false) is { } line)
        {
            if (BitrateReader.ParsePacket(line) is { } p)
            {
                tally.Add(p.Seconds, p.Bytes);
            }
        }

        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        if (process.ExitCode != 0)
        {
            throw new InvalidOperationException("ffprobe: " + (await errors.ConfigureAwait(false)).Trim().Split('\n').LastOrDefault());
        }

        return tally.Peaks();
    }

    private async Task<string> ProbeAsync(string path, CancellationToken cancellationToken)
    {
        var info = new ProcessStartInfo(_encoder.ProbePath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[]
        {
            "-v", "error",
            "-print_format", "json",
            "-read_intervals", "%+" + (TimingFinder.ReadMs / 1000).ToString(CultureInfo.InvariantCulture),
            "-show_entries", "stream=index,codec_type,start_time,avg_frame_rate,r_frame_rate:packet=stream_index,pts_time,dts_time,duration_time",
            path,
        })
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info) ?? throw new InvalidOperationException("ffprobe didn't start");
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
        var output = await process.StandardOutput.ReadToEndAsync(cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        if (process.ExitCode != 0)
        {
            throw new InvalidOperationException("ffprobe: " + (await errors.ConfigureAwait(false)).Trim().Split('\n').LastOrDefault());
        }

        return output;
    }
}
