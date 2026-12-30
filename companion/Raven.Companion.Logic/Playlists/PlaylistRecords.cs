using System.Text.Json;
using Raven.Companion.Storage;

namespace Raven.Companion.Playlists;

/// <summary>
/// A playlist's own record for one person, apart from their own watch state: which entries were
/// watched in it, where each started one left off, and the entry last played from it (where it
/// carries on from). Watching an entry on its own never touches it, and a sitting of the playlist
/// never touches the person's own Watched marks or resume points. A playlist can be watched at one's
/// own pace and on its broadcast schedule at once: each has a record of its own. A show watched again
/// beside the person's own marks (a rewatch) keeps one the same way, there only while it's under way; so does
/// each title on one of their watchlists, for as long as it's on it (a title on several has one for each).
/// </summary>
/// <param name="PlaylistId">The playlist.</param>
/// <param name="Watched">Entries watched in it.</param>
/// <param name="Resume">Where each started entry left off, ms (an entry watched to the end has none).</param>
/// <param name="LastId">The entry last played from it.</param>
/// <param name="LastAtMs">When, epoch ms.</param>
/// <param name="StartYear">The year its broadcast schedule starts in for them (<see cref="BroadcastSchedules"/>); null: not followed (any more), and always at their own pace.</param>
/// <param name="Broadcast">The record of its broadcast schedule, rather than of their own pace.</param>
/// <param name="Rewatch">The record of a show being watched again: <paramref name="PlaylistId"/> is the show.</param>
/// <param name="List">The record of a title on the person's watchlist of this id (made by the apps, <see cref="PlaylistRecordBook.IsList"/>): <paramref name="PlaylistId"/> is that title.</param>
public record PlaylistRecord(Guid PlaylistId, IReadOnlyList<Guid> Watched, IReadOnlyDictionary<Guid, long> Resume, Guid? LastId, long LastAtMs, int? StartYear = null, bool Broadcast = false, bool Rewatch = false, string? List = null)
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
public class PlaylistRecordBook : Raven.Companion.Titles.IFollowsTitles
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

    /// <summary>[user]'s record of [playlistId] at their own pace, or on its broadcast schedule, or of the [rewatch] of that show, or of that title on their watchlist [list]; or null.</summary>
    public PlaylistRecord? Get(Guid user, Guid playlistId, bool broadcast = false, bool rewatch = false, string? list = null) =>
        _db.Record(Kind, user.ToString("N"), Key(playlistId, broadcast, rewatch, list)) is { } json ? Read(json) : null;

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

        if (record.List is { } list && !IsList(list))
        {
            throw new ArgumentException("Not a watchlist");
        }

        lock (_lock)
        {
            var clean = record with { Watched = record.Watched.Distinct().ToList(), Resume = record.Resume.Where(r => r.Value > 0).ToDictionary(r => r.Key, r => r.Value), StartYear = record.Broadcast ? record.StartYear : null };
            Write(user, clean);
            return clean;
        }
    }

    /// <summary>[user]'s sitting of [itemId] in [playlistId] stopped: the record moves on (<see cref="PlaylistRules.Stopped"/>). A [rewatch] stopped meanwhile stays stopped, and a title taken off its watchlist [list] stays off (null).</summary>
    public PlaylistRecord? Stopped(Guid user, Guid playlistId, Guid itemId, long positionMs, long? runtimeMs, bool ended, long atMs, bool broadcast = false, bool rewatch = false, string? list = null)
    {
        lock (_lock)
        {
            var kept = Get(user, playlistId, broadcast, rewatch, list);
            if (kept is null && (rewatch || list is not null))
            {
                return null;
            }

            var record = PlaylistRules.Stopped(kept ?? PlaylistRecord.Empty(playlistId, broadcast), itemId, positionMs, runtimeMs, ended, atMs);
            Write(user, record);
            return record;
        }
    }

    /// <summary>Lets go of [user]'s rewatch of [title], or (with [list]) of its place on that watchlist, and the progress in it; false when there was none.</summary>
    public bool End(Guid user, Guid title, string? list = null)
    {
        lock (_lock)
        {
            if (Get(user, title, rewatch: list is null, list: list) is null)
            {
                return false;
            }

            _db.DeleteRecord(Kind, user.ToString("N"), Key(title, false, list is null, list));
            return true;
        }
    }

    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        lock (_lock)
        {
            foreach (var row in _db.Rows("SELECT owner || '|' || key, json FROM records WHERE kind = $k AND json LIKE $p", ("$k", Kind), ("$p", "%" + from.ToString("D") + "%")))
            {
                // A title on a watchlist stays under the id its list (the apps' own settings) has it by.
                if (Read(row.Value) is not { } was || (was.List is not null && was.PlaylistId == from) || Read(row.Value.Replace(from.ToString("D"), to.ToString("D"), StringComparison.Ordinal)) is not { } now)
                {
                    continue;
                }

                var user = Guid.ParseExact(row.Key[..32], "N");
                if (was.PlaylistId == from)
                {
                    if (Get(user, to, was.Broadcast, was.Rewatch, was.List) is { } there)
                    {
                        // Begun again under the new id already: both, the later sitting's place.
                        var (later, earlier) = there.LastAtMs >= now.LastAtMs ? (there, now) : (now, there);
                        now = later with { Watched = later.Watched.Concat(earlier.Watched).ToList(), Resume = later.Resume.Concat(earlier.Resume).DistinctBy(r => r.Key).ToDictionary(r => r.Key, r => r.Value) };
                    }

                    _db.DeleteRecord(Kind, user.ToString("N"), row.Key[33..]);
                }

                Write(user, now with { Watched = now.Watched.Distinct().ToList() });
            }
        }
    }

    /// <summary>Whether [id] can be a watchlist's: a few lower-case letters, digits and dots, as the apps make them.</summary>
    public static bool IsList(string id) => id.Length is > 0 and <= 60 && id.All(c => c is (>= 'a' and <= 'z') or (>= '0' and <= '9') or '.');

    private static string Key(Guid playlistId, bool broadcast, bool rewatch, string? list = null) =>
        playlistId.ToString("N") + (list is not null ? "~list." + list : rewatch ? "~rewatch" : broadcast ? "~broadcast" : string.Empty);

    private void Write(Guid user, PlaylistRecord record)
    {
        var owner = user.ToString("N");
        var key = Key(record.PlaylistId, record.Broadcast, record.Rewatch, record.List);
        if (_db.Record(Kind, owner, key) is { } kept && Read(kept) is null)
        {
            _db.SetAside(Kind, owner, key, kept, record.LastAtMs);
        }

        _db.PutRecord(Kind, owner, key, JsonSerializer.Serialize(record), record.LastAtMs);
    }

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
