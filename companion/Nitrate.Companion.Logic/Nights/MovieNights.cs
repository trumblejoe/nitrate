using System.Security.Cryptography;
using Nitrate.Companion.Partners;

namespace Nitrate.Companion.Nights;

/// <summary>A title as a movie night shows it: never an episode's name (a show is offered whole).</summary>
/// <param name="Id">The film or show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"Movie" or "Series".</param>
/// <param name="Year">Its year.</param>
/// <param name="RuntimeMs">A film's length (a show: one episode's, roughly).</param>
/// <param name="Rating">Its age rating ("PG-13").</param>
public record NightTitle(Guid Id, string Name, string Kind, int? Year, long? RuntimeMs, string? Rating);

/// <summary>
/// What guests may add: the same libraries and age limit the host's picker deals from (one choice
/// for both), and whether guests may join now, the only thing that's the guests' own.
/// </summary>
/// <param name="LibraryIds">The libraries the night deals from and guests add from (empty: none).</param>
/// <param name="MaxAge">The oldest age a title may be rated for (Jellyfin's rating score: "PG-13" 13); null: no limit beyond the host's own.</param>
/// <param name="Open">Whether guests may join now.</param>
public record GuestRules(IReadOnlyList<Guid> LibraryIds, int? MaxAge = null, bool Open = true);

/// <summary>What the Companion needs to know about the library and accounts for a movie night.</summary>
public interface INightLibrary
{
    /// <summary>Whether <paramref name="user"/> has watched <paramref name="itemId"/> (a film; a show: its episode).</summary>
    bool Seen(Guid user, Guid itemId);

    /// <summary>Whether <paramref name="user"/> can open <paramref name="itemId"/> (their libraries and parental rating).</summary>
    bool Opens(Guid user, Guid itemId);

    /// <summary>Whether <paramref name="user"/> is signed in on the device <paramref name="deviceId"/> (has a token there).</summary>
    bool SignedInOn(Guid user, string deviceId);

    /// <summary>The film or show <paramref name="itemId"/> as the host sees it, within <paramref name="rules"/> (null rules: any the host can open); null when outside them.</summary>
    NightTitle? Title(Guid host, Guid itemId, GuestRules? rules);

    /// <summary>Films and shows matching <paramref name="term"/> that the host can open, within <paramref name="rules"/>.</summary>
    IReadOnlyList<NightTitle> Search(Guid host, string term, GuestRules rules, int limit);

    /// <summary>
    /// Of <paramref name="itemIds"/>, those <paramref name="user"/> hasn't reached yet in something they're partway
    /// through: a playlist (its own record: entries after its next one) or a collection (its films after their next).
    /// Dealing one would spoil the order they're watching it in.
    /// </summary>
    IReadOnlySet<Guid> HeldBack(Guid user, IReadOnlyCollection<Guid> itemIds);
}

/// <summary>How much having watched a title before keeps it out of a night's deal (the host's choice).</summary>
public enum WatchedBefore
{
    /// <summary>Only what nobody in the night has watched.</summary>
    UnwatchedOnly,

    /// <summary>What no more than half of those in the night have watched (the default: one heavy watcher can't empty the deal).</summary>
    MostlyUnwatched,

    /// <summary>Anything; what nobody has watched is still dealt first.</summary>
    RewatchesWelcome,
}

/// <summary>A night's deal narrowed: what stays, and of those what nobody in the night has watched.</summary>
/// <param name="Keep">The titles that stay, in the order given.</param>
/// <param name="Fresh">Those of them nobody in the night has watched (dealt first).</param>
public record NarrowedDeal(IReadOnlyList<Guid> Keep, IReadOnlyList<Guid> Fresh);

/// <summary>Something a movie night's people should hear at once (to their open Nitrate apps; never guests).</summary>
/// <param name="NightId">The night.</param>
/// <param name="Event">asked, changed or ended.</param>
/// <param name="To">The accounts told.</param>
public record NightAnnouncement(Guid NightId, string Event, IReadOnlyList<Guid> To);

/// <summary>One dealt pick, with its votes.</summary>
/// <param name="ItemId">The film or episode.</param>
/// <param name="Votes">How many voted for it.</param>
public record NightPickView(Guid ItemId, int Votes);

/// <summary>A title in tonight's queue.</summary>
/// <param name="ItemId">The film or show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"Movie" or "Series".</param>
/// <param name="Year">Its year.</param>
/// <param name="RuntimeMs">Its length.</param>
/// <param name="AddedBy">Who added it: a guest's first name or an account's name (null on the guest page, except "you").</param>
/// <param name="Mine">Whether the caller added it.</param>
/// <param name="Ups">How many voted it up.</param>
/// <param name="UpByMe">Whether the caller did.</param>
public record QueuedView(Guid ItemId, string Name, string Kind, int? Year, long? RuntimeMs, string? AddedBy, bool Mine, int Ups, bool UpByMe);

/// <summary>A movie night as one of its accounts sees it.</summary>
/// <param name="Id">The night.</param>
/// <param name="HostName">Who hosts it.</param>
/// <param name="IsHost">Whether the caller does.</param>
/// <param name="Joined">Whether the caller is in it (the host, someone here, or someone who said yes); false: asked, not answered.</param>
/// <param name="Here">The accounts in it (ids and names): only those in it see this.</param>
/// <param name="Guests">The guests' first names (and ids, for the host to remove one).</param>
/// <param name="Picks">The three dealt, with their votes.</param>
/// <param name="MyVote">The caller's vote.</param>
/// <param name="Queue">Tonight's queue, most-voted first.</param>
/// <param name="Code">The guest code (the host only; null to everyone else).</param>
/// <param name="Rules">What guests may add (the host only).</param>
/// <param name="Expires">When it ends by itself.</param>
public record NightView(
    Guid Id, string HostName, bool IsHost, bool Joined, IReadOnlyList<NightPerson> Here, IReadOnlyList<NightPerson> Guests,
    IReadOnlyList<NightPickView> Picks, Guid? MyVote, IReadOnlyList<QueuedView> Queue, string? Code, GuestRules? Rules, DateTimeOffset Expires);

/// <summary>Someone in a movie night.</summary>
/// <param name="Id">An account's id, or a guest's own id on this night.</param>
/// <param name="Name">Their name (a guest's first name).</param>
public record NightPerson(Guid Id, string Name);

/// <summary>A movie night as a guest's page sees it: titles and counts, no account names.</summary>
/// <param name="HostName">Whose living room ("Joe's").</param>
/// <param name="Joined">Whether this guest has joined (named).</param>
/// <param name="Name">The guest's own first name.</param>
/// <param name="Picks">Tonight's three, with their titles and votes.</param>
/// <param name="MyVote">The guest's vote.</param>
/// <param name="Queue">Tonight's queue, most-voted first.</param>
/// <param name="CanAdd">Whether the host lets guests add titles (any library allowed).</param>
/// <param name="Expires">When the night ends by itself.</param>
public record GuestView(string HostName, bool Joined, string? Name, IReadOnlyList<GuestPickView> Picks, Guid? MyVote, IReadOnlyList<QueuedView> Queue, bool CanAdd, DateTimeOffset Expires);

/// <summary>A pick on the guest page.</summary>
/// <param name="ItemId">What it plays.</param>
/// <param name="Title">The film or show.</param>
/// <param name="Votes">How many voted for it.</param>
public record GuestPickView(Guid ItemId, NightTitle? Title, int Votes);

/// <summary>A night as one logic hands it to the next (<c>movienights.v1</c>).</summary>
public class NightState
{
    /// <summary>Gets or sets the night's id.</summary>
    public Guid Id { get; set; }

    /// <summary>Gets or sets the host.</summary>
    public Guid Host { get; set; }

    /// <summary>Gets or sets the device the host runs it on.</summary>
    public string DeviceId { get; set; } = string.Empty;

    /// <summary>Gets or sets the guests' code.</summary>
    public string Code { get; set; } = string.Empty;

    /// <summary>Gets or sets when it started.</summary>
    public DateTimeOffset Created { get; set; }

    /// <summary>Gets or sets the accounts in it besides the host.</summary>
    public List<Guid> Here { get; set; } = new();

    /// <summary>Gets or sets the accounts asked to join, not answered yet.</summary>
    public List<Guid> Asked { get; set; } = new();

    /// <summary>Gets or sets the guests (id → first name).</summary>
    public Dictionary<Guid, string> Guests { get; set; } = new();

    /// <summary>Gets or sets what guests may add.</summary>
    public GuestRules Rules { get; set; } = new(Array.Empty<Guid>());

    /// <summary>Gets or sets the three dealt.</summary>
    public List<Guid> Picks { get; set; } = new();

    /// <summary>Gets or sets the votes (voter key → pick).</summary>
    public Dictionary<string, Guid> Votes { get; set; } = new();

    /// <summary>Gets or sets tonight's queue.</summary>
    public List<QueuedState> Queue { get; set; } = new();
}

/// <summary>A title in tonight's queue, as kept.</summary>
public class QueuedState
{
    /// <summary>Gets or sets the title.</summary>
    public NightTitle Title { get; set; } = new(Guid.Empty, string.Empty, "Movie", null, null, null);

    /// <summary>Gets or sets who added it (voter key: "u:" an account, "g:" a guest).</summary>
    public string AddedBy { get; set; } = string.Empty;

    /// <summary>Gets or sets when.</summary>
    public DateTimeOffset Added { get; set; }

    /// <summary>Gets or sets who voted it up (voter keys).</summary>
    public HashSet<string> Ups { get; set; } = new();
}

/// <summary>
/// Movie nights (feature <c>nights</c>, docs/features/partners.md "Movie night"): a host's evening of
/// "What should we watch?", held in memory for at most <see cref="Lasts"/>. In it: accounts signed in on
/// the host's device that the host ticked, people from the host's watch groups who said yes on their
/// phone, and guests with no account who opened the night's code. The host's app deals three picks
/// (narrowed here to what nobody in it has watched and everyone in it can open, <see cref="Narrow"/>);
/// everyone votes, one vote each. Guests add titles to tonight's queue within the host's rules and
/// vote it up. Nothing is listed or findable: a night is reached by its id (accounts in it) or its
/// random code (guests); a wrong, ended or expired one reads the same, <see cref="Ended"/>. Nobody
/// learns anyone's history; guests see titles and counts, never account names.
/// </summary>
public class MovieNights
{
    /// <summary>What a wrong, ended or expired code or night reads.</summary>
    public static readonly Said Ended = Said.It("partner_night_ended", "This movie night has ended.");

    /// <summary>Told when asked to join.</summary>
    public const string EventAsked = "asked";

    /// <summary>Told when anything in the night changed (read it again).</summary>
    public const string EventChanged = "changed";

    /// <summary>Told when it ended.</summary>
    public const string EventEnded = "ended";

    /// <summary>The most guests on one night.</summary>
    public const int MaxGuests = 12;

    /// <summary>The most titles one guest may add.</summary>
    public const int MaxAddsPerGuest = 5;

    /// <summary>The longest a guest's first name may be.</summary>
    public const int MaxName = 20;

    /// <summary>The most guest requests one night takes a minute (joining, searching, adding, voting).</summary>
    public const int GuestCallsPerMinute = 120;

    /// <summary>How long a night lasts at most.</summary>
    public static readonly TimeSpan Lasts = TimeSpan.FromHours(6);

    private readonly PartnerHub _partners;
    private readonly INightLibrary _library;
    private readonly Func<Guid, string?> _names;
    private readonly TimeProvider _time;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, NightState> _nights = new();
    private readonly Dictionary<Guid, Queue<DateTimeOffset>> _guestCalls = new();

    /// <summary>Initializes a new instance of the <see cref="MovieNights"/> class.</summary>
    public MovieNights(PartnerHub partners, INightLibrary library, Func<Guid, string?> names, TimeProvider time)
    {
        _partners = partners;
        _library = library;
        _names = names;
        _time = time;
    }

    /// <summary>Raised (outside the lock) when a night's accounts should hear something at once.</summary>
    public event Action<NightAnnouncement>? Announced;

    /// <summary>Whether any night is open (the tick looks for expired ones only then).</summary>
    public bool AnyOpen
    {
        get
        {
            lock (_lock)
            {
                return _nights.Count > 0;
            }
        }
    }

    /// <summary>Starts a night hosted by <paramref name="host"/> on <paramref name="deviceId"/>, ending any other of theirs.</summary>
    public NightView Start(Guid host, string deviceId, GuestRules? rules)
    {
        var ended = new List<NightAnnouncement>();
        NightView view;
        lock (_lock)
        {
            foreach (var old in _nights.Values.Where(n => n.Host == host).ToList())
            {
                _nights.Remove(old.Id);
                ended.Add(new NightAnnouncement(old.Id, EventEnded, Accounts(old).Where(a => a != host).ToList()));
            }

            var night = new NightState
            {
                Id = Guid.NewGuid(), Host = host, DeviceId = deviceId, Code = NewCode(), Created = _time.GetUtcNow(),
                Rules = Clean(host, rules ?? new GuestRules(Array.Empty<Guid>())),
            };
            _nights[night.Id] = night;
            view = ViewOf(night, host);
        }

        ended.ForEach(Tell);
        return view;
    }

    /// <summary>The open nights the caller hosts, is in or was asked to join.</summary>
    public IReadOnlyList<NightView> Mine(Guid user)
    {
        lock (_lock)
        {
            Expire();
            return _nights.Values.Where(n => n.Host == user || n.Here.Contains(user) || n.Asked.Contains(user)).Select(n => ViewOf(n, user)).ToList();
        }
    }

    /// <summary>One night as the caller sees it (they must host it, be in it or have been asked).</summary>
    public NightView Get(Guid user, Guid nightId)
    {
        lock (_lock)
        {
            return ViewOf(For(user, nightId), user);
        }
    }

    /// <summary>
    /// The host says who's here among the accounts on their device: only accounts signed in on the
    /// night's device count (others are left out without a word).
    /// </summary>
    public NightView SetHere(Guid host, Guid nightId, IReadOnlyList<Guid> users) => Change(host, nightId, n =>
    {
        var onDevice = users.Where(u => u != host && _library.SignedInOn(u, n.DeviceId)).Distinct().ToList();
        // Those who joined from their phones stay; those on this device are as ticked now.
        n.Here = n.Here.Where(u => !_library.SignedInOn(u, n.DeviceId)).Concat(onDevice).Distinct().ToList();
        n.Asked.RemoveAll(onDevice.Contains);
        DropVotesOfThoseGone(n);
    });

    /// <summary>
    /// The host asks people from their watch groups to join from their phones. Anyone who shares no
    /// watch group with the host is left out without a word (nothing says whether they exist).
    /// </summary>
    public NightView Ask(Guid host, Guid nightId, IReadOnlyList<Guid> users)
    {
        List<Guid> asked = new();
        var view = Change(host, nightId, n =>
        {
            var mates = _partners.GroupsOf(host).SelectMany(_partners.MembersOf).ToHashSet();
            asked = users.Where(u => u != host && mates.Contains(u) && !n.Here.Contains(u) && !n.Asked.Contains(u)).Distinct().ToList();
            n.Asked.AddRange(asked);
        });
        if (asked.Count > 0)
        {
            Tell(new NightAnnouncement(nightId, EventAsked, asked));
        }

        return view;
    }

    /// <summary>Someone asked says yes (they're in) or no (they're left out).</summary>
    public NightView? Answer(Guid user, Guid nightId, bool join)
    {
        NightAnnouncement told;
        NightView? view;
        lock (_lock)
        {
            var n = Open(nightId);
            if (!n.Asked.Remove(user))
            {
                throw new PartnerException(PartnerError.NotFound, Ended);
            }

            if (join)
            {
                n.Here.Add(user);
            }

            view = join ? ViewOf(n, user) : null;
            told = new NightAnnouncement(n.Id, EventChanged, new[] { n.Host });
        }

        Tell(told);
        return view;
    }

    /// <summary>Someone in it (not the host) leaves; their vote goes with them.</summary>
    public void Leave(Guid user, Guid nightId) => Change(user, nightId, n =>
    {
        if (n.Host == user)
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_host_cannot_leave_end_night", "The host cannot leave; end the night instead."));
        }

        n.Here.Remove(user);
        n.Asked.Remove(user);
        DropVotesOfThoseGone(n);
    }, hostOnly: false);

    /// <summary>
    /// The host's deal narrowed for everyone in the night, the host included: titles everyone can open, that nobody
    /// hasn't reached yet in a playlist or collection they're partway through (<see cref="INightLibrary.HeldBack"/>),
    /// and watched before by no more of them than <paramref name="watched"/> allows. Says only which stay and which
    /// nobody has watched, never how many or who.
    /// </summary>
    public NarrowedDeal Narrow(Guid host, Guid nightId, IReadOnlyList<Guid> itemIds, WatchedBefore watched = WatchedBefore.MostlyUnwatched)
    {
        List<Guid> people;
        lock (_lock)
        {
            people = HostsNight(host, nightId).Here.Append(host).Distinct().ToList();
        }

        var ids = itemIds.Distinct().ToList();
        var held = people.SelectMany(u => _library.HeldBack(u, ids)).ToHashSet();
        var keep = new List<Guid>();
        var fresh = new List<Guid>();
        foreach (var id in ids)
        {
            if (held.Contains(id) || !people.All(u => _library.Opens(u, id)))
            {
                continue;
            }

            var seen = people.Count(u => _library.Seen(u, id));
            var stays = watched switch
            {
                WatchedBefore.UnwatchedOnly => seen == 0,
                WatchedBefore.MostlyUnwatched => seen * 2 <= people.Count,
                _ => true,
            };
            if (stays)
            {
                keep.Add(id);
                if (seen == 0)
                {
                    fresh.Add(id);
                }
            }
        }

        return new NarrowedDeal(keep, fresh);
    }

    /// <summary>The host's three dealt: votes start again.</summary>
    public NightView SetPicks(Guid host, Guid nightId, IReadOnlyList<Guid> itemIds) => Change(host, nightId, n =>
    {
        if (itemIds.Count > 3)
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_choose_three_titles_most", "Choose three titles at most."));
        }

        n.Picks = itemIds.Distinct().ToList();
        n.Votes.Clear();
    });

    /// <summary>An account in the night votes (one each, the latest counting).</summary>
    public NightView Vote(Guid user, Guid nightId, Guid itemId) => Change(user, nightId, n =>
    {
        if (n.Host != user && !n.Here.Contains(user))
        {
            throw new PartnerException(PartnerError.NotFound, Ended);
        }

        VoteIn(n, Key(user), itemId);
    }, hostOnly: false);

    /// <summary>Someone in the night (the host too) adds a title to tonight's queue (anything the host can open).</summary>
    public NightView Add(Guid user, Guid nightId, Guid itemId) => Change(user, nightId, n =>
    {
        InIt(n, user);
        var title = _library.Title(n.Host, itemId, null) ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_title_not_server", "That title is not on this server."));
        AddIn(n, Key(user), title);
    }, hostOnly: false);

    /// <summary>Someone in the night votes a queued title up, or takes their vote back.</summary>
    public NightView Up(Guid user, Guid nightId, Guid itemId, bool up) => Change(user, nightId, n =>
    {
        InIt(n, user);
        UpIn(n, Key(user), itemId, up);
    }, hostOnly: false);

    /// <summary>The host takes a title out of the queue.</summary>
    public NightView RemoveQueued(Guid host, Guid nightId, Guid itemId) => Change(host, nightId, n => n.Queue.RemoveAll(q => q.Title.Id == itemId));

    /// <summary>The host removes a guest: what they added and their votes go with them.</summary>
    public NightView RemoveGuest(Guid host, Guid nightId, Guid guestId) => Change(host, nightId, n =>
    {
        n.Guests.Remove(guestId);
        var key = GuestKey(guestId);
        n.Queue.RemoveAll(q => q.AddedBy == key);
        n.Queue.ForEach(q => q.Ups.Remove(key));
        n.Votes.Remove(key);
    });

    /// <summary>The host sets what guests may add, and whether they may join now.</summary>
    public NightView SetRules(Guid host, Guid nightId, GuestRules rules) => Change(host, nightId, n => n.Rules = Clean(host, rules));

    /// <summary>The host ends it for everyone: nothing about it is kept.</summary>
    public void End(Guid host, Guid nightId)
    {
        NightAnnouncement told;
        lock (_lock)
        {
            var n = HostsNight(host, nightId);
            _nights.Remove(n.Id);
            _guestCalls.Remove(n.Id);
            told = new NightAnnouncement(n.Id, EventEnded, Accounts(n).Where(a => a != host).ToList());
        }

        Tell(told);
    }

    /// <summary>Ends nights past <see cref="Lasts"/> (the half-minute tick).</summary>
    public void Due()
    {
        List<NightAnnouncement> told;
        lock (_lock)
        {
            told = Expire();
        }

        told.ForEach(Tell);
    }

    // ---- Guests: by the night's code only. Anything wrong reads as Ended. ----

    /// <summary>The night as guest <paramref name="guestId"/> sees it (null: not joined yet).</summary>
    public GuestView GuestGet(string code, Guid? guestId)
    {
        lock (_lock)
        {
            var n = ByCode(code, counted: false);
            var name = guestId is { } g ? n.Guests.GetValueOrDefault(g) : null;
            return GuestViewOf(n, name is null ? null : guestId);
        }
    }

    /// <summary>A guest joins with their first name; their own id on this night comes back.</summary>
    public (Guid GuestId, GuestView View) GuestJoin(string code, string name)
    {
        var clean = CleanName(name);
        Guid id;
        GuestView view;
        Guid nightId;
        Guid host;
        lock (_lock)
        {
            var n = ByCode(code);
            if (!n.Rules.Open)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_host_not_letting_guests_join", "The host is not letting guests join right now."));
            }

            if (n.Guests.Count >= MaxGuests)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_movie_night_full", "This movie night is full."));
            }

            id = Guid.NewGuid();
            n.Guests[id] = clean;
            view = GuestViewOf(n, id);
            nightId = n.Id;
            host = n.Host;
        }

        Tell(new NightAnnouncement(nightId, EventChanged, new[] { host }));
        return (id, view);
    }

    /// <summary>A guest searches what they may add (the host's rules).</summary>
    public IReadOnlyList<NightTitle> GuestSearch(string code, Guid guestId, string term)
    {
        GuestRules rules;
        Guid host;
        lock (_lock)
        {
            var n = GuestsNight(code, guestId);
            rules = n.Rules;
            host = n.Host;
        }

        var t = (term ?? string.Empty).Trim();
        return t.Length < 2 || rules.LibraryIds.Count == 0 ? Array.Empty<NightTitle>() : _library.Search(host, t.Length > 60 ? t[..60] : t, rules, 20);
    }

    /// <summary>A guest adds a title (within the host's rules, <see cref="MaxAddsPerGuest"/> at most).</summary>
    public GuestView GuestAdd(string code, Guid guestId, Guid itemId) => GuestChange(code, guestId, n =>
    {
        var key = GuestKey(guestId);
        if (n.Queue.Count(q => q.AddedBy == key) >= MaxAddsPerGuest)
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_night_add_limit", $"You can add up to {MaxAddsPerGuest} titles.", MaxAddsPerGuest));
        }

        var title = n.Rules.LibraryIds.Count == 0 ? null : _library.Title(n.Host, itemId, n.Rules);
        AddIn(n, key, title ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_title_cannot_added_tonight", "That title cannot be added tonight.")));
    });

    /// <summary>A guest votes a queued title up, or takes it back.</summary>
    public GuestView GuestUp(string code, Guid guestId, Guid itemId, bool up) => GuestChange(code, guestId, n => UpIn(n, GuestKey(guestId), itemId, up));

    /// <summary>A guest votes for one of the three (one each, the latest counting).</summary>
    public GuestView GuestVote(string code, Guid guestId, Guid itemId) => GuestChange(code, guestId, n => VoteIn(n, GuestKey(guestId), itemId));

    /// <summary>Everything about the nights, for the next logic.</summary>
    public IReadOnlyList<NightState> ExportState()
    {
        lock (_lock)
        {
            return _nights.Values.ToList();
        }
    }

    /// <summary>Takes the nights the previous logic held.</summary>
    public void ImportState(IEnumerable<NightState> nights)
    {
        lock (_lock)
        {
            foreach (var n in nights)
            {
                _nights[n.Id] = n;
            }

            Expire();
        }
    }

    /// <summary>A guest's first name as shown: letters, spaces, hyphens and apostrophes, trimmed to <see cref="MaxName"/>.</summary>
    public static string CleanName(string? name)
    {
        var kept = new string((name ?? string.Empty).Where(c => char.IsLetter(c) || c is ' ' or '-' or '\'' or '.').ToArray()).Trim();
        kept = string.Join(' ', kept.Split(' ', StringSplitOptions.RemoveEmptyEntries));
        if (kept.Length == 0)
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_enter_first_name", "Enter your first name."));
        }

        return kept.Length > MaxName ? kept[..MaxName].Trim() : kept;
    }

    private static string Key(Guid user) => "u:" + user.ToString("N");

    private static string GuestKey(Guid guest) => "g:" + guest.ToString("N");

    private static string NewCode() => Convert.ToBase64String(RandomNumberGenerator.GetBytes(18)).Replace('+', '-').Replace('/', '_');

    private static IEnumerable<Guid> Accounts(NightState n) => new[] { n.Host }.Concat(n.Here).Concat(n.Asked).Distinct();

    private static void VoteIn(NightState n, string voter, Guid itemId)
    {
        if (!n.Picks.Contains(itemId))
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_not_one_tonights_three_choices", "That is not one of tonight's three choices."));
        }

        n.Votes[voter] = itemId;
    }

    private static void UpIn(NightState n, string voter, Guid itemId, bool up)
    {
        var q = n.Queue.FirstOrDefault(x => x.Title.Id == itemId) ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_title_not_queue", "That title is not in the queue."));
        if (up)
        {
            q.Ups.Add(voter);
        }
        else
        {
            q.Ups.Remove(voter);
        }
    }

    private static void InIt(NightState n, Guid user)
    {
        if (n.Host != user && !n.Here.Contains(user))
        {
            throw new PartnerException(PartnerError.NotFound, Ended);
        }
    }

    private static List<QueuedState> Ordered(NightState n) => n.Queue.OrderByDescending(q => q.Ups.Count).ThenBy(q => q.Added).ToList();

    private static void DropVotesOfThoseGone(NightState n)
    {
        var accounts = new[] { n.Host }.Concat(n.Here).Select(Key).ToHashSet();
        foreach (var voter in n.Votes.Keys.Where(k => k.StartsWith("u:", StringComparison.Ordinal) && !accounts.Contains(k)).ToList())
        {
            n.Votes.Remove(voter);
        }
    }

    private void AddIn(NightState n, string by, NightTitle title)
    {
        if (n.Queue.Any(q => q.Title.Id == title.Id))
        {
            n.Queue.First(q => q.Title.Id == title.Id).Ups.Add(by);
            return;
        }

        n.Queue.Add(new QueuedState { Title = title, AddedBy = by, Added = _time.GetUtcNow(), Ups = new HashSet<string> { by } });
    }

    private GuestRules Clean(Guid host, GuestRules rules) => rules with { LibraryIds = rules.LibraryIds.Distinct().Where(id => _library.Opens(host, id)).ToList() };

    private NightView Change(Guid user, Guid nightId, Action<NightState> change, bool hostOnly = true)
    {
        NightView view;
        NightAnnouncement told;
        lock (_lock)
        {
            var n = hostOnly ? HostsNight(user, nightId) : For(user, nightId);
            change(n);
            view = ViewOf(n, user);
            told = new NightAnnouncement(n.Id, EventChanged, new[] { n.Host }.Concat(n.Here).Where(a => a != user).Distinct().ToList());
        }

        Tell(told);
        return view;
    }

    private GuestView GuestChange(string code, Guid guestId, Action<NightState> change)
    {
        GuestView view;
        NightAnnouncement told;
        lock (_lock)
        {
            var n = GuestsNight(code, guestId);
            change(n);
            view = GuestViewOf(n, guestId);
            told = new NightAnnouncement(n.Id, EventChanged, new[] { n.Host }.Concat(n.Here).Distinct().ToList());
        }

        Tell(told);
        return view;
    }

    private void Tell(NightAnnouncement a)
    {
        if (a.To.Count > 0)
        {
            Announced?.Invoke(a);
        }
    }

    private List<NightAnnouncement> Expire()
    {
        var now = _time.GetUtcNow();
        var told = new List<NightAnnouncement>();
        foreach (var n in _nights.Values.Where(n => now - n.Created >= Lasts).ToList())
        {
            _nights.Remove(n.Id);
            _guestCalls.Remove(n.Id);
            told.Add(new NightAnnouncement(n.Id, EventEnded, Accounts(n).ToList()));
        }

        return told;
    }

    private NightState Open(Guid nightId)
    {
        Expire();
        return _nights.GetValueOrDefault(nightId) ?? throw new PartnerException(PartnerError.NotFound, Ended);
    }

    private NightState For(Guid user, Guid nightId)
    {
        var n = Open(nightId);
        return n.Host == user || n.Here.Contains(user) || n.Asked.Contains(user) ? n : throw new PartnerException(PartnerError.NotFound, Ended);
    }

    private NightState HostsNight(Guid host, Guid nightId)
    {
        var n = Open(nightId);
        return n.Host == host ? n : throw new PartnerException(PartnerError.NotFound, Ended);
    }

    private NightState ByCode(string code, bool counted = true)
    {
        Expire();
        var n = string.IsNullOrEmpty(code) ? null : _nights.Values.FirstOrDefault(x => CryptographicOperations.FixedTimeEquals(System.Text.Encoding.UTF8.GetBytes(x.Code), System.Text.Encoding.UTF8.GetBytes(code)));
        if (n is null)
        {
            throw new PartnerException(PartnerError.NotFound, Ended);
        }

        if (counted)
        {
            var now = _time.GetUtcNow();
            var calls = _guestCalls.TryGetValue(n.Id, out var q) ? q : _guestCalls[n.Id] = new Queue<DateTimeOffset>();
            while (calls.Count > 0 && now - calls.Peek() > TimeSpan.FromMinutes(1))
            {
                calls.Dequeue();
            }

            if (calls.Count >= GuestCallsPerMinute)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_too_many_requests_once_try", "Too many requests at once. Try again in a minute."));
            }

            calls.Enqueue(now);
        }

        return n;
    }

    private NightState GuestsNight(string code, Guid guestId)
    {
        var n = ByCode(code);
        return n.Guests.ContainsKey(guestId) ? n : throw new PartnerException(PartnerError.NotFound, Ended);
    }

    private string NameOfVoter(NightState n, string key)
    {
        if (key.StartsWith("g:", StringComparison.Ordinal))
        {
            return n.Guests.GetValueOrDefault(Guid.ParseExact(key[2..], "N")) ?? "A guest";
        }

        return _names(Guid.ParseExact(key[2..], "N")) ?? "Someone";
    }

    private NightView ViewOf(NightState n, Guid user)
    {
        var isHost = n.Host == user;
        var joined = isHost || n.Here.Contains(user);
        var hostName = _names(n.Host) ?? "Someone";
        if (!joined)
        {
            // Asked, not answered: who asks, nothing more.
            return new NightView(n.Id, hostName, false, false, Array.Empty<NightPerson>(), Array.Empty<NightPerson>(), Array.Empty<NightPickView>(), null, Array.Empty<QueuedView>(), null, null, n.Created + Lasts);
        }

        var me = Key(user);
        return new NightView(
            n.Id, hostName, isHost, true,
            new[] { n.Host }.Concat(n.Here).Select(u => new NightPerson(u, _names(u) ?? "Someone")).ToList(),
            n.Guests.Select(g => new NightPerson(g.Key, g.Value)).ToList(),
            n.Picks.Select(p => new NightPickView(p, n.Votes.Values.Count(v => v == p))).ToList(),
            n.Votes.TryGetValue(me, out var v) ? v : null,
            Ordered(n).Select(q => new QueuedView(q.Title.Id, q.Title.Name, q.Title.Kind, q.Title.Year, q.Title.RuntimeMs, NameOfVoter(n, q.AddedBy), q.AddedBy == me, q.Ups.Count, q.Ups.Contains(me))).ToList(),
            isHost ? n.Code : null,
            isHost ? n.Rules : null,
            n.Created + Lasts);
    }

    private GuestView GuestViewOf(NightState n, Guid? guestId)
    {
        var me = guestId is { } g ? GuestKey(g) : null;
        return new GuestView(
            _names(n.Host) ?? "Someone",
            me is not null,
            guestId is { } id ? n.Guests.GetValueOrDefault(id) : null,
            // A pick is shown by its film or show (never an episode's name).
            n.Picks.Select(p => new GuestPickView(p, _library.Title(n.Host, p, null), n.Votes.Values.Count(v => v == p))).ToList(),
            me is not null && n.Votes.TryGetValue(me, out var v) ? v : null,
            Ordered(n).Select(q => new QueuedView(q.Title.Id, q.Title.Name, q.Title.Kind, q.Title.Year, q.Title.RuntimeMs, q.AddedBy == me ? "you" : null, q.AddedBy == me, q.Ups.Count, me is not null && q.Ups.Contains(me))).ToList(),
            n.Rules.LibraryIds.Count > 0,
            n.Created + Lasts);
    }
}
