using System.Text.Json;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Session;
using Microsoft.Extensions.Hosting;

namespace Nitrate.Companion.Partners;

/// <summary>A connected app session, as the party announcements need it.</summary>
public record LiveApp(string SessionId, Guid UserId, string? Client);

/// <summary>A movie night's news to one of its accounts' apps, under <see cref="PartyPush.Header"/> with the kind <see cref="PartyPush.NightKind"/>.</summary>
/// <param name="Kind">Always <see cref="PartyPush.NightKind"/>.</param>
/// <param name="NightId">The night.</param>
/// <param name="Event">asked, changed or ended.</param>
public record NightMessage(string Kind, Guid NightId, string Event);

/// <summary>What one member's apps are sent about a group's party (the text of a "Nitrate.Party" message).</summary>
public record PartyMessage(string Kind, GroupRef GroupId, string SeriesName, IReadOnlyList<string> Others, string? ByName, bool ByMe, int Minutes, PartyView? Party);

/// <summary>
/// What one member's apps are sent about a group's schedule change (also under the header
/// <see cref="PartyPush.Header"/>; the first fields are a <see cref="PartyMessage"/>'s, the member's
/// own party view included, so older apps read it as party news that changes nothing): a change to
/// agree to (<see cref="ScheduleNews.Ask"/>) or how one went (<see cref="ScheduleNews.Done"/>, with
/// <paramref name="Outcome"/> and the schedule as it is now in <paramref name="Current"/>).
/// </summary>
public record ScheduleMessage(
    string Kind, Guid GroupId, string SeriesName, IReadOnlyList<string> Others, string? ByName, bool ByMe, int Minutes, PartyView? Party,
    Guid ChangeId, IReadOnlyList<string> Titles, string? FromName, bool FromMe, GroupSchedule Proposed, GroupSchedule? Current, string? Outcome);

/// <summary>
/// What one member's apps are sent about a Group Watch Session (<see cref="WatchSessions"/>), also
/// under <see cref="PartyPush.Header"/> with the kind <see cref="PartyPush.SessionKind"/>: the first
/// fields are a <see cref="PartyMessage"/>'s, so older apps read it as party news that changes
/// nothing. <paramref name="Event"/> says what happened (started, countdown, joined, left, pause,
/// play, seek, ended), <paramref name="PositionMs"/> where, and <paramref name="Session"/> is the
/// session as that member sees it (with the server's clock).
/// </summary>
public record SessionMessage(
    string Kind, Guid GroupId, string SeriesName, IReadOnlyList<string> Others, string? ByName, bool ByMe, int Minutes, PartyView? Party,
    string Event, long PositionMs, SessionView Session);

/// <summary>
/// What one member's apps are sent about an ask to watch together (<see cref="WatchAsks"/>), also
/// under <see cref="PartyPush.Header"/> with the kind <see cref="PartyPush.AskKind"/>: the first
/// fields are a <see cref="PartyMessage"/>'s, so older apps read it as party news that changes
/// nothing. <paramref name="Event"/> says what happened (asked, taken, declined, cancelled, expired,
/// due), <paramref name="Ask"/> is the ask as that member sees it.
/// </summary>
public record AskMessage(
    string Kind, Guid GroupId, string SeriesName, IReadOnlyList<string> Others, string? ByName, bool ByMe, int Minutes, PartyView? Party,
    string Event, AskView Ask);

/// <summary>
/// Tells the members' open Nitrate apps about their groups' watch parties at once, over Jellyfin's
/// own session connection (a DisplayMessage with the header <see cref="Header"/>, which the apps
/// never show as a message): the reminder 15 minutes before, postponements, requests to agree to,
/// tonight being off, and at start time whether to start without someone. Nothing goes through
/// any outside service; phones with the app closed set their own reminders. Checks the clock
/// every half minute. Schedule changes go the same way (<see cref="ScheduleMessage"/>): asked for,
/// to everyone in the group but the asker; settled (passed, failed or lapsed), to everyone in it.
/// </summary>
public class PartyPush : IHostedService, IDisposable
{
    /// <summary>The message header the apps listen for.</summary>
    public const string Header = "Nitrate.Party";

    /// <summary>
    /// The kind of "you have a new invite into a watch group": nothing else in it (the app reads its
    /// invites as usual and notifies); older apps read it as party news that changes nothing.
    /// </summary>
    public const string RequestKind = "request";

    /// <summary>The kind of a Group Watch Session's news.</summary>
    public const string SessionKind = "session";

    /// <summary>The kind of an ask to watch together's news.</summary>
    public const string AskKind = "ask";

    /// <summary>The kind of a movie night's news: only its id and what happened (the app reads the night).</summary>
    public const string NightKind = "night";

    private static readonly JsonSerializerOptions Json = new() { PropertyNamingPolicy = null };
    private readonly ISessionManager _sessions;
    private readonly PartnerHub _partners;
    private readonly Func<Guid, string?> _names;
    private readonly WatchSessions? _watchSessions;
    private readonly WatchAsks? _asks;
    private readonly Nitrate.Companion.Nights.MovieNights? _nights;
    private readonly Nitrate.Companion.Trusted.TrustedDevices? _trusted;
    private Timer? _timer;
    private Timer? _sessionTimer;

    /// <summary>Initializes a new instance of the <see cref="PartyPush"/> class.</summary>
    public PartyPush(ISessionManager sessions, PartnerHub partners, MediaBrowser.Controller.Library.IUserManager users, WatchSessions? watchSessions = null, WatchAsks? asks = null, Nitrate.Companion.Nights.MovieNights? nights = null, Nitrate.Companion.Trusted.TrustedDevices? trusted = null)
    {
        _trusted = trusted;
        _nights = nights;
        _sessions = sessions;
        _watchSessions = watchSessions;
        _asks = asks;
        _partners = partners;
        _names = id => users.GetUserById(id)?.Username;
    }

    /// <summary>Whether a session is one of Nitrate's apps (TV and iPhone "Nitrate", phones "Nitrate Mobile").</summary>
    public static bool IsNitrate(string? client) => client is not null && (client == "Nitrate" || client.StartsWith("Nitrate ", StringComparison.Ordinal));

    /// <summary>The sessions an announcement for a group with [members] goes to: only those members' Nitrate apps.</summary>
    public static IReadOnlyList<LiveApp> Targets(IReadOnlyCollection<Guid> members, IEnumerable<LiveApp> sessions) =>
        sessions.Where(s => members.Contains(s.UserId) && IsNitrate(s.Client)).ToList();

    /// <summary>The message for [member] about [a] (null when they're no longer in the group, or it has no party).</summary>
    public static PartyMessage? MessageFor(PartyAnnouncement a, Guid member, PartnerHub partners, Func<Guid, string?> names)
    {
        PartyView? party;
        (string Title, IReadOnlyList<string> Others)? group;
        try
        {
            party = partners.Party(member, a.Session);
            group = partners.Names(member, a.Session);
        }
        catch (PartnerException)
        {
            return null;
        }

        if (party is null || group is not { } g)
        {
            return null;
        }

        return new PartyMessage(a.Kind, a.Session, g.Title, g.Others, a.By is { } by ? names(by) : null, a.By == member, a.Minutes, party);
    }

    /// <summary>The sessions a schedule announcement goes to: the group's members' Nitrate apps, but not the asker's for an ask.</summary>
    public static IReadOnlyList<LiveApp> Targets(ScheduleAnnouncement a, IReadOnlyCollection<Guid> members, IEnumerable<LiveApp> sessions) =>
        Targets(members.Where(m => a.Kind != ScheduleNews.Ask || m != a.From).ToList(), sessions);

    /// <summary>The message for [member] about schedule change [a] (null when they're no longer in the group).</summary>
    public static ScheduleMessage? MessageFor(ScheduleAnnouncement a, Guid member, PartnerHub partners, Func<Guid, string?> names)
    {
        PartyView? party;
        (string Title, IReadOnlyList<string> Others)? group;
        IReadOnlyList<string>? titles;
        try
        {
            group = partners.Names(member, a.GroupId);
            titles = partners.TitlesOf(member, a.GroupId);
            party = group is null ? null : partners.Party(member, a.GroupId);
        }
        catch (PartnerException)
        {
            return null;
        }

        if (group is not { } g || titles is null)
        {
            return null;
        }

        var current = a.Kind == ScheduleNews.Done ? partners.ScheduleOf(member, a.GroupId) : null;
        return new ScheduleMessage(
            a.Kind, a.GroupId, g.Title, g.Others, a.By is { } by ? names(by) : null, a.By == member, 0, party,
            a.ChangeId, titles, names(a.From), a.From == member, a.Proposed, current, a.Outcome);
    }

    /// <summary>
    /// Who a session's news goes to: the whole group's Nitrate apps for a start or an end, else
    /// only those in the session ([inSession]); never the one who did it, except their other devices for a start.
    /// </summary>
    public static IReadOnlyList<LiveApp> Targets(SessionAnnouncement a, IReadOnlyCollection<Guid> members, IReadOnlyCollection<Guid> inSession, IEnumerable<LiveApp> sessions) =>
        Targets(
            (a.ToGroup ? members : inSession.Where(members.Contains).ToList())
                .Where(m => a.ToGroup || a.Event == WatchSessions.EventCountdown || m != a.By).ToList(),
            sessions);

    /// <summary>The message for [member] about session news [a] (null when they can't see the session any more).</summary>
    public static SessionMessage? MessageFor(SessionAnnouncement a, Guid member, PartnerHub partners, WatchSessions sessions, Func<Guid, string?> names)
    {
        SessionView view;
        (string Title, IReadOnlyList<string> Others)? group;
        PartyView? party = null;
        try
        {
            view = sessions.Get(member, a.SessionId);
            group = partners.Names(member, a.GroupId);
            if (group is not null)
            {
                try
                {
                    party = partners.Party(member, a.GroupId);
                }
                catch (PartnerException)
                {
                    // No party to pass along.
                }
            }
        }
        catch (PartnerException)
        {
            return null;
        }

        if (group is not { } g)
        {
            return null;
        }

        return new SessionMessage(SessionKind, a.GroupId, g.Title, g.Others, a.By is { } by ? names(by) : null, a.By == member, 0, party, a.Event, a.PositionMs, view);
    }

    /// <summary>Who an ask's news goes to: its own list when it names one, else everyone in the group but who did it.</summary>
    public static IReadOnlyList<LiveApp> Targets(AskAnnouncement a, IReadOnlyCollection<Guid> members, IEnumerable<LiveApp> sessions) =>
        Targets((a.To ?? members.Where(m => m != a.By).ToList()).Where(members.Contains).ToList(), sessions);

    /// <summary>The message for [member] about ask news [a] (null when they can't see it any more).</summary>
    public static AskMessage? MessageFor(AskAnnouncement a, Guid member, PartnerHub partners, WatchAsks asks, Func<Guid, string?> names)
    {
        var view = asks.Mine(member).FirstOrDefault(x => x.Id == a.AskId);
        (string Title, IReadOnlyList<string> Others)? group;
        try
        {
            group = partners.Names(member, a.GroupId);
        }
        catch (PartnerException)
        {
            return null;
        }

        // A taken or called-off ask the member was never shown (they'd said Not now) still clears their copy.
        view ??= a.Event is WatchAsks.EventTaken or WatchAsks.EventCancelled
            ? new AskView(a.AskId, a.GroupId, Guid.Empty, null, group?.Title ?? string.Empty, string.Empty, false, DateTimeOffset.MinValue, a.Event, null, false, Array.Empty<string>(), DateTimeOffset.MinValue)
            : null;
        if (view is null || group is not { } g)
        {
            return null;
        }

        return new AskMessage(AskKind, a.GroupId, g.Title, g.Others, a.By is { } by ? names(by) : null, a.By == member, 0, null, a.Event, view);
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _partners.PartyAnnounced += OnAnnounced;
        _partners.ScheduleAnnounced += OnScheduleAnnounced;
        _partners.RequestMade += OnRequestMade;
        if (_trusted is not null)
        {
            _trusted.News += OnTrustedNews;
        }

        _timer = new Timer(_ => Tick(), null, TimeSpan.FromSeconds(20), TimeSpan.FromSeconds(30));
        if (_watchSessions is not null)
        {
            _watchSessions.Announced += OnSessionAnnounced;
            // Gatherings that are up start within a couple of seconds; nothing to do while no session is live.
            _sessionTimer = new Timer(_ => SessionTick(), null, TimeSpan.FromSeconds(2), TimeSpan.FromSeconds(2));
        }

        if (_asks is not null)
        {
            _asks.Announced += OnAskAnnounced;
        }

        if (_nights is not null)
        {
            _nights.Announced += OnNightAnnounced;
        }

        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _partners.PartyAnnounced -= OnAnnounced;
        _partners.ScheduleAnnounced -= OnScheduleAnnounced;
        _partners.RequestMade -= OnRequestMade;
        if (_trusted is not null)
        {
            _trusted.News -= OnTrustedNews;
        }

        _timer?.Change(Timeout.Infinite, Timeout.Infinite);
        if (_watchSessions is not null)
        {
            _watchSessions.Announced -= OnSessionAnnounced;
        }

        if (_asks is not null)
        {
            _asks.Announced -= OnAskAnnounced;
        }

        if (_nights is not null)
        {
            _nights.Announced -= OnNightAnnounced;
        }

        _sessionTimer?.Change(Timeout.Infinite, Timeout.Infinite);
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public void Dispose()
    {
        _timer?.Dispose();
        _sessionTimer?.Dispose();
        GC.SuppressFinalize(this);
    }

    private void SessionTick()
    {
        try
        {
            if (_watchSessions is { AnyLive: true } s)
            {
                s.Due();
            }
        }
        catch (Exception)
        {
            // Try again next time.
        }
    }

    private void OnSessionAnnounced(SessionAnnouncement a)
    {
        var sessions = _watchSessions!;
        _ = Task.Run(() => SendAsync(
            Targets(a, _partners.MembersOf(a.GroupId), sessions.PeopleIn(a.SessionId), Live()),
            member => MessageFor(a, member, _partners, sessions, _names)));
    }

    private void Tick()
    {
        try
        {
            // Raises PartyAnnounced for whatever's due.
            _partners.DueParties();

            // Raises ScheduleAnnounced for changes that lapsed.
            _partners.DueChanges();

            // Asks whose time came (the one who took it starts it), or that nobody took.
            if (_asks is { AnyWaiting: true } asks)
            {
                asks.Due();
            }

            // Movie nights past their six hours end (their people are told).
            if (_nights is { AnyOpen: true } nights)
            {
                nights.Due();
            }
        }
        catch (Exception)
        {
            // Try again next time.
        }
    }

    private void OnAskAnnounced(AskAnnouncement a)
    {
        var asks = _asks!;
        _ = Task.Run(() => SendAsync(Targets(a, _partners.MembersOf(a.GroupId), Live()), member => MessageFor(a, member, _partners, asks, _names)));
    }

    private void OnNightAnnounced(Nitrate.Companion.Nights.NightAnnouncement a) => _ = Task.Run(() =>
        SendAsync(Targets(a.To.ToList(), Live()), _ => NightMessageFor(a)));

    /// <summary>All a movie night's news says: its kind, the night and what happened (never who, never titles).</summary>
    public static NightMessage NightMessageFor(Nitrate.Companion.Nights.NightAnnouncement a) => new(NightKind, a.NightId, a.Event);

    private void OnAnnounced(PartyAnnouncement a) => _ = Task.Run(() =>
        SendAsync(Targets(_partners.MembersOf(a.GroupId), Live()), member => MessageFor(a, member, _partners, _names)));

    private void OnScheduleAnnounced(ScheduleAnnouncement a) => _ = Task.Run(() =>
        SendAsync(Targets(a, _partners.MembersOf(a.GroupId), Live()), member => MessageFor(a, member, _partners, _names)));

    private void OnRequestMade(Guid to) => _ = Task.Run(() =>
        SendAsync(Targets(new[] { to }, Live()), _ => RequestMessage()));

    // The same "something new waits for you" as an invite: the apps look at both, and it names nothing.
    private void OnTrustedNews(IReadOnlyList<Guid> admins) => _ = Task.Run(() =>
        SendAsync(Targets(admins, Live()), _ => RequestMessage()));

    /// <summary>The whole of a "new invite" message (no names, no titles: the app asks for its invites).</summary>
    public static PartyMessage RequestMessage() => new(RequestKind, Guid.Empty, string.Empty, Array.Empty<string>(), null, false, 0, null);

    private List<LiveApp> Live() => _sessions.Sessions.Where(s => s.IsActive).Select(s => new LiveApp(s.Id, s.UserId, s.Client)).ToList();

    private async Task SendAsync(IReadOnlyList<LiveApp> targets, Func<Guid, object?> messageFor)
    {
        foreach (var byMember in targets.GroupBy(s => s.UserId))
        {
            object? message;
            try
            {
                message = messageFor(byMember.Key);
            }
            catch (Exception)
            {
                continue;
            }

            if (message is null)
            {
                continue;
            }

            var text = JsonSerializer.Serialize(message, message.GetType(), Json);
            foreach (var s in byMember)
            {
                try
                {
                    await _sessions.SendMessageCommand(null, s.SessionId, new MessageCommand { Header = Header, Text = text }, CancellationToken.None).ConfigureAwait(false);
                }
                catch (Exception)
                {
                    // The app went away meanwhile.
                }
            }
        }
    }
}
