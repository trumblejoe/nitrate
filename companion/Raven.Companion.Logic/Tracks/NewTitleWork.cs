using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Raven.Companion.Tracks;

/// <summary>
/// What the nightly tasks would find in newly added titles, found as they arrive, while their disk is
/// still awake: theme file, track list (<see cref="Raven.Companion.Unwanted.TrackLists"/>), unwanted tracks removed where an admin has asked for that, subtitles (spoken lines and track kinds), intros and recaps, final credits
/// and their scenes, black bars, file timing, the dialogue's place in the mix, then the pictures for smart subtitle styling (the heaviest).
/// Each file is first read once for all that goes through the whole of it (<see cref="Raven.Companion.Scanning.TogetherReader"/>).
/// The titles handed over together go through one part at a time, so what people meet first is ready
/// first. Nothing is read while anyone is watching: a read under way is stopped as someone starts, and
/// that part carries on (what's done stays done) once nobody is. Each part keeps its night's limits,
/// and what's left over, or still waiting when the server restarts, is left for the night.
/// </summary>
public sealed class NewTitleWork : IHostedService, IDisposable
{
    /// <summary>How often it looks whether anyone is watching.</summary>
    public static readonly TimeSpan LookEvery = TimeSpan.FromSeconds(5);

    /// <summary>One part of the work: its name in the log, and what it does with the titles.</summary>
    public sealed record Part(string Name, Func<IReadOnlyCollection<Guid>, CancellationToken, Task> Run);

    private readonly IReadOnlyList<Part> _parts;
    private readonly Func<bool> _playing;
    private readonly TimeSpan _lookEvery;
    private readonly ILogger _log;
    private readonly CancellationTokenSource _stop = new();
    private readonly object _lock = new();
    private readonly HashSet<Guid> _pending = new();
    private Task _working = Task.CompletedTask;
    private bool _busy;

    /// <summary>Initializes a new instance of the <see cref="NewTitleWork"/> class.</summary>
    public NewTitleWork(
        ISessionManager sessions,
        Raven.Companion.Themes.ThemeKeeper themes,
        Raven.Companion.Lines.LineIndexJob lines,
        Raven.Companion.Intros.IntroScanJob intros,
        Raven.Companion.Credits.CreditScanJob credits,
        Raven.Companion.Timing.TimingScanJob timing,
        Raven.Companion.TrackFixes.PictureLines pictures,
        Raven.Companion.Scanning.TogetherReader together,
        Raven.Companion.Unwanted.TrackLists lists,
        Raven.Companion.Unwanted.TrackRemover remover,
        ILogger<NewTitleWork> log)
        : this(
            new Part[]
            {
                new("theme songs", (ids, _) =>
                {
                    foreach (var id in ids)
                    {
                        themes.KeepSoon(id);
                    }

                    return Task.CompletedTask;
                }),
                // Only the start of each file.
                new("track lists", lists.ReadNewAsync),
                // Before anything reads the files whole: once changed, they would be read all over again.
                new("unwanted tracks", remover.RemoveNewAsync),
                // Each file once for all that goes through the whole of it; the parts below then do the rest.
                new("whole files", together.ReadNewAsync),
                // Before the credits and the mix, which both go by the lines spoken.
                new("subtitles", lines.ReadNewAsync),
                new("intros", intros.ReadNewAsync),
                new("credits", credits.ReadNewAsync),
                new("black bars", credits.MeasureNewBarsAsync),
                new("file timing", timing.ReadNewAsync),
                new("dialogue mix", credits.MeasureNewMixAsync),
                new("pictures for smart subtitles", pictures.ReadNewAsync),
            },
            () => Watching(sessions),
            LookEvery,
            log)
    {
    }

    /// <summary>Initializes a new instance of the <see cref="NewTitleWork"/> class from its parts, whether anything plays, and how often that is asked.</summary>
    public NewTitleWork(IReadOnlyList<Part> parts, Func<bool> playing, TimeSpan lookEvery, ILogger log)
    {
        _parts = parts;
        _playing = playing;
        _lookEvery = lookEvery;
        _log = log;
    }

    /// <summary>The work under way, done once nothing is left to read.</summary>
    public Task Working
    {
        get
        {
            lock (_lock)
            {
                return _working;
            }
        }
    }

    /// <summary>The titles [ids] as the library has them now, those gone since left out.</summary>
    public static IReadOnlyList<BaseItem> Items(ILibraryManager library, IEnumerable<Guid> ids) =>
        ids.Select(id => library.GetItemById(id)).OfType<BaseItem>().ToList();

    /// <summary>A run's name in the log: [task], said to be of new titles when it is of some [only].</summary>
    public static string RunName(string task, IReadOnlyCollection<Guid>? only) => only == null ? task : task + " (new titles)";

    /// <summary>Has [ids] read in the background, after any under way; beyond the most that may wait, they're left for the night.</summary>
    public void Add(IReadOnlyList<Guid> ids)
    {
        lock (_lock)
        {
            if (_stop.IsCancellationRequested)
            {
                return;
            }

            _pending.UnionWith(ids.Take(Math.Max(0, Raven.Companion.TrackFixes.TrackFixer.MaxReadsWaiting - _pending.Count)));
            if (!_busy && _pending.Count > 0)
            {
                _busy = true;
                _working = Task.Run(WorkAsync);
            }
        }
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken) => Task.CompletedTask;

    /// <inheritdoc />
    public async Task StopAsync(CancellationToken cancellationToken)
    {
        Task working;
        lock (_lock)
        {
            _stop.Cancel();
            _pending.Clear();
            working = _working;
        }

        try
        {
            await working.WaitAsync(TimeSpan.FromSeconds(5), cancellationToken).ConfigureAwait(false);
        }
        catch (Exception e) when (e is TimeoutException or OperationCanceledException)
        {
            // Its reads are stopping; the server needn't wait for them.
        }
    }

    /// <inheritdoc />
    public void Dispose()
    {
        // Not disposed itself: work still stopping may ask its token.
        _stop.Cancel();
    }

    private async Task WorkAsync()
    {
        while (true)
        {
            List<Guid> ids;
            lock (_lock)
            {
                if (_pending.Count == 0 || _stop.IsCancellationRequested)
                {
                    _busy = false;
                    return;
                }

                ids = _pending.ToList();
                _pending.Clear();
            }

            foreach (var part in _parts)
            {
                try
                {
                    await RunAsync(part, ids).ConfigureAwait(false);
                }
                catch (Exception) when (_stop.IsCancellationRequested)
                {
                    break;
                }
                catch (Exception e)
                {
                    // One part failing never stops the others; the night tries it again.
                    _log.LogWarning("New titles: couldn't finish their {Part}: {Message}", part.Name, e.Message);
                }
            }
        }
    }

    private Task RunAsync(Part part, IReadOnlyCollection<Guid> ids) => WhileNobodyWatchesAsync(
        token => part.Run(ids, token),
        _playing,
        _lookEvery,
        () => _log.LogInformation("New titles: reading their {Part} waits while someone is watching", part.Name),
        _stop.Token);

    /// <summary>Something paused this long is no longer being watched: a film left paused overnight never holds up the night's work.</summary>
    public static readonly TimeSpan PausedFor = TimeSpan.FromMinutes(10);

    /// <summary>Whether anyone is playing anything.</summary>
    public static bool Watching(ISessionManager sessions) =>
        sessions.Sessions.Any(s => s.NowPlayingItem != null && IsWatched(s.PlayState?.IsPaused == true, s.LastPausedDate, DateTime.UtcNow));

    /// <summary>Whether something playing is being watched: not paused, or not for <see cref="PausedFor"/> yet.</summary>
    public static bool IsWatched(bool paused, DateTime? pausedAt, DateTime now) => !paused || pausedAt is not { } at || now - at < PausedFor;

    /// <summary>
    /// Runs [work] while nobody watches ([playing], asked [lookEvery]): stopped as someone starts
    /// ([paused] is told), and run again, over what it hadn't done, once they stop.
    /// </summary>
    public static async Task WhileNobodyWatchesAsync(Func<CancellationToken, Task> work, Func<bool> playing, TimeSpan lookEvery, Action paused, CancellationToken stop)
    {
        while (true)
        {
            while (playing())
            {
                await Task.Delay(lookEvery, stop).ConfigureAwait(false);
            }

            using var reading = CancellationTokenSource.CreateLinkedTokenSource(stop);
            var run = Task.Run(() => work(reading.Token), CancellationToken.None);
            while (await Task.WhenAny(run, Task.Delay(lookEvery, CancellationToken.None)).ConfigureAwait(false) != run)
            {
                if (!reading.IsCancellationRequested && playing())
                {
                    paused();
                    await reading.CancelAsync().ConfigureAwait(false);
                }
            }

            try
            {
                await run.ConfigureAwait(false);
            }
            catch (Exception) when (reading.IsCancellationRequested && !stop.IsCancellationRequested)
            {
                // Stopped for someone watching.
            }

            stop.ThrowIfCancellationRequested();
            if (!reading.IsCancellationRequested)
            {
                return;
            }
        }
    }
}
