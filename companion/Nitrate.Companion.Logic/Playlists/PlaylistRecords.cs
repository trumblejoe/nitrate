using System.Text.Json;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Playlists;

/// <summary>
/// A playlist's own record for one person, apart from their own watch state: which entries were
/// watched in it, where each started one left off, and the entry last played from it (where it
/// carries on from). Watching an entry on its own never touches it, and a sitting of the playlist
/// never touches the person's own Watched marks or resume points. A playlist can be watched at one's
/// own pace and on its broadcast schedule at once: each has a record of its own. A show watched again
/// beside the person's own marks (a rewatch) keeps one the same way, there only while it's under way.
/// </summary>
/// <param name="PlaylistId">The playlist.</param>
/// <param name="Watched">Entries watched in it.</param>
/// <param name="Resume">Where each started entry left off, ms (an entry watched to the end has none).</param>
/// <param name="LastId">The entry last played from it.</param>
/// <param name="LastAtMs">When, epoch ms.</param>
/// <param name="StartYear">The year its broadcast schedule starts in for them (<see cref="BroadcastSchedules"/>); null: not followed (any more), and always at their own pace.</param>
/// <param name="Broadcast">The record of its broadcast schedule, rather than of their own pace.</param>
/// <param name="Rewatch">The record of a show being watched again: <paramref name="PlaylistId"/> is the show.</param>
public record PlaylistRecord(Guid PlaylistId, IReadOnlyList<Guid> Watched, IReadOnlyDictionary<Guid, long> Resume, Guid? LastId, long LastAtMs, int? StartYear = null, bool Broadcast = false, bool Rewatch = false)
{
    /// <summary>A playlist nothing was watched in yet.</summary>
    public static PlaylistRecord Empty(Guid playlistId, bool broadcast = false) => new(playlistId, Array.Empty<Guid>(), new Dictionary<Guid, long>(), null, 0, Broadcast: broadcast);
}

/// <summary>What a sitting of a playlist changes in its record (the apps' own rules, core <c>PlaylistRecords</c>).</summary>
public static class PlaylistRules
{
    /// <summary>Watched to here (of its length) counts as watched, as Jellyfin's own default.</summary>
    public const double WatchedShare = 0.9;

    /// <summary>Less than this in: not worth a resume point (as Jellyfin's own minimum).</summary>
    public const long MinResumeMs = 60_000;

    /// <summary>
    /// A sitting of [itemId] stopped at [positionMs] of [runtimeMs] (null: not known) at [atMs]: watched
    /// when it got to <see cref="WatchedShare"/> (or [ended]), else its resume point.
    /// </summary>
    public static PlaylistRecord Stopped(PlaylistRecord record, Guid itemId, long positionMs, long? runtimeMs, bool ended, long atMs)
    {
        var done = ended || (runtimeMs is > 0 && positionMs >= runtimeMs.Value * WatchedShare);
        var watched = record.Watched.ToList();
        if (done && !watched.Contains(itemId))
        {
            watched.Add(itemId);
        }

        var resume = record.Resume.ToDictionary(r => r.Key, r => r.Value);
        if (done || positionMs < MinResumeMs)
        {
            resume.Remove(itemId);
        }
        else
        {
            resume[itemId] = positionMs;
        }

        return record with { Watched = watched, Resume = resume, LastId = itemId, LastAtMs = atMs };
    }
}

/// <summary>Each person's playlist records, one row per playlist in the plugin's database (and one for its broadcast schedule); each person's alone.</summary>
public class PlaylistRecordBook
{
    /// <summary>The most entries a record keeps (a record from an app holding more is refused).</summary>
    public const int MaxEntries = 20_000;

    private const string Kind = "plrecord";

    // The old records ("plrec") started from each person's own watching, so they're dropped.
    private const string OldKind = "plrec";
    private readonly CompanionDb _db;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="PlaylistRecordBook"/> class.</summary>
    public PlaylistRecordBook(CompanionDb db)
    {
        _db = db;
        _db.DeleteOlder(OldKind, long.MaxValue);
    }

    /// <summary>Every record of [user]'s, most recently sat in last.</summary>
    public IReadOnlyList<PlaylistRecord> All(Guid user) =>
        _db.Records(Kind, user.ToString("N")).Select(r => Read(r.Value)).OfType<PlaylistRecord>().ToList();

    /// <summary>[user]'s record of [playlistId] at their own pace, or on its broadcast schedule, or of the [rewatch] of that show; or null.</summary>
    public PlaylistRecord? Get(Guid user, Guid playlistId, bool broadcast = false, bool rewatch = false) =>
        _db.Record(Kind, user.ToString("N"), Key(playlistId, broadcast, rewatch)) is { } json ? Read(json) : null;

    /// <summary>
    /// Keeps [record] as [user]'s for its playlist and gives back what's kept.
    /// </summary>
    public PlaylistRecord Put(Guid user, PlaylistRecord record)
    {
        if (record.Watched.Count + record.Resume.Count > MaxEntries)
        {
            throw new ArgumentException("Too many entries");
        }

        if (record.StartYear is < BroadcastSchedules.FirstYear or > BroadcastSchedules.LastYear)
        {
            throw new ArgumentException("Not a start year");
        }

        lock (_lock)
        {
            var clean = record with { Watched = record.Watched.Distinct().ToList(), Resume = record.Resume.Where(r => r.Value > 0).ToDictionary(r => r.Key, r => r.Value), StartYear = record.Broadcast ? record.StartYear : null };
            Write(user, clean);
            return clean;
        }
    }

    /// <summary>[user]'s sitting of [itemId] in [playlistId] stopped: the record moves on (<see cref="PlaylistRules.Stopped"/>). A [rewatch] stopped meanwhile stays stopped (null).</summary>
    public PlaylistRecord? Stopped(Guid user, Guid playlistId, Guid itemId, long positionMs, long? runtimeMs, bool ended, long atMs, bool broadcast = false, bool rewatch = false)
    {
        lock (_lock)
        {
            var kept = Get(user, playlistId, broadcast, rewatch);
            if (kept is null && rewatch)
            {
                return null;
            }

            var record = PlaylistRules.Stopped(kept ?? PlaylistRecord.Empty(playlistId, broadcast), itemId, positionMs, runtimeMs, ended, atMs);
            Write(user, record);
            return record;
        }
    }

    /// <summary>Lets go of [user]'s rewatch of [show] and its progress; false when there was none.</summary>
    public bool EndRewatch(Guid user, Guid show)
    {
        lock (_lock)
        {
            if (Get(user, show, rewatch: true) is null)
            {
                return false;
            }

            _db.DeleteRecord(Kind, user.ToString("N"), Key(show, false, true));
            return true;
        }
    }

    private static string Key(Guid playlistId, bool broadcast, bool rewatch) => playlistId.ToString("N") + (rewatch ? "~rewatch" : broadcast ? "~broadcast" : string.Empty);

    private void Write(Guid user, PlaylistRecord record) =>
        _db.PutRecord(Kind, user.ToString("N"), Key(record.PlaylistId, record.Broadcast, record.Rewatch), JsonSerializer.Serialize(record), record.LastAtMs);

    private static PlaylistRecord? Read(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<PlaylistRecord>(json);
        }
        catch (JsonException)
        {
            return null;
        }
    }
}
