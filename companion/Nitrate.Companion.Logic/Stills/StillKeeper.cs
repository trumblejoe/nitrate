using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.MediaSegments;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Stills;

/// <summary>
/// Takes Catch up's pictures (<see cref="StillStore"/>) of a film or episode soon after someone stops watching
/// it, in any app, while its disk is still awake: twenty short reads, one after another. While they go on
/// with the same show it waits, so an evening of episodes gets one set, of the last. What waits is lost
/// when the server restarts; Catch up then reads the video itself (<see cref="StillReader"/>).
/// </summary>
public sealed class StillKeeper : IHostedService, IDisposable
{
    /// <summary>How long after stopping they're taken: long enough for the next episode to have started.</summary>
    public static readonly TimeSpan After = TimeSpan.FromMinutes(1);

    private readonly ISessionManager _sessions;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IMediaSegmentManager _segments;
    private readonly IMediaEncoder _encoder;
    private readonly LineIndex _lines;
    private readonly StillStore _store;
    private readonly ILogger<StillKeeper> _log;
    private readonly StillQueue _queue;
    private readonly CancellationTokenSource _stop = new();
    private readonly Timer _timer;
    private int _busy;

    /// <summary>Initializes a new instance of the <see cref="StillKeeper"/> class.</summary>
    public StillKeeper(ISessionManager sessions, ILibraryManager library, IUserManager users, IMediaSegmentManager segments, IMediaEncoder encoder, LineIndex lines, StillStore store, TimeProvider time, ILogger<StillKeeper> log)
    {
        _sessions = sessions;
        _library = library;
        _users = users;
        _segments = segments;
        _encoder = encoder;
        _lines = lines;
        _store = store;
        _log = log;
        _queue = new StillQueue(time, After);
        _timer = new Timer(_ => _ = LookAsync());
    }

    /// <summary>Tells one file from another without asking its disk: a replaced one's pictures no longer count.</summary>
    public static string VersionOf(BaseItem item) => FormattableString.Invariant($"{item.Path}|{item.DateModified.Ticks}|{item.RunTimeTicks}");

    /// <summary>The show an episode belongs to, else the title itself.</summary>
    public static Guid OwnerOf(BaseItem item) => item is Episode e && e.SeriesId != Guid.Empty ? e.SeriesId : item.Id;

    /// <summary>Whether [video]'s pictures need bringing down from HDR, and the server's ffmpeg can.</summary>
    public static bool ToneMap(Video video, IMediaEncoder encoder) =>
        video.GetMediaStreams().FirstOrDefault(s => s.Type == MediaStreamType.Video)?.VideoRange == Jellyfin.Data.Enums.VideoRange.HDR && encoder.SupportsFilter("tonemapx");

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStopped += OnStopped;
        _timer.Change(After, TimeSpan.FromSeconds(30));
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public async Task StopAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStopped -= OnStopped;
        _timer.Change(Timeout.Infinite, Timeout.Infinite);
        await _stop.CancelAsync().ConfigureAwait(false);
    }

    /// <inheritdoc />
    public void Dispose()
    {
        _timer.Dispose();
        _stop.Dispose();
    }

    /// <summary>The night's tidying: pictures past their time, or of titles and people gone.</summary>
    public void Tidy()
    {
        var gone = _store.Tidy(id => _library.GetItemById(id) != null, id => _users.GetUserById(id) != null);
        if (gone > 0)
        {
            _log.LogInformation("Catch up: pictures of {Count} titles let go", gone);
        }
    }

    private void OnStopped(object? sender, PlaybackStopEventArgs e)
    {
        if (e.Item is not (Movie or Episode) || e.Item is not Video { IsFileProtocol: true } || e.Item.RunTimeTicks is not > 0)
        {
            return;
        }

        var at = (e.PlaybackPositionTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var whole = e.PlayedToCompletion || at * 10 >= e.Item.RunTimeTicks.Value / TimeSpan.TicksPerMillisecond * 9;
        if (!whole && at < StillMoments.PartWatchedMs)
        {
            return;
        }

        foreach (var user in e.Users ?? new())
        {
            _queue.Add(user.Id, OwnerOf(e.Item), e.Item.Id, whole ? null : at);
        }
    }

    private async Task LookAsync()
    {
        if (Interlocked.Exchange(ref _busy, 1) == 1)
        {
            return;
        }

        try
        {
            foreach (var due in _queue.Due(Watching))
            {
                _stop.Token.ThrowIfCancellationRequested();
                await TakeAsync(due, _stop.Token).ConfigureAwait(false);
            }
        }
        catch (Exception e) when (e is not OutOfMemoryException)
        {
            // On a timer's thread nothing may escape; Catch up reads the video itself instead.
            if (e is not (OperationCanceledException or ObjectDisposedException))
            {
                _log.LogWarning("Catch up: pictures could not be kept: {Message}", e.Message);
            }
        }
        finally
        {
            Interlocked.Exchange(ref _busy, 0);
        }
    }

    private bool Watching(Guid user, Guid owner) => _sessions.Sessions.Any(s =>
        (s.UserId == user || s.AdditionalUsers.Any(a => a.UserId == user)) && s.NowPlayingItem is { } playing
        && (playing.SeriesId is { } series && series != Guid.Empty ? series : playing.Id) == owner);

    private async Task TakeAsync(StillQueue.Waiting due, CancellationToken cancellationToken)
    {
        if (_library.GetItemById(due.Item) is not Video video || video.RunTimeTicks is not { } ticks)
        {
            return;
        }

        IReadOnlyList<StillSegment> segments;
        try
        {
            segments = (await _segments.GetSegmentsAsync(video, null, _library.GetLibraryOptions(video), true).ConfigureAwait(false))
                .Select(s => new StillSegment(s.Type.ToString(), s.StartTicks / TimeSpan.TicksPerMillisecond, s.EndTicks / TimeSpan.TicksPerMillisecond)).ToList();
        }
        catch (Exception e) when (e is not OutOfMemoryException)
        {
            segments = Array.Empty<StillSegment>();
        }

        var version = VersionOf(video);
        var owner = OwnerOf(video);
        var end = StillMoments.End(ticks / TimeSpan.TicksPerMillisecond, due.UntilMs, segments);
        if (_store.Watched(video.Id, owner, version, end, due.User))
        {
            return;
        }

        var moments = StillMoments.Pick(end, segments, _lines.Said(video.Id, null));
        if (moments.Count == 0 || !File.Exists(video.Path))
        {
            return;
        }

        var toneMap = ToneMap(video, _encoder);
        // Between the nightly reads' files, never beside one: the same disk isn't pulled two ways.
        var pictures = await FileReading.Gate.RunAsync(() => ReadAllAsync(_encoder.EncoderPath, video.Path, moments, toneMap, cancellationToken), cancellationToken, priority: true).ConfigureAwait(false);
        if (pictures.Count * 2 < moments.Count)
        {
            _log.LogInformation("Catch up: too few pictures could be taken from {Path}", video.Path);
            return;
        }

        _store.Add(video.Id, owner, version, end, due.User, pictures);
    }

    /// <summary>Both sizes of each picture, one read each; given up on after three in a row that can't be read.</summary>
    public static async Task<IReadOnlyList<(long AtMs, byte[] Large, byte[] Small)>> ReadAllAsync(string ffmpeg, string path, IReadOnlyList<long> moments, bool toneMap, CancellationToken cancellationToken)
    {
        var pictures = new List<(long, byte[], byte[])>();
        var failed = 0;
        foreach (var at in moments)
        {
            var large = await StillReader.ReadAsync(ffmpeg, path, at, StillStore.LargeWidth, toneMap, cancellationToken).ConfigureAwait(false);
            // The small one from the large one, so the video is read once.
            var small = large == null ? null : await StillReader.ShrinkAsync(ffmpeg, large, StillStore.SmallWidth, cancellationToken).ConfigureAwait(false);
            if (large != null && small != null)
            {
                pictures.Add((at, large, small));
                failed = 0;
            }
            else if (++failed == 3)
            {
                break;
            }
        }

        return pictures;
    }
}
