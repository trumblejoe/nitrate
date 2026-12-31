using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Insights;
using Raven.Companion.Marks;
using Raven.Companion.Partners;
using Raven.Companion.Storage;
using Raven.Companion.Titles;
using Raven.Companion.WatchLog;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>Daily copies of everyone's own marks, and restoring one.</summary>
public sealed class MarksKeeperTests : IDisposable
{
    private static readonly OwnMark Seen = new(new OwnState(true, 0, 1, 1000), false);
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-31T04:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly CompanionDb _db = new(":memory:");
    private readonly Shelf _shelf = new();
    private readonly PeopleRecords _records;
    private readonly WatchLogBook _log;
    private readonly MarksKeeper _keeper;
    private readonly Guid _sam = Guid.NewGuid();
    private readonly Guid _heat = Guid.NewGuid();
    private readonly Guid _ronin = Guid.NewGuid();
    private readonly Guid _dune = Guid.NewGuid();
    private readonly Guid _films = Guid.NewGuid();

    public MarksKeeperTests()
    {
        _records = new PeopleRecords(_db);
        _log = new WatchLogBook(_db, _time);
        _keeper = new MarksKeeper(_db, _shelf, _shelf, _records, _log, _time);
        _shelf.Accounts[_sam] = "Sam";
        _shelf.Items[_films] = null;
        foreach (var (id, name) in new[] { (_heat, "Heat"), (_ronin, "Ronin"), (_dune, "Dune") })
        {
            _shelf.Items[id] = Film(name);
        }
    }

    public void Dispose() => _db.Dispose();

    private TitleIdentity Film(string name, Guid? library = null) => new("Movie", new Work(name, 1995, new Dictionary<string, string>()), [library ?? _films]);

    private long Now => _time.GetUtcNow().ToUnixTimeMilliseconds();

    private static OwnMark At(long ms) => new(new OwnState(false, ms, 0, 1000), false);

    private MarksJob Restore(Guid person, string copy)
    {
        Assert.True(_keeper.Look(person, copy));
        _keeper.Work(person);
        var looked = _keeper.Job(person)!;
        Assert.Equal("ready", looked.Stage);
        Assert.True(_keeper.Restore(person, copy));
        _keeper.Work(person);
        var done = _keeper.Job(person)!;
        Assert.Equal(("done", looked.Changes, looked.Total, looked.Total), (done.Stage, done.Changes, done.Total, done.Done + 0));
        return done;
    }

    [Fact]
    public void EverythingGoesBackExceptWhatWasPlayedSince()
    {
        _shelf.Marks[(_sam, _heat)] = Seen;
        _shelf.Marks[(_sam, _ronin)] = At(60_000) with { Favorite = true };
        Assert.Equal(1, _keeper.CopyDue());
        var copy = Assert.Single(_keeper.Copies(_sam));
        Assert.Equal((1, 1, 1, false), (copy.Watched, copy.Resuming, copy.Favorites, copy.BeforeRestore));

        // Everything marked wrongly, and one title really played.
        _time.Advance(TimeSpan.FromHours(5));
        var (played, added) = (Guid.NewGuid(), Guid.NewGuid());
        _shelf.Items[played] = Film("Played");
        _shelf.Items[added] = Film("Added");
        _shelf.Added[added] = Now;
        _shelf.Marks[(_sam, _heat)] = OwnMark.None;
        _shelf.Marks[(_sam, _ronin)] = Seen;
        _shelf.Marks[(_sam, _dune)] = Seen with { Favorite = true };
        _shelf.Marks[(_sam, played)] = Seen;
        _shelf.Marks[(_sam, added)] = Seen;
        _records.AddSitting(_sam, new(played, "Movie", "Played", null, Now, Now + 1, 9));

        var done = Restore(_sam, copy.Id);
        Assert.Equal(new MarksChanges(1, 2, 0, 1, 0, 1, 0), done.Changes);
        Assert.Equal(Seen, _shelf.Marks[(_sam, _heat)]);
        Assert.Equal(At(60_000) with { Favorite = true }, _shelf.Marks[(_sam, _ronin)]);
        // Unwatched again, the favourite chosen since kept.
        Assert.Equal(OwnMark.None with { Favorite = true }, _shelf.Marks[(_sam, _dune)]);
        Assert.Equal((Seen, Seen), (_shelf.Marks[(_sam, played)], _shelf.Marks[(_sam, added)]));
        Assert.Equal(WatchLogBook.Restored, Assert.Single(_log.Read(_sam, 1, 10)).Kind);

        // And that undone.
        var before = _keeper.Copies(_sam)[0];
        Assert.True(before.BeforeRestore);
        Restore(_sam, before.Id);
        Assert.Equal((OwnMark.None.State, Seen.State), (_shelf.Marks[(_sam, _heat)].State, _shelf.Marks[(_sam, _dune)].State));

        // Nothing to do: nothing copied for it either.
        var copies = _keeper.Copies(_sam).Count;
        Assert.Equal(0, Restore(_sam, before.Id).Total);
        Assert.Equal(copies, _keeper.Copies(_sam).Count);
    }

    [Fact]
    public void ReplacedTitlesAreFoundAndMissingOnesCounted()
    {
        _shelf.Marks[(_sam, _heat)] = Seen;
        _shelf.Marks[(_sam, _ronin)] = Seen;
        _shelf.Marks[(_sam, _dune)] = Seen;
        _keeper.CopyDue();
        _shelf.Marks.Clear();
        var (heat, elsewhere) = (Guid.NewGuid(), Guid.NewGuid());
        _shelf.Items.Remove(_heat);
        _shelf.Items[heat] = Film("Heat");
        _shelf.Items.Remove(_ronin);
        // In another library while its own is still there: another copy, not its replacement.
        _shelf.Items[elsewhere] = Film("Ronin", Guid.NewGuid());
        _shelf.Hidden.Add(_dune);
        Assert.Equal(new MarksChanges(1, 0, 0, 0, 0, 0, 2), Restore(_sam, _keeper.Copies(_sam)[0].Id).Changes);
        Assert.Equal(Seen, _shelf.Marks[(_sam, heat)]);
    }

    [Fact]
    public void OnAServerSetUpAnewTheAccountOfTheSameNameGetsThem()
    {
        _shelf.Marks[(_sam, _heat)] = Seen;
        _keeper.CopyDue();
        var (sam, heat) = (Guid.NewGuid(), Guid.NewGuid());
        _shelf.Accounts.Clear();
        _shelf.Accounts[Guid.NewGuid()] = "Kim";
        _shelf.Marks.Clear();
        _shelf.Items.Clear();
        _shelf.Items[heat] = Film("Heat", Guid.NewGuid());
        Assert.Empty(_keeper.Left());
        _shelf.Accounts[sam] = "sam";
        var left = Assert.Single(_keeper.Left());
        Assert.Equal((_sam, "Sam", 1), (left.Account, left.Name, left.Copies));
        Assert.False(_keeper.HandOver(sam));
        Assert.True(_keeper.HandOver(_sam));
        Assert.Empty(_keeper.Left());
        Restore(sam, _keeper.Copies(sam)[0].Id);
        Assert.Equal(Seen, _shelf.Marks[(sam, heat)]);
    }

    [Fact]
    public void CopiedOnceADayAndNotWhilePlaying()
    {
        Assert.Equal(0, _keeper.CopyDue());
        _shelf.Marks[(_sam, _heat)] = Seen;
        _shelf.Now.Add(_ronin);
        Assert.Equal(0, _keeper.CopyDue());
        _keeper.First(_sam, "Sam");
        Assert.Empty(_keeper.Copies(_sam));
        _shelf.Now.Clear();
        _keeper.First(_sam, "Sam");
        _keeper.First(_sam, "Sam");
        Assert.Single(_keeper.Copies(_sam));
        Assert.Equal(0, _keeper.CopyDue());

        // Nothing changed: the one there is, as of today.
        _time.Advance(TimeSpan.FromDays(1));
        Assert.Equal(1, _keeper.CopyDue());
        Assert.Equal(Now, Assert.Single(_keeper.Copies(_sam)).At);

        // All marks lost: still a copy, beside the earlier.
        _shelf.Marks.Clear();
        _time.Advance(TimeSpan.FromDays(1));
        _keeper.CopyDue();
        Assert.Equal([0, 1], _keeper.Copies(_sam).Select(c => c.Watched));
    }

    [Fact]
    public void AnAccountGoneForAMonthLosesItsCopies()
    {
        _shelf.Marks[(_sam, _heat)] = Seen;
        _keeper.CopyDue();
        _shelf.Accounts.Clear();
        _time.Advance(TimeSpan.FromDays(90));
        _keeper.CopyDue();
        Assert.Single(_keeper.Copies(_sam));

        _shelf.Accounts[Guid.NewGuid()] = "Kim";
        _keeper.CopyDue();
        _time.Advance(MarksKeeper.KeepLeft - TimeSpan.FromHours(1));
        _keeper.CopyDue();
        Assert.Single(_keeper.Copies(_sam));
        _time.Advance(TimeSpan.FromHours(1));
        _keeper.CopyDue();
        Assert.Empty(_keeper.Copies(_sam));
    }

    [Fact]
    public void TheNewestAreKeptThenOneAMonth()
    {
        var copies = Enumerable.Range(0, 400).Select(d => new MarksCopy("d" + d, _time.GetUtcNow().AddDays(-d).ToUnixTimeMilliseconds(), false, 1, 0, 0))
            .Concat(Enumerable.Range(0, 9).Select(d => new MarksCopy("b" + d, Now - d, true, 1, 0, 0))).ToList();
        var kept = MarksKeeper.ToKeep(copies);
        Assert.Equal(MarksKeeper.Daily + MarksKeeper.Months + MarksKeeper.Before, kept.Count);
        // December's days before the newest fortnight, then the last day of each month before.
        Assert.Superset(new HashSet<string> { "d0", "d13", "d14", "d31", "d61", "b4" }, kept.ToHashSet());
        Assert.DoesNotContain("b5", kept);
    }

    [Fact]
    public void ASaveThatFailsIsCountedAndTheRestGoOn()
    {
        _shelf.Marks[(_sam, _heat)] = Seen;
        _shelf.Marks[(_sam, _dune)] = Seen;
        _keeper.CopyDue();
        _shelf.Marks.Clear();
        _shelf.Failing = _heat;
        var done = Restore(_sam, _keeper.Copies(_sam)[0].Id);
        Assert.Equal((2, 1), (done.Total, done.Failed));
        Assert.Equal(Seen, _shelf.Marks[(_sam, _dune)]);
        Assert.False(_keeper.Look(_sam, "nothing"));
    }

    private sealed class Shelf : IMarksShelf, ITitleLibrary
    {
        public Dictionary<Guid, string> Accounts { get; } = new();

        public Dictionary<Guid, TitleIdentity?> Items { get; } = new();

        public Dictionary<Guid, long> Added { get; } = new();

        public Dictionary<(Guid, Guid), OwnMark> Marks { get; } = new();

        public HashSet<Guid> Now { get; } = [];

        public HashSet<Guid> Hidden { get; } = [];

        public Guid? Failing { get; set; }

        public IReadOnlyList<(Guid Id, string Name)> People() => Accounts.Select(a => (a.Key, a.Value)).ToList();

        public IReadOnlySet<Guid> Playing(Guid person) => Now;

        IReadOnlyDictionary<Guid, OwnMark> IMarksShelf.Of(Guid person) => Marks.Where(m => m.Key.Item1 == person && m.Value != OwnMark.None).ToDictionary(m => m.Key.Item2, m => m.Value);

        public long? AddedAt(Guid item) => Added.GetValueOrDefault(item);

        public bool Visible(Guid person, Guid item) => Items.ContainsKey(item) && !Hidden.Contains(item);

        public void Put(Guid person, Guid item, OwnMark mark)
        {
            if (item == Failing)
            {
                throw new IOException("busy");
            }

            Marks[(person, item)] = mark;
        }

        public TitleIdentity? Of(Guid id) => Items.GetValueOrDefault(id);

        public bool Has(Guid id) => Items.ContainsKey(id);

        public IEnumerable<(Guid Id, TitleIdentity Identity)> Like(TitleIdentity title) => Items.Where(i => i.Value is not null).Select(i => (i.Key, i.Value!));
    }
}
