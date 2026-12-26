using System.Collections.Concurrent;
using System.Diagnostics;
using System.Globalization;
using System.Text.Json;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Scanning;
using Nitrate.Companion.Storage;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Unwanted;

/// <summary>One file that had tracks removed, kept as a record and for putting its original back.</summary>
/// <param name="Id">The removal.</param>
/// <param name="ItemId">The title.</param>
/// <param name="Name">The film's name, or the show's.</param>
/// <param name="Year">A film's year.</param>
/// <param name="Season">An episode's season.</param>
/// <param name="Episode">An episode's number.</param>
/// <param name="Path">The file.</param>
/// <param name="By">Who asked for it.</param>
/// <param name="At">When.</param>
/// <param name="Tracks">The tracks removed.</param>
/// <param name="BytesBefore">The original's size.</param>
/// <param name="BytesAfter">The new file's size.</param>
/// <param name="Written">When the new file was last changed (UTC ticks): what tells it from one put there since.</param>
/// <param name="KeptUntil">When the original is deleted.</param>
/// <param name="State">"swapping" (between the two renames), "kept" (the original is kept), "undone" or "deleted" (the original is gone).</param>
public record TrackRemoval(string Id, Guid ItemId, string Name, int? Year, int? Season, int? Episode, string Path, string By, long At, IReadOnlyList<FileTrack> Tracks, long BytesBefore, long BytesAfter, long Written, long KeptUntil, string State);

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
public record RemovalRun(bool Running, bool Stopped, int Total, int Done, int Percent, int Changed, IReadOnlyList<LeftAlone> Left);

/// <summary>
/// Removes unwanted tracks from MKV files, only when an admin asks and only what a finished dry run
/// listed. Each file is read and judged afresh, and left alone unless the answer is exactly what the
/// dry run showed. A copy without the tracks is written beside it (<see cref="MkvStrip"/>), read back
/// and compared, and opened by the server's own ffmpeg, before it takes the file's name. The original
/// is kept beside it for <see cref="Kept"/>, and can be put back.
/// </summary>
public sealed class TrackRemover : IHostedService, IDisposable
{
    /// <summary>How long an original is kept.</summary>
    public static readonly TimeSpan Kept = TimeSpan.FromDays(7);

    /// <summary>What an original's name ends in while it is kept: no longer a video's, so nothing plays or lists it.</summary>
    public const string OriginalEnd = ".nitrate-original";

    /// <summary>What a copy's name ends in until it takes the file's.</summary>
    public const string NewEnd = ".nitrate-new";

    private const string Kind = "trackremovals";
    private const string WorkingKind = "trackremoving";
    private const int MostRecords = 500;
    private const long SpareBytes = 1024L * 1024 * 1024;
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

    /// <summary>
    /// Starts removing what the dry run started at [startedAt] listed: from [itemId]'s file, or every
    /// file it said would change. Refused unless that is still the last dry run, with the same rules.
    /// </summary>
    public RemovalRun Start(User user, long startedAt, Guid? itemId)
    {
        var rules = _tracks.Saved ?? throw new UnwantedException(Said.It("unwanted_rules_missing", "The tracks to keep have not been chosen, or could not be read. Choose them again first."));
        if (_tracks.Run is not { Running: false } run || run.StartedAt != startedAt || !run.Rules.Same(rules) || !run.Always.SequenceEqual(_tracks.Always) || run.Always.Count == 0)
        {
            throw new UnwantedException(Said.It("unwanted_dry_run_again", "The tracks to keep have changed since this dry run. Do a dry run again first."));
        }

        var plans = run.Files.Where(f => f.State == "change" && (itemId == null || f.ItemId == itemId)).ToList();
        if (plans.Count == 0)
        {
            throw new UnwantedException(Said.It("unwanted_nothing_to_remove", "The dry run lists nothing to remove."));
        }

        lock (_lock)
        {
            if (_run is { Running: true })
            {
                throw new UnwantedException(Said.It("unwanted_already_removing", "Tracks are already being removed. Wait for that to finish, or stop it first."));
            }

            _going?.Dispose();
            _going = new CancellationTokenSource();
            _run = new RemovalRun(true, false, plans.Count, 0, 0, 0, []);
            var token = _going.Token;
            _ = Task.Run(() => GoAsync(user.Username, rules, plans, token), CancellationToken.None);
            return _run;
        }
    }

    /// <summary>Stops after what can't be left half done: a file not yet replaced stays as it was.</summary>
    public void Stop()
    {
        lock (_lock)
        {
            _going?.Cancel();
        }
    }

    /// <summary>Puts [id]'s original back, tracks and all.</summary>
    public async Task<TrackRemoval> UndoAsync(string id, CancellationToken cancellationToken)
    {
        await _changing.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var removal = Find(id);
            var original = removal.Path + OriginalEnd;
            if (removal.State != "kept" || !File.Exists(original))
            {
                throw new UnwantedException(Said.It("unwanted_original_gone", "The original file is no longer kept."));
            }

            var now = new FileInfo(removal.Path);
            if (!now.Exists || now.Length != removal.BytesAfter || now.LastWriteTimeUtc.Ticks != removal.Written)
            {
                throw new UnwantedException(Said.It("unwanted_replaced_since", "The file has been moved, replaced or changed since, so the original cannot be put back over it."));
            }

            Quietly(removal.Path, () => File.Move(original, removal.Path, overwrite: true));
            var undone = removal with { State = "undone" };
            Keep(undone);
            Tell(removal.ItemId);
            _log.LogInformation("Unwanted tracks: put back the original of {Path}", removal.Path);
            return undone;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            throw new UnwantedException(Unwritable(e));
        }
        finally
        {
            _changing.Release();
        }
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        // Puts right whatever a stop part-way left, then once an hour deletes originals whose time is up.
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

    /// <summary>Finishes or takes back what a crash left between two steps, and deletes originals kept long enough.</summary>
    public async Task TidyAsync()
    {
        if (!await _changing.WaitAsync(0).ConfigureAwait(false))
        {
            return;
        }

        try
        {
            foreach (var (path, _) in _db.Pairs(WorkingKind))
            {
                // Only ever a copy of our own.
                Alone(path, () =>
                {
                    Gone(path + NewEnd);
                    _db.DeletePair(WorkingKind, path);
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
        var original = r.Path + OriginalEnd;
        if (r.State == "swapping")
        {
            // Told by their sizes, which always differ: the copy is the smaller.
            long? Size(string path) => new FileInfo(path) is { Exists: true } file ? file.Length : null;
            var (here, aside) = (Size(r.Path), Size(original));
            if (here == r.BytesAfter && aside == r.BytesBefore)
            {
                Keep(r with { State = "kept", Written = new FileInfo(r.Path).LastWriteTimeUtc.Ticks });
                Tell(r.ItemId);
            }
            else if (here == r.BytesBefore)
            {
                // Stopped before the file had been moved aside.
                _db.DeletePair(Kind, r.Id);
            }
            else if (aside == r.BytesBefore)
            {
                Quietly(r.Path, () => File.Move(original, r.Path, overwrite: true));
                _db.DeletePair(Kind, r.Id);
                _log.LogWarning("Unwanted tracks: put back {Path}, whose replacement was interrupted", r.Path);
            }
        }
        else if (r.State == "kept" && r.KeptUntil <= _time.GetUtcNow().ToUnixTimeMilliseconds())
        {
            // Never the last copy of a title still in the library: the file that replaced it must be there.
            if (File.Exists(r.Path) || _library.GetItemById(r.ItemId) == null)
            {
                Gone(original);
                Keep(r with { State = "deleted" });
            }
        }
    }

    private async Task GoAsync(string by, TrackRules rules, IReadOnlyList<FilePlan> plans, CancellationToken stop)
    {
        var stopped = false;
        foreach (var plan in plans)
        {
            Said? left = null;
            try
            {
                await _changing.WaitAsync(stop).ConfigureAwait(false);
                try
                {
                    // One big read or write at a time on the server, before the nightly tasks' own.
                    await FileReading.Gate.RunAsync(() => ChangeAsync(by, rules, plan, stop), stop, priority: true).ConfigureAwait(false);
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
                _log.LogWarning(e, "Unwanted tracks: {Name} was left as it is", plan.Name);
                left = Unwritable(e);
            }

            Update(r => r with
            {
                Done = r.Done + 1,
                Percent = 0,
                Changed = r.Changed + (left == null ? 1 : 0),
                Left = left == null ? r.Left : [.. r.Left, new LeftAlone(plan.ItemId, plan.Name, plan.Year, plan.Season, plan.Episode, left)],
            });
        }

        var ended = Update(r => r with { Running = false, Stopped = stopped, Percent = 0 });
        _log.LogInformation("Unwanted tracks: {Changed} of {Total} files changed, {Left} left as they are", ended.Changed, ended.Total, ended.Left.Count);
    }

    /// <summary>One file: judged afresh, copied without the tracks, the copy checked, then put in its place.</summary>
    private async Task ChangeAsync(string by, TrackRules rules, FilePlan listed, CancellationToken stop)
    {
        var video = _library.GetItemById(listed.ItemId) as Video ?? throw new UnwantedException(Said.It("unwanted_no_such_title", "This title is no longer in the library."));
        // The rules and the server's language as they are now, not as they were when this began.
        if (_tracks.Saved is not { } saved || !saved.Same(rules))
        {
            throw new UnwantedException(Said.It("unwanted_dry_run_again", "The tracks to keep have changed since this dry run. Do a dry run again first."));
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
            throw new UnwantedException(plan.Note ?? Said.It("unwanted_changed_since", "The file or what is known of it has changed since the dry run. Do a dry run again."));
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

        var original = path + OriginalEnd;
        var made = path + NewEnd;
        if (File.Exists(original))
        {
            throw new UnwantedException(Said.It("unwanted_original_there", "An earlier original of this file is still kept."));
        }

        if (new DriveInfo(path).AvailableFreeSpace < plan.Bytes + SpareBytes)
        {
            throw new UnwantedException(Said.It("unwanted_no_space", "There is not enough free space to write the new file while keeping the original."));
        }

        _db.PutPair(WorkingKind, path, string.Empty);
        try
        {
            await Task.Run(() => MakeAndCheck(path, made, Going(plan).ToHashSet(), stop), CancellationToken.None).ConfigureAwait(false);
            await ReadAsBeforeAsync(path, made, plan, stop).ConfigureAwait(false);
            stop.ThrowIfCancellationRequested();

            if (!HardLinks.OwnAs(path, made))
            {
                _log.LogWarning("Unwanted tracks: the new {Path} could not be given its original's owner", path);
            }

            // Nothing may have touched it, linked it or begun playing it meanwhile.
            var before = new FileInfo(path);
            if ((before.Length, before.LastWriteTimeUtc.Ticks) != (plan.Bytes, plan.Written) || HardLinks.Count(path) != 1)
            {
                throw new UnwantedException(Said.It("unwanted_changed_since", "The file or what is known of it has changed since the dry run. Do a dry run again."));
            }

            if (Playing(video))
            {
                throw new UnwantedException(Said.It("unwanted_playing", "It is being played."));
            }

            var after = new FileInfo(made);
            var now = _time.GetUtcNow();
            var removal = new TrackRemoval(
                Guid.NewGuid().ToString("N"), video.Id, plan.Name, plan.Year, plan.Season, plan.Episode, path, by, now.ToUnixTimeMilliseconds(),
                plan.Tracks.Where(t => t.Remove).Select(t => t.Track).ToList(), plan.Bytes, after.Length, after.LastWriteTimeUtc.Ticks, (now + Kept).ToUnixTimeMilliseconds(), "swapping");
            Keep(removal);
            Quietly(path, () =>
            {
                File.Move(path, original);
                try
                {
                    File.Move(made, path);
                }
                catch
                {
                    File.Move(original, path);
                    _db.DeletePair(Kind, removal.Id);
                    throw;
                }
            });
            Keep(removal with { State = "kept", Written = new FileInfo(path).LastWriteTimeUtc.Ticks });
            _log.LogInformation("Unwanted tracks: removed {Count} tracks from {Path} for {By}", removal.Tracks.Count, path, by);
        }
        finally
        {
            File.Delete(made);
            _db.DeletePair(WorkingKind, path);
        }

        _tracks.Removed(plan);
        Tell(video.Id);
    }

    private void MakeAndCheck(string path, string made, HashSet<int> going, CancellationToken stop)
    {
        string kept;
        IReadOnlyList<MkvTrack> before;
        var told = -1;
        void Progress(double part, int from)
        {
            var percent = from + (int)(part * 50);
            if (percent != told)
            {
                told = percent;
                Update(r => r with { Percent = percent });
            }
        }

        using (var source = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read, 1024 * 1024))
        {
            before = MkvTags.Read(source);
            using var output = new FileStream(made, FileMode.Create, FileAccess.ReadWrite, FileShare.None, 1024 * 1024);
            kept = MkvStrip.Write(source, output, going, stop, p => Progress(p, 0));
            output.Flush(flushToDisk: true);
        }

        // Read back from the disk, whole.
        using var again = new FileStream(made, FileMode.Open, FileAccess.Read, FileShare.Read, 1024 * 1024);
        var after = MkvTags.Read(again);
        if (!after.SequenceEqual(before.Where(t => !going.Contains(t.Ordinal)).Select((t, i) => t with { Ordinal = i })) || MkvStrip.Digest(again, stop, p => Progress(p, 50)) != kept)
        {
            throw Unsound();
        }
    }

    /// <summary>
    /// The server's own ffmpeg, which shares nothing with Nitrate's reading, must find the same packets
    /// at the same times in both files' kept tracks: at the start, half-way and near the end, reached by the index.
    /// </summary>
    private async Task ReadAsBeforeAsync(string path, string made, FilePlan plan, CancellationToken stop)
    {
        var going = plan.Tracks.Where(t => t.Remove).Select(t => t.Track.Index).ToHashSet();
        var tracks = MkvTags.Read(path).Where(t => t.Type is 1 or 2 or 17).ToList();
        var stay = tracks.Where(t => !going.Contains(t.Ordinal)).ToList();
        var shift = stay.Select(t => t.Ordinal - going.Count(g => g < t.Ordinal)).ToList();
        var seconds = (_library.GetItemById(plan.ItemId)?.RunTimeTicks ?? 0) / TimeSpan.TicksPerSecond;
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

    private async Task<string> PacketsAsync(string path, IEnumerable<int> streams, long at, CancellationToken stop)
    {
        var info = new ProcessStartInfo(_encoder.EncoderPath) { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false, CreateNoWindow = true };
        string[] args =
        [
            "-v", "error", "-ss", at.ToString(CultureInfo.InvariantCulture), "-t", "10", "-copyts", "-f", "matroska", "-i", path,
            .. streams.SelectMany(s => new[] { "-map", "0:" + s.ToString(CultureInfo.InvariantCulture) }),
            "-c", "copy", "-f", "framehash", "-",
        ];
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
                _log.LogWarning("Unwanted tracks: ffmpeg could not read {Path}: {Errors}", path, (await errors.ConfigureAwait(false)).Trim());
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
            return _run = change(_run!);
        }
    }
}
