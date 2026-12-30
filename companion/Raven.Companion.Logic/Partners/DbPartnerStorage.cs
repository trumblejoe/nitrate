using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Raven.Companion.Storage;

namespace Raven.Companion.Partners;

/// <summary>
/// The partners' state in the plugin's database, a row for each thing in it: every group, every part a
/// member watched or stopped in for a group, every invite, every private account. A save writes only the
/// rows that changed, all of them or none; one that can't be read costs only itself, and stays as it is.
/// Until December 2026 it was all one row, which is moved in once and kept for <see cref="KeepFormer"/>,
/// so the logic before finds its groups when a swap goes back to it.
/// </summary>
public class DbPartnerStorage : IPartnerStorage
{
    /// <summary>How long the one row it all was is kept after it was moved.</summary>
    public static readonly TimeSpan KeepFormer = TimeSpan.FromDays(7);

    private const string FormerKind = "state";
    private const string FormerKey = "partners";
    private const string MovedKey = "partners.moved";

    private const string GroupKind = "group";
    private const string WatchedKind = "group-watched";
    private const string ResumeKind = "group-resume";
    private const string NightsKind = "group-nights";
    private const string InviteKind = "group-invite";
    private const string PrivateKind = "private-account";
    private const string ShareKind = "playlist-share";

    /// <summary>What has no group (or person) it belongs to.</summary>
    private const string All = "all";

    private readonly CompanionDb _db;
    private readonly TimeProvider _time;
    private readonly HashSet<Row> _unreadable = new();
    private Dictionary<Row, string> _written = new();

    /// <summary>What <see cref="_written"/> is for the watched marks, by far the most rows: compared as they are, never written out to find nothing changed.</summary>
    private Dictionary<Mark, DateTimeOffset?> _marks = new();

    /// <summary>Initializes a new instance of the <see cref="DbPartnerStorage"/> class ([legacyJson]: the file from before the database, moved in once).</summary>
    public DbPartnerStorage(CompanionDb db, string? legacyJson = null, TimeProvider? time = null)
    {
        _db = db;
        _time = time ?? TimeProvider.System;
        if (legacyJson != null && File.Exists(legacyJson))
        {
            if (db.Pair(FormerKind, FormerKey) == null)
            {
                db.PutPair(FormerKind, FormerKey, File.ReadAllText(legacyJson));
            }

            File.Delete(legacyJson);
        }
    }

    /// <inheritdoc />
    public PartnerState Load()
    {
        var state = ReadRows();
        if (_db.Pair(FormerKind, FormerKey) is not { } former)
        {
            return state;
        }

        var hash = Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(former)));
        var now = _time.GetUtcNow();
        var moved = _db.Pair(FormerKind, MovedKey)?.Split('|');
        if (moved is [var known, var at] && known == hash)
        {
            if (long.TryParse(at, out var ms) && now - DateTimeOffset.FromUnixTimeMilliseconds(ms) >= KeepFormer)
            {
                _db.DeletePair(FormerKind, FormerKey);
            }

            return state;
        }

        // Not moved yet, or changed since by the logic before (gone back to for a while).
        try
        {
            TakeIn(state, JsonSerializer.Deserialize<PartnerState>(former) ?? new());
            Save(state);
        }
        catch (JsonException)
        {
            // Kept for a look.
            _db.PutPair(FormerKind, FormerKey + ".damaged", former);
        }

        _db.PutPair(FormerKind, MovedKey, hash + "|" + now.ToUnixTimeMilliseconds().ToString(System.Globalization.CultureInfo.InvariantCulture));
        return state;
    }

    /// <inheritdoc />
    public void Save(PartnerState state)
    {
        var now = new Dictionary<Row, string>(_written.Count);
        var marks = new Dictionary<Mark, DateTimeOffset?>(_marks.Count);
        var puts = new List<(string Kind, string Owner, string Key, string Json, long At)>();
        void Keep(string kind, string owner, string key, string json, long at)
        {
            var row = new Row(kind, owner, key);
            if (!now.TryAdd(row, json) || (_written.TryGetValue(row, out var before) && before == json))
            {
                return;
            }

            Put(row, json, at);
        }

        void Put(Row row, string json, long at)
        {
            if (_unreadable.Contains(row) && _db.Record(row.Kind, row.Owner, row.Key) is { } damaged)
            {
                _db.SetAside(row.Kind, row.Owner, row.Key, damaged, at);
            }

            puts.Add((row.Kind, row.Owner, row.Key, json, at));
        }

        foreach (var g in state.Groups)
        {
            var id = g.Id.ToString("N");
            // In the order they were made.
            Keep(GroupKind, All, id, JsonSerializer.Serialize(g.WithoutMarks()), g.Since.ToUnixTimeMilliseconds());
            foreach (var w in g.Watched)
            {
                var mark = new Mark(g.Id, w.Member, w.ItemId, w.TitleId, w.Broadcast);
                if (marks.TryAdd(mark, w.At) && !(_marks.TryGetValue(mark, out var before) && before == w.At))
                {
                    Put(RowOf(mark), JsonSerializer.Serialize(w), w.At?.ToUnixTimeMilliseconds() ?? 0);
                }
            }

            foreach (var r in g.Resume)
            {
                Keep(ResumeKind, id, KeyOf(r.Member, r.ItemId, r.TitleId, r.Broadcast), JsonSerializer.Serialize(r), r.At.ToUnixTimeMilliseconds());
            }
        }

        foreach (var nights in state.Parties.GroupBy(n => n.GroupId))
        {
            Keep(NightsKind, nights.Key.ToString("N"), All, JsonSerializer.Serialize(nights.ToList()), nights.Max(n => n.At).ToUnixTimeMilliseconds());
        }

        foreach (var r in state.Requests)
        {
            Keep(InviteKind, All, r.Id.ToString("N"), JsonSerializer.Serialize(r), r.At.ToUnixTimeMilliseconds());
        }

        // These two are their keys alone: nothing in them to go unread.
        foreach (var p in state.SelfPrivate)
        {
            Keep(PrivateKind, All, p.ToString("N"), "true", 0);
        }

        foreach (var s in state.PlaylistShares)
        {
            Keep(ShareKind, All, s, "true", 0);
        }

        var gone = _written.Keys.Where(r => !now.ContainsKey(r)).Concat(_marks.Keys.Where(m => !marks.ContainsKey(m)).Select(RowOf));
        _db.WriteRecords(puts, gone.Select(r => (r.Kind, r.Owner, r.Key)).ToList());
        _unreadable.ExceptWith(puts.Select(p => new Row(p.Kind, p.Owner, p.Key)));
        _written = now;
        _marks = marks;
    }

    private static Row RowOf(Mark m) => new(WatchedKind, m.Group.ToString("N"), KeyOf(m.Member, m.Item, m.Title, m.Broadcast));

    private static string KeyOf(Guid member, Guid item, Guid title, bool broadcast) => $"{member:N}|{item:N}|{title:N}" + (broadcast ? "|broadcast" : string.Empty);

    /// <summary>
    /// What the one row held, into [state]: a group in both is as it is in [former] (the later to change),
    /// with what was watched in either; what's in only one stays.
    /// </summary>
    private static void TakeIn(PartnerState state, PartnerState former)
    {
        var here = state.Groups.ToDictionary(g => g.Id);
        foreach (var g in former.Groups)
        {
            if (here.TryGetValue(g.Id, out var was))
            {
                g.Watched = g.Watched.Concat(was.Watched).DistinctBy(w => (w.Member, w.ItemId, w.TitleId, w.Broadcast)).ToList();
                g.Resume = g.Resume.Concat(was.Resume).OrderByDescending(r => r.At).DistinctBy(r => (r.Member, r.ItemId, r.TitleId, r.Broadcast)).ToList();
            }
        }

        state.Groups = former.Groups.Concat(state.Groups).DistinctBy(g => g.Id).OrderBy(g => g.Since).ToList();
        state.Requests = former.Requests.Concat(state.Requests).DistinctBy(r => r.Id).ToList();
        var nights = former.Parties.Select(n => n.GroupId).ToHashSet();
        state.Parties = former.Parties.Concat(state.Parties.Where(n => !nights.Contains(n.GroupId))).ToList();
        state.SelfPrivate = former.SelfPrivate.Union(state.SelfPrivate).ToList();
        state.PlaylistShares = former.PlaylistShares.Union(state.PlaylistShares).ToList();
    }

    private PartnerState ReadRows()
    {
        var state = new PartnerState();
        _written = new();
        _marks = new();
        _unreadable.Clear();

        IEnumerable<(string Owner, T Value)> Read<T>(string kind)
            where T : class
        {
            foreach (var (whole, json) in _db.Records(kind, null))
            {
                var cut = whole.IndexOf('|', StringComparison.Ordinal);
                var row = new Row(kind, whole[..cut], whole[(cut + 1)..]);
                T? value = null;
                try
                {
                    value = JsonSerializer.Deserialize<T>(json);
                }
                catch (JsonException)
                {
                    // Left as it is, below.
                }

                if (value is null)
                {
                    _unreadable.Add(row);
                    state.Incomplete = true;
                    continue;
                }

                _written[row] = json;
                yield return (row.Owner, value);
            }
        }

        state.Groups = Read<WatchGroup>(GroupKind).Select(r => r.Value).ToList();
        var groups = state.Groups.ToDictionary(g => g.Id.ToString("N"));
        foreach (var (owner, w) in Read<GroupWatch>(WatchedKind))
        {
            var mark = new Mark(Guid.ParseExact(owner, "N"), w.Member, w.ItemId, w.TitleId, w.Broadcast);
            if (Of(owner, WatchedKind, RowOf(mark).Key) is { } g)
            {
                _written.Remove(RowOf(mark));
                _marks[mark] = w.At;
                g.Watched.Add(w);
            }
        }

        foreach (var (owner, r) in Read<GroupResume>(ResumeKind))
        {
            Of(owner, ResumeKind, KeyOf(r.Member, r.ItemId, r.TitleId, r.Broadcast))?.Resume.Add(r);
        }

        foreach (var (owner, nights) in Read<List<PartyNight>>(NightsKind))
        {
            if (Of(owner, NightsKind, All) is not null)
            {
                state.Parties.AddRange(nights);
            }
        }

        state.Requests = Read<PartnerRequest>(InviteKind).Select(r => r.Value).ToList();
        foreach (var (key, _) in _db.Records(PrivateKind, All))
        {
            state.SelfPrivate.Add(Guid.ParseExact(key, "N"));
            _written[new Row(PrivateKind, All, key)] = "true";
        }

        foreach (var (key, _) in _db.Records(ShareKind, All))
        {
            state.PlaylistShares.Add(key);
            _written[new Row(ShareKind, All, key)] = "true";
        }

        return state;

        // Its group; what belongs to one that couldn't be read is left with it.
        WatchGroup? Of(string owner, string kind, string key)
        {
            if (groups.TryGetValue(owner, out var g))
            {
                return g;
            }

            _written.Remove(new Row(kind, owner, key));
            return null;
        }
    }

    private readonly record struct Row(string Kind, string Owner, string Key);

    private readonly record struct Mark(Guid Group, Guid Member, Guid Item, Guid Title, bool Broadcast);
}
