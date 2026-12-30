namespace Raven.Companion.Partners;

/// <summary>
/// A watch group's recurring watch party: one or more weekdays (0 = Sunday … 6 = Saturday) at a
/// time of day, in the group's schedule's time zone (the server's own unless set). It's stored
/// with the schedule, so it's set by the inviter of a new group and changed afterwards by a
/// majority, exactly like the rest of the schedule.
/// </summary>
public class PartyTime
{
    /// <summary>One session for all the group's titles: the one it watched most lately, unless a member chooses another for that session.</summary>
    public const string OneSession = "one";

    /// <summary>One session for all the group's titles, taking them in turn (<see cref="WatchGroup.LastTurn"/>).</summary>
    public const string InTurn = "turns";

    /// <summary>A session of its own for each title, at its own time (<see cref="Each"/>).</summary>
    public const string EachTitle = "each";

    /// <summary>Gets or sets how the sessions share out a group's titles: <see cref="OneSession"/>, <see cref="InTurn"/> or <see cref="EachTitle"/>.</summary>
    public string Titles { get; set; } = OneSession;

    /// <summary>Gets or sets each title's own time, for <see cref="EachTitle"/> (a title without one has no session).</summary>
    public List<PartyTitleTime> Each { get; set; } = new();

    /// <summary>Whether each title has a session of its own.</summary>
    public bool Separate => Titles == EachTitle;

    /// <summary>Gets or sets the weekdays (0 = Sunday … 6 = Saturday).</summary>
    public List<int> Days { get; set; } = new();

    /// <summary>Gets or sets a value indicating whether it's on the days the group's pace opens new parts (<see cref="ScheduleRules.OpensOn"/>), whatever they are, in place of <see cref="Days"/>.</summary>
    public bool WithReleases { get; set; }

    /// <summary>Gets or sets the hour (0–23).</summary>
    public int Hour { get; set; } = 20;

    /// <summary>Gets or sets the minute.</summary>
    public int Minute { get; set; }

    /// <summary>When the session of <paramref name="title"/> is (null: it has none); the group's own time unless each title has its own.</summary>
    public PartyTime? For(Guid title) =>
        !Separate ? this : Each.FirstOrDefault(e => e.TitleId == title) is { } e ? new PartyTime { Days = e.Days.ToList(), Hour = e.Hour, Minute = e.Minute, WithReleases = e.WithReleases } : null;

    /// <summary>A copy.</summary>
    public PartyTime Copy() => new() { Days = Days.ToList(), Hour = Hour, Minute = Minute, WithReleases = WithReleases, Titles = Titles, Each = Each.Select(e => e with { Days = e.Days.ToList() }).ToList() };
}

/// <summary>When one of a group's titles has its own session.</summary>
/// <param name="TitleId">The title.</param>
/// <param name="Name">Its name, for whoever is asked to agree to it.</param>
/// <param name="Days">The weekdays (0 = Sunday … 6 = Saturday).</param>
/// <param name="Hour">The hour (0–23).</param>
/// <param name="Minute">The minute.</param>
/// <param name="WithReleases">Whether it's on the days new parts open, in place of <paramref name="Days"/>.</param>
public record PartyTitleTime(Guid TitleId, string Name, List<int> Days, int Hour = 20, int Minute = 0, bool WithReleases = false);

/// <summary>
/// One occurrence of a group's watch party that something happened to: pushed back, asked to be
/// postponed or skipped, people who can't make it, who started it. Identified by the group and
/// the time it was set for (<see cref="At"/>); an occurrence nobody touched has none.
/// </summary>
public class PartyNight
{
    /// <summary>Gets or sets the group.</summary>
    public Guid GroupId { get; set; }

    /// <summary>Gets or sets the title whose own session it is (empty: the group's one session for all its titles).</summary>
    public Guid TitleId { get; set; }

    /// <summary>
    /// Gets or sets the title it plays, once a member chose one (<see cref="ChosenBy"/>) or it
    /// started (null: by the group's schedule and record). It holds for this session only.
    /// </summary>
    public Guid? PlaysId { get; set; }

    /// <summary>Gets or sets a value indicating whether <see cref="PlaysId"/> is played on its broadcast schedule.</summary>
    public bool PlaysBroadcast { get; set; }

    /// <summary>Gets or sets the part of <see cref="PlaysId"/> a member chose (null: that title's next part).</summary>
    public Guid? PartId { get; set; }

    /// <summary>Gets or sets the member who chose <see cref="PlaysId"/>.</summary>
    public Guid? ChosenBy { get; set; }

    /// <summary>Gets or sets when it was set for by the party time (before any postponing).</summary>
    public DateTimeOffset At { get; set; }

    /// <summary>Gets or sets how many minutes later it starts now (+15s and passed postponements).</summary>
    public int Minutes { get; set; }

    /// <summary>Gets or sets the members who used their one +15 tonight.</summary>
    public List<Guid> Pushed { get; set; } = new();

    /// <summary>Gets or sets every postponement that took effect, in order (for "Suzy pushed it back 15 min").</summary>
    public List<PartyDelay> Pushes { get; set; } = new();

    /// <summary>Gets or sets a postponement (+30, +60) or "Not tonight" waiting for the group's votes.</summary>
    public PartyRequest? Request { get; set; }

    /// <summary>Gets or sets the members who can't make it tonight (the others are asked at start time whether to start without them).</summary>
    public List<Guid> CantMake { get; set; } = new();

    /// <summary>Gets or sets a value indicating whether the group agreed to skip tonight's party (the title's schedule carries on).</summary>
    public bool Skipped { get; set; }

    /// <summary>Gets or sets who joined first and so started the watch party.</summary>
    public Guid? StartedBy { get; set; }

    /// <summary>Gets or sets the watch party's live (SyncPlay) group, once its starter says.</summary>
    public string? SessionId { get; set; }

    /// <summary>Gets or sets the start time the members were last reminded of (a postponement reminds again).</summary>
    public DateTimeOffset? Reminded { get; set; }

    /// <summary>Gets or sets a value indicating whether the others were asked at start time to start without whoever can't make it.</summary>
    public bool AskedWithout { get; set; }

    /// <summary>Gets or sets a value indicating whether the members were told at start time that it can start.</summary>
    public bool AskedStart { get; set; }
}

/// <summary>A postponement that took effect.</summary>
public class PartyDelay
{
    /// <summary>Gets or sets who asked for it.</summary>
    public Guid By { get; set; }

    /// <summary>Gets or sets how many minutes.</summary>
    public int Minutes { get; set; }
}

/// <summary>A request about tonight's party, waiting for the others' votes.</summary>
public class PartyRequest
{
    /// <summary>Postpone by <see cref="Minutes"/>.</summary>
    public const string Later = "later";

    /// <summary>Skip tonight's party.</summary>
    public const string Skip = "skip";

    /// <summary>Gets or sets its id.</summary>
    public Guid Id { get; set; }

    /// <summary>Gets or sets who asked.</summary>
    public Guid From { get; set; }

    /// <summary>Gets or sets what (<see cref="Later"/> or <see cref="Skip"/>).</summary>
    public string Kind { get; set; } = Later;

    /// <summary>Gets or sets the minutes for <see cref="Later"/>.</summary>
    public int Minutes { get; set; }

    /// <summary>Gets or sets who said yes (the asker included).</summary>
    public List<Guid> Yes { get; set; } = new();

    /// <summary>Gets or sets who said no.</summary>
    public List<Guid> No { get; set; } = new();
}

/// <summary>A postponement as members see it.</summary>
public record PartyPushView(string Name, int Minutes, bool Mine);

/// <summary>A request about tonight's party as one member sees it ([Voted]: they answered; [Mine]: they asked).</summary>
public record PartyRequestView(Guid Id, string FromName, string Kind, int Minutes, IReadOnlyList<string> Yes, IReadOnlyList<string> No, bool Voted, bool Mine);

/// <summary>
/// A group's next (or current) watch party, as one member sees it: when it was set for
/// (<paramref name="At"/>) and when it starts now (<paramref name="StartsAt"/>), what plays
/// (<paramref name="PartId"/>, "S1:E4" or a film's name), what happened to it, and when the one
/// after it is (<paramref name="NextAt"/>, so a phone can set its reminder for that one too).
/// <paramref name="OffsetMinutes"/> is the schedule's time zone's offset now, for the apps' own
/// arithmetic between loads.
/// </summary>
public record PartyView(
    GroupRef GroupId, DateTimeOffset At, DateTimeOffset StartsAt, Guid? PartId, string? PartLabel,
    IReadOnlyList<PartyPushView> Pushes, bool CanPushBack, PartyRequestView? Request, IReadOnlyList<string> CantMake, bool ICantMake,
    bool Skipped, bool Started, string? StartedBy, string? SessionId, DateTimeOffset NextAt, int OffsetMinutes)
{
    /// <summary>Gets which of the group's titles <see cref="PartId"/> is from (what it counts in).</summary>
    public GroupRef? RunId { get; init; }

    /// <summary>Gets the name of the title <see cref="PartId"/> is from, where one session is for several titles.</summary>
    public string? PlaysTitle { get; init; }

    /// <summary>Gets who chose that title for this session (null: nobody did).</summary>
    public string? ChosenBy { get; init; }

    /// <summary>Gets a value indicating whether the caller chose it.</summary>
    public bool ChosenByMe { get; init; }

    /// <summary>Gets a value indicating whether the caller has watched <see cref="PartId"/> with the group already.</summary>
    public bool Seen { get; init; }

    /// <summary>Gets the other members who haven't watched <see cref="PartId"/> with the group.</summary>
    public IReadOnlyList<string> NotSeenBy { get; init; } = Array.Empty<string>();
}

/// <summary>Something a member can have the group's next session play (<see cref="PartnerHub.PartyChoices"/>).</summary>
/// <param name="RunId">The title as the group's progress names it.</param>
/// <param name="TitleId">The title.</param>
/// <param name="Title">Its name.</param>
/// <param name="PartId">The part.</param>
/// <param name="PartLabel">"S1:E4", or a film's name.</param>
/// <param name="Seen">Whether everyone in the group has watched it.</param>
/// <param name="Plays">Whether it's what the session plays as things stand.</param>
public record PartyOption(GroupRef RunId, Guid TitleId, string Title, Guid PartId, string? PartLabel, bool Seen, bool Plays);

/// <summary>What joining tonight's party means for the caller: start it (they're first), or join the one already started.</summary>
public record PartyJoin(bool Start, string? SessionId, Guid? PartId, GroupRef? RunId = null);

/// <summary>Something about a group's party to tell its members' open apps at once.</summary>
/// <param name="GroupId">The group.</param>
/// <param name="Kind">See <see cref="PartyRules"/>'s announcement kinds.</param>
/// <param name="By">Who did it (null: the clock).</param>
/// <param name="Minutes">For a postponement.</param>
/// <param name="TitleId">The title whose own session it is (empty: the group's one session).</param>
public record PartyAnnouncement(Guid GroupId, string Kind, Guid? By = null, int Minutes = 0, Guid TitleId = default)
{
    /// <summary>Gets which session it's about.</summary>
    public GroupRef Session => new(GroupId, TitleId);
}

/// <summary>A watch party's arithmetic: when it falls, which one is tonight's, and the votes.</summary>
public static class PartyRules
{
    /// <summary>Announced 15 minutes before it starts.</summary>
    public const string Reminder = "reminder";

    /// <summary>Someone pushed it back by 15 minutes, or a postponement passed.</summary>
    public const string Pushed = "pushed";

    /// <summary>Someone asked to postpone it or skip it: the others are asked to agree.</summary>
    public const string Asked = "asked";

    /// <summary>Tonight's party is off.</summary>
    public const string Skipped = "skipped";

    /// <summary>At start time with nobody having started it: start it now?</summary>
    public const string Begin = "start";

    /// <summary>At start time with someone who can't make it: start without them?</summary>
    public const string Without = "without";

    /// <summary>Something else changed (a vote, a lapse, someone can't make it, it started).</summary>
    public const string Changed = "changed";

    /// <summary>How long before the start the reminder goes out.</summary>
    public static readonly TimeSpan Lead = TimeSpan.FromMinutes(15);

    /// <summary>How long after it starts it's still tonight's party (late joiners).</summary>
    public static readonly TimeSpan Grace = TimeSpan.FromHours(3);

    /// <summary>The longer postponements, which need the group's agreement (+15 applies at once).</summary>
    public static readonly int[] Asks = { 30, 60 };

    /// <summary>
    /// A party time as sent, made sensible for a group with <paramref name="titles"/> (null when it
    /// names no day). Sharing titles out needs more than one of them, and following the releases a
    /// pace that has some (<paramref name="paced"/>).
    /// </summary>
    public static PartyTime? Valid(PartyTime? p, IReadOnlyCollection<GroupTitle> titles, bool paced)
    {
        if (p is null)
        {
            return null;
        }

        var several = titles.Select(t => t.Id).Distinct().Count() > 1;
        if (p.Separate)
        {
            var each = (p.Each ?? new()).Where(e => titles.Any(t => t.Id == e.TitleId)).DistinctBy(e => e.TitleId)
                .Select(e => new PartyTitleTime(e.TitleId, titles.First(t => t.Id == e.TitleId).Name, Weekdays(e.Days), Math.Clamp(e.Hour, 0, 23), Math.Clamp(e.Minute, 0, 59), e.WithReleases && paced))
                .Where(e => e.WithReleases || e.Days.Count > 0).ToList();
            return each.Count == 0 ? null
                : several ? new PartyTime { Titles = PartyTime.EachTitle, Each = each, Days = Weekdays(p.Days), Hour = Math.Clamp(p.Hour, 0, 23), Minute = Math.Clamp(p.Minute, 0, 59) }
                : new PartyTime { Days = each[0].Days, Hour = each[0].Hour, Minute = each[0].Minute, WithReleases = each[0].WithReleases };
        }

        var days = Weekdays(p.Days);
        var releases = p.WithReleases && paced;
        return days.Count == 0 && !releases ? null : new PartyTime
        {
            Days = days, WithReleases = releases, Hour = Math.Clamp(p.Hour, 0, 23), Minute = Math.Clamp(p.Minute, 0, 59),
            Titles = several && p.Titles == PartyTime.InTurn ? PartyTime.InTurn : PartyTime.OneSession,
        };
    }

    private static List<int> Weekdays(List<int>? days) => (days ?? new()).Where(d => d is >= 0 and <= 6).Distinct().Order().ToList();

    /// <summary>The first time after [after] the party (<paramref name="title"/>'s own, where each has one) is set for (null without a party time).</summary>
    public static DateTimeOffset? Next(GroupSchedule? s, DateTimeOffset after, Guid title = default)
    {
        if (s?.Party?.For(title) is not { } p || (p.WithReleases ? !s.Paced : p.Days.Count == 0))
        {
            return null;
        }

        var zone = ScheduleRules.Zone(s);
        var local = TimeZoneInfo.ConvertTime(after, zone);
        for (var day = 0; day <= (p.WithReleases ? ScheduleRules.LongestWait : 8); day++)
        {
            var date = local.Date.AddDays(day);
            if (p.WithReleases ? !ScheduleRules.OpensOn(s, date) : !p.Days.Contains((int)date.DayOfWeek))
            {
                continue;
            }

            var wall = date.AddHours(p.Hour).AddMinutes(p.Minute);
            if (zone.IsInvalidTime(wall))
            {
                // A clock change skipped it: an hour on.
                wall = wall.AddHours(1);
            }

            var at = new DateTimeOffset(wall, zone.GetUtcOffset(wall));
            if (at > after)
            {
                return at;
            }
        }

        return null;
    }

    /// <summary>
    /// Tonight's party: the first occurrence (set for [At], starting at [At] plus what [nights]
    /// say it was put back) that hasn't finished starting yet ([now] before its start plus <see cref="Grace"/>).
    /// </summary>
    public static (DateTimeOffset At, PartyNight? Night)? Tonight(GroupSchedule? s, Guid groupId, IReadOnlyList<PartyNight> nights, DateTimeOffset now, Guid title = default)
    {
        // Far enough back for a party pushed back a long way.
        var probe = now - TimeSpan.FromDays(2);
        for (var i = 0; i < 40; i++)
        {
            if (Next(s, probe, title) is not { } at)
            {
                return null;
            }

            var night = nights.FirstOrDefault(n => n.GroupId == groupId && n.TitleId == title && n.At == at);
            if (Start(at, night) + Grace > now)
            {
                return (at, night);
            }

            probe = at;
        }

        return null;
    }

    /// <summary>When it starts now.</summary>
    public static DateTimeOffset Start(DateTimeOffset at, PartyNight? night) => at.AddMinutes(night?.Minutes ?? 0);

    /// <summary>Whether a member may still push it back 15 minutes: once each per night, before it starts, not when it's off or started.</summary>
    public static bool CanPushBack(PartyNight? night, Guid user, DateTimeOffset at, DateTimeOffset now) =>
        now < Start(at, night) && (night is null || (!night.Pushed.Contains(user) && !night.Skipped && night.StartedBy is null));
}
