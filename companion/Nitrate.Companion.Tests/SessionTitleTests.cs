using System.Globalization;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Partners;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Group Watch Sessions of a group with several titles: which one plays, and going on with another.</summary>
public class SessionTitleTests
{
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Sam = Guid.NewGuid();
    private static readonly Guid Matrix = Guid.NewGuid();
    private static readonly Guid Robots = Guid.NewGuid();
    private static readonly Guid M1 = Guid.NewGuid();
    private static readonly Guid M2 = Guid.NewGuid();
    private static readonly Guid R1 = Guid.NewGuid();
    private static readonly Guid R2 = Guid.NewGuid();

    // Thursday; the sessions are Thursdays 20:00 UTC.
    private readonly FakeTimeProvider _time = new(At("2026-11-19T18:00:00Z"));
    private readonly Storage _storage = new();
    private readonly Watch _watch = new();
    private readonly List<PartyAnnouncement> _party = new();
    private readonly List<SessionAnnouncement> _told = new();

    private static DateTimeOffset At(string iso) => DateTimeOffset.Parse(iso, CultureInfo.InvariantCulture);

    private sealed class Storage : IPartnerStorage
    {
        private string _json = System.Text.Json.JsonSerializer.Serialize(new PartnerState());

        public PartnerState Load() => System.Text.Json.JsonSerializer.Deserialize<PartnerState>(_json)!;

        public void Save(PartnerState state) => _json = System.Text.Json.JsonSerializer.Serialize(state);
    }

    private sealed class People : IPartnerDirectory
    {
        private readonly Dictionary<Guid, string> _names = new() { [Joe] = "joe", [Sam] = "sam" };

        public IReadOnlyList<(Guid Id, string Name)> Users() => _names.Select(p => (p.Key, p.Value)).ToList();

        public (Guid Id, string Name)? Find(string name) => _names.Where(p => p.Value == name).Select(p => ((Guid, string)?)(p.Key, p.Value)).FirstOrDefault();

        public string? NameOf(Guid id) => _names.GetValueOrDefault(id);

        public bool AdminPrivate(Guid id) => false;
    }

    private sealed class Watch : IWatchState
    {
        public HashSet<(Guid User, Guid Title)> Hidden { get; } = new();

        public ShowProgress Progress(Guid userId, Guid titleId) =>
            new(new List<Guid>(), null, null, Hidden.Contains((userId, titleId)) ? Array.Empty<Guid>() : titleId == Matrix ? new[] { M1, M2 } : new[] { R1, R2 }, null);

        public bool Belongs(Guid titleId, Guid itemId, Guid userId) => titleId == Matrix ? itemId == M1 || itemId == M2 : itemId == R1 || itemId == R2;

        public string? Label(Guid itemId) => itemId == M1 ? "The Matrix" : itemId == M2 ? "Reloaded" : itemId == R1 ? "Transformers" : "Revenge";
    }

    private (PartnerHub Hub, WatchSessions Sessions, Guid Group) Setup(string mode = PartyTime.OneSession, List<PartyTitleTime>? each = null)
    {
        var hub = new PartnerHub(_storage, new People(), _watch, _time);
        hub.PartyAnnounced += _party.Add;
        var titles = new[] { new GroupTitle { Id = Matrix, Name = "Matrix" }, new GroupTitle { Id = Robots, Name = "Robots" } };
        var schedule = new GroupSchedule { TimeZone = "UTC", Party = new PartyTime { Days = new() { 4 }, Titles = mode, Each = each ?? new() } };
        hub.Request(Joe, Sam, null, Matrix, "Matrix", schedule: schedule, titles: titles);
        var g = hub.Accept(Sam, hub.Incoming(Sam).Single().Id);
        var sessions = new WatchSessions(hub, _time);
        sessions.Announced += _told.Add;
        return (hub, sessions, g.Id);
    }

    [Fact]
    public void AnyMemberChoosesTheNextSessionsTitleAndItLastsForThatOne()
    {
        var (hub, _, gid) = Setup();
        var matrix = new GroupRef(gid, Matrix);
        var robots = new GroupRef(gid, Robots);
        var first = hub.Party(Joe, gid)!;
        Assert.Equal((M1, "Matrix"), (first.PartId!.Value, first.PlaysTitle));
        Assert.Null(first.ChosenBy);

        // Sam's choice stands at once, and the group hears of it.
        var sam = hub.ChooseTitle(Sam, robots)!;
        Assert.Equal((R1, robots, "Robots", "sam", true), (sam.PartId!.Value, sam.RunId!.Value, sam.PlaysTitle, sam.ChosenBy, sam.ChosenByMe));
        Assert.Contains(_party, a => a.Kind == PartyRules.Changed && a.By == Sam);
        Assert.False(hub.Groups(Joe).Single().Party!.ChosenByMe);

        // The last choice wins.
        Assert.Equal("joe", hub.ChooseTitle(Joe, matrix)!.ChosenBy);
        hub.ChooseTitle(Sam, robots);

        // Once it has started it isn't changed, whatever is watched since.
        _time.Advance(TimeSpan.FromHours(2));
        var join = hub.JoinParty(Joe, gid);
        Assert.Equal((true, R1, robots), (join.Start, join.PartId!.Value, join.RunId!.Value));
        Assert.Throws<PartnerException>(() => hub.ChooseTitle(Sam, matrix));

        // Next week's is by the group's record again: with nothing watched, its first title.
        _time.Advance(TimeSpan.FromHours(5));
        var next = hub.Party(Sam, gid)!;
        Assert.Equal(At("2026-11-26T20:00:00Z"), next.At);
        Assert.Equal(M1, next.PartId);
        Assert.Null(next.ChosenBy);
    }

    [Fact]
    public void ATitleNotInTheGroupOrFinishedCannotBeChosen()
    {
        var (hub, _, gid) = Setup();
        Assert.Throws<PartnerException>(() => hub.ChooseTitle(Joe, new GroupRef(gid, Guid.NewGuid())));
        Assert.Throws<PartnerException>(() => hub.ChooseTitle(Guid.NewGuid(), new GroupRef(gid, Robots)));
        hub.WatchedWith(Joe, new GroupRef(gid, Robots), new[] { R1, R2 }, new[] { Joe, Sam });
        Assert.Throws<PartnerException>(() => hub.ChooseTitle(Joe, new GroupRef(gid, Robots)));
    }

    [Fact]
    public void InTurnEachSessionTakesTheNextTitle()
    {
        var (hub, _, gid) = Setup(PartyTime.InTurn);
        Assert.Throws<PartnerException>(() => hub.ChooseTitle(Joe, new GroupRef(gid, Robots)));
        _time.Advance(TimeSpan.FromHours(2));
        Assert.Equal(M1, hub.JoinParty(Joe, gid).PartId);
        Assert.Equal(M1, hub.Party(Sam, gid)!.PartId);

        // Matrix has had its turn, however little of it was watched; a session nobody joined takes no turn.
        _time.Advance(TimeSpan.FromDays(7));
        Assert.Equal(R1, hub.Party(Sam, gid)!.PartId);
        _time.Advance(TimeSpan.FromDays(7));
        Assert.Equal(R1, hub.JoinParty(Sam, gid).PartId);
        _time.Advance(TimeSpan.FromDays(7));
        Assert.Equal(M1, hub.Party(Sam, gid)!.PartId);

        // A finished title is passed over.
        hub.WatchedWith(Joe, new GroupRef(gid, Matrix), new[] { M1, M2 }, new[] { Joe, Sam });
        Assert.Equal(R1, hub.Party(Sam, gid)!.PartId);
    }

    [Fact]
    public void EachTitleCanHaveItsOwnSession()
    {
        var (hub, sessions, gid) = Setup(PartyTime.EachTitle, new()
        {
            new PartyTitleTime(Matrix, string.Empty, new() { 4 }, 20),
            new PartyTitleTime(Robots, string.Empty, new() { 5 }, 21),
            new PartyTitleTime(Guid.NewGuid(), "Not in it", new() { 1 }),
        });
        var matrix = new GroupRef(gid, Matrix);
        var robots = new GroupRef(gid, Robots);
        var view = hub.Groups(Joe).Single();
        Assert.Equal(new[] { "Matrix", "Robots" }, view.Schedule!.Party!.Each.Select(e => e.Name));
        Assert.Equal(new[] { (matrix, At("2026-11-19T20:00:00Z"), M1), (robots, At("2026-11-20T21:00:00Z"), R1) },
            view.Titles!.Select(t => (t.Party!.GroupId, t.Party.At, t.Party.PartId!.Value)));
        Assert.Equal(matrix, view.Party!.GroupId);

        // Postponing or missing one leaves the other alone.
        hub.PushBack(Sam, robots, 15);
        hub.CantMake(Sam, matrix, true);
        Assert.Equal((0, true), (hub.Party(Sam, matrix)!.OffsetMinutes, hub.Party(Sam, matrix)!.ICantMake));
        Assert.Equal((At("2026-11-20T21:15:00Z"), false), (hub.Party(Sam, robots)!.StartsAt, hub.Party(Sam, robots)!.ICantMake));

        // Reminders name the session they're for.
        _time.Advance(TimeSpan.FromMinutes(106));
        Assert.Equal(matrix, Assert.Single(hub.DueParties()).Session);
        Assert.Equal("Matrix", hub.Names(Joe, matrix)!.Value.Title);

        // Both can be live at once.
        var a = sessions.Start(Joe, matrix, M1).Session;
        var b = sessions.Start(Sam, robots, R1).Session;
        Assert.NotEqual(a.Id, b.Id);
        Assert.False(a.Continues);

        // With one title left, it keeps its time as the group's.
        hub.RemoveTitle(Joe, gid, Robots);
        var only = hub.Groups(Joe).Single().Schedule!.Party!;
        Assert.Equal((PartyTime.OneSession, 4, 20), (only.Titles, only.Days.Single(), only.Hour));
    }

    [Fact]
    public void AsAPartEndsWhoeverFinishedItChoosesWhatTheGroupGoesOnWith()
    {
        var (hub, sessions, gid) = Setup();
        var matrix = new GroupRef(gid, Matrix);
        var robots = new GroupRef(gid, Robots);
        var id = sessions.Start(Joe, matrix, M1).Session.Id;
        sessions.Join(Sam, id, fromStart: false);
        sessions.StartNow(Joe, id);
        _time.Advance(TimeSpan.FromSeconds(30));
        Assert.True(sessions.Get(Joe, id).Continues);
        Assert.Null(sessions.Get(Joe, id).Choosing);

        // Joe's player ends: what just played goes on to its next part, and the other title is offered.
        var asked = sessions.Next(Joe, id, 0).Session;
        Assert.Equal(new[] { (matrix, M2), (robots, R1) }, asked.Choosing!.Options.Select(o => (o.RunId, o.PartId)));
        Assert.Contains(_told, a => a.Event == WatchSessions.EventChoosing);

        // Sam finishes too, and chooses Robots: the session goes on, waiting for Joe's player.
        sessions.Next(Sam, id, 0);
        var sam = sessions.Continue(Sam, id, 0, robots);
        Assert.Equal((R1, 1, true), (sam.Session.ItemId, sam.Session.Program, sam.Together));
        Assert.Null(sam.Session.Choosing);
        Assert.Contains(_told, a => a.Event == WatchSessions.EventNext);

        // Joe's own, later choice changes nothing; he goes along and it starts.
        var joe = sessions.Continue(Joe, id, 0, matrix);
        Assert.Equal((R1, WatchSessions.Starting), (joe.Session.ItemId, joe.Session.State));

        // Each part counts in the title it was played in, the finished one too when its player says so late.
        Assert.Equal((id, matrix), sessions.SessionOn(Joe, M1));
        Assert.Equal((id, robots), sessions.SessionOn(Joe, R1));
        hub.RecordLive(M1, new[] { Joe }, id.ToString(), matrix);
        hub.RecordLive(R1, new[] { Joe }, id.ToString(), robots);
        var titles = hub.Groups(Joe).Single().Titles!;
        Assert.Equal(new[] { M1 }, titles.Single(t => t.Id == Matrix).Mine);
        Assert.Equal(new[] { R1 }, titles.Single(t => t.Id == Robots).Mine);
    }

    [Fact]
    public void WithNoChoiceMadeTheSessionEnds()
    {
        var (_, sessions, gid) = Setup();
        var id = sessions.Start(Joe, new GroupRef(gid, Matrix), M1).Session.Id;
        sessions.Join(Sam, id, fromStart: false);
        sessions.StartNow(Joe, id);
        _time.Advance(TimeSpan.FromSeconds(30));
        sessions.Next(Joe, id, 0);

        // Sam is still watching: only Joe is out of it when his minute is up.
        _time.Advance(WatchSessions.Choose);
        sessions.Report(Sam, id, 60_000, false, null);
        sessions.Due();
        Assert.Equal(new[] { "sam" }, sessions.Get(Sam, id).Members.Select(m => m.Name));

        sessions.Next(Sam, id, 0);
        _time.Advance(WatchSessions.Choose);
        sessions.Due();
        Assert.Equal(WatchSessions.Ended, sessions.Get(Sam, id).State);
    }

    [Fact]
    public void WhatSomeoneThereCannotOpenIsNotOfferedAndWithNothingLeftItEnds()
    {
        var (hub, sessions, gid) = Setup();
        _watch.Hidden.Add((Sam, Robots));
        var id = sessions.Start(Joe, new GroupRef(gid, Matrix), M1).Session.Id;
        sessions.Join(Sam, id, fromStart: false);
        sessions.StartNow(Joe, id);
        var asked = sessions.Next(Joe, id, 0).Session.Choosing!;
        Assert.Equal(new[] { M2 }, asked.Options.Select(o => o.PartId));
        Assert.Throws<PartnerException>(() => sessions.Continue(Joe, id, 0, new GroupRef(gid, Robots)));

        // A choice survives the logic being swapped under it.
        var again = new WatchSessions(hub, _time);
        again.ImportState(sessions.ExportState());
        again.Continue(Joe, id, 0, new GroupRef(gid, Matrix));
        again.Next(Sam, id, 0);
        hub.WatchedWith(Joe, new GroupRef(gid, Matrix), new[] { M1 }, new[] { Joe, Sam });
        Assert.Null(again.Next(Joe, id, 1).Session.Choosing);
        Assert.Equal(WatchSessions.Ended, again.Next(Sam, id, 1).Session.State);
    }
}
