using System.Collections.Concurrent;
using System.Text.Json;
using System.Text.Json.Serialization;
using Raven.Companion.Partners;
using Raven.Companion.Storage;

namespace Raven.Companion.WatchLog;

/// <summary>One thing that happened to someone's own watched mark or resume point for a title, or to a group's record of it for them.</summary>
/// <param name="At">When, epoch ms.</param>
/// <param name="Kind">What happened (<see cref="WatchLogBook"/>'s constants).</param>
/// <param name="ItemId">The title.</param>
/// <param name="Device">The device playing it, where a playback says so.</param>
/// <param name="App">The app on it.</param>
/// <param name="GroupIds">The watch groups it was for.</param>
/// <param name="PlaylistId">The playlist it was watched from.</param>
/// <param name="PositionMs">Where the playback was.</param>
/// <param name="Completed">Whether Jellyfin took it as played to the end.</param>
/// <param name="Reason">Why Jellyfin saved it, or what asked for it.</param>
/// <param name="Before">Their own state before.</param>
/// <param name="After">Their own state after.</param>
/// <param name="Flag">Why it's worth a look (<see cref="WatchLogBook.InSession"/>, <see cref="WatchLogBook.AfterGroup"/>).</param>
public record WatchLogEntry(
    long At, string Kind, Guid ItemId, string? Device = null, string? App = null, IReadOnlyList<Guid>? GroupIds = null, Guid? PlaylistId = null,
    long? PositionMs = null, bool? Completed = null, string? Reason = null, OwnState? Before = null, OwnState? After = null, string? Flag = null);

/// <summary>
/// Each person's log of what changed their watched marks and resume points, to find out afterwards why a
/// title is marked: kept <see cref="KeepDays"/> days, at most <see cref="KeepEach"/> lines a person, read
/// only by themselves. Written on a thread of its own, so nothing that saves watch state waits for it.
/// </summary>
public class WatchLogBook
{
    /// <summary>A playback started.</summary>
    public const string Started = "started";

    /// <summary>A playback stopped.</summary>
    public const string Stopped = "stopped";

    /// <summary>The app said who a playback is for (no groups and no playlist: their own).</summary>
    public const string Said = "said";

    /// <summary>The app said the stream is only restarting.</summary>
    public const string GoesOn = "goeson";

    /// <summary>Their own state changed.</summary>
    public const string Changed = "changed";

    /// <summary>Their own state was put back after a playback counted apart.</summary>
    public const string PutBack = "putback";

    /// <summary>Their marks were restored from a copy (one line for all of them, naming no title).</summary>
    public const string Restored = "restored";

    /// <summary>Marked watched in a group's record.</summary>
    public const string GroupMarked = "groupmarked";

    /// <summary>Marked unwatched in a group's record.</summary>
    public const string GroupUnmarked = "groupunmarked";

    /// <summary>A group's resume point was kept.</summary>
    public const string GroupResume = "groupresume";

    /// <summary>Stopped as their own though a Live Group Session was on the title.</summary>
    public const string InSession = "session";

    /// <summary>Stopped as their own though they played it for a group shortly before.</summary>
    public const string AfterGroup = "aftergroup";

    /// <summary>How long a line is kept.</summary>
    public const int KeepDays = 30;

    /// <summary>The most lines kept for one person.</summary>
    public const int KeepEach = 3000;

    private const string Kind = "watchlog";
    private const int TidyEvery = 200;

    private static readonly JsonSerializerOptions Json = new() { DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull };

    [ThreadStatic]
    private static string? _cause;

    private readonly CompanionDb _db;
    private readonly TimeProvider _time;
    private readonly ConcurrentQueue<(Guid User, WatchLogEntry Entry)> _waiting = new();
    private readonly object _writing = new();
    private long _written;
    private int _draining;

    /// <summary>Initializes a new instance of the <see cref="WatchLogBook"/> class.</summary>
    public WatchLogBook(CompanionDb db, TimeProvider time)
    {
        _db = db;
        _time = time;
    }

    /// <summary>Gets what the Companion is saving watch state for on this thread (null: someone else is saving it).</summary>
    public static string? Cause => _cause;

    /// <summary>Runs [save], which saves watch state, with [cause] as its reason in the log.</summary>
    public static void Saving(string cause, Action save)
    {
        var before = _cause;
        _cause = cause;
        try
        {
            save();
        }
        finally
        {
            _cause = before;
        }
    }

    /// <summary>Writes one line for [user], a moment later. Never throws.</summary>
    public void Note(Guid user, string kind, Guid itemId, Func<WatchLogEntry, WatchLogEntry>? more = null)
    {
        try
        {
            var entry = new WatchLogEntry(_time.GetUtcNow().ToUnixTimeMilliseconds(), kind, itemId);
            _waiting.Enqueue((user, more is null ? entry : more(entry)));
            if (Interlocked.Exchange(ref _draining, 1) == 0)
            {
                _ = Task.Run(() =>
                {
                    Interlocked.Exchange(ref _draining, 0);
                    Write();
                });
            }
        }
        catch (Exception)
        {
            // Never in the way of what it's about.
        }
    }

    /// <summary>[user]'s own lines from [days] days back, oldest first: the newest [limit] of them.</summary>
    public IReadOnlyList<WatchLogEntry> Read(Guid user, int days, int limit)
    {
        Write();
        var now = _time.GetUtcNow();
        return _db.RecordsBetween(Kind, user.ToString("N"), now.AddDays(-days).ToUnixTimeMilliseconds(), long.MaxValue)
            .Select(r => Parse(r.Value)).OfType<WatchLogEntry>().TakeLast(limit).ToList();
    }

    private static WatchLogEntry? Parse(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<WatchLogEntry>(json, Json);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private void Write()
    {
        lock (_writing)
        {
            var people = new HashSet<Guid>();
            while (_waiting.TryDequeue(out var next))
            {
                try
                {
                    // Lines of the same millisecond keep the order they happened in.
                    var n = _written++;
                    _db.PutRecord(Kind, next.User.ToString("N"), $"{next.Entry.At:D15}-{n % 1_000_000:D6}", JsonSerializer.Serialize(next.Entry, Json), next.Entry.At);
                    people.Add(next.User);
                    if (n % TidyEvery == 0)
                    {
                        _db.DeleteOlder(Kind, _time.GetUtcNow().AddDays(-KeepDays).ToUnixTimeMilliseconds());
                        foreach (var p in people)
                        {
                            _db.KeepNewest(Kind, p.ToString("N"), KeepEach);
                        }
                    }
                }
                catch (Exception)
                {
                    // A line lost, never a playback or a mark.
                }
            }
        }
    }
}
