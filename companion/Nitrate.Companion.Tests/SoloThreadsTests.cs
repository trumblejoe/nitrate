using System.Text.Json;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Chat;
using Nitrate.Companion.Insights;
using Nitrate.Companion.Storage;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Individual chat: a person's own thread per title, read by nobody else until they share it on purpose.</summary>
public sealed class SoloThreadsTests : IDisposable
{
    private static readonly Guid Sam = Guid.NewGuid();
    private static readonly Guid Kim = Guid.NewGuid();
    private static readonly Guid Jessica = Guid.NewGuid();
    private static readonly Guid Hidden = Guid.NewGuid();
    private static readonly Guid Show = Guid.NewGuid();
    private static readonly Guid Episode = Guid.NewGuid();
    private static readonly Guid Episode2 = Guid.NewGuid();
    private static readonly Guid Film = Guid.NewGuid();
    private static readonly Guid Pair = Guid.NewGuid();
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-11-28T20:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly CompanionDb _db = new(":memory:");
    private readonly TimelineNoteBook _book;
    private readonly ThreadBook _threads;
    private readonly SoloThreads _solo;
    private readonly GroupNotes _notes;
    private readonly Dictionary<Guid, List<GroupMembers>> _groups = new();

    public SoloThreadsTests()
    {
        _book = new TimelineNoteBook(_db, _time);
        _threads = new ThreadBook(_db, _book, _time);
        IReadOnlyList<GroupMembers> Holding(Guid user, Guid item) =>
            (_groups.GetValueOrDefault(user) ?? new List<GroupMembers>()).Select(g => g with { TitleId = item == Film ? Film : Show }).ToList();
        _solo = new SoloThreads(_threads, new People(this), item => item == Episode || item == Episode2 ? Show : item, Holding, _time);
        _notes = new GroupNotes(_book, new ChatHub(_time), new NoSessions(), Holding, id => id == Hidden, () => true, _time, _threads, _solo);
    }

    public void Dispose() => _db.Dispose();

    private static string NameOf(Guid id) => id == Sam ? "sam" : id == Kim ? "kim" : id == Jessica ? "jessica" : id == Hidden ? "quiet" : "?";

    private sealed class NoSessions : ILiveSessions
    {
        public IReadOnlyList<Guid>? Participants(Guid sessionId, Guid caller) => null;

        public Guid? Playing(Guid sessionId, Guid caller) => null;
    }

    private sealed class People(SoloThreadsTests t) : IChatPeople
    {
        private static readonly Guid[] Everyone = { Sam, Kim, Jessica, Hidden };

        public IReadOnlyCollection<Guid> GroupsOf(Guid user) => (t._groups.GetValueOrDefault(user) ?? new List<GroupMembers>()).Select(g => g.Id).ToList();

        public string? NameOf(Guid user) => Everyone.Contains(user) ? SoloThreadsTests.NameOf(user) : null;

        public bool Knows(Guid caller, Guid other) => NameOf(other) is not null && (other != Hidden || GroupsOf(caller).Intersect(GroupsOf(other)).Any());

        public Guid? FindAny(string name) => Everyone.Where(u => string.Equals(NameOf(u), name, StringComparison.OrdinalIgnoreCase)).Select(u => (Guid?)u).FirstOrDefault();

        public IReadOnlyList<(Guid Id, string Name)> VisibleTo(Guid caller) =>
            Everyone.Where(u => u != caller && u != Hidden).Select(u => (u, NameOf(u)!)).ToList();
    }

    /// <summary>A group of <paramref name="members"/> (the first made it) on the show and the film.</summary>
    private void Group(params Guid[] members)
    {
        _groups.Clear();
        foreach (var m in members)
        {
            _groups[m] = new List<GroupMembers> { new(Pair, "The Bear", members, Show, members[0]) };
        }
    }

    private NoteView Alone(Guid who, Guid item, long at, string text)
    {
        _time.Advance(TimeSpan.FromSeconds(30));
        return _solo.Pin(who, NameOf(who), item, at, ChatKind.Text, text);
    }

    private IReadOnlyList<ThreadView> Individual(Guid who, Guid item) => _notes.Threads(who, item).Individual!;

    [Fact]
    public void AnIndividualNoteIsInvisibleToEveryoneButItsOwner()
    {
        Group(Sam, Kim);
        var a = Alone(Sam, Episode, 60_000, "just me");
        var b = Alone(Sam, Episode2, 10_000, "still me");
        Assert.NotNull(a.ChatId);
        Assert.Equal(a.ChatId, b.ChatId);
        Assert.NotEqual(a.ChatId, Alone(Sam, Film, 5_000, "a film").ChatId);

        // The owner: one current thread on the show, its notes popping up as playback reaches them.
        var mine = _notes.Threads(Sam, Episode);
        var thread = Assert.Single(mine.Individual!);
        Assert.Equal(a.ChatId, thread.Id);
        Assert.True(thread.Current);
        Assert.Equal(Sam, thread.Owner);
        Assert.Empty(thread.SharedWith!);
        Assert.Equal(new[] { "just me" }, mine.Notes.Select(n => n.Text));

        // Nobody else, not even someone in a group with them, gets anything of it or learns it exists.
        foreach (var other in new[] { Kim, Jessica, Hidden })
        {
            Assert.Empty(Individual(other, Episode));
            Assert.Empty(_notes.Threads(other, Episode).Notes);
            Assert.Empty(_notes.Page(other, Episode).Notes);
            Assert.Null(_notes.ThreadNotes(other, Episode, a.ChatId!.Value));
        }

        // Its audience is the writer alone.
        Assert.Equal(new[] { Sam }, _book.All(Episode).Single().Audience);
        // Starting a new one: what's written from now goes there, the older one kept to replay.
        var fresh = _solo.Start(Sam, Episode2);
        Assert.Equal(fresh.Id, Alone(Sam, Episode, 70_000, "again").ChatId);
        Assert.Equal(new[] { fresh.Id, a.ChatId!.Value }, Individual(Sam, Episode).Select(t => t.Id));
        Assert.Equal(new[] { "just me" }, _notes.ThreadNotes(Sam, Episode, a.ChatId!.Value)!.Select(n => n.Text));
    }

    [Fact]
    public void SharingWithAGroupShowsItToItsMembersIncludingLaterOnesAndNobodyElse()
    {
        Group(Sam, Kim);
        var id = Alone(Sam, Episode, 60_000, "what a scene").ChatId!.Value;
        var shared = _solo.Share(Sam, id, new[] { Pair }, null, null)!;
        Assert.Equal(Pair, Assert.Single(shared.SharedWith).GroupId);

        var kims = Assert.Single(Individual(Kim, Episode));
        Assert.Equal("sam", kims.SharedBy);
        Assert.False(kims.Current);
        Assert.Null(kims.SharedWith);
        Assert.Equal(_time.GetUtcNow().ToUnixTimeMilliseconds(), kims.SharedAt);
        Assert.Equal(new[] { "what a scene" }, _notes.ThreadNotes(Kim, Episode, id)!.Select(n => n.Text));
        // A live link: what the owner writes later shows too.
        Alone(Sam, Episode, 90_000, "later");
        Assert.Equal(2, _notes.ThreadNotes(Kim, Episode, id)!.Count);
        // Never popping up unasked for a reader, never in their own notes.
        Assert.Empty(_notes.Threads(Kim, Episode).Notes);
        Assert.Empty(_notes.Page(Kim, Episode).Notes);

        Assert.Null(_notes.ThreadNotes(Jessica, Episode, id));
        Assert.Empty(Individual(Jessica, Episode));
        // Jessica joins the group later: while it's shared with the group, she reads it too.
        Group(Sam, Kim, Jessica);
        Assert.Equal(2, _notes.ThreadNotes(Jessica, Episode, id)!.Count);
        Assert.Single(Individual(Jessica, Episode));
        // Someone who leaves the group no longer does.
        Group(Sam, Jessica);
        Assert.Null(_notes.ThreadNotes(Kim, Episode, id));
    }

    [Fact]
    public void StopSharingHidesItAtOnce()
    {
        Group(Sam, Kim);
        var id = Alone(Sam, Episode, 60_000, "secret-ish").ChatId!.Value;
        _solo.Share(Sam, id, new[] { Pair }, new[] { Jessica }, null);
        Assert.NotNull(_notes.ThreadNotes(Kim, Episode, id));
        Assert.NotNull(_notes.ThreadNotes(Jessica, Episode, id));

        var left = _solo.Unshare(Sam, id, new[] { Pair }, null, null, all: false)!;
        Assert.Equal(Jessica, Assert.Single(left.SharedWith).UserId);
        Assert.Null(_notes.ThreadNotes(Kim, Episode, id));
        Assert.Empty(Individual(Kim, Episode));
        Assert.NotNull(_notes.ThreadNotes(Jessica, Episode, id));

        Assert.Empty(_solo.Unshare(Sam, id, null, null, null, all: true)!.SharedWith);
        Assert.Null(_notes.ThreadNotes(Jessica, Episode, id));
        Assert.Null(_threads.Solo(id)!.SharedWith);
    }

    [Fact]
    public void SharingToATypedNameAnswersTheSameWhetherItExistsOrNot()
    {
        var id = Alone(Sam, Episode, 60_000, "hi").ChatId!.Value;
        var real = Assert.Single(_solo.Share(Sam, id, null, null, new[] { "Kim" })!.SharedWith);
        _solo.Unshare(Sam, id, null, null, null, all: true);
        var none = Assert.Single(_solo.Share(Sam, id, null, null, new[] { "Nobody" })!.SharedWith);
        _solo.Unshare(Sam, id, null, null, null, all: true);
        var quiet = Assert.Single(_solo.Share(Sam, id, null, null, new[] { "quiet" })!.SharedWith);

        // The same shape every time: the name as typed, no id.
        Assert.Equal(real with { Name = "x" }, none with { Name = "x" });
        Assert.Equal(real with { Name = "x" }, quiet with { Name = "x" });
        Assert.Equal(new[] { "Kim", "Nobody", "quiet" }, new[] { real.Name, none.Name, quiet.Name });
        Assert.Null(real.UserId);
        Assert.True(real.Typed);
        // The serialized answers differ only in the name typed.
        Assert.Equal(JsonSerializer.Serialize(real).Replace("Kim", "?", StringComparison.Ordinal), JsonSerializer.Serialize(none).Replace("Nobody", "?", StringComparison.Ordinal));
        // The account the name named reads it (a private one too); nobody else.
        Assert.NotNull(_notes.ThreadNotes(Hidden, Episode, id));
        Assert.Null(_notes.ThreadNotes(Kim, Episode, id));
    }

    [Fact]
    public void PrivateAccountsAreNeverAmongTheShareChoices()
    {
        Group(Sam, Kim);
        var id = Alone(Sam, Episode, 60_000, "hi").ChatId!.Value;
        var choices = _solo.Choices(Sam, id)!;
        Assert.Equal(new[] { Pair }, choices.Groups.Select(g => g.Id));
        Assert.DoesNotContain(choices.People, p => p.Id == Hidden || p.Id == Sam);
        Assert.Contains(choices.People, p => p.Id == Jessica);
        // A private account's id the owner shares no group with is left out, as an invite's would be.
        Assert.Empty(_solo.Share(Sam, id, null, new[] { Hidden, Guid.NewGuid() }, null)!.SharedWith);
        Assert.Null(_notes.ThreadNotes(Hidden, Episode, id));
        // Only the owner gets choices.
        Assert.Null(_solo.Choices(Kim, id));
    }

    [Fact]
    public void OnlyTheOwnerSharesOrDeletesAndDeletingRemovesItForReaders()
    {
        Group(Sam, Kim);
        var id = Alone(Sam, Episode, 60_000, "bye").ChatId!.Value;
        _solo.Share(Sam, id, new[] { Pair }, null, null);
        _solo.SetFavourite(Kim, id, true);
        Assert.Null(_solo.Share(Kim, id, null, new[] { Jessica }, null));
        Assert.Null(_solo.Unshare(Kim, id, null, null, null, all: true));
        Assert.False(_solo.Delete(Kim, id));
        Assert.NotNull(_notes.ThreadNotes(Kim, Episode, id));
        // A group's thread can't be shared or deleted here.
        var groupThread = _notes.Pin(Kim, "kim", Episode, 1_000, ChatKind.Text, "group", null).ChatId!.Value;
        Assert.Null(_solo.Share(Kim, groupThread, null, new[] { Jessica }, null));
        Assert.False(_solo.Delete(Kim, groupThread));

        Assert.True(_solo.Delete(Sam, id));
        Assert.Null(_notes.ThreadNotes(Kim, Episode, id));
        Assert.Null(_notes.ThreadNotes(Sam, Episode, id));
        Assert.Empty(Individual(Kim, Episode));
        Assert.Empty(Individual(Sam, Episode));
        Assert.Equal(new[] { "group" }, _book.All(Episode).Select(n => n.Text));
        Assert.Empty(_threads.Favourites(id));
    }

    [Fact]
    public void GroupThreadsAreStoredAsBeforeAndOlderRecordsStillRead()
    {
        Group(Sam, Kim);
        var groupThread = _notes.Pin(Sam, "sam", Episode, 1_000, ChatKind.Text, "group", null).ChatId!.Value;
        var json = _db.Record(ThreadBook.Kind, Pair.ToString("N") + "|" + Show.ToString("N"), groupThread.ToString("N"))!;
        Assert.DoesNotContain("Owner", json, StringComparison.Ordinal);
        Assert.DoesNotContain("SharedWith", json, StringComparison.Ordinal);
        Assert.DoesNotContain("Solo", json, StringComparison.Ordinal);

        // A record kept before Individual threads reads as a group's thread.
        var old = Guid.NewGuid();
        _db.PutRecord(ThreadBook.Kind, Pair.ToString("N") + "|" + Film.ToString("N"), old.ToString("N"),
            $"{{\"Id\":\"{old}\",\"GroupId\":\"{Pair}\",\"TitleId\":\"{Film}\",\"Started\":5,\"StartedBy\":\"{Sam}\"}}", 5);
        var read = Assert.Single(_threads.Of(Pair, Film));
        Assert.Null(read.Owner);
        Assert.False(read.Solo);
        Assert.Null(_threads.Solo(old));

        // An Individual thread is kept under its owner and title.
        var mine = Alone(Sam, Episode, 2_000, "mine").ChatId!.Value;
        Assert.NotNull(_db.Record(ThreadBook.Kind, "user:" + Sam.ToString("N") + ":" + Show.ToString("N"), mine.ToString("N")));
        Assert.Contains(_threads.All(), t => t.Id == mine);
    }
}
