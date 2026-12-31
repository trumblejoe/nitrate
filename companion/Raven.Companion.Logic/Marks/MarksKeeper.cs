using System.Collections.Concurrent;
using System.Globalization;
using System.IO.Compression;
using System.Text.Json;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Raven.Companion.Insights;
using Raven.Companion.Partners;
using Raven.Companion.Storage;
using Raven.Companion.Titles;
using Raven.Companion.WatchLog;

namespace Raven.Companion.Marks;

/// <summary>One title in a copy.</summary>
/// <param name="Id">Its id then.</param>
/// <param name="Mark">The person's own on it.</param>
/// <param name="What">What it is, so it's found again under another id; null for what isn't known apart from its id.</param>
public record CopiedMark(Guid Id, OwnMark Mark, TitleIdentity? What = null);

/// <summary>A copy of a person's marks, as it's listed.</summary>
/// <param name="Id">Its id (among that person's).</param>
/// <param name="At">When it was made, ms.</param>
/// <param name="BeforeRestore">Made as another was about to be restored, so that can be undone.</param>
/// <param name="Watched">Titles watched.</param>
/// <param name="Resuming">Titles part-way.</param>
/// <param name="Favorites">Favourites.</param>
public record MarksCopy(string Id, long At, bool BeforeRestore, int Watched, int Resuming, int Favorites);

/// <summary>What restoring a copy changes.</summary>
/// <param name="Watched">Titles marked watched again.</param>
/// <param name="Unwatched">Titles marked unwatched again.</param>
/// <param name="Resume">Titles whose resume point alone changes.</param>
/// <param name="Favorites">Favourites put back.</param>
/// <param name="Other">Titles where only the play count or the date changes.</param>
/// <param name="Played">Titles left as they are, played since the copy (or playing now).</param>
/// <param name="Missing">Titles in the copy that aren't in the library, or not for this person.</param>
public record MarksChanges(int Watched, int Unwatched, int Resume, int Favorites, int Other, int Played, int Missing);

/// <summary>A look at a copy, or its restoring.</summary>
/// <param name="Id">The copy.</param>
/// <param name="Stage">looking, ready, restoring, done or failed.</param>
/// <param name="Total">Titles to change.</param>
/// <param name="Done">Titles done.</param>
/// <param name="Changes">What changes, once known.</param>
/// <param name="Failed">Titles that couldn't be saved.</param>
public record MarksJob(string Id, string Stage, int Total = 0, int Done = 0, MarksChanges? Changes = null, int Failed = 0);

/// <summary>Copies of an account no longer on this server, for the account of the same name here.</summary>
public record MarksLeft(Guid Account, string Name, int Copies, long NewestAt);

/// <summary>
/// A copy of each person's own marks (watched, resume points, favourites), made once a day from Jellyfin,
/// whose they stay: a copy is only ever read to restore it. The newest <see cref="Daily"/> are kept, and the
/// last of each month for <see cref="Months"/> months more. Restoring puts every title back as it was,
/// except what was played since; the marks as they are now are copied first.
/// </summary>
public class MarksKeeper
{
    /// <summary>The newest daily copies kept.</summary>
    public const int Daily = 14;

    /// <summary>The months before them with one copy kept.</summary>
    public const int Months = 6;

    /// <summary>The copies kept from before a restore.</summary>
    public const int Before = 5;

    /// <summary>How long the copies of an account no longer here are kept, for a server set up anew (its accounts have other ids).</summary>
    public static readonly TimeSpan KeepLeft = TimeSpan.FromDays(30);

    private const string Kind = "marks-copy";
    private const string MissingKind = "marks-missing";
    private static readonly TimeSpan Every = TimeSpan.FromHours(23);
    private readonly CompanionDb _db;
    private readonly IMarksShelf _shelf;
    private readonly ITitleLibrary _library;
    private readonly PeopleRecords _records;
    private readonly WatchLogBook _log;
    private readonly TimeProvider _time;
    private readonly ConcurrentDictionary<Guid, MarksJob> _jobs = new();
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="MarksKeeper"/> class.</summary>
    public MarksKeeper(CompanionDb db, IMarksShelf shelf, ITitleLibrary library, PeopleRecords records, WatchLogBook log, TimeProvider time)
    {
        _db = db;
        _shelf = shelf;
        _library = library;
        _records = records;
        _log = log;
        _time = time;
    }

    private long Now => _time.GetUtcNow().ToUnixTimeMilliseconds();

    /// <summary>A person's copies, newest first.</summary>
    public IReadOnlyList<MarksCopy> Copies(Guid person) => Stored(person).Select(s => s.Copy).ToList();

    /// <summary>What's being looked at or restored for [person], or was last.</summary>
    public MarksJob? Job(Guid person) => _jobs.GetValueOrDefault(person);

    /// <summary>Copies everyone's marks where it's due, and lets go of the copies of accounts long gone. How many were made.</summary>
    public int CopyDue(CancellationToken cancellationToken = default)
    {
        var people = _shelf.People();
        var made = 0;
        foreach (var (id, name) in people)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var newest = Stored(id).FirstOrDefault(s => !s.Copy.BeforeRestore);

            if ((newest is null || Now - newest.Copy.At >= (long)Every.TotalMilliseconds) && CopyNow(id, name))
            {
                made++;
            }
        }

        LetGo(people.Select(p => p.Id).ToHashSet());
        return made;
    }

    /// <summary>Makes [person]'s first copy when they look and have none yet.</summary>
    public void First(Guid person, string name)
    {
        if (Stored(person).Count == 0)
        {
            CopyNow(person, name);
        }
    }

    /// <summary>Works out what restoring [copy] would change, in [person]'s job. False when there's no such copy, or one is being restored.</summary>
    public bool Look(Guid person, string copy) => Begin(person, copy, "looking");

    /// <summary>Begins restoring [copy]. False as for <see cref="Look"/>.</summary>
    public bool Restore(Guid person, string copy) => Begin(person, copy, "restoring");

    /// <summary>Does [person]'s begun job.</summary>
    public void Work(Guid person, CancellationToken cancellationToken = default)
    {
        if (Job(person) is not { Stage: "looking" or "restoring" } job)
        {
            return;
        }

        try
        {
            var copy = Stored(person).First(s => s.Copy.Id == job.Id);
            var (changes, puts) = Plan(person, copy, cancellationToken);
            if (job.Stage == "looking")
            {
                Set(person, job, job with { Stage = "ready", Total = puts.Count, Changes = changes });
                return;
            }

            if (puts.Count > 0)
            {
                Copy(person, copy.Name, true);
            }

            _jobs[person] = job = job with { Total = puts.Count, Changes = changes };
            _log.Note(person, WatchLogBook.Restored, Guid.Empty, e => e with { Reason = DateTimeOffset.FromUnixTimeMilliseconds(copy.Copy.At).ToString("yyyy-MM-dd HH:mm 'UTC'", CultureInfo.InvariantCulture) });
            foreach (var (item, mark) in puts)
            {
                cancellationToken.ThrowIfCancellationRequested();
                var failed = false;
                try
                {
                    WatchLogBook.Saving(WatchLogBook.Restored, () => _shelf.Put(person, item, mark));
                }
                catch (Exception e) when (e is not OperationCanceledException)
                {
                    failed = true;
                }

                _jobs[person] = job = job with { Done = job.Done + 1, Failed = job.Failed + (failed ? 1 : 0) };
            }

            _jobs[person] = job with { Stage = "done" };
        }
        catch (Exception)
        {
            Set(person, job, job with { Stage = "failed" });
            throw;
        }
    }

    /// <summary>The copies of accounts no longer here whose name an account here has.</summary>
    public IReadOnlyList<MarksLeft> Left()
    {
        var people = _shelf.People();
        return Owners().Where(o => people.All(p => p.Id != o)).Select(o => (Owner: o, Copies: Stored(o)))
            .Where(o => o.Copies.Count > 0 && people.Any(p => Same(p.Name, o.Copies[0].Name)))
            .Select(o => new MarksLeft(o.Owner, o.Copies[0].Name, o.Copies.Count, o.Copies[0].Copy.At))
            .OrderBy(l => l.Name, StringComparer.OrdinalIgnoreCase).ToList();
    }

    /// <summary>Gives the copies of [account], no longer here, to the account of the same name; false when it's none of <see cref="Left"/>.</summary>
    public bool HandOver(Guid account)
    {
        if (Left().FirstOrDefault(l => l.Account == account) is not { } left)
        {
            return false;
        }

        var to = _shelf.People().First(p => Same(p.Name, left.Name)).Id.ToString("N");
        var from = account.ToString("N");
        var rows = _db.Records(Kind, from);
        _db.WriteRecords(
            rows.Where(r => Read(r) is not null).Select(r => (Kind, to, r.Key, r.Value, Read(r)!.Copy.At)).ToList(),
            rows.Where(r => Read(r) is not null).Select(r => (Kind, from, r.Key)).ToList());
        _db.DeletePair(MissingKind, from);
        return true;
    }

    /// <summary>Which of [copies] (newest first) are kept.</summary>
    public static IReadOnlySet<string> ToKeep(IReadOnlyList<MarksCopy> copies)
    {
        var daily = copies.Where(c => !c.BeforeRestore).ToList();
        static (int Year, int Month) MonthOf(MarksCopy c) => DateTimeOffset.FromUnixTimeMilliseconds(c.At) is var at ? (at.Year, at.Month) : default;
        return daily.Take(Daily)
            .Concat(daily.Skip(Daily).GroupBy(MonthOf).Take(Months).Select(m => m.First()))
            .Concat(copies.Where(c => c.BeforeRestore).Take(Before))
            .Select(c => c.Id).ToHashSet();
    }

    private static bool Same(string a, string b) => string.Equals(a, b, StringComparison.OrdinalIgnoreCase);

    private bool Restoring(Guid person) => Job(person) is { Stage: "restoring" };

    private bool Begin(Guid person, string copy, string stage)
    {
        lock (_lock)
        {
            if (Restoring(person) || Stored(person).All(s => s.Copy.Id != copy))
            {
                return false;
            }

            _jobs[person] = new MarksJob(copy, stage);
            return true;
        }
    }

    /// <summary>While something plays, its state may be a group's or a playlist's until it stops: then not now.</summary>
    private bool CopyNow(Guid person, string name) => _shelf.Playing(person).Count == 0 && !Restoring(person) && Copy(person, name, false);

    /// <summary>[next] in the place of [job], unless another was begun meanwhile.</summary>
    private void Set(Guid person, MarksJob job, MarksJob next) => _jobs.TryUpdate(person, next, job);

    private (MarksChanges Changes, List<(Guid Item, OwnMark Mark)> Puts) Plan(Guid person, Stock copy, CancellationToken cancellationToken)
    {
        var now = _shelf.Of(person);
        var played = _records.Sittings(person, 0, long.MaxValue).Where(s => s.EndedAt > copy.Copy.At).Select(s => s.ItemId).Concat(_shelf.Playing(person)).ToHashSet();
        var then = new Dictionary<Guid, OwnMark>();
        var missing = 0;
        foreach (var mark in Marks(copy))
        {
            cancellationToken.ThrowIfCancellationRequested();
            if ((_library.Has(mark.Id) ? mark.Id : Replacement(mark)) is { } id && _shelf.Visible(person, id))
            {
                then.TryAdd(id, mark.Mark);
            }
            else
            {
                missing++;
            }
        }

        // Marked since. What was only added since may have come with marks of its own.
        foreach (var id in now.Keys.Where(id => !then.ContainsKey(id) && _shelf.AddedAt(id) < copy.Copy.At && _shelf.Visible(person, id)).ToList())
        {
            then[id] = OwnMark.None;
        }

        var puts = new List<(Guid, OwnMark)>();
        var (watched, unwatched, resume, favorites, other, left) = (0, 0, 0, 0, 0, 0);
        foreach (var (id, was) in then)
        {
            var current = now.GetValueOrDefault(id) ?? OwnMark.None;

            // A favourite chosen since stays one.
            var want = was with { Favorite = was.Favorite || current.Favorite };
            if (want == current)
            {
                continue;
            }

            if (played.Contains(id))
            {
                left++;
                continue;
            }

            puts.Add((id, want));
            favorites += want.Favorite != current.Favorite ? 1 : 0;
            if (want.State.Played != current.State.Played)
            {
                _ = want.State.Played ? watched++ : unwatched++;
            }
            else if (want.State.PositionMs != current.State.PositionMs)
            {
                resume++;
            }
            else if (want.State != current.State)
            {
                other++;
            }
        }

        return (new MarksChanges(watched, unwatched, resume, favorites, other, left, missing), puts);
    }

    private Guid? Replacement(CopiedMark mark)
    {
        if (mark.What is not { } was)
        {
            return null;
        }

        // On a server set up anew, the libraries are others as well: then any will do.
        var known = was.Libraries.Any(_library.Has);
        return _library.Like(was).Where(t => was.Is(known ? t.Identity : t.Identity with { Libraries = was.Libraries })).Select(t => (Guid?)t.Id).FirstOrDefault();
    }

    /// <summary>Copies [person]'s marks as they are; false when there are none and never were.</summary>
    private bool Copy(Guid person, string name, bool beforeRestore)
    {
        var marks = _shelf.Of(person);
        var before = Stored(person);
        if (marks.Count == 0 && before.Count == 0)
        {
            return false;
        }

        var data = Pack(marks.OrderBy(m => m.Key).Select(m => new CopiedMark(m.Key, m.Value, _library.Of(m.Key))).ToList());
        var newest = before.FirstOrDefault(s => !s.Copy.BeforeRestore);
        var at = Math.Max(Now, before.Count > 0 ? before[0].Copy.At + 1 : 0);
        var copy = new MarksCopy(
            at.ToString(CultureInfo.InvariantCulture), at, beforeRestore, marks.Values.Count(m => m.State.Played), marks.Values.Count(m => m.State.PositionMs > 0), marks.Values.Count(m => m.Favorite));

        // The same as the last one: that one, as of now.
        var gone = !beforeRestore && newest?.Data == data ? new List<string> { newest.Copy.Id } : [];
        var kept = ToKeep(before.Select(s => s.Copy).Where(c => !gone.Contains(c.Id)).Prepend(copy).ToList());
        var owner = person.ToString("N");
        _db.WriteRecords(
            [(Kind, owner, copy.Id, JsonSerializer.Serialize(new Stock(copy, name, data)), at)],
            before.Where(s => !kept.Contains(s.Copy.Id)).Select(s => (Kind, owner, s.Copy.Id)).ToList());
        return true;
    }

    private void LetGo(HashSet<Guid> people)
    {
        // No account readable at all: nothing is decided.
        if (people.Count == 0)
        {
            return;
        }

        var missing = _db.Pairs(MissingKind);
        foreach (var owner in Owners())
        {
            var key = owner.ToString("N");
            if (people.Contains(owner))
            {
                _db.DeletePair(MissingKind, key);
            }
            else if (!missing.TryGetValue(key, out var since) || !long.TryParse(since, out var ms))
            {
                _db.PutPair(MissingKind, key, Now.ToString(CultureInfo.InvariantCulture));
            }
            else if (Now - ms >= (long)KeepLeft.TotalMilliseconds)
            {
                _db.Execute("DELETE FROM records WHERE kind = $k AND owner = $o", ("$k", Kind), ("$o", key));
                _db.DeletePair(MissingKind, key);
            }
        }
    }

    private List<Guid> Owners() =>
        _db.Rows("SELECT DISTINCT owner, '' FROM records WHERE kind = $k", ("$k", Kind)).Select(r => Guid.TryParseExact(r.Key, "N", out var id) ? id : Guid.Empty).Where(id => id != Guid.Empty).ToList();

    /// <summary>A person's copies that can be read, newest first.</summary>
    private List<Stock> Stored(Guid person) => _db.Records(Kind, person.ToString("N")).Select(Read).OfType<Stock>().OrderByDescending(s => s.Copy.At).ToList();

    private static Stock? Read(KeyValuePair<string, string> row)
    {
        try
        {
            return JsonSerializer.Deserialize<Stock>(row.Value) is { Copy: not null, Data: not null } kept ? kept : null;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private static string Pack(List<CopiedMark> marks)
    {
        using var bytes = new MemoryStream();
        using (var gzip = new GZipStream(bytes, CompressionLevel.SmallestSize, leaveOpen: true))
        {
            JsonSerializer.Serialize(gzip, marks);
        }

        return Convert.ToBase64String(bytes.ToArray());
    }

    private static List<CopiedMark> Marks(Stock copy)
    {
        using var gzip = new GZipStream(new MemoryStream(Convert.FromBase64String(copy.Data)), CompressionMode.Decompress);
        return JsonSerializer.Deserialize<List<CopiedMark>>(gzip) ?? [];
    }

    /// <summary>A copy as it's stored: its marks as compressed JSON, and the account's name, for a server set up anew.</summary>
    private sealed record Stock(MarksCopy Copy, string Name, string Data);
}

/// <summary>Runs <see cref="MarksKeeper"/>: the copies hourly where due, from 3 minutes after the start (before the database's own copy, which takes them along), and what people ask for at once.</summary>
public class MarksKeeping(MarksKeeper keeper, TimeProvider time, ILogger<MarksKeeping> log) : BackgroundService
{
    private readonly System.Threading.Channels.Channel<Guid> _asked = System.Threading.Channels.Channel.CreateUnbounded<Guid>();

    /// <summary>[person]'s job was begun.</summary>
    public void Begun(Guid person) => _asked.Writer.TryWrite(person);

    /// <inheritdoc />
    protected override Task ExecuteAsync(CancellationToken stoppingToken) => Task.WhenAll(Task.Run(() => Copying(stoppingToken), CancellationToken.None), Task.Run(() => Working(stoppingToken), CancellationToken.None));

    private async Task Copying(CancellationToken stoppingToken)
    {
        try
        {
            await Task.Delay(TimeSpan.FromMinutes(3), time, stoppingToken).ConfigureAwait(false);
            while (true)
            {
                try
                {
                    keeper.CopyDue(stoppingToken);
                }
                catch (Exception e) when (e is not OperationCanceledException)
                {
                    log.LogWarning(e, "Raven Companion: couldn't copy everyone's watched marks");
                }

                await Task.Delay(TimeSpan.FromHours(1), time, stoppingToken).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping (or swapped out): the next logic carries on.
        }
    }

    private async Task Working(CancellationToken stoppingToken)
    {
        try
        {
            await foreach (var person in _asked.Reader.ReadAllAsync(stoppingToken).ConfigureAwait(false))
            {
                try
                {
                    keeper.Work(person, stoppingToken);
                }
                catch (Exception e) when (e is not OperationCanceledException)
                {
                    log.LogWarning(e, "Raven Companion: couldn't restore watched marks");
                }
            }
        }
        catch (OperationCanceledException)
        {
            // A restore stopped part-way: asked for again, it does the rest.
        }
    }
}
