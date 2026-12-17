using System.Diagnostics;
using System.Text.Json;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Scanning;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Overnight;

/// <summary>The admin's hours for overnight work (dashboard page, through the logic's own settings).</summary>
/// <param name="StartHour">The hour (0–23, server time) work may start from.</param>
/// <param name="EndHour">The hour work stops by (a piece being made is finished); the same as <paramref name="StartHour"/>: any time.</param>
public record OvernightSettings(int StartHour = 2, int EndHour = 6)
{
    /// <summary>Whether <paramref name="hour"/> (server time) is inside the hours; start equal to end: any hour.</summary>
    public bool Allows(int hour)
    {
        var start = ((StartHour % 24) + 24) % 24;
        var end = ((EndHour % 24) + 24) % 24;
        if (start == end)
        {
            return true;
        }

        return start < end ? hour >= start && hour < end : hour >= start || hour < end;
    }
}

/// <summary>
/// One kind of overnight work (opening clips, cutouts, moments): asked for one piece at a time while
/// the hours allow and nothing plays.
/// </summary>
public interface IOvernightJob
{
    /// <summary>Does one piece of work (one show's clip, one title's cutouts); false when there's nothing to do tonight.</summary>
    Task<bool> StepAsync(OvernightNight night, CancellationToken cancellationToken);

    /// <summary>
    /// Makes [title]'s piece again now, whatever it was (the admin's Make now, outside the hours);
    /// false when stopped because someone started playing (tried again once nothing plays).
    /// </summary>
    Task<bool> MakeNowAsync(Guid title, OvernightNight night, CancellationToken cancellationToken) => Task.FromResult(true);
}

/// <summary>How one ffmpeg run ended.</summary>
/// <param name="Bytes">The size of what it wrote, when it worked.</param>
/// <param name="Paused">Stopped because someone started playing: try again later tonight.</param>
/// <param name="Problem">Why it failed (English, for the dashboard and the log).</param>
public sealed record FfmpegOutcome(long Bytes, bool Paused, string? Problem);

/// <summary>
/// Tonight, as each job sees it: which night it is (a job plans its list once a night) and the shared
/// way to run ffmpeg (under the file-reading gate, at the lowest priority, stopped the moment anyone
/// plays anything or after <see cref="GiveUpAfter"/>).
/// </summary>
public sealed class OvernightNight
{
    /// <summary>One run taking longer than this is given up on.</summary>
    public static readonly TimeSpan GiveUpAfter = TimeSpan.FromMinutes(20);

    private readonly OvernightWork _work;

    internal OvernightNight(OvernightWork work, DateOnly date)
    {
        _work = work;
        Date = date;
    }

    /// <summary>The night (the date its hours started on).</summary>
    public DateOnly Date { get; }

    /// <summary>Whether anyone is playing anything now.</summary>
    public bool Playing() => _work.Playing();

    /// <summary>Runs ffmpeg with [arguments], writing [output] (a .part file renamed by the caller).</summary>
    public Task<FfmpegOutcome> FfmpegAsync(IReadOnlyList<string> arguments, string output, string what, CancellationToken cancellationToken) =>
        FileReading.Gate.RunAsync(() => _work.RunAsync(arguments, output, what, cancellationToken), cancellationToken);
}

/// <summary>
/// The Companion's overnight work: one runner for everything made from the library's files for the
/// apps to download (opening clips; cutouts and moments next). Works only in the admin's hours (2:00
/// to 6:00 unless set), one piece at a time, the jobs in order (the first with work tonight goes
/// first), each ffmpeg run at the lowest priority on two threads under the file-reading gate; stops
/// the run in progress the moment anyone plays anything, and starts again once nothing has played
/// for <see cref="QuietFor"/>.
/// </summary>
public sealed class OvernightWork : BackgroundService
{
    /// <summary>How long nothing must have played before work starts (again).</summary>
    public static readonly TimeSpan QuietFor = TimeSpan.FromMinutes(5);

    private const string SettingsKind = "settings";
    private const string SettingsKey = "overnight";

    private readonly CompanionDb? _db;
    private readonly ISessionManager? _sessions;
    private readonly IMediaEncoder? _encoder;
    private readonly IReadOnlyList<IOvernightJob> _jobs;
    private readonly ILogger<OvernightWork>? _log;
    private DateTimeOffset _lastPlaying = DateTimeOffset.MinValue;
    private OvernightSettings _memory = new();
    private readonly List<Guid> _now = new();
    private readonly Dictionary<Guid, int> _nowDone = new();
    private readonly SemaphoreSlim _wake = new(0);

    /// <summary>Initializes a new instance of the <see cref="OvernightWork"/> class ([jobs] in the order they go).</summary>
    public OvernightWork(CompanionDb? db, ISessionManager? sessions, IMediaEncoder? encoder, IEnumerable<IOvernightJob> jobs, ILogger<OvernightWork>? log)
    {
        _db = db;
        _sessions = sessions;
        _encoder = encoder;
        _jobs = jobs.ToList();
        _log = log;
    }

    /// <summary>Gets the admin's hours.</summary>
    public OvernightSettings Settings =>
        _db?.Pair(SettingsKind, SettingsKey) is { } json ? JsonSerializer.Deserialize<OvernightSettings>(json) ?? new OvernightSettings() : _memory;

    /// <summary>Keeps the admin's hours (brought into 0–23).</summary>
    public void Save(OvernightSettings settings)
    {
        settings = new OvernightSettings(((settings.StartHour % 24) + 24) % 24, ((settings.EndHour % 24) + 24) % 24);
        _memory = settings;
        _db?.PutPair(SettingsKind, SettingsKey, JsonSerializer.Serialize(settings));
    }

    /// <summary>
    /// The admin's Make now for [title] (a show or film): its cutouts, opening and moment are made again
    /// as soon as nothing is playing, whatever the hours, ahead of the night's list.
    /// </summary>
    public void MakeNow(Guid title)
    {
        lock (_now)
        {
            if (!_now.Contains(title))
            {
                _now.Add(title);
            }
        }

        _wake.Release();
    }

    /// <summary>Whether [title] is waiting for Make now, or being made now.</summary>
    public bool MakingNow(Guid title)
    {
        lock (_now)
        {
            return _now.Contains(title);
        }
    }

    /// <summary>Whether anyone is playing anything now.</summary>
    public bool Playing()
    {
        var playing = _sessions?.Sessions.Any(s => s.NowPlayingItem != null) ?? false;
        if (playing)
        {
            _lastPlaying = DateTimeOffset.UtcNow;
        }

        return playing;
    }

    /// <inheritdoc />
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        try
        {
            await Task.Delay(TimeSpan.FromMinutes(2), stoppingToken).ConfigureAwait(false);
            while (!stoppingToken.IsCancellationRequested)
            {
                var worked = false;
                try
                {
                    worked = await StepAsync(DateTime.Now, stoppingToken).ConfigureAwait(false);
                }
                catch (Exception e) when (e is not OperationCanceledException)
                {
                    _log?.LogWarning(e, "Overnight work: stopped by a fault");
                }

                if (!worked)
                {
                    // A minute, or less when an admin asks for Make now.
                    await _wake.WaitAsync(TimeSpan.FromMinutes(1), stoppingToken).ConfigureAwait(false);
                }
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping (or swapped out): the next logic carries on from the next piece.
        }
    }

    /// <summary>One piece of work when it's time (the first job with work tonight); false when there was nothing to do now.</summary>
    public async Task<bool> StepAsync(DateTime now, CancellationToken token)
    {
        var settings = Settings;
        if (await MakeNowStepAsync(now, settings, token).ConfigureAwait(false) is { } done)
        {
            return done;
        }

        if (!settings.Allows(now.Hour) || Playing() || DateTimeOffset.UtcNow - _lastPlaying < QuietFor)
        {
            return false;
        }

        var night = new OvernightNight(this, DateOnly.FromDateTime(now.AddHours(-settings.StartHour)));
        foreach (var job in _jobs)
        {
            if (await job.StepAsync(night, token).ConfigureAwait(false))
            {
                return true;
            }
        }

        return false;
    }

    /// <summary>The first title waiting for Make now, every job in turn; null when none waits.</summary>
    private async Task<bool?> MakeNowStepAsync(DateTime now, OvernightSettings settings, CancellationToken token)
    {
        Guid title;
        lock (_now)
        {
            if (_now.Count == 0)
            {
                return null;
            }

            title = _now[0];
        }

        if (Playing())
        {
            return false;
        }

        // Stopped by a play, it carries on from the job it was at.
        var night = new OvernightNight(this, DateOnly.FromDateTime(now.AddHours(-settings.StartHour)));
        var from = _nowDone.GetValueOrDefault(title);
        try
        {
            for (var i = from; i < _jobs.Count; i++)
            {
                if (!await _jobs[i].MakeNowAsync(title, night, token).ConfigureAwait(false))
                {
                    _nowDone[title] = i;
                    return false;
                }
            }
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log?.LogWarning(e, "Overnight work: Make now stopped by a fault");
        }

        lock (_now)
        {
            _now.Remove(title);
            _nowDone.Remove(title);
        }

        return true;
    }

    /// <summary>Runs ffmpeg once (see <see cref="OvernightNight.FfmpegAsync"/>).</summary>
    internal async Task<FfmpegOutcome> RunAsync(IReadOnlyList<string> arguments, string output, string what, CancellationToken token)
    {
        if (Playing())
        {
            return new FfmpegOutcome(0, true, null);
        }

        if (_encoder is null)
        {
            return new FfmpegOutcome(0, false, "the server has no ffmpeg"); // English on purpose: shown on the admin's dashboard and in the log
        }

        Directory.CreateDirectory(Path.GetDirectoryName(output)!);
        var info = new ProcessStartInfo(_encoder.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in arguments)
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info);
        if (process == null)
        {
            return new FfmpegOutcome(0, false, "ffmpeg didn't start"); // English on purpose: shown on the admin's dashboard and in the log
        }

        try
        {
            process.PriorityClass = ProcessPriorityClass.Idle;
        }
        catch (Exception e) when (e is InvalidOperationException or System.ComponentModel.Win32Exception or PlatformNotSupportedException)
        {
            // Left at normal priority where the system won't lower it.
        }

        var errors = process.StandardError.ReadToEndAsync(CancellationToken.None);
        _ = process.StandardOutput.ReadToEndAsync(CancellationToken.None);
        var started = Stopwatch.StartNew();
        var paused = false;
        var tooLong = false;
        try
        {
            while (!process.HasExited)
            {
                await Task.WhenAny(process.WaitForExitAsync(token), Task.Delay(TimeSpan.FromSeconds(5), token)).ConfigureAwait(false);
                token.ThrowIfCancellationRequested();
                if (process.HasExited)
                {
                    break;
                }

                paused = Playing();
                tooLong = started.Elapsed > OvernightNight.GiveUpAfter;
                if (paused || tooLong)
                {
                    Kill(process);
                    break;
                }
            }
        }
        catch (OperationCanceledException)
        {
            Kill(process);
            Remove(output);
            throw;
        }

        await process.WaitForExitAsync(CancellationToken.None).ConfigureAwait(false);
        var log = await errors.ConfigureAwait(false);
        if (paused || tooLong || process.ExitCode != 0 || !File.Exists(output) || new FileInfo(output).Length == 0)
        {
            Remove(output);
            if (paused)
            {
                TaskLog.Write("Overnight work", "stopped: something is playing"); // English on purpose: the activity log
                return new FfmpegOutcome(0, true, null);
            }

            return new FfmpegOutcome(0, false, tooLong ? "took too long" : FfmpegErrors.Reason(log.Split('\n'), process.ExitCode, what)); // English on purpose: shown on the admin's dashboard and in the log
        }

        return new FfmpegOutcome(new FileInfo(output).Length, false, null);
    }

    private static void Kill(Process process)
    {
        try
        {
            process.Kill(true);
        }
        catch (InvalidOperationException)
        {
        }
    }

    private static void Remove(string path)
    {
        try
        {
            File.Delete(path);
        }
        catch (IOException)
        {
        }
    }
}
