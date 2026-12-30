using Raven.Companion.Partners;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>A group watching an ordinary channel live.</summary>
public partial class SessionTests
{
    private static readonly Guid Comedy = Guid.NewGuid();
    private static readonly Guid Late = Guid.NewGuid();
    private readonly Channels _channels = new();

    private sealed class Channels : ISessionChannels
    {
        public List<SessionProgram> Programs { get; } = new();

        public HashSet<Guid> NotGranted { get; } = new();

        public HashSet<(Guid Item, Guid User)> Hidden { get; } = new();

        public SessionChannel Tune(Guid channel, Guid user) => new(channel, "Comedy", Programs.ToList());

        public bool CanWatch(Guid channel, Guid user) => channel == Comedy && !NotGranted.Contains(user);

        public bool CanSee(Guid itemId, Guid user) => !Hidden.Contains((itemId, user));

        public HashSet<(Guid Item, Guid User)> Finished { get; } = new();

        /// <summary>Ep1 and Ep2 are a story, in that order.</summary>
        public bool Story { get; set; }

        public SessionPick? Choose(Guid channel, Guid group, SessionProgram program, IReadOnlyList<Guid> people)
        {
            bool All(Guid item) => people.All(p => Finished.Contains((item, p)));
            var item = Story && program.ItemId == Ep2 && !All(Ep2) && !All(Ep1) ? Ep1 : program.ItemId;
            return people.Any(p => Hidden.Contains((item, p))) ? null : new SessionPick(item, item == Late ? "Late Film" : "Bear", Story && item != Late && !All(item), 22 * 60_000);
        }

        public void Watched(Guid channel, Guid group, Guid itemId, Guid user) => Finished.Add((itemId, user));
    }

    /// <summary>Ep1 on since ten minutes ago, then Ep2 and Late, half an hour each.</summary>
    private (WatchSessions Sessions, Guid Group, PartnerHub Hub) OnAir(bool three = false, double sinceMinutes = 10)
    {
        var (hub, _, gid) = Setup(three);
        var sessions = new WatchSessions(hub, _time, _channels);
        sessions.Announced += _told.Add;
        var from = _time.GetUtcNow() - TimeSpan.FromMinutes(sinceMinutes);
        var ids = new[] { (Ep1, "Bear"), (Ep2, "Bear"), (Late, "Late Film") };
        for (var i = 0; i < ids.Length; i++)
        {
            _channels.Programs.Add(new SessionProgram(ids[i].Item1, ids[i].Item2, from + TimeSpan.FromMinutes(30 * i), from + TimeSpan.FromMinutes((30 * i) + 22)));
        }

        _told.Clear();
        return (sessions, gid, hub);
    }

    [Fact]
    public void AGroupTunesInWhereTheChannelHasGotTo()
    {
        var (sessions, gid, _) = OnAir();
        var joe = sessions.StartChannel(Joe, gid, Comedy);
        Assert.Equal(600_000, joe.StartMs);
        Assert.False(joe.Together);
        Assert.Equal(WatchSessions.Playing, joe.Session.State);
        Assert.Equal(Comedy, joe.Session.ChannelId);
        Assert.Equal("Comedy", joe.Session.Title);
        Assert.Equal("Bear", joe.Session.PartLabel);
        Assert.True(_told.Single().ToGroup);

        // Whoever comes later lands where the group is, never at the beginning.
        Wait(120);
        Assert.Equal(720_000, sessions.Join(Sam, joe.Session.Id, fromStart: true).StartMs);

        // Tuning in to it again is joining it.
        Assert.Equal(joe.Session.Id, sessions.StartChannel(Sam, gid, Comedy).Session.Id);
    }

    [Fact]
    public void BetweenProgramsOrWithOneNearlyOverTheNextStartsTogether()
    {
        var (sessions, gid, _) = OnAir(sinceMinutes: 21.5);
        var joe = sessions.StartChannel(Joe, gid, Comedy);
        Assert.Equal(Ep2, joe.Session.ItemId);
        Assert.Equal(0, joe.StartMs);
        Assert.Equal(WatchSessions.Waiting, joe.Session.State);
        Assert.Equal(WatchSessions.Starting, sessions.Join(Sam, joe.Session.Id, false).Session.State);
    }

    [Fact]
    public void TheNextProgramStartsOnceEveryoneHasFinishedTheLast()
    {
        var (sessions, gid, _) = OnAir();
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        sessions.Join(Sam, id, false);
        var joe = sessions.Next(Joe, id, 0);
        Assert.Equal((Ep2, 1, WatchSessions.Waiting), (joe.Session.ItemId, joe.Session.Program, joe.Session.State));
        // Joe has watched it on a channel; Sam hasn't finished it.
        Assert.Equal(new[] { (Ep1, Joe) }, _channels.Finished);
        Assert.Contains(_told, a => a.Event == WatchSessions.EventNext && a.By == Joe && !a.ToGroup);

        // Sam, still in the last one, moves nobody's clock and isn't said to have paused this one.
        _told.Clear();
        sessions.Report(Sam, id, 1_300_000, true, WatchSessions.EventPause, 0);
        Assert.Empty(_told);
        Assert.Equal(0, sessions.Get(Joe, id).PositionMs);

        // Sam's player ends too: on to the same program (not one further), and it starts.
        var sam = sessions.Next(Sam, id, 0);
        Assert.Equal((Ep2, 1, true, 0L), (sam.Session.ItemId, sam.Session.Program, sam.Together, sam.StartMs));
        Assert.Equal(WatchSessions.Starting, sam.Session.State);
    }

    [Fact]
    public void NobodyIsWaitedForLongerThanHalfAMinute()
    {
        var (sessions, gid, _) = OnAir();
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        sessions.Join(Sam, id, false);

        // The starter is still finishing: Sam sets the pace of the new one meanwhile.
        sessions.Next(Sam, id, 0);
        Wait(29);
        Assert.Equal(WatchSessions.Waiting, sessions.Get(Sam, id).State);
        Wait(1);
        Assert.Equal(WatchSessions.Starting, sessions.Get(Sam, id).State);
        Wait(25);
        var joe = sessions.Next(Joe, id, 0);
        Assert.False(joe.Together);
        Assert.Equal(20_000, joe.StartMs);
        Assert.True(joe.Session.Members.Single(m => m.Me).Leader);
    }

    [Fact]
    public void AProgramSomeoneInItMayNotWatchIsPassedOver()
    {
        var (sessions, gid, _) = OnAir();
        _channels.Hidden.Add((Ep2, Sam));
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        sessions.Join(Sam, id, false);
        var next = sessions.Next(Joe, id, 0);
        Assert.Equal((Late, 2, "Late Film"), (next.Session.ItemId, next.Session.Program, next.Session.PartLabel));

        // Nothing left: whoever finishes is out, and the last one out ends it.
        sessions.Next(Sam, id, 0);
        Assert.False(sessions.Next(Joe, id, 2).Session.Joined);
        Assert.NotEmpty(sessions.Mine(Sam));
        Assert.Equal(WatchSessions.Ended, sessions.Next(Sam, id, 2).Session.State);
        Assert.Empty(sessions.Mine(Sam));
    }

    [Fact]
    public void ANewPartOfAStoryStartsAtItsBeginning()
    {
        var (sessions, gid, _) = OnAir();
        _channels.Story = true;
        Assert.Equal(0, sessions.StartChannel(Joe, gid, Comedy).StartMs);
        // Watched there before: where the channel has got to.
        var (again, group, _) = OnAir();
        _channels.Finished.Add((Ep1, Joe));
        Assert.Equal(600_000, again.StartChannel(Joe, group, Comedy).StartMs);
    }

    [Fact]
    public void NobodyJoinsAStoryAheadOfWhereTheyAre()
    {
        var (sessions, gid, _) = OnAir(three: true);
        _channels.Story = true;
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        Assert.Equal(Ep2, sessions.Next(Joe, id, 0).Session.ItemId);
        // Sam missed the first: not let in on the second, but the next program is chosen for them both.
        Assert.Equal("partner_channel_program_ahead", Assert.Throws<PartnerException>(() => sessions.Join(Sam, id, false)).Said.Code);
        Assert.Single(sessions.Get(Joe, id).Members);
        var next = sessions.Next(Joe, id, 1);
        Assert.Equal(Late, next.Session.ItemId);
        Assert.True(sessions.Join(Sam, id, false).Session.Joined);
    }

    [Fact]
    public void WhoeverWasQuietAsTheGroupWentOnIsntTakenPastWhereTheyAre()
    {
        var (sessions, gid, _) = OnAir();
        _channels.Story = true;
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        sessions.Join(Sam, id, false);
        Wait(120);
        sessions.Next(Joe, id, 0);
        _channels.Finished.RemoveWhere(f => f.User == Sam);
        // Sam's player says it ended: that part is watched, and the group's is the next for Sam too.
        Assert.True(sessions.Next(Sam, id, 0).Session.Joined);
        // Leaving with the end in sight counts as having watched it.
        sessions.Report(Joe, id, 21 * 60_000, false, null, 1);
        sessions.Leave(Joe, id);
        Assert.Contains((Ep2, Joe), _channels.Finished);
    }

    [Fact]
    public void OneStillInTheMiddleIsntLeftBehind()
    {
        var (sessions, gid, _) = OnAir();
        _channels.Story = true;
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        sessions.Join(Sam, id, false);
        sessions.Report(Sam, id, 300_000, true, null, 0);
        // The second would be ahead of Sam, and the first only a repeat for Joe: the film that's in no story.
        Assert.Equal(Late, sessions.Next(Joe, id, 0).Session.ItemId);
    }

    [Fact]
    public void OnlyMembersTheChannelIsGrantedToSeeIt()
    {
        var (sessions, gid, _) = OnAir(three: true);
        _channels.NotGranted.Add(Kim);
        _channels.Hidden.Add((Ep1, Sam));
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        Assert.Empty(sessions.Mine(Kim));
        Assert.Equal(PartnerError.NotFound, Assert.Throws<PartnerException>(() => sessions.Join(Kim, id, false)).Error);

        // What's on now isn't open to Sam: told so, the group's session untouched.
        Assert.Equal("partner_channel_program_unavailable", Assert.Throws<PartnerException>(() => sessions.Join(Sam, id, false)).Said.Code);
        Assert.Single(sessions.Get(Joe, id).Members);
        Assert.Throws<PartnerException>(() => sessions.StartChannel(Out, gid, Comedy));
    }

    [Fact]
    public void WhatIsOnIsNoProgressOfTheGroupsAndItSurvivesALogicSwap()
    {
        var (sessions, gid, hub) = OnAir();
        var id = sessions.StartChannel(Joe, gid, Comedy).Session.Id;
        Assert.Null(sessions.SessionOn(Joe, Ep1));
        sessions.Next(Joe, id, 0);

        var json = System.Text.Json.JsonSerializer.Serialize(sessions.ExportState());
        var next = new WatchSessions(hub, _time, _channels);
        next.ImportState(System.Text.Json.JsonSerializer.Deserialize<List<WatchSessionState>>(json)!);
        var view = next.Get(Joe, id);
        Assert.Equal((Ep2, 1, "Comedy"), (view.ItemId, view.Program, view.Title));
        Assert.Equal(Late, next.Next(Joe, id, 1).Session.ItemId);
    }
}
