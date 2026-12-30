using System.Collections.Concurrent;
using System.Diagnostics;
using System.Globalization;
using System.Text.Json;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Raven.Companion.Scanning;
using Raven.Companion.Storage;
using Raven.Companion.TrackFixes;

namespace Raven.Companion.Unwanted;

/// <summary>One file that had tracks removed, kept as a record and for putting its original back.</summary>
/// <param name="Id">The removal.</param>
/// <param name="ItemId">The title.</param>
/// <param name="Name">The film's name, or the show's.</param>
/// <param name="Year">A film's year.</param>
/// <param name="Season">An episode's season.</param>
/// <param name="Episode">An episode's number.</param>
/// <param name="Path">The file.</param>
/// <param name="At">When.</param>
/// <param name="Tracks">The tracks removed.</param>
/// <param name="BytesBefore">The original's size.</param>
/// <param name="BytesAfter">The new file's size.</param>
/// <param name="Written">When the new file was last changed (UTC ticks): what tells it from one put there since.</param>
/// <param name="KeptUntil">When what was removed is deleted.</param>
/// <param name="State">"kept" (what was removed is kept, so it can be undone), "undone" or "deleted" (it can't be any more); "swapping" and "restoring" while one file takes the other's place.</param>
/// <param name="KeptBytes">The size of what is kept to undo it.</param>
/// <param name="WrittenBefore">When the original was last changed (UTC ticks).</param>
/// <param name="UndoneAt">When it was undone.</param>
/// <param name="Begun">When the run that removed them began: what the most to write in a day goes by.</param>
public record TrackRemoval(string Id, Guid ItemId, string Name, int? Year, int? Season, int? Episode, string Path, long At, IReadOnlyList<FileTrack> Tracks, long BytesBefore, long BytesAfter, long Written, long KeptUntil, string State, long KeptBytes = 0, long WrittenBefore = 0, long? UndoneAt = null, long Begun = 0);

/// <summary>A file asked for that was left as it is, and why.</summary>
public record LeftAlone(Guid ItemId, string Name, int? Year, int? Season, int? Episode, Said Note);

/// <summary>A removal going, or the last one: how far it has got.</summary>
/// <param name="Running">Still going.</param>
/// <param name="Stopped">Ended before every file was done.</param>
/// <param name="Total">Files to change.</param>
/// <param name="Done">Files finished with, left alone ones included.</param>
/// <param name="Percent">How far the current file has got.</param>
/// <param name="Changed">Files changed.</param>
/// <param name="Left">Files left as they are, with why.</param>
/// <param name="Note">Why it ended early, when it wasn't stopped by anyone.</param>
/// <param name="Test">The self-test before it: "running" or "passed"; null for an undo, which has none.</param>
public record RemovalRun(bool Running, bool Stopped, int Total, int Done, int Percent, int Changed, IReadOnlyList<LeftAlone> Left, Said? Note = null, string? Test = null);

/// <summary>How much room removing may take.</summary>
/// <param name="DayBytes">Files are changed until this much was written by the runs of one day (0: no limit), so a cache drive is emptied between times.</param>
/// <param name="LeaveFree">Free space always left where the file is, as far as the server can see it.</param>
public record SpaceRules(long DayBytes = 100_000_000_000, long LeaveFree = 50_000_000_000);

/// <summary>No file may be changed now (no room, not allowed, or the self-test failed): the rest is left as it is.</summary>
public class NoRoomException(Said said) : SaidException(said);

/// <summary>
/// Removes unwanted tracks from MKV files, only while an admin allows it, by the scheduled task
/// <see cref="TrackRemoveJob"/>, and only what the last check listed. Each file is read and judged afresh, and left alone unless the answer is exactly what the
/// check showed. A copy without the tracks is written beside it (<see cref="MkvStrip"/>), read back
/// and compared, and opened by the server's own ffmpeg. What was left out is kept in a small file
/// beside it (<see cref="RemovedTracks"/>) for <see cref="Kept"/>, once it is shown to make the
/// original again byte for byte; only then does the copy take the file's place and the original go.
/// </summary>
public sealed partial class TrackRemover : IHostedService, IDisposable
{
    /// <summary>How long what was removed is kept.</summary>
    public static readonly TimeSpan Kept = TimeSpan.FromDays(2);

    /// <summary>What the name of what was removed ends in: no video's, so nothing plays or lists it.</summary>
    public const string RemovedEnd = ".raven-removed";

    /// <summary>What a file's name ends in for the moment another takes its place.</summary>
    public const string AsideEnd = ".raven-original";

    /// <summary>What a copy's name ends in until it takes the file's.</summary>
    public const string NewEnd = ".raven-new";

    /// <summary>
    /// How long a run counts towards the most to write in a day, from when it began: an hour short of
    /// a day, so the same time the next day always has the whole of it again, however long the run took.
    /// </summary>
    public static readonly TimeSpan Day = TimeSpan.FromHours(23);

    private const string Kind = "trackremovals";
    private const string WorkingKind = "trackremoving";
    private const int MostRecords = 500;
    private const string SpaceKind = "trackspace";
    private static readonly JsonSerializerOptions Json = new() { PropertyNameCaseInsensitive = true };
    private readonly UnwantedTracks _tracks;
    private readonly ILibraryManager _library;
    private readonly ILibraryMonitor _monitor;
    private readonly ISessionManager _sessions;
    private readonly IMediaEncoder _encoder;
    private readonly TrackFixer _fixer;
    private readonly CompanionDb _db;
    private readonly TimeProvider _time;
    private readonly ILogger<TrackRemover> _log;
    private readonly object _lock = new();
    private readonly SemaphoreSlim _changing = new(1, 1);
    private CancellationTokenSource? _going;
    private RemovalRun? _run;
    private Task _work = Task.CompletedTask;
    private IProgress<double>? _progress;
    private Timer? _timer;

    /// <summary>Initializes a new instance of the <see cref="TrackRemover"/> class.</summary>
    public TrackRemover(UnwantedTracks tracks, ILibraryManager library, ILibraryMonitor monitor, ISessionManager sessions, IMediaEncoder encoder, TrackFixer fixer, CompanionDb db, TimeProvider time, ILogger<TrackRemover> log)
    {
        _tracks = tracks;
        _library = library;
        _monitor = monitor;
        _sessions = sessions;
        _encoder = encoder;
        _fixer = fixer;
        _db = db;
        _time = time;
        _log = log;
    }

    /// <summary>Gets the time, as a run is said to begin.</summary>
    public long Now => _time.GetUtcNow().ToUnixTimeMilliseconds();

    /// <summary>Gets the removal going, or the last one since the server started.</summary>
    public RemovalRun? Run
    {
        get
        {
            lock (_lock)
            {
                return _run;
            }
        }
    }

    /// <summary>Gets every removal kept, the latest first.</summary>
    public IReadOnlyList<TrackRemoval> All =>
        _db.Pairs(Kind).Values.Select(j => JsonSerializer.Deserialize<TrackRemoval>(j, Json)!).OrderByDescending(r => r.At).ToList();

    /// <summary>Gets how much room removing may take.</summary>
    public SpaceRules Space => _db.Pair(SpaceKind, "rules") is { } kept ? JsonSerializer.Deserialize<SpaceRules>(kept, Json)! : new SpaceRules();

    /// <summary>Saves how much room removing may take.</summary>
    public void Save(SpaceRules space) =>
        _db.PutPair(SpaceKind, "rules", JsonSerializer.Serialize(new SpaceRules(Math.Max(0, space.DayBytes), Math.Max(1_000_000_000, space.LeaveFree)), Json));

    /// <summary>
    /// Removes what the last check listed, one file after another, until done, stopped or out of
    /// room. Null, with nothing touched, while changing media files isn't allowed or when it lists
    /// nothing. Refused unless the check is finished and was made with the rules and libraries chosen now.
    /// [since]: when it first began, for one carried on after a pause (the most to write in a day goes by it).
    /// </summary>
    public async Task<RemovalRun?> RemoveAsync(IProgress<double>? progress, CancellationToken cancellationToken, long? since = null)
    {
        if (!_tracks.Tasks.Allowed)
        {
            return null;
        }

        await IdleAsync(cancellationToken).ConfigureAwait(false);

        // Both tasks set for the same time: this one waits for the list the other is making.
        if (_tracks.Run is { Running: true })
        {
            _log.LogInformation("Unwanted tracks: removing waits for the check to finish");
            while (_tracks.Run is { Running: true })
            {
                await Task.Delay(TimeSpan.FromSeconds(1), cancellationToken).ConfigureAwait(false);
            }
        }

        var rules = _tracks.Saved ?? throw new UnwantedException(Said.It("unwanted_rules_missing", "The tracks to keep have not been chosen, or could not be read. Choose them again first."));
        if (_tracks.Run is not { Running: false } run || run.Always.Count == 0 || _tracks.Outdated)
        {
            throw new UnwantedException(Said.It("unwanted_dry_run_again", "There is no finished check with the current choices. Run \"Check for unwanted tracks\" first."));
        }

        var plans = run.Files.Where(f => f.State == "change").ToList();
        if (plans.Count == 0)
        {
            return null;
        }

        return await RemoveAsync(rules, plans, since ?? Now, progress, cancellationToken).ConfigureAwait(false);
    }

    /// <summary>
    /// Removes unwanted tracks from [ids], just added (<see cref="Raven.Companion.Tracks.NewTitleWork"/>),
    /// before their files are read whole: a file changed later is read all over again. Only while an
    /// admin allows both that media files are changed and this, in the libraries chosen, by the rules
    /// saved, and with everything a scheduled removal checks. What can't be done now is left for the
    /// scheduled tasks (<see cref="UnwantedTracks.LookNewAsync"/>). Ends once Jellyfin has read the files changed again.
    /// </summary>
    public async Task RemoveNewAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken)
    {
        if (_tracks.Tasks is not { Allowed: true, NewTitles: true } || _tracks.Saved is not { } rules || _tracks.Always.Count == 0)
        {
            return;
        }

        await IdleAsync(cancellationToken).ConfigureAwait(false);
        var plans = await _tracks.LookNewAsync(rules, ids, cancellationToken).ConfigureAwait(false);
        var run = plans.Count == 0 ? null : await RemoveAsync(rules, plans, Now, null, cancellationToken).ConfigureAwait(false);
        if (run is { Changed: > 0 })
        {
            await TakenInAsync(plans, cancellationToken).ConfigureAwait(false);
        }

        var waiting = _tracks.Settle(rules, ids);
        if (run != null || waiting > 0)
        {
            var line = string.Create(CultureInfo.InvariantCulture, $"finished: {run?.Changed ?? 0:N0} files changed, {waiting:N0} titles left for the scheduled tasks") + (run?.Note is { } note ? ". " + note.English : string.Empty);
            var name = Raven.Companion.Tracks.NewTitleWork.RunName("Remove unwanted tracks", ids);
            _log.LogInformation("{Task}: {Line}", name, line);
            TaskLog.Write(name, line, warning: run?.Note != null);
        }
    }

    /// <summary>Waits for whatever is changing files now: a scheduled removal, one from new titles, or an undo.</summary>
    private async Task IdleAsync(CancellationToken cancellationToken)
    {
        while (Run is { Running: true })
        {
            await Task.Delay(TimeSpan.FromSeconds(1), cancellationToken).ConfigureAwait(false);
        }
    }

    /// <summary>Waits, for a while, until Jellyfin has read the files of [plans] that were changed again.</summary>
    private async Task TakenInAsync(IReadOnlyList<FilePlan> plans, CancellationToken cancellationToken)
    {
        var changed = All.Where(r => r.State == "kept").Select(r => r.ItemId).ToHashSet();
        var left = plans.Where(p => changed.Contains(p.ItemId)).ToList();
        var clock = Stopwatch.StartNew();
        while ((left = left.Where(p => !_tracks.TakenIn(p)).ToList()).Count > 0)
        {
            if (clock.Elapsed > TrackFixer.RereadWait)
            {
                _log.LogWarning("Unwanted tracks: Jellyfin has not read {Count} changed files again yet; what is read from them now may be read again at night", left.Count);
                return;
            }

            await Task.Delay(TimeSpan.FromSeconds(2), cancellationToken).ConfigureAwait(false);
        }
    }

    private async Task<RemovalRun?> RemoveAsync(TrackRules rules, IReadOnlyList<FilePlan> plans, long begun, IProgress<double>? progress, CancellationToken cancellationToken)
    {
        var smallest = plans.Min(p => p.Bytes);
        Begin(plans.Select(p => (new LeftAlone(p.ItemId, p.Name, p.Year, p.Season, p.Episode, Unsound().Said), (Func<CancellationToken, Task>)(stop => ChangeAsync(rules, p, begun, stop)))).ToList(), stop =>
        {
            // Before the self-test, which writes in every folder: for nothing when no file may follow it.
            WithinDay(smallest, begun);
            return TestAsync(plans, stop);
        }, progress);
        var work = _work;
        using (cancellationToken.Register(Stop))
        {
            await work.ConfigureAwait(false);
        }

        cancellationToken.ThrowIfCancellationRequested();
        return Run;
    }

    /// <summary>Starts [work], one file after another, unless some is under way.</summary>
    private RemovalRun Begin(IReadOnlyList<(LeftAlone File, Func<CancellationToken, Task> Work)> work, Func<CancellationToken, Task>? first = null, IProgress<double>? progress = null)
    {
        lock (_lock)
        {
            if (_run is { Running: true })
            {
                throw Busy();
            }

            _going?.Dispose();
            _going = new CancellationTokenSource();
            _progress = progress;
            _run = new RemovalRun(true, false, work.Count, 0, 0, 0, []);
            var token = _going.Token;
            _work = Task.Run(() => GoAsync(work, first, token), CancellationToken.None);
            return _run;
        }
    }

    private static UnwantedException Busy() => new(Said.It("unwanted_already_removing", "Tracks are already being removed. Wait for that to finish, or stop it first."));

    /// <summary>Stops after what can't be left half done: a file not yet replaced stays as it was.</summary>
    public void Stop()
    {
        lock (_lock)
        {
            _going?.Cancel();
        }
    }

    /// <summary>Starts making [id]'s original again and putting it back, tracks and all.</summary>
    public RemovalRun Undo(string id)
    {
        var r = Find(id);
        Undoable(r);
        return Begin([(new LeftAlone(r.ItemId, r.Name, r.Year, r.Season, r.Episode, Unsound().Said), stop => RestoreAsync(id, stop))]);
    }

    /// <summary>Deletes everything kept for undoing, now rather than when its time is up.</summary>
    public async Task DeleteKeptAsync(CancellationToken cancellationToken)
    {
        if (Run is { Running: true })
        {
            throw Busy();
        }

        await _changing.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            foreach (var r in All.Where(r => r.State == "kept"))
            {
                Alone(r.Path, () => Forget(r));
            }
        }
        finally
        {
            _changing.Release();
        }
    }

    private void Forget(TrackRemoval r)
    {
        // The file itself is whole without it.
        Gone(r.Path + RemovedEnd);
        Keep(r with { State = "deleted", KeptBytes = 0 });
    }

    private static void Undoable(TrackRemoval r)
    {
        if (r.State != "kept" || !File.Exists(r.Path + RemovedEnd))
        {
            throw new UnwantedException(Said.It("unwanted_removed_gone", "The removed tracks are no longer kept."));
        }

        var now = new FileInfo(r.Path);
        if (!now.Exists || now.Length != r.BytesAfter || now.LastWriteTimeUtc.Ticks != r.Written || HardLinks.Count(r.Path) != 1)
        {
            throw new UnwantedException(Said.It("unwanted_replaced_since", "The file has been moved, replaced or changed since, so its tracks cannot be put back."));
        }
    }

    private async Task RestoreAsync(string id, CancellationToken stop)
    {
        var r = Find(id);
        Undoable(r);
        Room(r.Path, r.BytesBefore);
        var made = r.Path + NewEnd;
        _db.PutPair(WorkingKind, r.Path, string.Empty);
        try
        {
            await Task.Run(
                () => Restore(r.Path, r.Path + RemovedEnd, made, r.BytesBefore, true, stop),
                CancellationToken.None).ConfigureAwait(false);
            stop.ThrowIfCancellationRequested();
            HardLinks.OwnAs(r.Path, made);
            File.SetLastWriteTimeUtc(made, new DateTime(r.WrittenBefore, DateTimeKind.Utc));
            Undoable(r);
            if (_library.GetItemById(r.ItemId) is Video video && Playing(video))
            {
                throw new UnwantedException(Said.It("unwanted_playing", "It is being played."));
            }

            var going = r with { State = "restoring" };
            Keep(going);
            Swap(r.Path, made, () => Keep(r));
            Finish(going);
            _log.LogInformation("Unwanted tracks: put back the tracks of {Path}", r.Path);
        }
        finally
        {
            Gone(made);
            _db.DeletePair(WorkingKind, r.Path);
        }
    }

    /// <summary>Makes the original of [path] again in [made] from what was [removed], and reads it back from the disk.</summary>
    private void Restore(string path, string removed, string made, long length, bool tell, CancellationToken stop)
    {
        using var copy = Open(path);
        using var kept = Open(removed);
        using (var output = new FileStream(made, FileMode.Create, FileAccess.ReadWrite, FileShare.None, 1024 * 1024))
        {
            if (!RemovedTracks.Rebuild(copy, kept, output, stop, tell ? Percents(path, 0, 50) : null) || output.Length != length)
            {
                throw Unsound();
            }

            output.Flush(flushToDisk: true);
        }

        // Against the same digest.
        using var again = Open(made);
        kept.Position = 24;
        var digest = new byte[32];
        kept.ReadExactly(digest);
        if (!System.Security.Cryptography.SHA256.HashData(again).AsSpan().SequenceEqual(digest))
        {
            throw Unsound();
        }
    }

    /// <summary>[made] takes [path]'s place. The file there is only moved aside: <see cref="Finish"/> deletes it.</summary>
    private void Swap(string path, string made, Action failed) => Quietly(path, () =>
    {
        // Two renames, never one over the other: an Unraid share may hold the two on different drives.
        var (was, now) = (new FileInfo(path).Length, new FileInfo(made).Length);
        File.Move(path, path + AsideEnd);
        try
        {
            File.Move(made, path);
            // Each name must now lead to the other file before the old one is let go.
            if (new FileInfo(path).Length != now || new FileInfo(path + AsideEnd).Length != was || File.Exists(made))
            {
                throw Unsound();
            }
        }
        catch
        {
            File.Move(path + AsideEnd, path, overwrite: true);
            failed();
            throw;
        }
    });

    /// <summary>Once the new file is in place: the one before goes, and the record says so.</summary>
    private void Finish(TrackRemoval r)
    {
        Alone(r.Path, () =>
        {
            // Not gone? Then the hourly tidy tries again.
            Gone(r.Path + AsideEnd);
            if (r.State == "restoring")
            {
                Gone(r.Path + RemovedEnd);
                Keep(r with { State = "undone", KeptBytes = 0, UndoneAt = _time.GetUtcNow().ToUnixTimeMilliseconds() });
            }
            else
            {
                Keep(r with { State = "kept", Written = new FileInfo(r.Path).LastWriteTimeUtc.Ticks });
            }
        });
        Tell(r.ItemId);
    }

    private static FileStream Open(string path) => new(path, FileMode.Open, FileAccess.Read, FileShare.Read, 1024 * 1024);

    /// <summary>Refuses to begin writing [bytes] beside [path] when that would take room that must stay free.</summary>
    private void Room(string path, long bytes)
    {
        if (new DriveInfo(path).AvailableFreeSpace < bytes + Space.LeaveFree)
        {
            throw NoRoom();
        }
    }

    /// <summary>Refuses to write [bytes] more in the run that [begun] then, when that would pass the most to write in a day.</summary>
    private void WithinDay(long bytes, long begun)
    {
        var most = Space.DayBytes;
        var since = begun - (long)Day.TotalMilliseconds;
        var written = most > 0 ? All.Sum(r => (r.Begun > since ? r.BytesBefore : 0) + (r.UndoneAt > since ? r.BytesBefore : 0)) : 0;
        if (written > 0 && written + bytes > most)
        {
            throw new NoRoomException(Said.It("unwanted_day_reached", "The most to write in a day has been reached. The remaining files are unchanged."));
        }
    }

    private static NoRoomException NoRoom() => new(Said.It("unwanted_no_space", "There is not enough free space to go on. The remaining files are unchanged."));

    /// <summary>Tells how far a file has got, and stops when something else is using up the free space meanwhile.</summary>
    private Action<double> Percents(string path, int from, int span)
    {
        var told = -1;
        return part =>
        {
            var percent = from + (int)(part * span);
            if (percent == told)
            {
                return;
            }

            told = percent;
            Update(r => r with { Percent = percent });
            Room(path, 0);
        };
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        // Puts right whatever a stop part-way left, then once an hour deletes removed tracks whose time is up.
        _timer = new Timer(_ => _ = Task.Run(TidyAsync), null, TimeSpan.FromSeconds(5), TimeSpan.FromHours(1));
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public async Task StopAsync(CancellationToken cancellationToken)
    {
        Stop();
        if (_timer != null)
        {
            await _timer.DisposeAsync().ConfigureAwait(false);
        }

        // Its copy is deleted before the next logic starts.
        await _changing.WaitAsync(cancellationToken).ConfigureAwait(false);
        _changing.Release();
    }

    /// <inheritdoc />
    public void Dispose()
    {
        Stop();
        _timer?.Dispose();
    }

    /// <summary>Finishes or takes back what a crash left between two steps, and deletes what was kept long enough.</summary>
    public async Task TidyAsync()
    {
        if (!await _changing.WaitAsync(0).ConfigureAwait(false))
        {
            return;
        }

        try
        {
            foreach (var path in _db.Pairs(WorkingKind).Keys.Concat(All.Where(r => r.State is not ("undone" or "deleted")).Select(r => r.Path))
                .Concat(_db.Pairs(TestKind).Keys.Select(place => Path.Combine(place, TestFiles[0]))).Distinct().ToList())
            {
                Alone(path, () => FromFirstName(path));
            }

            foreach (var (path, _) in _db.Pairs(WorkingKind))
            {
                // Only ever a copy of our own.
                Alone(path, () =>
                {
                    Gone(path + NewEnd);
                    if (All.All(r => r.Path != path || r.State is "undone" or "deleted"))
                    {
                        Gone(path + RemovedEnd);
                    }

                    _db.DeletePair(WorkingKind, path);
                });
            }

            foreach (var (place, _) in _db.Pairs(TestKind))
            {
                Alone(place, () =>
                {
                    ClearTest(place);
                    _db.DeletePair(TestKind, place);
                });
            }

            foreach (var r in All)
            {
                Alone(r.Path, () => Tidy(r));
            }

            foreach (var old in All.Where(r => r.State is "undone" or "deleted").Skip(MostRecords))
            {
                _db.DeletePair(Kind, old.Id);
            }
        }
        catch (ObjectDisposedException)
        {
            // The server is stopping: the next start does it.
        }
        finally
        {
            _changing.Release();
        }
    }

    /// <summary>Gives the files beside [path] from before December 2026 (".nitrate-removed" and so on) their names now.</summary>
    private static void FromFirstName(string path)
    {
        foreach (var end in new[] { RemovedEnd, AsideEnd, NewEnd })
        {
            var first = path + end.Replace(".raven-", ".nitrate-", StringComparison.Ordinal);
            if (File.Exists(first) && !File.Exists(path + end))
            {
                File.Move(first, path + end);
            }
        }
    }

    /// <summary>One file that can't be tidied now waits for the next time, and holds up no other.</summary>
    private void Alone(string path, Action tidy)
    {
        try
        {
            tidy();
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            _log.LogWarning("Unwanted tracks: tidying up after {Path} waits: {Message}", path, e.Message);
        }
    }

    private static void Gone(string path)
    {
        if (File.Exists(path))
        {
            File.Delete(path);
        }
    }

    private void Tidy(TrackRemoval r)
    {
        if (r.State is "swapping" or "restoring")
        {
            // Told by their sizes, which always differ.
            static long? Size(string path) => new FileInfo(path) is { Exists: true } file ? file.Length : null;
            var (was, now) = r.State == "swapping" ? (r.BytesBefore, r.BytesAfter) : (r.BytesAfter, r.BytesBefore);
            var (here, aside) = (Size(r.Path), Size(r.Path + AsideEnd));
            if (here == now && (aside == null || aside == was))
            {
                Finish(r);
                return;
            }

            if (here == null && aside == was)
            {
                Quietly(r.Path, () => File.Move(r.Path + AsideEnd, r.Path));
                _log.LogWarning("Unwanted tracks: put back {Path}, whose replacement was interrupted", r.Path);
            }
            else if (here != was)
            {
                _log.LogWarning("Unwanted tracks: {Path} is neither file it should be, so what is beside it is left as it is", r.Path);
                return;
            }

            if (r.State == "restoring")
            {
                Keep(r with { State = "kept" });
            }
            else
            {
                Gone(r.Path + RemovedEnd);
                _db.DeletePair(Kind, r.Id);
            }
        }
        else if (r.State == "kept" && r.KeptUntil <= _time.GetUtcNow().ToUnixTimeMilliseconds())
        {
            Forget(r);
        }
    }

    private async Task GoAsync(IReadOnlyList<(LeftAlone File, Func<CancellationToken, Task> Work)> work, Func<CancellationToken, Task>? first, CancellationToken stop)
    {
        var stopped = false;
        Said? note = null;
        foreach (var (file, change) in work)
        {
            Said? left = null;
            try
            {
                await _changing.WaitAsync(stop).ConfigureAwait(false);
                try
                {
                    if (first != null)
                    {
                        await FileReading.Gate.RunAsync(() => first(stop), stop, priority: true).ConfigureAwait(false);
                        first = null;
                    }

                    // One big read or write at a time on the server, before the nightly tasks' own.
                    await FileReading.Gate.RunAsync(() => change(stop), stop, priority: true).ConfigureAwait(false);
                }
                finally
                {
                    _changing.Release();
                }
            }
            catch (OperationCanceledException)
            {
                stopped = true;
                break;
            }
            catch (NoRoomException e)
            {
                stopped = true;
                note = e.Said;
                break;
            }
            catch (Exception e) when (first != null)
            {
                // The self-test itself broke down: without it, nothing is changed.
                _log.LogWarning(e, "Unwanted tracks: the self-test ended early");
                stopped = true;
                note = Unwritable(e);
                break;
            }
            catch (SaidException e)
            {
                left = e.Said;
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                left = Unwritable(e);
            }
            catch (Exception e) when (e is not OutOfMemoryException)
            {
                _log.LogWarning(e, "Unwanted tracks: {Name} was left as it is", file.Name);
                left = Unwritable(e);
            }

            Update(r => r with
            {
                Done = r.Done + 1,
                Percent = 0,
                Changed = r.Changed + (left == null ? 1 : 0),
                Left = left == null ? r.Left : [.. r.Left, file with { Note = left }],
            });
        }

        var ended = Update(r => r with { Running = false, Stopped = stopped, Percent = 0, Note = note });
        _log.LogInformation("Unwanted tracks: {Changed} of {Total} files changed, {Left} left as they are", ended.Changed, ended.Total, ended.Left.Count);
    }

    /// <summary>One file: judged afresh, copied without the tracks, the copy checked, then put in its place.</summary>
    private async Task ChangeAsync(TrackRules rules, FilePlan listed, long begun, CancellationToken stop)
    {
        var video = _library.GetItemById(listed.ItemId) as Video ?? throw new UnwantedException(Said.It("unwanted_no_such_title", "This title is no longer in the library."));
        // The rules and the server's language as they are now, not as they were when this began.
        if (_tracks.Saved is not { } saved || !saved.Same(rules))
        {
            throw new UnwantedException(Said.It("unwanted_dry_run_again", "There is no finished check with the current choices. Run \"Check for unwanted tracks\" first."));
        }

        // Turned off part-way: the files not yet changed stay as they are.
        if (!_tracks.Tasks.Allowed)
        {
            throw new NoRoomException(Said.It("unwanted_not_allowed", "Raven is not allowed to modify media files."));
        }

        var path = video.Path;
        var plan = _tracks.LookAfresh(rules, video);
        if (plan.State == "linked")
        {
            throw new UnwantedException(Said.It("unwanted_linked_now", "The file is hard-linked, so it is most likely still seeding."));
        }

        static IEnumerable<int> Going(FilePlan p) => p.Tracks.Where(t => t.Remove).Select(t => t.Track.Index);
        if (plan.State != "change" || (plan.Bytes, plan.Written) != (listed.Bytes, listed.Written) || !Going(plan).SequenceEqual(Going(listed)))
        {
            throw new UnwantedException(plan.Note ?? Said.It("unwanted_changed_since", "The file or what is known of it has changed since the check. Run the check again."));
        }

        // Not being able to count is not the same as there being one.
        if (HardLinks.Count(path) != 1)
        {
            throw new UnwantedException(Said.It("unwanted_links_unknown", "The server cannot tell whether this file is hard-linked."));
        }

        if (Playing(video))
        {
            throw new UnwantedException(Said.It("unwanted_playing", "It is being played."));
        }

        var made = path + NewEnd;
        var removed = path + RemovedEnd;
        if (File.Exists(removed) || File.Exists(path + AsideEnd))
        {
            throw new UnwantedException(Said.It("unwanted_removed_there", "Tracks removed from this file earlier are still kept. Delete them first."));
        }

        WithinDay(plan.Bytes, begun);
        Room(path, plan.Bytes);
        _db.PutPair(WorkingKind, path, string.Empty);
        try
        {
            await Task.Run(() => MakeAndCheck(path, made, removed, Going(plan).ToHashSet(), stop), CancellationToken.None).ConfigureAwait(false);
            await ReadAsBeforeAsync(path, made, Going(plan).ToHashSet(), (video.RunTimeTicks ?? 0) / TimeSpan.TicksPerSecond, stop).ConfigureAwait(false);
            stop.ThrowIfCancellationRequested();

            if (!HardLinks.OwnAs(path, made))
            {
                throw new UnwantedException(Said.It("unwanted_owner", "The server cannot give the new file the owner and permissions of this one."));
            }

            // Nothing may have touched it, linked it or begun playing it meanwhile.
            var before = new FileInfo(path);
            if ((before.Length, before.LastWriteTimeUtc.Ticks) != (plan.Bytes, plan.Written) || HardLinks.Count(path) != 1)
            {
                throw new UnwantedException(Said.It("unwanted_changed_since", "The file or what is known of it has changed since the check. Run the check again."));
            }

            if (Playing(video))
            {
                throw new UnwantedException(Said.It("unwanted_playing", "It is being played."));
            }

            var after = new FileInfo(made);
            if (after.Length == plan.Bytes)
            {
                throw Unsound();
            }

            var now = _time.GetUtcNow();
            var removal = new TrackRemoval(
                Guid.NewGuid().ToString("N"), video.Id, plan.Name, plan.Year, plan.Season, plan.Episode, path, now.ToUnixTimeMilliseconds(),
                plan.Tracks.Where(t => t.Remove).Select(t => t.Track).ToList(), plan.Bytes, after.Length, after.LastWriteTimeUtc.Ticks, (now + Kept).ToUnixTimeMilliseconds(), "swapping", new FileInfo(removed).Length, plan.Written, Begun: begun);
            Keep(removal);
            Swap(path, made, () => _db.DeletePair(Kind, removal.Id));
            Finish(removal);
            _log.LogInformation("Unwanted tracks: removed {Count} tracks from {Path}", removal.Tracks.Count, path);
        }
        finally
        {
            Gone(made);
            if (All.All(r => r.Path != path || r.State is "undone" or "deleted"))
            {
                Gone(removed);
            }

            _db.DeletePair(WorkingKind, path);
        }

        _tracks.Removed(plan);
    }

    private void MakeAndCheck(string path, string made, string removed, HashSet<int> going, CancellationToken stop, bool tell = true)
    {
        string kept;
        IReadOnlyList<MkvTrack> before;
        var runs = new List<CopiedRun>();
        using (var source = Open(path))
        {
            before = MkvTags.Read(source);
            using var output = new FileStream(made, FileMode.Create, FileAccess.ReadWrite, FileShare.None, 1024 * 1024);
            kept = MkvStrip.Write(source, output, going, stop, tell ? Percents(path, 0, 40) : null, runs);
            output.Flush(flushToDisk: true);
            using var rest = new FileStream(removed, FileMode.CreateNew, FileAccess.ReadWrite, FileShare.None, 1024 * 1024);
            RemovedTracks.Write(source, output.Length, runs, rest, stop);
            rest.Flush(flushToDisk: true);
        }

        // Read back from the disk, whole; then, with what was left out, it must make the original again.
        using var again = Open(made);
        using var left = Open(removed);
        var after = MkvTags.Read(again);
        if (!after.SequenceEqual(before.Where(t => !going.Contains(t.Ordinal)).Select((t, i) => t with { Ordinal = i }))
            || MkvStrip.Digest(again, stop, tell ? Percents(path, 40, 30) : null) != kept
            || !RemovedTracks.Rebuild(again, left, null, stop, tell ? Percents(path, 70, 30) : null))
        {
            throw Unsound();
        }

        HardLinks.OwnAs(path, removed);
    }

    /// <summary>
    /// The server's own ffmpeg, which shares nothing with Raven's reading, must find the same packets
    /// at the same times in both files' kept tracks: at the start, half-way and near the end, reached by the index.
    /// </summary>
    private async Task ReadAsBeforeAsync(string path, string made, HashSet<int> going, long seconds, CancellationToken stop)
    {
        var tracks = MkvTags.Read(path).Where(t => t.Type is 1 or 2 or 17).ToList();
        var stay = tracks.Where(t => !going.Contains(t.Ordinal)).ToList();
        var shift = stay.Select(t => t.Ordinal - going.Count(g => g < t.Ordinal)).ToList();
        foreach (var at in new[] { 0, seconds / 2, seconds * 9 / 10 }.Distinct())
        {
            var was = await PacketsAsync(path, stay.Select(t => t.Ordinal), at, stop).ConfigureAwait(false);
            var now = await PacketsAsync(made, shift, at, stop).ConfigureAwait(false);
            if (was != now || (at == 0 && was.Split('\n').All(l => l.Length == 0 || l[0] == '#')))
            {
                throw Unsound();
            }
        }
    }

    private Task<string> PacketsAsync(string path, IEnumerable<int> streams, long at, CancellationToken stop) => FfmpegAsync(
        [
            "-v", "error", "-ss", at.ToString(CultureInfo.InvariantCulture), "-t", "10", "-copyts", "-f", "matroska", "-i", path,
            .. streams.SelectMany(s => new[] { "-map", "0:" + s.ToString(CultureInfo.InvariantCulture) }),
            "-c", "copy", "-f", "framehash", "-",
        ],
        stop);

    /// <summary>Runs the server's ffmpeg and gives what it wrote; anything it complains of enough to fail is a failed check.</summary>
    private async Task<string> FfmpegAsync(IReadOnlyList<string> args, CancellationToken stop)
    {
        var info = new ProcessStartInfo(_encoder.EncoderPath) { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false, CreateNoWindow = true };
        foreach (var arg in args)
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info) ?? throw new InvalidOperationException("ffmpeg did not start"); // English on purpose: an internal fault.
        try
        {
            var errors = process.StandardError.ReadToEndAsync(stop);
            var packets = await process.StandardOutput.ReadToEndAsync(stop).ConfigureAwait(false);
            await process.WaitForExitAsync(stop).ConfigureAwait(false);
            if (process.ExitCode != 0)
            {
                _log.LogWarning("Unwanted tracks: ffmpeg failed: {Errors}", (await errors.ConfigureAwait(false)).Trim());
                throw Unsound();
            }

            return packets;
        }
        finally
        {
            if (!process.HasExited)
            {
                process.Kill(entireProcessTree: true);
            }
        }
    }

    private static UnwantedException Unsound() => new(Said.It("unwanted_check_failed", "The new file did not pass its checks, so it was discarded. The file is unchanged."));

    private static Said Unwritable(Exception e) => Said.It("unwanted_not_written", "The file could not be changed: " + e.Message, e.Message);

    private bool Playing(Video video)
    {
        var ids = _library.GetLocalAlternateVersionIds(video).Append(video.Id).ToHashSet();
        return _sessions.Sessions.Any(s => s.NowPlayingItem != null && (ids.Contains(s.NowPlayingItem.Id) || (Guid.TryParse(s.PlayState?.MediaSourceId, out var source) && ids.Contains(source))));
    }

    /// <summary>Does [change] to [path] without Jellyfin's folder watch taking the moment between two names for a deletion.</summary>
    private void Quietly(string path, Action change)
    {
        _monitor.ReportFileSystemChangeBeginning(path);
        try
        {
            change();
        }
        finally
        {
            _monitor.ReportFileSystemChangeComplete(path, false);
        }
    }

    private void Tell(Guid itemId)
    {
        if (_library.GetItemById(itemId) is { } item)
        {
            _fixer.Rescan(item);
        }
    }

    private TrackRemoval Find(string id) =>
        _db.Pair(Kind, id) is { } kept ? JsonSerializer.Deserialize<TrackRemoval>(kept, Json)! : throw new UnwantedException(Said.It("unwanted_no_such_removal", "There is no record of this change."));

    private void Keep(TrackRemoval removal) => _db.PutPair(Kind, removal.Id, JsonSerializer.Serialize(removal, Json));

    private RemovalRun Update(Func<RemovalRun, RemovalRun> change)
    {
        lock (_lock)
        {
            _run = change(_run!);
            _progress?.Report(_run.Total > 0 ? Math.Min(100, (_run.Done * 100.0 + _run.Percent) / _run.Total) : 0);
            return _run;
        }
    }
}
