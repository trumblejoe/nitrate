namespace Raven.Companion.Partners;

/// <summary>
/// One member of a Live Group Session as the members see it.
/// </summary>
/// <param name="Id">The member.</param>
/// <param name="Name">Their name.</param>
/// <param name="Me">Whether it's the caller.</param>
/// <param name="PositionMs">Where they are now (their last report, moved on by the time since while playing).</param>
/// <param name="Paused">Whether they're paused.</param>
/// <param name="Leader">Whether they set the group's pace (the starter while there, else who joined first).</param>
/// <param name="Together">Whether they joined in time to start together.</param>
public record SessionMemberView(Guid Id, string Name, bool Me, long PositionMs, bool Paused, bool Leader, bool Together);

/// <summary>
/// A Live Group Session as one member (or a member of its group who hasn't joined) sees it, with
/// the server's clock (<paramref name="ServerTime"/>) so apps can correct for their own.
/// </summary>
/// <param name="Id">The session (also the id group chat and notes use for it).</param>
/// <param name="GroupId">The watch group.</param>
/// <param name="ItemId">The part it plays.</param>
/// <param name="PartLabel">"S1:E4", or a film's name.</param>
/// <param name="Title">The group's titles' names.</param>
/// <param name="StartedBy">Who started it.</param>
/// <param name="StartedByMe">Whether the caller did.</param>
/// <param name="State"><see cref="WatchSessions.Waiting"/>, <see cref="WatchSessions.Starting"/>, <see cref="WatchSessions.Playing"/> or <see cref="WatchSessions.Ended"/>.</param>
/// <param name="StartAt">The moment every player starts (null while it gathers).</param>
/// <param name="StartMs">Where in the part they all start.</param>
/// <param name="PositionMs">Where the group is now (start moment + elapsed, minus pauses, as the leader plays).</param>
/// <param name="Paused">Whether the group (its leader) is paused.</param>
/// <param name="GatherUntil">Until when joining still starts together.</param>
/// <param name="Members">Who's in it now (not those who left).</param>
/// <param name="Joined">Whether the caller is in it.</param>
/// <param name="ServerTime">The server's clock as it answered.</param>
/// <param name="ChannelId">The channel being watched live (null: one part of the group's titles); <paramref name="Title"/> is then its name and <paramref name="PartLabel"/> the program's.</param>
/// <param name="Program">Which program of the channel it's on, counted from 0 where the group tuned in.</param>
public record SessionView(
    Guid Id, Guid GroupId, Guid ItemId, string? PartLabel, string Title, string StartedBy, bool StartedByMe, string State,
    DateTimeOffset? StartAt, long StartMs, long PositionMs, bool Paused, DateTimeOffset GatherUntil,
    IReadOnlyList<SessionMemberView> Members, bool Joined, DateTimeOffset ServerTime, Guid? ChannelId = null, int Program = 0)
{
    /// <summary>Gets which of the group's titles it counts in (its group alone for a channel, which counts in none).</summary>
    public GroupRef RunId { get; init; }

    /// <summary>Gets a value indicating whether it can go on with another of the group's titles as a part ends (its players then don't go on by themselves).</summary>
    public bool Continues { get; init; }

    /// <summary>Gets what it can go on with now that a part has ended for someone, while they choose.</summary>
    public SessionChoosing? Choosing { get; init; }
}

/// <summary>A join's answer: the session, and where the caller's player starts.</summary>
/// <param name="Session">The session as the caller sees it now.</param>
/// <param name="StartMs">Where the caller's player starts.</param>
/// <param name="Together">Whether they start together with the rest (at <see cref="SessionView.StartAt"/>, once set), rather than straight away.</param>
public record SessionJoinView(SessionView Session, long StartMs, bool Together);

/// <summary>Something the session's people hear about at once.</summary>
/// <param name="SessionId">The session.</param>
/// <param name="GroupId">Its group.</param>
/// <param name="Event">What happened (<see cref="WatchSessions"/>' event names).</param>
/// <param name="By">Who did it (null: the clock).</param>
/// <param name="PositionMs">Where, for a pause or a jump.</param>
/// <param name="ToGroup">Whether the whole group hears it (a start, an end), not only who's in it.</param>
public record SessionAnnouncement(Guid SessionId, Guid GroupId, string Event, Guid? By, long PositionMs, bool ToGroup);

/// <summary>A session as one logic hands it to the next (<c>watchsessions.v1</c>).</summary>
/// <param name="Id">The session.</param>
/// <param name="GroupId">Its group.</param>
/// <param name="ItemId">What it plays.</param>
/// <param name="StartedBy">Its starter.</param>
/// <param name="Created">When it was started.</param>
/// <param name="StartAt">The start moment, once set.</param>
/// <param name="StartMs">Where it starts.</param>
/// <param name="AnchorAt">When the group clock was last set.</param>
/// <param name="AnchorMs">The position then.</param>
/// <param name="Paused">Whether the group clock stands.</param>
/// <param name="Ended">When it ended (null: live).</param>
/// <param name="Members">Its members.</param>
/// <param name="GatherFor">How long it gathers before starting by itself (null: <see cref="WatchSessions.Gather"/>; older logic didn't say).</param>
/// <param name="Channel">The channel it watches, if it does.</param>
/// <param name="Program">Which of the channel's programs it's on.</param>
/// <param name="GatherFrom">Since when it gathers (null: since it was started).</param>
/// <param name="Run">Which of the group's titles it counts in (null: not said by older logic).</param>
/// <param name="Played">What it played before going on with another part.</param>
/// <param name="Options">What it can go on with, while those in it choose.</param>
/// <param name="ChooseBy">Until when they can.</param>
/// <param name="Awaited">Who couldn't join a channel's program because it was further on than they were: the next one is chosen for them too.</param>
public record WatchSessionState(
    Guid Id, Guid GroupId, Guid ItemId, Guid StartedBy, DateTimeOffset Created, DateTimeOffset? StartAt, long StartMs,
    DateTimeOffset AnchorAt, long AnchorMs, bool Paused, DateTimeOffset? Ended, IReadOnlyList<SessionMemberState> Members,
    TimeSpan? GatherFor = null, SessionChannel? Channel = null, int Program = 0, DateTimeOffset? GatherFrom = null, GroupRef? Run = null,
    IReadOnlyList<SessionPart>? Played = null, IReadOnlyList<SessionOption>? Options = null, DateTimeOffset? ChooseBy = null,
    IReadOnlyList<Guid>? Awaited = null);

/// <summary>One member as handed over.</summary>
/// <param name="UserId">The member.</param>
/// <param name="JoinedAt">When they joined.</param>
/// <param name="PositionMs">Their last reported position.</param>
/// <param name="Paused">Whether they were paused.</param>
/// <param name="ReportedAt">When they last reported.</param>
/// <param name="Left">Whether they left.</param>
/// <param name="Together">Whether they joined in time to start together.</param>
public record SessionMemberState(Guid UserId, DateTimeOffset JoinedAt, long PositionMs, bool Paused, DateTimeOffset ReportedAt, bool Left, bool Together, int Program = 0, int Finished = -1);

/// <summary>A part a session played, and which of its group's titles it counts in.</summary>
public record SessionPart(Guid ItemId, GroupRef Run);

/// <summary>What a session's people can go on with once a part has ended.</summary>
/// <param name="Until">When it's over unless one of them has chosen (the server's clock).</param>
/// <param name="Options">The group's titles, each with its next part.</param>
public record SessionChoosing(DateTimeOffset Until, IReadOnlyList<SessionOption> Options);

/// <summary>A channel's program: as the guide has it until its turn comes, then as the session plays it.</summary>
/// <param name="ItemId">The episode or film.</param>
/// <param name="Title">The show's or film's name (none until its turn).</param>
/// <param name="Start">When it starts.</param>
/// <param name="End">When it ends.</param>
/// <param name="Source">Which of the channel's sources it's from.</param>
public record SessionProgram(Guid ItemId, string Title, DateTimeOffset Start, DateTimeOffset End, string Source = "");

/// <summary>What a program plays for the people in a session.</summary>
/// <param name="ItemId">The episode or film.</param>
/// <param name="Title">The show's or film's name.</param>
/// <param name="Fresh">Part of a story they haven't all watched here: it starts at its beginning, never where the guide has got to.</param>
/// <param name="RuntimeMs">How long it runs (0: not known).</param>
public record SessionPick(Guid ItemId, string Title, bool Fresh, long RuntimeMs);

/// <summary>A channel tuned in to: what's on now and what follows, as its starter found it.</summary>
/// <param name="Id">The channel.</param>
/// <param name="Name">Its name.</param>
/// <param name="Programs">What's on now (or next), then what follows.</param>
public record SessionChannel(Guid Id, string Name, IReadOnlyList<SessionProgram> Programs);

/// <summary>What sessions ask of the household's channels.</summary>
public interface ISessionChannels
{
    /// <summary>The channel's schedule as <paramref name="user"/> tunes in now. Throws a <see cref="PartnerException"/> when they can't.</summary>
    SessionChannel Tune(Guid channel, Guid user);

    /// <summary>
    /// What <paramref name="program"/> plays for <paramref name="people"/>, watching the channel with <paramref name="group"/>: never a part of a
    /// story further on than any of them has got to there. Null: nothing it could play is for all of them.
    /// </summary>
    SessionPick? Choose(Guid channel, Guid group, SessionProgram program, IReadOnlyList<Guid> people);

    /// <summary>Whether the channel is there and granted to <paramref name="user"/>.</summary>
    bool CanWatch(Guid channel, Guid user);

    /// <summary>Whether <paramref name="user"/> may play the title.</summary>
    bool CanSee(Guid itemId, Guid user);

    /// <summary><paramref name="user"/> watched the title to its end on the channel with <paramref name="group"/>: their place in that, nobody's record.</summary>
    void Watched(Guid channel, Guid group, Guid itemId, Guid user);
}

/// <summary>
/// Live Group Sessions: a watch group watching one part (an episode or film) at the same moment,
/// each on their own player. Someone starts one (at the group's session time, or any time with
/// "Watch now together"); the group's open apps are told at once ("Tommy started the session ·
/// Join"). Everyone who joins within the first minute (<see cref="Gather"/>) starts together: the
/// start moment is set a few seconds ahead (<see cref="Countdown"/>) once everyone in the group is
/// in, the starter says "Start now", or the minute is up, and every player starts then from the
/// same position. Later joiners start where the group is (the start moment plus the time since,
/// less pauses, as its leader plays), or from the beginning if they choose. While watching each
/// player is its own: pausing or jumping is only told to the others (who may do the same), and each
/// app reports where it is every ten seconds and on a pause or a jump. A part counts for each member
/// who played it to the end (<see cref="TogetherRecorder"/>). Only the group's members see its
/// sessions. Kept in memory (handed to the next logic), gone a few hours after they end.
/// A session can also watch a channel live (<see cref="StartChannel"/>): it starts where the program
/// on now has got to (a new part of a story: from its beginning), and goes from one program to the next
/// (<see cref="Next"/>), starting each together. What each plays is chosen as it comes, for whoever is there then,
/// so nobody is shown a part they haven't got to. Only members the channel is granted to see it, and it counts for no group's record.
/// A group with one session for several titles can go on as a part ends: whoever has finished it is
/// offered the group's titles (<see cref="SessionView.Choosing"/>), the first choice takes everyone in the
/// session on (<see cref="Continue"/>), and with none made in time it's over for them.
/// </summary>
public class WatchSessions
{
    /// <summary>Gathering: started, the start moment not set yet.</summary>
    public const string Waiting = "waiting";

    /// <summary>The start moment is set and hasn't come yet.</summary>
    public const string Starting = "starting";

    /// <summary>Playing.</summary>
    public const string Playing = "playing";

    /// <summary>Over.</summary>
    public const string Ended = "ended";

    /// <summary>Events: someone started a session (to the whole group).</summary>
    public const string EventStarted = "started";

    /// <summary>The start moment was set (to who's in).</summary>
    public const string EventCountdown = "countdown";

    /// <summary>Someone joined.</summary>
    public const string EventJoined = "joined";

    /// <summary>Someone left.</summary>
    public const string EventLeft = "left";

    /// <summary>Someone paused.</summary>
    public const string EventPause = "pause";

    /// <summary>Someone played on after a pause.</summary>
    public const string EventPlay = "play";

    /// <summary>Someone jumped.</summary>
    public const string EventSeek = "seek";

    /// <summary>The session ended (to the whole group).</summary>
    public const string EventEnded = "ended";

    /// <summary>A channel's next program (to who's in; each goes on to it as their own player ends the last).</summary>
    public const string EventNext = "next";

    /// <summary>A part has ended for someone: whoever has finished it can choose what the group goes on with (to who's in).</summary>
    public const string EventChoosing = "choosing";

    /// <summary>How long there is to choose what to go on with, from when the last one there finished.</summary>
    public static readonly TimeSpan Choose = TimeSpan.FromSeconds(60);

    /// <summary>How long a channel's next program waits for those still finishing the last.</summary>
    public static readonly TimeSpan GatherNext = TimeSpan.FromSeconds(30);

    /// <summary>Whoever hasn't reported for this long isn't waited for at a channel's next program.</summary>
    public static readonly TimeSpan Quiet = TimeSpan.FromMinutes(1);

    /// <summary>With less than this left of what's on, a group tuning in starts with the next program.</summary>
    public static readonly TimeSpan NearlyOver = TimeSpan.FromMinutes(1);

    /// <summary>How long after it starts joining still starts together.</summary>
    public static readonly TimeSpan Gather = TimeSpan.FromMinutes(1);

    /// <summary>The longest a session may be asked to gather (started from a phone's remote, waiting on someone).</summary>
    public static readonly TimeSpan MaxGather = TimeSpan.FromMinutes(30);

    /// <summary>How far ahead the start moment is set.</summary>
    public static readonly TimeSpan Countdown = TimeSpan.FromSeconds(5);

    /// <summary>With nobody reporting for this long, a session is over.</summary>
    public static readonly TimeSpan Idle = TimeSpan.FromMinutes(15);

    /// <summary>How long an ended session is kept (for the recorder and late reports).</summary>
    public static readonly TimeSpan KeepEnded = TimeSpan.FromHours(3);

    private readonly PartnerHub _partners;
    private readonly TimeProvider _time;
    private readonly ISessionChannels? _channels;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, Session> _sessions = new();

    /// <summary>Initializes a new instance of the <see cref="WatchSessions"/> class.</summary>
    public WatchSessions(PartnerHub partners, TimeProvider time, ISessionChannels? channels = null)
    {
        _channels = channels;
        _partners = partners;
        _time = time;
    }

    /// <summary>Raised (outside the lock) when the session's people should hear something at once.</summary>
    public event Action<SessionAnnouncement>? Announced;

    /// <summary>Whether any session is live (the clock only needs checking then).</summary>
    public bool AnyLive
    {
        get
        {
            lock (_lock)
            {
                return _sessions.Values.Any(s => s.Ended is null);
            }
        }
    }

    /// <summary>
    /// Starts a session of <paramref name="run"/>'s group on <paramref name="itemId"/> (a part
    /// of its titles), the caller in it; the group's live session if it has one already (the
    /// caller joins that instead). The rest of the group is told at once.
    /// </summary>
    public SessionJoinView Start(Guid user, GroupRef run, Guid itemId, long startMs = 0, int gatherMinutes = 0)
    {
        // Longer than the minute when asked (started from a phone's remote: the starter says when), never past MaxGather.
        var gatherFor = gatherMinutes <= 0 ? Gather : TimeSpan.FromMinutes(Math.Min(gatherMinutes, MaxGather.TotalMinutes));
        var group = _partners.SessionGroup(user, run, itemId);
        var groupId = group.Id;
        Guid id;
        lock (_lock)
        {
            if (LiveOf(groupId, group.Run) is { } live)
            {
                id = live.Id;
            }
            else
            {
                var now = _time.GetUtcNow();
                var s = new Session
                {
                    Id = Guid.NewGuid(), GroupId = groupId, Run = group.Run, ItemId = itemId, StartedBy = user, Created = now, GatherFrom = now,
                    StartMs = Math.Max(0, startMs), AnchorMs = Math.Max(0, startMs), AnchorAt = now, GatherFor = gatherFor,
                };
                _sessions[s.Id] = s;
                id = s.Id;
                Prune(now);
                s.Members[user] = new Member { UserId = user, JoinedAt = now, ReportedAt = now, PositionMs = s.StartMs, Together = true };
                // What it plays to the end counts for the group (the recorder asks by this id).
                _partners.SessionFor(user, group.Run, s.Id.ToString());
                Tell(new SessionAnnouncement(s.Id, groupId, EventStarted, user, s.StartMs, true));
                if (group.Members.Count <= 1)
                {
                    SetStart(s, now, null);
                }

                return JoinView(s, user, now);
            }
        }

        return Join(user, id, false);
    }

    /// <summary>
    /// Group <paramref name="groupId"/> tunes in to a channel together: at the point the program on
    /// now has got to (the caller's player starts at once, the others join there), or, between
    /// programs, at the next one's beginning once the group has gathered. The group's live session,
    /// if it has one already, is joined instead.
    /// </summary>
    public SessionJoinView StartChannel(Guid user, Guid groupId, Guid channelId)
    {
        if (_channels is null)
        {
            throw NoSuchChannel();
        }

        // Outside the lock: they read the groups and the library.
        _ = _partners.SessionMembers(user, groupId);
        var channel = _channels.Tune(channelId, user);
        var tuned = _time.GetUtcNow();
        var programs = channel.Programs.Count > 1 && channel.Programs[0].End - tuned < NearlyOver ? channel.Programs.Skip(1).ToList() : channel.Programs.ToList();
        SessionPick? plays = null;
        while (programs.Count > 0 && (plays = _channels.Choose(channelId, groupId, programs[0], new[] { user })) is null)
        {
            programs.RemoveAt(0);
        }

        Guid id;
        lock (_lock)
        {
            if (LiveOf(groupId, null) is { } live)
            {
                id = live.Id;
            }
            else
            {
                var now = _time.GetUtcNow();
                if (plays is null)
                {
                    throw new PartnerException(PartnerError.Invalid, Said.It("partner_channel_nothing_on", "Nothing on this channel is available to you right now."));
                }

                var first = As(programs[0], plays, plays.Fresh ? now : programs[0].Start);
                programs[0] = first;
                channel = channel with { Programs = programs };
                var at = (long)Math.Max(0, (now - first.Start).TotalMilliseconds);
                var s = new Session
                {
                    Id = Guid.NewGuid(), GroupId = groupId, Run = groupId, ItemId = first.ItemId, Channel = channel, StartedBy = user, Created = now, GatherFrom = now,
                    StartMs = at, AnchorMs = at, AnchorAt = now, StartAt = at > 0 ? now : null,
                };
                _sessions[s.Id] = s;
                id = s.Id;
                Prune(now);
                s.Members[user] = new Member { UserId = user, JoinedAt = now, ReportedAt = now, PositionMs = at, Together = at == 0 };
                Tell(new SessionAnnouncement(s.Id, groupId, EventStarted, user, at, true));
                if (s.StartAt is null && Audience(s).Count <= 1)
                {
                    SetStart(s, now, null);
                }

                return new SessionJoinView(View(s, user, now), at, at == 0);
            }
        }

        return Join(user, id, false);
    }

    /// <summary>
    /// The caller's player finished program <paramref name="program"/> of a channel's session. The
    /// first one there moves the group on to the next program everyone in it may watch; it starts
    /// together once those still finishing have come too, or after <see cref="GatherNext"/>. Later
    /// ones join it where it is. With nothing left to play the caller is out of it (<see cref="SessionView.Joined"/>), and the last one out ends it.
    /// </summary>
    /// <remarks>
    /// Of a part of the group's own titles: with something to go on with (<see cref="PartnerHub.ContinueWith"/>)
    /// the caller can choose it (<see cref="SessionView.Choosing"/>), or goes along when someone already has; else they're out of it.
    /// </remarks>
    public SessionJoinView Next(Guid user, Guid sessionId, int program)
    {
        Guid group = default, part = default;
        GroupRef run = default;
        IReadOnlyList<Guid>? here = null;
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (s.Channel is null && s.Members.TryGetValue(user, out var m) && !m.Left)
            {
                m.ReportedAt = now;
                if (s.Ended is not null || program < s.Program)
                {
                    return Arrive(s, m, now);
                }

                m.Finished = s.Program;
                (group, run, part) = (s.GroupId, s.Run, s.ItemId);
                here = Present(s, now).Select(x => x.UserId).OrderBy(id => id == user ? 0 : 1).ToList();
            }
        }

        if (here is null)
        {
            return NextProgram(user, sessionId, program);
        }

        // Outside the lock: it reads the library.
        var options = _partners.SharedSession(group) ? _partners.ContinueWith(group, run, part, here) : Array.Empty<SessionOption>();
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            var m = s.Members[user];
            if (s.Ended is null && s.Program == program && !m.Left)
            {
                if (options.Count == 0)
                {
                    Out(s, new[] { m }, now);
                }
                else
                {
                    s.Options = options;
                    s.ChooseBy = now + Choose;
                    Tell(new SessionAnnouncement(s.Id, s.GroupId, EventChoosing, user, 0, false));
                }

                return new SessionJoinView(View(s, user, now), 0, false);
            }

            return Arrive(s, m, now);
        }
    }

    /// <summary>
    /// The caller chooses what the session goes on with, one of <see cref="SessionView.Choosing"/>'s
    /// titles: everyone in it goes on to its next part, starting together as they come. The first
    /// choice stands; whoever chose after it (still on <paramref name="program"/>) goes along.
    /// </summary>
    public SessionJoinView Continue(Guid user, Guid sessionId, int program, GroupRef run)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (!s.Members.TryGetValue(user, out var m) || m.Left)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_join_group_watch_session_first", "Join the Live Group Session first."));
            }

            if (s.Ended is null && program >= s.Program)
            {
                var chosen = s.Options?.FirstOrDefault(o => o.RunId == run)
                    ?? throw new PartnerException(PartnerError.Invalid, Said.It("partner_session_choice_gone", "That title can no longer be chosen."));
                s.Played.Add(new SessionPart(s.ItemId, s.Run));
                s.Run = chosen.RunId;
                // Those who chose have been waiting on purpose: they're still there.
                foreach (var x in s.Members.Values.Where(x => !x.Left && x.Finished == s.Program))
                {
                    x.ReportedAt = now;
                }

                GoOn(s, s.Program + 1, chosen.PartId, user, now);
            }

            return Arrive(s, m, now);
        }
    }

    private SessionJoinView NextProgram(Guid user, Guid sessionId, int program)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (s.Channel is null || !s.Members.TryGetValue(user, out var m) || m.Left)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_join_group_watch_session_first", "Join the Live Group Session first."));
            }

            m.ReportedAt = now;
            if (program >= 0 && program <= s.Program)
            {
                _channels!.Watched(s.Channel.Id, s.GroupId, s.Channel.Programs[program].ItemId, user);
            }

            if (s.Ended is null && program >= s.Program)
            {
                var here = Present(s, now);
                foreach (var x in here)
                {
                    NearlyThrough(s, x);
                }

                if (NextFor(s, here.Select(x => x.UserId).Union(s.Awaited).ToList()) is not { } next)
                {
                    // The others may still be finishing this one: the last out ends it.
                    m.Left = true;
                    if (s.Members.Values.All(x => x.Left))
                    {
                        End(s, now, null);
                    }

                    return new SessionJoinView(View(s, user, now), 0, false);
                }

                s.Awaited.Clear();
                var programs = s.Channel.Programs.ToList();
                programs[next.Program] = As(programs[next.Program], next.Plays, now);
                s.Channel = s.Channel with { Programs = programs };
                GoOn(s, next.Program, next.Plays.ItemId, user, now);
            }
            else if (s.Ended is null && m.Program < s.Program && Ahead(s, user))
            {
                // Not there when it was chosen, and it's further on than they are: out of it until the next one.
                s.Awaited.Add(user);
                Out(s, new[] { m }, now);
                return new SessionJoinView(View(s, user, now), 0, false);
            }

            return Arrive(s, m, now);
        }
    }

    /// <summary>
    /// The channel's next program with something for all of <paramref name="people"/>. One of them still short of the end of what's on would be
    /// given it again: something else comes first, if there is anything.
    /// </summary>
    private (int Program, SessionPick Plays)? NextFor(Session s, IReadOnlyList<Guid> people)
    {
        (int, SessionPick)? again = null;
        for (var i = s.Program + 1; i < s.Channel!.Programs.Count; i++)
        {
            if (_channels!.Choose(s.Channel.Id, s.GroupId, s.Channel.Programs[i], people) is { } plays)
            {
                if (plays.ItemId != s.ItemId)
                {
                    return (i, plays);
                }

                again ??= (i, plays);
            }
        }

        return again;
    }

    /// <summary>Whether a channel's program is a part of a story further on than <paramref name="user"/> has got to there.</summary>
    private bool Ahead(Session s, Guid user) =>
        _channels!.Choose(s.Channel!.Id, s.GroupId, s.Channel.Programs[s.Program] with { ItemId = s.ItemId }, new[] { user })?.ItemId != s.ItemId;

    /// <summary>A member as good as at the end of a channel's program has watched it, as anywhere else.</summary>
    private void NearlyThrough(Session s, Member m)
    {
        if (s.Channel is { } c && m.Program == s.Program && c.Programs[s.Program] is var on && on.End > on.Start
            && m.PositionMs >= (on.End - on.Start).TotalMilliseconds * Raven.Companion.Playlists.PlaylistRules.WatchedShare)
        {
            _channels?.Watched(c.Id, s.GroupId, s.ItemId, m.UserId);
        }
    }

    private static SessionProgram As(SessionProgram program, SessionPick plays, DateTimeOffset start) => program with
    {
        ItemId = plays.ItemId, Title = plays.Title, Start = start,
        End = start + (plays.RuntimeMs > 0 ? TimeSpan.FromMilliseconds(plays.RuntimeMs) : program.End - program.Start),
    };

    /// <summary>The session goes on to <paramref name="itemId"/>, gathering those still finishing the last.</summary>
    private void GoOn(Session s, int program, Guid itemId, Guid by, DateTimeOffset now)
    {
        s.Program = program;
        s.ItemId = itemId;
        s.StartAt = null;
        s.StartMs = 0;
        s.AnchorAt = now;
        s.AnchorMs = 0;
        s.Paused = false;
        s.GatherFrom = now;
        s.GatherFor = GatherNext;
        (s.Options, s.ChooseBy) = (null, null);
        Tell(new SessionAnnouncement(s.Id, s.GroupId, EventNext, by, 0, false));
    }

    /// <summary>A member's player comes to what the session is on now; once everyone there has, it starts.</summary>
    private SessionJoinView Arrive(Session s, Member m, DateTimeOffset now)
    {
        var together = s.StartAt is null || now < s.StartAt;
        var position = together ? s.StartMs : Position(s, now);
        m.Program = s.Program;
        m.PositionMs = position;
        m.Paused = false;
        m.Together = together;
        if (s.Ended is null && s.StartAt is null && Present(s, now).All(x => x.Program == s.Program))
        {
            SetStart(s, now, null);
        }

        return new SessionJoinView(View(s, m.UserId, now), position, together);
    }

    /// <summary>Nothing more for these members: they're out of it, and it ends with the last one.</summary>
    private void Out(Session s, IReadOnlyCollection<Member> members, DateTimeOffset now)
    {
        foreach (var m in members)
        {
            m.Left = true;
            if (s.Members.Values.Any(x => !x.Left))
            {
                Tell(new SessionAnnouncement(s.Id, s.GroupId, EventLeft, m.UserId, m.PositionMs, false));
            }
        }

        if (s.Members.Values.All(x => x.Left))
        {
            End(s, now, null);
        }
    }

    /// <summary>
    /// Joins a session of one of the caller's groups: while it gathers (or before its start
    /// moment) to start together; later at where the group is now, or from its start when
    /// <paramref name="fromStart"/>. Once everyone in the group is in, the start moment is set.
    /// </summary>
    public SessionJoinView Join(Guid user, Guid sessionId, bool fromStart)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (s.Ended is not null)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_group_watch_session_ended", "That Live Group Session has ended."));
            }

            if (s.Channel is not null && _channels?.CanSee(s.ItemId, user) != true)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_channel_program_unavailable", "The program on now is not available to you. Join again when the next one starts."));
            }

            if (s.Channel is not null && !In(s, user) && Ahead(s, user))
            {
                s.Awaited.Add(user);
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_channel_program_ahead", "The program on now is further on than you have reached on this channel with the group. Join again when the next one starts: it will suit everyone."));
            }

            var together = s.StartAt is null || now < s.StartAt;
            // A channel is watched live: always where the group is.
            var position = together ? s.StartMs : fromStart && s.Channel is null ? 0 : Position(s, now);
            var already = s.Members.TryGetValue(user, out var m) && !m.Left;
            s.Members[user] = new Member { UserId = user, JoinedAt = already ? m!.JoinedAt : now, ReportedAt = now, PositionMs = position, Together = together, Program = s.Program };
            if (!already)
            {
                Tell(new SessionAnnouncement(s.Id, s.GroupId, EventJoined, user, position, false));
            }

            if (s.StartAt is null && (s.Program > 0 ? Present(s, now).All(x => x.Program == s.Program) : Audience(s).All(g => In(s, g))))
            {
                SetStart(s, now, null);
            }

            return new SessionJoinView(View(s, user, now), position, together);
        }
    }

    /// <summary>The starter's "Start now": the start moment is set without waiting for the others.</summary>
    public SessionView StartNow(Guid user, Guid sessionId)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (s.StartAt is null && s.Ended is null)
            {
                if (!In(s, user))
                {
                    throw new PartnerException(PartnerError.Invalid, Said.It("partner_join_group_watch_session_first", "Join the Live Group Session first."));
                }

                SetStart(s, now, user);
            }

            return View(s, user, now);
        }
    }

    /// <summary>
    /// Where the caller is (every ten seconds while in a session, and at once on a pause, a play
    /// after one, or a jump: <paramref name="happened"/>). The leader's reports move the group's
    /// clock; events are told to the others, who are offered the same (never made to).
    /// </summary>
    /// <remarks><paramref name="program"/>: which of a channel's programs the caller's player is on (null: the session's); still finishing an earlier one, it only says they're there.</remarks>
    public SessionView Report(Guid user, Guid sessionId, long positionMs, bool paused, string? happened, int? program = null)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (s.Ended is null && s.Members.TryGetValue(user, out var late) && !late.Left && program is { } on && on != s.Program)
            {
                late.ReportedAt = now;
            }
            else if (s.Ended is null && s.Members.TryGetValue(user, out var m) && !m.Left)
            {
                m.PositionMs = Math.Max(0, positionMs);
                m.Paused = paused;
                m.ReportedAt = now;
                if (s.StartAt is { } at && now >= at && Leader(s) == user)
                {
                    s.AnchorAt = now;
                    s.AnchorMs = m.PositionMs;
                    s.Paused = paused;
                }

                if (happened is EventPause or EventPlay or EventSeek)
                {
                    Tell(new SessionAnnouncement(s.Id, s.GroupId, happened, user, m.PositionMs, false));
                }
            }

            return View(s, user, now);
        }
    }

    /// <summary>The caller leaves; the last one out ends it.</summary>
    public void Leave(Guid user, Guid sessionId)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (s.Ended is not null || !s.Members.TryGetValue(user, out var m) || m.Left)
            {
                return;
            }

            NearlyThrough(s, m);
            m.Left = true;
            Tell(new SessionAnnouncement(s.Id, s.GroupId, EventLeft, user, m.PositionMs, false));
            if (s.Members.Values.All(x => x.Left))
            {
                End(s, now, user);
            }
        }
    }

    /// <summary>The starter ends it for everyone (the others may carry on watching on their own).</summary>
    public void EndSession(Guid user, Guid sessionId)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            var s = Visible(user, sessionId, now);
            if (s.Ended is not null)
            {
                return;
            }

            if (s.StartedBy != user && In(s, s.StartedBy))
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_only_person_who_started_end", "Only the person who started it can end it for everyone. Leave it instead."));
            }

            End(s, now, user);
        }
    }

    /// <summary>A session as the caller (a member of its group) sees it.</summary>
    public SessionView Get(Guid user, Guid sessionId)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            return View(Visible(user, sessionId, now), user, now);
        }
    }

    /// <summary>The live sessions of the caller's groups (to join from a card, or after missing the news).</summary>
    public IReadOnlyList<SessionView> Mine(Guid user)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            Due(now);
            return _sessions.Values.Where(s => s.Ended is null && Audience(s).Contains(user))
                .Select(s => View(s, user, now)).ToList();
        }
    }

    /// <summary>
    /// Whoever was in a session on <paramref name="itemId"/> with <paramref name="user"/> (live,
    /// or ended lately): the session and which of its group's titles it was in, for counting what they played to the end. Not a
    /// channel's: what happens to be on is no progress of the group's.
    /// </summary>
    public (Guid Id, GroupRef Run)? SessionOn(Guid user, Guid itemId)
    {
        lock (_lock)
        {
            var now = _time.GetUtcNow();
            return _sessions.Values
                .Where(s => s.Channel is null && RunOf(s, itemId) is not null && s.Members.ContainsKey(user) && (s.Ended is null || now - s.Ended < KeepEnded))
                .OrderBy(s => s.Ended is null ? 0 : 1).ThenByDescending(s => s.Created)
                .Select(s => ((Guid, GroupRef)?)(s.Id, RunOf(s, itemId)!.Value)).FirstOrDefault();
        }
    }

    /// <summary>Which title a session plays (or played) <paramref name="itemId"/> in: what's on, once it's under way, before what it played earlier.</summary>
    private static GroupRef? RunOf(Session s, Guid itemId)
    {
        var earlier = s.Played.LastOrDefault(p => p.ItemId == itemId)?.Run;
        return s.ItemId == itemId && (s.StartAt is not null || earlier is null) ? s.Run : earlier;
    }

    /// <summary>Who is in a live session now (user ids), when <paramref name="caller"/> is; null when they aren't or there's no such session.</summary>
    public IReadOnlyList<Guid>? Participants(Guid sessionId, Guid caller)
    {
        lock (_lock)
        {
            if (!_sessions.TryGetValue(sessionId, out var s) || s.Ended is not null || !In(s, caller))
            {
                return null;
            }

            return s.Members.Values.Where(m => !m.Left).Select(m => m.UserId).ToList();
        }
    }

    /// <summary>Who is in a session now (user ids; empty for none).</summary>
    public IReadOnlyList<Guid> PeopleIn(Guid sessionId)
    {
        lock (_lock)
        {
            return _sessions.TryGetValue(sessionId, out var s) ? s.Members.Values.Where(m => !m.Left).Select(m => m.UserId).ToList() : new List<Guid>();
        }
    }

    /// <summary>Whether <paramref name="sessionId"/> is a Live Group Session (live or ended lately).</summary>
    public bool Knows(Guid sessionId)
    {
        lock (_lock)
        {
            return _sessions.ContainsKey(sessionId);
        }
    }

    /// <summary>What a session plays.</summary>
    public Guid? PlayingIn(Guid sessionId)
    {
        lock (_lock)
        {
            return _sessions.TryGetValue(sessionId, out var s) && s.Ended is null ? s.ItemId : null;
        }
    }

    /// <summary>What the clock brings (called every couple of seconds while any is live): gatherings that are up start, idle sessions end.</summary>
    public void Due()
    {
        lock (_lock)
        {
            Due(_time.GetUtcNow());
        }
    }

    /// <summary>The sessions, for the next logic.</summary>
    public IReadOnlyList<WatchSessionState> ExportState()
    {
        lock (_lock)
        {
            return _sessions.Values.Select(s => new WatchSessionState(
                s.Id, s.GroupId, s.ItemId, s.StartedBy, s.Created, s.StartAt, s.StartMs, s.AnchorAt, s.AnchorMs, s.Paused, s.Ended,
                s.Members.Values.Select(m => new SessionMemberState(m.UserId, m.JoinedAt, m.PositionMs, m.Paused, m.ReportedAt, m.Left, m.Together, m.Program, m.Finished)).ToList(),
                s.GatherFor, s.Channel, s.Program, s.GatherFrom, s.Run, s.Played.ToList(), s.Options, s.ChooseBy, s.Awaited.ToList())).ToList();
        }
    }

    /// <summary>Takes the previous logic's sessions.</summary>
    public void ImportState(IEnumerable<WatchSessionState> sessions)
    {
        lock (_lock)
        {
            foreach (var x in sessions)
            {
                var s = new Session
                {
                    Id = x.Id, GroupId = x.GroupId, Run = x.Run ?? x.GroupId, ItemId = x.ItemId, StartedBy = x.StartedBy, Created = x.Created, StartAt = x.StartAt,
                    StartMs = x.StartMs, AnchorAt = x.AnchorAt, AnchorMs = x.AnchorMs, Paused = x.Paused, Ended = x.Ended,
                    GatherFor = x.GatherFor ?? Gather, Channel = x.Channel, Program = x.Program, GatherFrom = x.GatherFrom ?? x.Created,
                    Options = x.Options, ChooseBy = x.ChooseBy,
                };
                s.Awaited.UnionWith(x.Awaited ?? Array.Empty<Guid>());
                s.Played.AddRange(x.Played ?? Array.Empty<SessionPart>());
                foreach (var m in x.Members)
                {
                    s.Members[m.UserId] = new Member { UserId = m.UserId, JoinedAt = m.JoinedAt, PositionMs = m.PositionMs, Paused = m.Paused, ReportedAt = m.ReportedAt, Left = m.Left, Together = m.Together, Program = m.Program, Finished = m.Finished };
                }

                _sessions[s.Id] = s;
            }
        }
    }

    /// <summary>The group position: the start position until the start moment, then the anchor moved on by the time since (unless paused).</summary>
    public static long PositionAt(DateTimeOffset? startAt, long startMs, DateTimeOffset anchorAt, long anchorMs, bool paused, DateTimeOffset now)
    {
        if (startAt is not { } at || now < at)
        {
            return startMs;
        }

        var from = anchorAt < at ? at : anchorAt;
        return paused ? anchorMs : anchorMs + (long)(now - from).TotalMilliseconds;
    }

    private static long Position(Session s, DateTimeOffset now) => PositionAt(s.StartAt, s.StartMs, s.AnchorAt, s.AnchorMs, s.Paused, now);

    private static bool In(Session s, Guid user) => s.Members.TryGetValue(user, out var m) && !m.Left;

    /// <summary>Who sets the pace: the starter while they're in it, else whoever joined first (on a channel, of those who have reached its program).</summary>
    private static Guid? Leader(Session s) =>
        In(s, s.StartedBy) && s.Members[s.StartedBy].Program == s.Program ? s.StartedBy : s.Members.Values.Where(m => !m.Left && m.Program == s.Program).OrderBy(m => m.JoinedAt).Select(m => (Guid?)m.UserId).FirstOrDefault();

    /// <summary>Who may see and join it: its group, for a channel only those it's granted to.</summary>
    private IReadOnlyList<Guid> Audience(Session s)
    {
        var members = _partners.MembersOf(s.GroupId);
        return s.Channel is { } c ? members.Where(m => _channels?.CanWatch(c.Id, m) == true).ToList() : members.ToList();
    }

    /// <summary>Those in it whose players are still there.</summary>
    private static List<Member> Present(Session s, DateTimeOffset now) => s.Members.Values.Where(m => !m.Left && now - m.ReportedAt < Quiet).ToList();

    private static PartnerException NoSuchChannel() => new(PartnerError.NotFound, Said.It("channel_no_such_channel", "No such channel."));

    /// <summary>The group's live session; where each of its titles has its own, that of <paramref name="run"/>'s title (null: a channel's).</summary>
    private Session? LiveOf(Guid groupId, GroupRef? run)
    {
        var apart = _partners.SeparateSessions(groupId);
        return _sessions.Values.FirstOrDefault(s => s.GroupId == groupId && s.Ended is null
            && (!apart || (run is { } r ? s.Channel is null && s.Run.Title == r.Title : s.Channel is not null)));
    }

    /// <summary>A session of one of the caller's groups (others: no such session, so nobody learns it exists).</summary>
    private Session Visible(Guid user, Guid sessionId, DateTimeOffset now)
    {
        Due(now);
        if (!_sessions.TryGetValue(sessionId, out var s) || !(Audience(s).Contains(user) || s.Members.ContainsKey(user)))
        {
            throw new PartnerException(PartnerError.NotFound, Said.It("partner_no_such_group_watch_session", "No such Live Group Session."));
        }

        return s;
    }

    private void SetStart(Session s, DateTimeOffset now, Guid? by)
    {
        s.StartAt = now + Countdown;
        s.AnchorAt = s.StartAt.Value;
        s.AnchorMs = s.StartMs;
        Tell(new SessionAnnouncement(s.Id, s.GroupId, EventCountdown, by, s.StartMs, false));
    }

    private void End(Session s, DateTimeOffset now, Guid? by)
    {
        s.Ended = now;
        Tell(new SessionAnnouncement(s.Id, s.GroupId, EventEnded, by, Position(s, now), true));
    }

    private void Due(DateTimeOffset now)
    {
        foreach (var s in _sessions.Values.Where(s => s.Ended is null).ToList())
        {
            var members = _partners.MembersOf(s.GroupId);
            if (members.Count == 0 || !s.Members.Values.Any(m => !m.Left && members.Contains(m.UserId)))
            {
                End(s, now, null);
            }
            else if (s.Members.Values.Where(m => !m.Left).Select(m => m.ReportedAt).DefaultIfEmpty(s.Created).Max() < now - Idle)
            {
                End(s, now, null);
            }
            else if (s.ChooseBy is { } by && now >= by)
            {
                // Nobody chose: over for those who have finished; whoever is still watching gets to choose in their turn.
                (s.Options, s.ChooseBy) = (null, null);
                Out(s, s.Members.Values.Where(m => !m.Left && m.Finished == s.Program).ToList(), now);
            }
            else if (s.StartAt is null && now - s.GatherFrom >= s.GatherFor)
            {
                SetStart(s, now, null);
            }
        }

        Prune(now);
    }

    private void Prune(DateTimeOffset now)
    {
        foreach (var old in _sessions.Values.Where(s => s.Ended is { } e && now - e > KeepEnded).Select(s => s.Id).ToList())
        {
            _sessions.Remove(old);
        }
    }

    private SessionJoinView JoinView(Session s, Guid user, DateTimeOffset now) => new(View(s, user, now), s.StartMs, true);

    private SessionView View(Session s, Guid user, DateTimeOffset now)
    {
        var leader = Leader(s);
        var started = s.StartAt is { } at && now >= at;
        var members = s.Members.Values.Where(m => !m.Left).OrderBy(m => m.JoinedAt)
            .Select(m => new SessionMemberView(
                m.UserId, _partners.NameOf(m.UserId) ?? "Former account", m.UserId == user,
                started && !m.Paused ? m.PositionMs + Math.Max(0, (long)(now - (m.ReportedAt < s.StartAt!.Value ? s.StartAt.Value : m.ReportedAt)).TotalMilliseconds) : m.PositionMs,
                m.Paused, m.UserId == leader, m.Together))
            .ToList();
        var state = s.Ended is not null ? Ended : s.StartAt is null ? Waiting : now < s.StartAt ? Starting : Playing;
        var title = s.Channel?.Name ?? _partners.Names(user, s.Run)?.Title ?? string.Empty;
        var part = s.Channel is { } c ? c.Programs[s.Program].Title : _partners.PartLabel(s.ItemId);
        return new SessionView(
            s.Id, s.GroupId, s.ItemId, part, title, _partners.NameOf(s.StartedBy) ?? "Former account", s.StartedBy == user, state,
            s.StartAt, s.StartMs, Position(s, now), s.Paused, s.GatherFrom + s.GatherFor, members, In(s, user), now, s.Channel?.Id, s.Program)
        {
            RunId = s.Run,
            Continues = s.Channel is null && _partners.SharedSession(s.GroupId),
            Choosing = s is { Options: { } options, ChooseBy: { } by } ? new SessionChoosing(by, options) : null,
        };
    }

    private void Tell(SessionAnnouncement a)
    {
        // Raised after the change; listeners hand it to another thread (they never call back in under the lock).
        try
        {
            Announced?.Invoke(a);
        }
        catch (Exception)
        {
            // Telling people is never in the way of the change.
        }
    }

    private sealed class Session
    {
        public Guid Id { get; init; }

        public Guid GroupId { get; init; }

        public GroupRef Run { get; set; }

        public List<SessionPart> Played { get; } = new();

        public IReadOnlyList<SessionOption>? Options { get; set; }

        public DateTimeOffset? ChooseBy { get; set; }

        public Guid ItemId { get; set; }

        public SessionChannel? Channel { get; set; }

        public HashSet<Guid> Awaited { get; } = new();

        public int Program { get; set; }

        public DateTimeOffset GatherFrom { get; set; }

        public Guid StartedBy { get; init; }

        public DateTimeOffset Created { get; init; }

        public DateTimeOffset? StartAt { get; set; }

        public long StartMs { get; set; }

        public TimeSpan GatherFor { get; set; } = Gather;

        public DateTimeOffset AnchorAt { get; set; }

        public long AnchorMs { get; set; }

        public bool Paused { get; set; }

        public DateTimeOffset? Ended { get; set; }

        public Dictionary<Guid, Member> Members { get; } = new();
    }

    private sealed class Member
    {
        public Guid UserId { get; init; }

        public DateTimeOffset JoinedAt { get; init; }

        public long PositionMs { get; set; }

        public bool Paused { get; set; }

        public DateTimeOffset ReportedAt { get; set; }

        public bool Left { get; set; }

        public bool Together { get; set; }

        public int Program { get; set; }

        /// <summary>Gets or sets the last part they watched to its end (-1: none).</summary>
        public int Finished { get; set; } = -1;
    }
}
