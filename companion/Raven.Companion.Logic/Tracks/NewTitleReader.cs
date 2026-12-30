using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;

namespace Raven.Companion.Tracks;

/// <summary>
/// Has a newly added film or episode read (<see cref="NewTitleWork"/>) soon after it arrives, while its disk
/// is still awake from being added, rather than the next night: once additions have been quiet for
/// <see cref="Quiet"/>, Jellyfin has found the file's tracks, and nobody is watching anything (a whole
/// file read beside a film being played could make it stutter). A large import's rest, and anything
/// still waiting when the server restarts, is left for the nightly read.
/// </summary>
public sealed class NewTitleReader : IHostedService, IDisposable
{
    /// <summary>How long after the last addition new titles are read, and how often those still waiting are looked at again.</summary>
    public static readonly TimeSpan Quiet = TimeSpan.FromMinutes(2);

    /// <summary>How many looks a title whose tracks Jellyfin hasn't found yet is given (an hour's worth).</summary>
    public const int MaxLooks = 30;

    private readonly ILibraryManager _library;
    private readonly Func<Guid, bool> _probed;
    private readonly Func<bool> _playing;
    private readonly Action<IReadOnlyList<Guid>> _read;
    private readonly Action<Guid>? _arrived;
    private readonly Dictionary<Guid, int> _waiting = new();
    private readonly object _lock = new();
    private readonly Timer _timer;
    private bool _stopped;

    /// <summary>Initializes a new instance of the <see cref="NewTitleReader"/> class.</summary>
    public NewTitleReader(ILibraryManager library, IMediaSourceManager sources, ISessionManager sessions, NewTitleWork work, Raven.Companion.TrackFixes.PictureLines pictures, Raven.Companion.Unwanted.UnwantedTracks unwanted)
        : this(library, id => sources.GetMediaStreams(id).Count > 0, () => NewTitleWork.Watching(sessions), work.Add, id =>
        {
            pictures.Arrived(id);
            unwanted.Arrived(id);
        })
    {
    }

    /// <summary>Initializes a new instance of the <see cref="NewTitleReader"/> class from what it asks: whether a title's tracks are known, whether anything plays, and the read itself.</summary>
    public NewTitleReader(ILibraryManager library, Func<Guid, bool> probed, Func<bool> playing, Action<IReadOnlyList<Guid>> read, Action<Guid>? arrived = null)
    {
        _library = library;
        _probed = probed;
        _playing = playing;
        _read = read;
        _arrived = arrived;
        _timer = new Timer(_ => Look());
    }

    /// <summary>How many new titles wait to be read.</summary>
    public int Waiting
    {
        get
        {
            lock (_lock)
            {
                return _waiting.Count;
            }
        }
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded += Added;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded -= Added;
        lock (_lock)
        {
            _stopped = true;
            _waiting.Clear();
        }

        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public void Dispose() => _timer.Dispose();

    /// <summary>Notes a title just added.</summary>
    public void Added(object? sender, ItemChangeEventArgs e)
    {
        if (e.Item is not (Movie or Episode) || e.Item.IsVirtualItem || string.IsNullOrEmpty(e.Item.Path))
        {
            return;
        }

        _arrived?.Invoke(e.Item.Id);
        lock (_lock)
        {
            if (_stopped || _waiting.Count >= Raven.Companion.TrackFixes.TrackFixer.MaxReadsWaiting)
            {
                return;
            }

            _waiting[e.Item.Id] = 0;
            Again();
        }
    }

    /// <summary>Hands on the titles ready to be read; the rest are looked at again later.</summary>
    public void Look()
    {
        try
        {
            if (_playing())
            {
                return;
            }

            List<Guid> ids;
            lock (_lock)
            {
                ids = _waiting.Keys.ToList();
            }

            var now = new List<Guid>();
            foreach (var id in ids)
            {
                var ready = _probed(id);
                lock (_lock)
                {
                    if (!_waiting.TryGetValue(id, out var looks))
                    {
                        continue;
                    }

                    if (!ready && looks + 1 < MaxLooks)
                    {
                        _waiting[id] = looks + 1;
                        continue;
                    }

                    _waiting.Remove(id);
                }

                if (ready)
                {
                    now.Add(id);
                }
            }

            if (now.Count > 0)
            {
                _read(now);
            }
        }
        catch (Exception e) when (e is not OutOfMemoryException)
        {
            // On a timer's thread nothing may escape; what's waiting is looked at again.
        }
        finally
        {
            lock (_lock)
            {
                if (!_stopped && _waiting.Count > 0)
                {
                    Again();
                }
            }
        }
    }

    private void Again()
    {
        try
        {
            _timer.Change(Quiet, Timeout.InfiniteTimeSpan);
        }
        catch (ObjectDisposedException)
        {
            // Stopping.
        }
    }
}
