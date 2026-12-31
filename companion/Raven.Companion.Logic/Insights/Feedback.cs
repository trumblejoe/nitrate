using System.Text.Json;
using Raven.Companion.Storage;

namespace Raven.Companion.Insights;

/// <summary>Which found part someone said was wrong.</summary>
public enum SegmentPart
{
    /// <summary>The intro.</summary>
    Intro,

    /// <summary>The "Previously on…" recap.</summary>
    Recap,

    /// <summary>The final credits (skipped or Up Next shown too early).</summary>
    Credits,
}

/// <summary>One person's say on one part of one title.</summary>
public record SegmentVote(Guid UserId, SegmentPart Part, bool Admin, long At);

/// <summary>
/// "That intro (recap, credits) was wrong", from people's own actions in the apps (going straight
/// back after a skip, "Watch credits" after the credits were skipped). An admin's word, or two
/// different people's, rejects the part for that version of the file: Jellyfin is handed none for
/// it, and the nightly tasks keep it rejected until the file changes.
/// </summary>
public class SegmentVotes
{
    /// <summary>How many different people (not admins) it takes.</summary>
    public const int Needed = 2;

    /// <summary>The database kind of votes.</summary>
    public const string Kind = "segment-vote";

    private readonly CompanionDb _db;

    /// <summary>Initializes a new instance of the <see cref="SegmentVotes"/> class.</summary>
    public SegmentVotes(CompanionDb db) => _db = db;

    /// <summary>Notes a vote; true when the part now counts as wrong.</summary>
    public bool Add(Guid itemId, SegmentVote vote)
    {
        var owner = itemId.ToString("N");
        _db.PutRecord(Kind, owner, vote.UserId.ToString("N") + "|" + vote.Part, JsonSerializer.Serialize(vote), vote.At);
        return Decided(Votes(itemId).Where(v => v.Part == vote.Part).ToList());
    }

    /// <summary>Every vote on a title.</summary>
    public IReadOnlyList<SegmentVote> Votes(Guid itemId) =>
        _db.Records(Kind, itemId.ToString("N")).Select(r => DbDiaryStorage.Read<SegmentVote>(r.Value)).OfType<SegmentVote>().ToList();

    /// <summary>Whether these votes (on one part) reject it.</summary>
    public static bool Decided(IReadOnlyCollection<SegmentVote> votes) =>
        votes.Any(v => v.Admin) || votes.Select(v => v.UserId).Distinct().Count() >= Needed;
}

/// <summary>How long one sitting is counted from the player's own reports.</summary>
public class SittingClock
{
    /// <summary>A gap between reports longer than this isn't counted (the player went quiet).</summary>
    public static readonly TimeSpan MaxGap = TimeSpan.FromSeconds(90);

    private DateTimeOffset _last;
    private bool _paused;

    /// <summary>Initializes a new instance of the <see cref="SittingClock"/> class.</summary>
    public SittingClock(DateTimeOffset start)
    {
        Started = start;
        _last = start;
    }

    /// <summary>Gets when it started.</summary>
    public DateTimeOffset Started { get; }

    /// <summary>Gets the time watched so far (not paused).</summary>
    public TimeSpan Watched { get; private set; }

    /// <summary>Gets or sets the most the server had to do for it so far (null: not known).</summary>
    public PlayNow? Play { get; set; }

    /// <summary>A report from the player at [now].</summary>
    public void Tick(DateTimeOffset now, bool paused)
    {
        var gap = now - _last;
        if (!_paused && gap > TimeSpan.Zero)
        {
            Watched += gap > MaxGap ? MaxGap : gap;
        }

        _last = now;
        _paused = paused;
    }

    /// <summary>The clock as handed to the next logic.</summary>
    public SittingState Save(string key) => new(key, Started, _last, _paused, (long)Watched.TotalMilliseconds, Play);

    /// <summary>A clock as the previous logic left it.</summary>
    public static SittingClock Restore(SittingState s) => new(s.Started) { _last = s.Last, _paused = s.Paused, Watched = TimeSpan.FromMilliseconds(s.WatchedMs), Play = s.Play };
}

/// <summary>One sitting: who watched what, when, and for how long (pauses not counted).</summary>
public record Sitting(Guid ItemId, string Kind, string Name, string? SeriesName, long StartedAt, long EndedAt, long WatchedMs);

/// <summary>One kind of trouble one device had with one title.</summary>
public record PlaybackProblem(Guid ItemId, string Name, string DeviceId, string DeviceName, string Kind, string? Reason, int Count, long FirstAt, long LastAt);

/// <summary>A title that misbehaves, across the household's devices (admins).</summary>
public record ProblemTitle(Guid ItemId, string Name, int Devices, int Failed, int Converted, IReadOnlyList<string> Reasons, IReadOnlyList<string> DeviceNames, long LastAt);

/// <summary>A saved moment in a film or episode, optionally shown to a watch group.</summary>
public record Moment(Guid Id, Guid UserId, string UserName, Guid ItemId, long PositionMs, string? Note, Guid? GroupId, long At);

/// <summary>Every new thing the database keeps for people: sittings, problems, moments, chat.</summary>
public class PeopleRecords : Raven.Companion.Titles.IFollowsTitles
{
    /// <summary>How long problem reports are kept.</summary>
    public const int ProblemDays = 90;

    /// <summary>The most moments one person keeps.</summary>
    public const int MaxMoments = 500;

    private readonly CompanionDb _db;
    private readonly object _lock = new();
    private int _writes;

    /// <summary>Initializes a new instance of the <see cref="PeopleRecords"/> class.</summary>
    public PeopleRecords(CompanionDb db) => _db = db;

    /// <summary>Keeps a sitting.</summary>
    public void AddSitting(Guid user, Sitting sitting) =>
        _db.PutRecord("sitting", user.ToString("N"), sitting.StartedAt + "|" + sitting.ItemId.ToString("N"), JsonSerializer.Serialize(sitting), sitting.StartedAt);

    /// <summary>Keeps how one play was sent, for the server's load: nobody's, so without an owner.</summary>
    public void AddPlay(PlayRecord play) =>
        _db.PutRecord("play", string.Empty, play.StartedAt + "|" + Guid.NewGuid().ToString("N"), JsonSerializer.Serialize(play), play.StartedAt);

    /// <summary>The plays begun in [from, to) (ms).</summary>
    public IReadOnlyList<PlayRecord> Plays(long from, long to) =>
        _db.RecordsBetween("play", string.Empty, from, to).Select(r => DbDiaryStorage.Read<PlayRecord>(r.Value)).OfType<PlayRecord>().ToList();

    /// <summary>When the first play kept began (ms), null with none.</summary>
    public long? FirstPlay() => _db.FirstRecordAt("play");

    /// <summary>One person's sittings in [from, to) (ms).</summary>
    public IReadOnlyList<Sitting> Sittings(Guid user, long from, long to) =>
        _db.RecordsBetween("sitting", user.ToString("N"), from, to).Select(r => DbDiaryStorage.Read<Sitting>(r.Value)).OfType<Sitting>().ToList();

    /// <summary>Everyone's sittings begun in [from, to) (ms), each with whose it is (for totals only).</summary>
    public IReadOnlyList<(string Who, Sitting Sitting)> EveryonesSittings(long from, long to) =>
        _db.EveryonesRecordsBetween("sitting", from, to).Select(r => (r.Key, Sitting: DbDiaryStorage.Read<Sitting>(r.Value))).Where(r => r.Sitting is not null).Select(r => (r.Key, r.Sitting!)).ToList();

    /// <summary>When the first sitting kept began (ms), null with none.</summary>
    public long? FirstSitting() => _db.FirstRecordAt("sitting");

    /// <summary>Notes a problem (counted per title, device and kind).</summary>
    public void AddProblem(PlaybackProblem report)
    {
        lock (_lock)
        {
            var key = report.ItemId.ToString("N") + "|" + report.DeviceId + "|" + report.Kind;
            var before = _db.Record("problem", "all", key) is { } json ? DbDiaryStorage.Read<PlaybackProblem>(json) : null;
            var now = before is null ? report : report with { Count = before.Count + 1, FirstAt = before.FirstAt };
            _db.PutRecord("problem", "all", key, JsonSerializer.Serialize(now), now.LastAt);
            Prune();
        }
    }

    /// <summary>Titles with trouble, those on the most devices first.</summary>
    public IReadOnlyList<ProblemTitle> Problems() =>
        _db.Records("problem", "all").Select(r => DbDiaryStorage.Read<PlaybackProblem>(r.Value)).OfType<PlaybackProblem>()
            .GroupBy(p => p.ItemId)
            .Select(g => new ProblemTitle(
                g.Key,
                g.First().Name,
                g.Select(p => p.DeviceId).Distinct().Count(),
                g.Where(p => p.Kind == "Failed").Sum(p => p.Count),
                g.Where(p => p.Kind == "Converted").Sum(p => p.Count),
                g.Select(p => p.Reason).OfType<string>().Distinct().Take(5).ToList(),
                g.Select(p => p.DeviceName).Distinct().ToList(),
                g.Max(p => p.LastAt)))
            .OrderByDescending(t => t.Devices).ThenByDescending(t => t.Failed).ThenByDescending(t => t.LastAt)
            .ToList();

    /// <summary>Keeps a moment.</summary>
    public void PutMoment(Moment moment)
    {
        var owner = moment.UserId.ToString("N");
        _db.PutRecord("moment", owner, moment.Id.ToString("N"), JsonSerializer.Serialize(moment), moment.At);
        _db.KeepNewest("moment", owner, MaxMoments);
    }

    /// <summary>One person's moments.</summary>
    public IReadOnlyList<Moment> Moments(Guid user) =>
        _db.Records("moment", user.ToString("N")).Select(r => DbDiaryStorage.Read<Moment>(r.Value)).OfType<Moment>().ToList();

    /// <summary>The titles with a sitting or a moment. Told by the rows' keys where they say it: there is a sitting for everything ever watched.</summary>
    public IReadOnlyCollection<Guid> Titles() =>
        _db.Rows("SELECT DISTINCT substr(key, instr(key, '|') + 1), '' FROM records WHERE kind = 'sitting'").Select(r => r.Key)
            .Select(k => Guid.TryParseExact(k, "N", out var id) ? id : Guid.Empty)
            .Concat(_db.Records("moment", null).Select(r => DbDiaryStorage.Read<Moment>(r.Value)?.ItemId ?? Guid.Empty))
            .Where(id => id != Guid.Empty).ToHashSet();

    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        var puts = new List<(string Kind, string Owner, string Key, string Json, long At)>();
        var deletes = new List<(string Kind, string Owner, string Key)>();
        foreach (var (owner, key, json) in Rows("sitting").Where(r => r.Key.EndsWith("|" + from.ToString("N"), StringComparison.Ordinal)))
        {
            if (DbDiaryStorage.Read<Sitting>(json) is { } s)
            {
                puts.Add(("sitting", owner, s.StartedAt + "|" + to.ToString("N"), JsonSerializer.Serialize(s with { ItemId = to }), s.StartedAt));
                deletes.Add(("sitting", owner, key));
            }
        }

        foreach (var (owner, key, json) in Rows("moment"))
        {
            if (DbDiaryStorage.Read<Moment>(json) is { } m && m.ItemId == from)
            {
                puts.Add(("moment", owner, key, JsonSerializer.Serialize(m with { ItemId = to }), m.At));
            }
        }

        _db.WriteRecords(puts, deletes);
    }

    /// <summary>Forgets one of a person's moments.</summary>
    public void DeleteMoment(Guid user, Guid id) => _db.DeleteRecord("moment", user.ToString("N"), id.ToString("N"));

    private IEnumerable<(string Owner, string Key, string Json)> Rows(string kind) =>
        _db.Records(kind, null).Select(r => (r.Key[..r.Key.IndexOf('|', StringComparison.Ordinal)], r.Key[(r.Key.IndexOf('|', StringComparison.Ordinal) + 1)..], r.Value));

    private void Prune()
    {
        if (_writes++ % 200 != 0)
        {
            return;
        }

        var now = DateTimeOffset.UtcNow;
        _db.DeleteOlder("problem", now.AddDays(-ProblemDays).ToUnixTimeMilliseconds());
        // Chats (the older live chat log, timeline notes and chat histories) go by ChatKeeping's rules: never deleted unless the admin sets a number of days.
    }
}
