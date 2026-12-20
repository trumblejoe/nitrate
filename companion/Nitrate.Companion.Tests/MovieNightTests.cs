using System.Globalization;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Nights;
using Nitrate.Companion.Partners;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Movie nights: who may be in one, nobody's history shown, guests by a code only, votes and the queue.</summary>
public class MovieNightTests
{
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Kim = Guid.NewGuid();
    private static readonly Guid Sam = Guid.NewGuid();
    private static readonly Guid Out = Guid.NewGuid();
    private static readonly Guid Show = Guid.NewGuid();
    private static readonly Guid Films = Guid.NewGuid();
    private static readonly Guid Adults = Guid.NewGuid();
    private static readonly Guid Arrival = Guid.NewGuid();
    private static readonly Guid Paddington = Guid.NewGuid();
    private static readonly Guid Saw = Guid.NewGuid();
    private static readonly Guid Hidden = Guid.NewGuid();
    private const string Tv = "living-room-tv";

    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-04T19:00:00Z", CultureInfo.InvariantCulture));
    private readonly List<NightAnnouncement> _told = new();

    private sealed class Storage : IPartnerStorage
    {
        private string _json = System.Text.Json.JsonSerializer.Serialize(new PartnerState());

        public PartnerState Load() => System.Text.Json.JsonSerializer.Deserialize<PartnerState>(_json)!;

        public void Save(PartnerState state) => _json = System.Text.Json.JsonSerializer.Serialize(state);
    }

    private sealed class People : IPartnerDirectory
    {
        private readonly Dictionary<Guid, string> _names = new() { [Joe] = "joe", [Kim] = "kim", [Sam] = "sam", [Out] = "out" };

        public IReadOnlyList<(Guid Id, string Name)> Users() => _names.Select(p => (p.Key, p.Value)).ToList();

        public (Guid Id, string Name)? Find(string name) => _names.Where(p => p.Value == name).Select(p => ((Guid, string)?)(p.Key, p.Value)).FirstOrDefault();

        public string? NameOf(Guid id) => _names.GetValueOrDefault(id);

        public bool AdminPrivate(Guid id) => false;
    }

    private sealed class Watch : IWatchState
    {
        public ShowProgress Progress(Guid userId, Guid titleId) => new(new List<Guid>(), null, null, new[] { Arrival }, null);

        public bool Belongs(Guid titleId, Guid itemId, Guid userId) => titleId == Show;
    }

    private sealed class Library : INightLibrary
    {
        public HashSet<(Guid User, Guid Item)> Watched { get; } = new();

        public HashSet<(Guid User, string Device)> Devices { get; } = new() { (Joe, Tv), (Kim, Tv) };

        public bool Seen(Guid user, Guid itemId) => Watched.Contains((user, itemId));

        // Out can't open Saw (a rating limit); nobody but Joe sees the Adults library.
        public bool Opens(Guid user, Guid itemId) => itemId == Adults ? user == Joe : !(user == Out && itemId == Saw) && itemId != Hidden;

        public bool SignedInOn(Guid user, string deviceId) => Devices.Contains((user, deviceId));

        public HashSet<(Guid User, Guid Item)> Ahead { get; } = new();

        public IReadOnlySet<Guid> HeldBack(Guid user, IReadOnlyCollection<Guid> itemIds) =>
            itemIds.Where(id => Ahead.Contains((user, id))).ToHashSet();

        public NightTitle? Title(Guid host, Guid itemId, GuestRules? rules)
        {
            var t = All.FirstOrDefault(x => x.Title.Id == itemId);
            return t.Title is null || (rules is not null && !Within(t, rules)) ? null : t.Title;
        }

        public IReadOnlyList<NightTitle> Search(Guid host, string term, GuestRules rules, int limit) =>
            All.Where(t => t.Title.Name.Contains(term, StringComparison.OrdinalIgnoreCase) && Within(t, rules)).Select(t => t.Title).Take(limit).ToList();

        private static readonly (NightTitle Title, Guid Library, int Rating)[] All =
        {
            (new NightTitle(Arrival, "Arrival", "Movie", 2016, 6_960_000, "PG-13"), Films, 13),
            (new NightTitle(Paddington, "Paddington 2", "Movie", 2017, 6_180_000, "PG"), Films, 8),
            (new NightTitle(Saw, "Saw", "Movie", 2004, 6_180_000, "R"), Adults, 17),
        };

        private static bool Within((NightTitle Title, Guid Library, int Rating) t, GuestRules rules) =>
            rules.LibraryIds.Contains(t.Library) && (rules.MaxAge is null || t.Rating <= rules.MaxAge);
    }

    private (MovieNights Nights, Library Lib, PartnerHub Hub) Setup()
    {
        var hub = new PartnerHub(new Storage(), new People(), new Watch(), _time);
        hub.Request(Joe, Sam, null, Show, "Bear");
        hub.Accept(Sam, hub.Incoming(Sam).Single().Id);
        var lib = new Library();
        var names = new Dictionary<Guid, string> { [Joe] = "joe", [Kim] = "kim", [Sam] = "sam", [Out] = "out" };
        var nights = new MovieNights(hub, lib, id => names.GetValueOrDefault(id), _time);
        nights.Announced += _told.Add;
        return (nights, lib, hub);
    }

    [Fact]
    public void OnlyAccountsSignedInOnTheHostsDeviceCountAsHere()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, null);
        var view = nights.SetHere(Joe, n.Id, new[] { Kim, Out });
        Assert.Equal(new[] { "joe", "kim" }, view.Here.Select(p => p.Name));
    }

    [Fact]
    public void OnlyPeopleFromTheHostsWatchGroupsCanBeAskedAndNothingSaysWhoElseExists()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, null);
        var view = nights.Ask(Joe, n.Id, new[] { Sam, Out, Guid.NewGuid() });
        Assert.Single(_told, a => a.Event == MovieNights.EventAsked && a.To.SequenceEqual(new[] { Sam }));
        // Out (no shared group) and a made-up id are left out the same way: the host's view doesn't differ.
        Assert.Equal(new[] { "joe" }, view.Here.Select(p => p.Name));
        Assert.Throws<PartnerException>(() => nights.Answer(Out, n.Id, true));

        // Asked, not answered: only who asks.
        var asked = nights.Get(Sam, n.Id);
        Assert.False(asked.Joined);
        Assert.Empty(asked.Here);
        Assert.Null(asked.Code);

        var joined = nights.Answer(Sam, n.Id, true)!;
        Assert.True(joined.Joined);
        Assert.Contains(joined.Here, p => p.Name == "sam");
        Assert.Null(joined.Code);
    }

    [Fact]
    public void UnwatchedOnlyKeepsWhatNobodyHereHasWatchedAndEveryoneCanOpenWithoutSayingWhose()
    {
        var (nights, lib, _) = Setup();
        var n = nights.Start(Joe, Tv, null);
        nights.SetHere(Joe, n.Id, new[] { Kim });
        lib.Watched.Add((Kim, Arrival));
        lib.Watched.Add((Out, Paddington));
        var narrowed = nights.Narrow(Joe, n.Id, new[] { Arrival, Paddington, Saw }, WatchedBefore.UnwatchedOnly);
        // Paddington: Out watched it but isn't in the night; Saw: only Out can't open it.
        Assert.Equal(new[] { Paddington, Saw }, narrowed.Keep);
        Assert.Equal(new[] { Paddington, Saw }, narrowed.Fresh);
        // Someone not in the night can't narrow it.
        Assert.Throws<PartnerException>(() => nights.Narrow(Kim, n.Id, new[] { Arrival }));
    }

    [Fact]
    public void MostlyUnwatchedLetsOneHeavyWatcherNotEmptyTheDeal()
    {
        var (nights, lib, _) = Setup();
        var n = nights.Start(Joe, Tv, null);
        nights.SetHere(Joe, n.Id, new[] { Kim });
        // Of the two here, Kim alone has watched Arrival: half, so it stays (watched before, so not fresh); both have watched Paddington.
        lib.Watched.Add((Kim, Arrival));
        lib.Watched.Add((Kim, Paddington));
        lib.Watched.Add((Joe, Paddington));
        var narrowed = nights.Narrow(Joe, n.Id, new[] { Arrival, Paddington }, WatchedBefore.MostlyUnwatched);
        Assert.Equal(new[] { Arrival }, narrowed.Keep);
        Assert.Empty(narrowed.Fresh);
    }

    [Fact]
    public void RewatchesWelcomeKeepsWatchedTitlesAndMarksTheUnwatchedOnesFresh()
    {
        var (nights, lib, _) = Setup();
        var n = nights.Start(Joe, Tv, null);
        nights.SetHere(Joe, n.Id, new[] { Kim });
        lib.Watched.Add((Kim, Paddington));
        lib.Watched.Add((Joe, Paddington));
        var narrowed = nights.Narrow(Joe, n.Id, new[] { Arrival, Paddington }, WatchedBefore.RewatchesWelcome);
        Assert.Equal(new[] { Arrival, Paddington }, narrowed.Keep);
        Assert.Equal(new[] { Arrival }, narrowed.Fresh);
    }

    [Fact]
    public void WhatAnyoneHereHasntReachedInAPlaylistOrCollectionIsHeldBackWhateverTheRule()
    {
        var (nights, lib, _) = Setup();
        var n = nights.Start(Joe, Tv, null);
        nights.SetHere(Joe, n.Id, new[] { Kim });
        lib.Ahead.Add((Kim, Arrival));
        var narrowed = nights.Narrow(Joe, n.Id, new[] { Arrival, Paddington }, WatchedBefore.RewatchesWelcome);
        Assert.Equal(new[] { Paddington }, narrowed.Keep);
    }

    [Fact]
    public void OneVoteEachTheLatestCountingGuestsToo()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films }));
        nights.SetHere(Joe, n.Id, new[] { Kim });
        nights.SetPicks(Joe, n.Id, new[] { Arrival, Paddington });
        nights.Vote(Kim, n.Id, Arrival);
        nights.Vote(Kim, n.Id, Paddington);
        var (guest, _) = nights.GuestJoin(n.Code!, "Priya");
        nights.GuestVote(n.Code!, guest, Paddington);
        var view = nights.Vote(Joe, n.Id, Arrival);
        Assert.Equal(1, view.Picks.Single(p => p.ItemId == Arrival).Votes);
        Assert.Equal(2, view.Picks.Single(p => p.ItemId == Paddington).Votes);
        Assert.Throws<PartnerException>(() => nights.Vote(Kim, n.Id, Saw));
        Assert.Throws<PartnerException>(() => nights.Vote(Out, n.Id, Arrival));
        // New picks: the votes start again.
        Assert.All(nights.SetPicks(Joe, n.Id, new[] { Arrival }).Picks, p => Assert.Equal(0, p.Votes));
    }

    [Fact]
    public void GuestsAddOnlyWithinTheHostsRulesAndSeeNoAccountNames()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films, Adults }, 13));
        nights.SetHere(Joe, n.Id, new[] { Kim });
        var (guest, _) = nights.GuestJoin(n.Code!, "  Priya <script> ");
        Assert.Equal("Priya script", nights.GuestGet(n.Code!, guest).Name);

        Assert.Equal(new[] { "Arrival" }, nights.GuestSearch(n.Code!, guest, "arr").Select(t => t.Name));
        Assert.Empty(nights.GuestSearch(n.Code!, guest, "saw"));
        Assert.Throws<PartnerException>(() => nights.GuestAdd(n.Code!, guest, Saw));
        var view = nights.GuestAdd(n.Code!, guest, Arrival);
        Assert.Equal("you", view.Queue.Single().AddedBy);

        // Kim adds too; the guest sees the title, never who added it.
        nights.Add(Kim, n.Id, Paddington);
        var seen = nights.GuestGet(n.Code!, guest);
        Assert.Null(seen.Queue.Single(q => q.ItemId == Paddington).AddedBy);
        Assert.DoesNotContain("kim", System.Text.Json.JsonSerializer.Serialize(seen), StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain(n.Id.ToString(), System.Text.Json.JsonSerializer.Serialize(seen), StringComparison.OrdinalIgnoreCase);

        // The host's TV names who added what.
        Assert.Equal("Priya script", nights.Get(Joe, n.Id).Queue.Single(q => q.ItemId == Arrival).AddedBy);
    }

    [Fact]
    public void AWrongEndedOrExpiredCodeReadsTheSame()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films }));
        string Message(Action a) => Assert.Throws<PartnerException>(a).Message;
        Assert.Equal(MovieNights.Ended.English, Message(() => nights.GuestGet("not-a-code", null)));
        Assert.Equal(MovieNights.Ended.English, Message(() => nights.GuestAdd(n.Code!, Guid.NewGuid(), Arrival)));
        _time.Advance(MovieNights.Lasts);
        Assert.Equal(MovieNights.Ended.English, Message(() => nights.GuestGet(n.Code!, null)));
        Assert.Equal(MovieNights.Ended.English, Message(() => nights.Get(Joe, n.Id)));

        var again = nights.Start(Joe, Tv, null);
        nights.End(Joe, again.Id);
        Assert.Equal(MovieNights.Ended.English, Message(() => nights.GuestGet(again.Code!, null)));
    }

    [Fact]
    public void CodesAreLongRandomAndEachNightsOwn()
    {
        var (nights, _, _) = Setup();
        var a = nights.Start(Joe, Tv, null);
        var b = nights.Start(Kim, Tv, null);
        Assert.True(a.Code!.Length >= 24);
        Assert.NotEqual(a.Code, b.Code);
        Assert.Matches("^[A-Za-z0-9_-]+$", a.Code);
        // A second night by the same host ends the first.
        var c = nights.Start(Joe, Tv, null);
        Assert.Throws<PartnerException>(() => nights.GuestGet(a.Code, null));
        Assert.Equal("joe", nights.GuestGet(c.Code!, null).HostName);
    }

    [Fact]
    public void GuestsAreCappedAndTheHostCanCloseTheDoorOrRemoveOne()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films }));
        var ids = Enumerable.Range(0, MovieNights.MaxGuests).Select(i => nights.GuestJoin(n.Code!, "Guest").GuestId).ToList();
        Assert.Throws<PartnerException>(() => nights.GuestJoin(n.Code!, "One more"));

        nights.GuestAdd(n.Code!, ids[0], Arrival);
        nights.SetPicks(Joe, n.Id, new[] { Paddington });
        nights.GuestVote(n.Code!, ids[0], Paddington);
        var after = nights.RemoveGuest(Joe, n.Id, ids[0]);
        Assert.Empty(after.Queue);
        Assert.Equal(0, after.Picks.Single().Votes);
        Assert.Throws<PartnerException>(() => nights.GuestAdd(n.Code!, ids[0], Arrival));

        nights.SetRules(Joe, n.Id, new GuestRules(new[] { Films }, null, Open: false));
        nights.RemoveGuest(Joe, n.Id, ids[1]);
        Assert.Throws<PartnerException>(() => nights.GuestJoin(n.Code!, "Late"));
    }

    [Fact]
    public void AGuestAddsAtMostFiveAndTheQueueGoesByUps()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films }));
        var (a, _) = nights.GuestJoin(n.Code!, "Ana");
        var (b, _) = nights.GuestJoin(n.Code!, "Ben");
        nights.GuestAdd(n.Code!, a, Arrival);
        nights.GuestAdd(n.Code!, a, Paddington);
        nights.GuestUp(n.Code!, b, Paddington, true);
        Assert.Equal(new[] { Paddington, Arrival }, nights.GuestGet(n.Code!, a).Queue.Select(q => q.ItemId));
        nights.GuestUp(n.Code!, b, Paddington, false);
        Assert.Equal(new[] { Arrival, Paddington }, nights.GuestGet(n.Code!, a).Queue.Select(q => q.ItemId));
    }

    [Fact]
    public void TooManyGuestCallsAMinuteAreTurnedAway()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films }));
        var (g, _) = nights.GuestJoin(n.Code!, "Ana");
        for (var i = 1; i < MovieNights.GuestCallsPerMinute; i++)
        {
            nights.GuestSearch(n.Code!, g, "ar");
        }

        Assert.Throws<PartnerException>(() => nights.GuestSearch(n.Code!, g, "ar"));
        _time.Advance(TimeSpan.FromMinutes(1.1));
        nights.GuestSearch(n.Code!, g, "ar");
    }

    [Fact]
    public void TheHostsAppsAreToldWhatGuestsDoAndPeopleAreToldWhenItEnds()
    {
        var (nights, _, _) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films }));
        nights.SetHere(Joe, n.Id, new[] { Kim });
        _told.Clear();
        nights.GuestJoin(n.Code!, "Ana");
        Assert.Contains(_told, a => a.Event == MovieNights.EventChanged && a.To.Contains(Joe));
        _told.Clear();
        nights.End(Joe, n.Id);
        Assert.Contains(_told, a => a.Event == MovieNights.EventEnded && a.To.SequenceEqual(new[] { Kim }));
        Assert.Equal("night", PartyPush.NightMessageFor(_told.Single()).Kind);
    }

    [Fact]
    public void ANightCarriesOverToTheNextLogic()
    {
        var (nights, _, hub) = Setup();
        var n = nights.Start(Joe, Tv, new GuestRules(new[] { Films }));
        nights.SetHere(Joe, n.Id, new[] { Kim });
        var (g, _) = nights.GuestJoin(n.Code!, "Ana");
        var json = System.Text.Json.JsonSerializer.Serialize(nights.ExportState().ToList());
        var next = new MovieNights(hub, new Library(), _ => "joe", _time);
        next.ImportState(System.Text.Json.JsonSerializer.Deserialize<List<NightState>>(json)!);
        Assert.Equal("Ana", next.GuestGet(n.Code!, g).Name);
        Assert.Equal(2, next.Get(Joe, n.Id).Here.Count);
    }

    [Fact]
    public void GuestNamesAreCleaned()
    {
        Assert.Equal("Mary-Jo O'Neil", MovieNights.CleanName("  Mary-Jo   O'Neil  "));
        Assert.Equal(MovieNights.MaxName, MovieNights.CleanName(new string('a', 40)).Length);
        Assert.Throws<PartnerException>(() => MovieNights.CleanName("<>{}"));
    }
}
