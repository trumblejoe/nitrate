using System.Collections.Concurrent;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.Session;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Insights;

/// <summary>
/// Real watch time, in any app: follows the server's own playback reports for films, episodes and
/// other videos, counts the time played (not paused, gaps in the reports capped), and keeps one
/// <see cref="Sitting"/> per person when playback stops, if a minute or more was watched. Beside
/// them, one <see cref="PlayRecord"/> per play of how the server sent it, with nobody's name on it.
/// </summary>
public class SittingRecorder : IHostedService
{
    /// <summary>Shorter sittings aren't kept (a peek, a wrong title).</summary>
    public static readonly TimeSpan MinWatched = TimeSpan.FromMinutes(1);

    private readonly ISessionManager _sessions;
    private readonly PeopleRecords _records;
    private readonly IMediaSourceManager _sources;
    private readonly ILogger<SittingRecorder> _log;
    private readonly ConcurrentDictionary<string, SittingClock> _open = new();

    /// <summary>Initializes a new instance of the <see cref="SittingRecorder"/> class.</summary>
    public SittingRecorder(ISessionManager sessions, PeopleRecords records, IMediaSourceManager sources, ILogger<SittingRecorder> log)
    {
        _sessions = sessions;
        _records = records;
        _sources = sources;
        _log = log;
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStart += OnProgress;
        _sessions.PlaybackProgress += OnProgress;
        _sessions.PlaybackStopped += OnStopped;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStart -= OnProgress;
        _sessions.PlaybackProgress -= OnProgress;
        _sessions.PlaybackStopped -= OnStopped;
        return Task.CompletedTask;
    }

    /// <summary>The sittings still open, for the next logic (so a swap doesn't lose them).</summary>
    public IReadOnlyList<SittingState> ExportState() => _open.Select(o => o.Value.Save(o.Key)).ToList();

    /// <summary>Takes the open sittings the previous logic had.</summary>
    public void ImportState(IEnumerable<SittingState> open)
    {
        foreach (var s in open)
        {
            _open[s.Key] = SittingClock.Restore(s);
        }
    }

    private static bool Counted(BaseItem? item) => item is Video;

    private static string Key(PlaybackProgressEventArgs e) => (e.PlaySessionId ?? e.DeviceId ?? string.Empty) + "|" + e.Item?.Id.ToString("N");

    private void OnProgress(object? sender, PlaybackProgressEventArgs e)
    {
        if (!Counted(e.Item))
        {
            return;
        }

        var now = DateTimeOffset.UtcNow;
        var clock = _open.GetOrAdd(Key(e), _ => new SittingClock(now));
        clock.Tick(now, e.IsPaused);
        clock.Play = PlayNow.Heavier(clock.Play, How(e.Session?.PlayState?.PlayMethod, e.Session?.TranscodingInfo));
    }

    /// <summary>How a play is being sent, from the player's own word and what the server's converter says; null: not known.</summary>
    public static PlayNow? How(PlayMethod? method, TranscodingInfo? info)
    {
        // Converted, but the converter hasn't said how yet (or was done before it said anything): never guessed.
        if (info is null && method is null or PlayMethod.Transcode)
        {
            return null;
        }

        // A session keeps the last conversion's details for a while: a play from the file itself has none.
        if (method == PlayMethod.DirectPlay || info is null)
        {
            return new PlayNow(PlayWay.AsIs, false, null, Array.Empty<string>());
        }

        var reasons = info.TranscodeReasons == 0 ? Array.Empty<string>() : info.TranscodeReasons.ToString().Split(", ");
        return new PlayNow(
            !info.IsVideoDirect ? PlayWay.Picture : !info.IsAudioDirect ? PlayWay.Sound : PlayWay.Repackaged,
            !info.IsAudioDirect,
            info.IsVideoDirect ? null : info.HardwareAccelerationType is { } h && h != HardwareAccelerationType.none,
            reasons);
    }

    private void KeepPlay(PlaybackStopEventArgs e, SittingClock clock, DateTimeOffset now)
    {
        if (clock.Play is not { } play)
        {
            return;
        }

        try
        {
            // The version played, when there are several.
            var streams = _sources.GetMediaStreams(Guid.TryParse(e.MediaSourceId, out var version) ? version : e.Item!.Id);
            var video = streams.FirstOrDefault(s => s.Type == MediaStreamType.Video);
            var sound = e.Session?.PlayState?.AudioStreamIndex is { } index ? streams.FirstOrDefault(s => s.Type == MediaStreamType.Audio && s.Index == index) : null;
            sound ??= streams.Where(s => s.Type == MediaStreamType.Audio).OrderByDescending(s => s.IsDefault).FirstOrDefault();
            _records.AddPlay(new PlayRecord(
                clock.Started.ToUnixTimeMilliseconds(),
                now.ToUnixTimeMilliseconds(),
                string.IsNullOrWhiteSpace(e.ClientName) ? e.Session?.Client : e.ClientName,
                play,
                video?.Codec?.ToLowerInvariant(),
                video?.VideoRangeType.ToString(),
                video?.Width > 2600 || video?.Height > 1500,
                sound?.Codec?.ToLowerInvariant()));
        }
#pragma warning disable CA1031 // The person's own sitting is kept whatever happens to the count.
        catch (Exception ex)
#pragma warning restore CA1031
        {
            _log.LogWarning(ex, "How a play was sent could not be recorded");
        }
    }

    private void OnStopped(object? sender, PlaybackStopEventArgs e)
    {
        if (!Counted(e.Item) || !_open.TryRemove(Key(e), out var clock))
        {
            return;
        }

        var now = DateTimeOffset.UtcNow;
        clock.Tick(now, true);
        if (clock.Watched < MinWatched)
        {
            return;
        }

        var item = e.Item!;
        var sitting = new Sitting(
            item.Id,
            item.GetType().Name,
            item.Name,
            (item as Episode)?.SeriesName,
            clock.Started.ToUnixTimeMilliseconds(),
            now.ToUnixTimeMilliseconds(),
            (long)clock.Watched.TotalMilliseconds);
        foreach (var user in e.Users ?? new())
        {
            _records.AddSitting(user.Id, sitting);
        }

        KeepPlay(e, clock, now);
    }
}
