using System.Globalization;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Partners;
using Nitrate.Companion.Playlists;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Broadcast schedules: a playlist's dates for each person who can watch it, and watch groups following one from their own year.</summary>
public class BroadcastScheduleTests
{
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Sam = Guid.NewGuid();
    private static readonly Guid Playlist = Guid.NewGuid();
    private static readonly Guid Story = Guid.NewGuid();
    private static readonly Guid Mixed = Guid.NewGuid();
    private static readonly Guid Film = Guid.NewGuid();

    // Monday 8 March 2027, noon: the day the first title comes round.
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2027-03-08T12:00:00Z", CultureInfo.InvariantCulture));
    private readonly Library _library = new();
    private readonly GroupStorage _groups = new();
    private readonly BroadcastSchedules _schedules;
    private readonly PartnerHub _hub;

    public BroadcastScheduleTests()
    {
        _schedules = new BroadcastSchedules(_library, _library, _time, TimeZoneInfo.Utc);
        _hub = new PartnerHub(_groups, new People(), _library, _time, _schedules);
    }

    private sealed class GroupStorage : IPartnerStorage
    {
        public PartnerState State { get; private set; } = new();

        public PartnerState Load() => State;

        public void Save(PartnerState state) => State = state;
    }

    private sealed class People : IPartnerDirectory
    {
        private readonly Dictionary<Guid, string> _names = new() { [Joe] = "joe", [Sam] = "sam" };

        public IReadOnlyList<(Guid Id, string Name)> Users() => _names.Select(p => (p.Key, p.Value)).ToList();

        public (Guid Id, string Name)? Find(string name) => null;

        public string? NameOf(Guid id) => _names.GetValueOrDefault(id);

        public bool AdminPrivate(Guid id) => false;
    }

    /// <summary>
    /// A playlist of five weekly episodes from Monday 10 March 1997 (two on the fourth night), one in
    /// story order, one with a season released at once and then a film from two weeks later, and a film.
    /// </summary>
    private sealed class Library : IBroadcastLibrary, IWatchState
    {
        private readonly Dictionary<Guid, List<BroadcastTitle>> _titles = new()
        {
            [Playlist] = new[] { 0, 7, 14, 21, 21 }.Select(d => new BroadcastTitle(Guid.NewGuid(), new DateOnly(1997, 3, 10).AddDays(d), Playlist, 1)).ToList(),
            [Story] = new[] { 0, 9, 2, 7, 1, 8 }.Select(y => new BroadcastTitle(Guid.NewGuid(), new DateOnly(2000 + y, 6, 1))).ToList(),
            [Mixed] = Enumerable.Repeat(0, 6).Select(_ => new BroadcastTitle(Guid.NewGuid(), new DateOnly(2015, 4, 10), Mixed, 1))
                .Append(new BroadcastTitle(Guid.NewGuid(), new DateOnly(2015, 4, 23))).ToList(),
            [Film] = new() { new BroadcastTitle(Film, new DateOnly(2001, 5, 4)) },
        };

        public List<Guid> Ids(Guid title) => _titles[title].Select(t => t.Id).ToList();

        public Guid Add(IEnumerable<Guid> parts)
        {
            var id = Guid.NewGuid();
            _titles[id] = parts.Select(p => new BroadcastTitle(p, new DateOnly(2000, 1, 1))).ToList();
            return id;
        }

        public HashSet<(Guid User, Guid Item)> Hidden { get; } = new();

        public IReadOnlyList<BroadcastTitle> Titles(Guid titleId) => _titles.GetValueOrDefault(titleId) ?? new();

        public ShowProgress Progress(Guid userId, Guid titleId) => new(Array.Empty<Guid>(), null, null, Order(titleId, userId));

        public bool Belongs(Guid titleId, Guid itemId, Guid userId) => Order(titleId, userId).Contains(itemId);

        public IReadOnlyList<Guid> Order(Guid titleId, Guid userId) => Titles(titleId).Select(t => t.Id).Where(id => !Hidden.Contains((userId, id))).ToList();
    }

    private static GroupSchedule On(params (Guid Title, int Year)[] titles) =>
        new() { Broadcasts = titles.Select(t => new BroadcastStart(t.Title, t.Year)).ToList() };

    private Guid Together(GroupSchedule? schedule, params Guid[] titles) =>
        _hub.Accept(Sam, _hub.Request(Joe, Sam, null, titles[0], "It", schedule: schedule, titles: titles.Select(t => new GroupTitle { Id = t, Name = "It" }).ToList()).Id).Id;

    private TitleView Title(Guid group, Guid title) => _hub.Groups(Joe).Single(g => g.Id == group).Titles!.Single(t => t.Id == title);

    private static DateTimeOffset At(string time) => DateTimeOffset.Parse(time, CultureInfo.InvariantCulture);

    [Fact]
    public void EveryoneHasTheSameDatesForWhatTheyCanWatch()
    {
        var ids = _library.Ids(Playlist);
        _library.Hidden.Add((Joe, ids[1]));
        var joes = _schedules.Parts(Playlist, 2027, Joe);
        Assert.Equal(new[] { ids[0], ids[2], ids[3], ids[4] }, joes.Select(p => p.Id));
        Assert.Equal(new DateOnly(2027, 3, 22), joes[1].Day);
        Assert.Equal(5, _schedules.Parts(Playlist, 2027, Sam).Count);
        // From another year, its own dates; nothing for a playlist that isn't open to them.
        Assert.Equal(new DateOnly(2028, 3, 13), _schedules.Parts(Playlist, 2028, Sam)[0].Day);
        ids.ForEach(id => _library.Hidden.Add((Sam, id)));
        Assert.Empty(_schedules.Parts(Playlist, 2027, Sam));
    }

    [Fact]
    public void OnlySomethingInReleaseOrderHasOne()
    {
        Assert.True(_schedules.Suits(Playlist));
        Assert.False(_schedules.Suits(Story));
        Assert.False(_schedules.Suits(Film));
        Assert.False(_schedules.Suits(Guid.NewGuid()));
        Assert.Equal("partner_broadcast_not_release_order", Assert.Throws<PartnerException>(() => Together(On((Story, 2027)), Story)).Said.Code);
        var group = Together(null, Playlist, Story);
        Assert.Equal("partner_broadcast_not_release_order", Assert.Throws<PartnerException>(() => _hub.ProposeSchedule(Joe, group, On((Playlist, 2027), (Story, 2027)))).Said.Code);
    }

    [Fact]
    public void AGroupsTitleOpensOnItsOwnDays()
    {
        var group = Together(On((Playlist, 2027)), Playlist);
        var ids = _library.Ids(Playlist);
        var title = Title(group, Playlist);
        Assert.Equal(ids[1], title.LockedFromId);
        Assert.Equal(At("2027-03-15T00:00:00Z"), title.OpensAt);
        Assert.Equal(new DateOnly(2027, 3, 15).DayNumber - new DateOnly(1970, 1, 1).DayNumber, title.OpensOn);
        // The playlist's own order: nothing to say about it.
        Assert.Null(title.Order);
        // Behind or not, the next opens on its day.
        _time.SetUtcNow(At("2027-03-15T08:00:00Z"));
        Assert.Equal(ids[2], Title(group, Playlist).LockedFromId);
        // What one of them watched ahead stays open to the others.
        _hub.Mark(Sam, new GroupRef[] { group }, ids.Take(3).ToList(), true);
        Assert.Equal(ids[3], Title(group, Playlist).LockedFromId);
        // Everything is out.
        _time.SetUtcNow(At("2027-04-15T08:00:00Z"));
        Assert.Null(Title(group, Playlist).LockedFromId);
    }

    [Fact]
    public void ItsOtherTitlesKeepTheGroupsPace()
    {
        var schedule = On((Playlist, 2028));
        schedule.Cadence = GroupSchedule.Weekly;
        schedule.Sequential = true;
        var group = Together(schedule, Playlist, Story, Mixed);
        // The playlist waits for its first day; the others go one after another at the group's pace.
        Assert.Equal(_library.Ids(Playlist)[0], Title(group, Playlist).LockedFromId);
        Assert.Equal(_library.Ids(Story)[1], Title(group, Story).LockedFromId);
        Assert.Null(Title(group, Story).OpensOn);
        Assert.Equal(_library.Ids(Mixed)[0], Title(group, Mixed).LockedFromId);
        // Everything at once for the others leaves the playlist its dates; taken out, they go with it.
        _hub.ProposeSchedule(Joe, group, On((Playlist, 2028)));
        _hub.Vote(Sam, group, _hub.Groups(Sam).Single().Pending!.Id, true);
        Assert.Null(Title(group, Story).LockedFromId);
        Assert.NotNull(Title(group, Playlist).LockedFromId);
        _hub.RemoveTitle(Joe, group, Playlist);
        // Nothing left for it to keep: no schedule at all.
        Assert.Null(_hub.Groups(Joe).Single().Schedule);
    }

    [Fact]
    public void AGroupWatchesInTheOrderTheyComeRound()
    {
        var group = Together(On((Mixed, 2027)), Mixed);
        var ids = _library.Ids(Mixed);
        // The film came out in the season's second week: between its second and third episodes, one a week.
        var order = new[] { ids[0], ids[1], ids[6], ids[2], ids[3], ids[4], ids[5] };
        Assert.Equal(order, Title(group, Mixed).Order);
        _hub.Mark(Joe, new GroupRef[] { group }, new[] { ids[0], ids[1] }, true);
        Assert.Equal(ids[6], _hub.Progress(Sam, Mixed).Single().NextId);
        Assert.Equal(ids[6], Title(group, Mixed).LockedFromId);
    }

    [Fact]
    public void EachGroupHasItsOwnYear()
    {
        var one = Together(On((Playlist, 2027)), Playlist);
        var two = Together(On((Playlist, 2028)), Playlist);
        var three = Together(null, Playlist);
        Assert.Equal(_library.Ids(Playlist)[1], Title(one, Playlist).LockedFromId);
        Assert.Equal(_library.Ids(Playlist)[0], Title(two, Playlist).LockedFromId);
        Assert.Null(Title(three, Playlist).LockedFromId);
    }

    private GroupRef Run(Guid group, Guid title, bool broadcast = false) =>
        _hub.Groups(Joe).Single(g => g.Id == group).Titles!.Single(t => t.Id == title && t.BroadcastYear is not null == broadcast).RunId;

    private IReadOnlyList<Guid> Watched(Guid group, Guid title, bool broadcast = false) =>
        _hub.Groups(Joe).Single(g => g.Id == group).Titles!.Single(t => t.Id == title && t.BroadcastYear is not null == broadcast).Mine;

    private void Agree(Guid group, GroupSchedule schedule)
    {
        _hub.ProposeSchedule(Joe, group, schedule);
        _hub.Vote(Sam, group, _hub.Groups(Sam).Single(g => g.Id == group).Pending!.Id, true);
    }

    private static GroupSchedule From(Guid title, int year, bool carry) => new() { Broadcasts = new() { new BroadcastStart(title, year, carry) } };

    [Fact]
    public void AGroupWatchesAPlaylistAtItsOwnPaceAndOnItsBroadcastSchedule()
    {
        var group = Together(null, Playlist);
        var ids = _library.Ids(Playlist);
        // One title: the group's own id says it all.
        Assert.Equal(new GroupRef(group), Run(group, Playlist));
        _hub.Mark(Joe, new GroupRef[] { group }, ids.Take(3).ToList());

        // Beside it, begun fresh: nothing watched, and only what has come round is out.
        Agree(group, From(Playlist, 2027, carry: false));
        var own = Run(group, Playlist);
        var broadcast = Run(group, Playlist, broadcast: true);
        Assert.Equal(new GroupRef(group, Playlist), own);
        Assert.Equal(new GroupRef(group, Playlist, true), broadcast);
        Assert.Equal(ids.Take(3), Watched(group, Playlist));
        Assert.Empty(Watched(group, Playlist, broadcast: true));
        var views = _hub.Groups(Joe).Single().Titles!;
        Assert.Null(views[0].LockedFromId);
        Assert.Equal(ids[1], views[1].LockedFromId);

        // Each counts for itself.
        _hub.Mark(Joe, new[] { broadcast }, new[] { ids[0] });
        _hub.SetResume(Joe, broadcast, ids[1], 90_000);
        _hub.PassBreak(Joe, broadcast, ids[0], true);
        views = _hub.Groups(Joe).Single().Titles!;
        Assert.Equal(ids.Take(3), views[0].Mine);
        Assert.Empty(views[0].Resume);
        Assert.Empty(views[0].BreaksPassed);
        Assert.Equal(new[] { ids[0] }, views[1].Mine);
        Assert.Equal(ids[1], views[1].Resume.Single().ItemId);
        Assert.Equal(new[] { ids[0] }, views[1].BreaksPassed);
        Assert.Equal(new (GroupRef, Guid?)[] { (own, ids[3]), (broadcast, ids[1]) }, _hub.Progress(Sam, Playlist).Select(p => (p.RunId, p.NextId)));

        // Taken off it: its own pace carries on as it was, and another start is fresh again.
        Agree(group, new GroupSchedule());
        Assert.Equal(new GroupRef(group), Run(group, Playlist));
        Assert.Equal(ids.Take(3), Watched(group, Playlist));
        Agree(group, From(Playlist, 2028, carry: false));
        Assert.Empty(Watched(group, Playlist, broadcast: true));
    }

    [Fact]
    public void ABroadcastScheduleCanCarryOnFromWhatWasWatched()
    {
        var group = Together(null, Playlist);
        var ids = _library.Ids(Playlist);
        _hub.Mark(Joe, new GroupRef[] { group }, ids.Take(2).ToList());
        Agree(group, From(Playlist, 2027, carry: true));
        Assert.Equal(ids.Take(2), Watched(group, Playlist, broadcast: true));
        Assert.Equal(ids.Take(2), Watched(group, Playlist));
        // Only a change of year: nothing starts over, and nothing is copied again.
        _hub.Mark(Joe, new[] { Run(group, Playlist) }, new[] { ids[2] });
        Agree(group, From(Playlist, 2028, carry: true));
        Assert.Equal(ids.Take(2), Watched(group, Playlist, broadcast: true));
        // The group's own pace alone taken away; then the broadcast schedule is all there is, and goes back to it.
        _hub.RemoveTitle(Joe, group, Playlist, broadcast: false);
        Assert.Equal(2028, _hub.Groups(Joe).Single().Titles!.Single().BroadcastYear);
        Agree(group, new GroupSchedule());
        Assert.Equal(ids.Take(2), Watched(group, Playlist));
    }

    [Fact]
    public void WithNothingWatchedYetTheBroadcastScheduleTakesItsPlace()
    {
        var group = Together(null, Playlist);
        Agree(group, From(Playlist, 2027, carry: false));
        Assert.Equal(2027, _hub.Groups(Joe).Single().Titles!.Single().BroadcastYear);
        // The group's own pace can be added beside it, nothing watched in it.
        _hub.Mark(Joe, new GroupRef[] { group }, new[] { _library.Ids(Playlist)[0] });
        _hub.AddTitle(Joe, group, Playlist, "It");
        Assert.Empty(Watched(group, Playlist));
        Assert.Single(Watched(group, Playlist, broadcast: true));
        Assert.Equal("It", _hub.Request(Joe, null, "someone", Playlist, "It", group).Titles!.Single().Name);
    }

    [Fact]
    public void AnEpisodeInTwoPlaylistsIsWatchedInEach()
    {
        var ids = _library.Ids(Playlist);
        var other = _library.Add(ids.Take(3));
        var group = Together(null, Playlist, other);
        var one = Run(group, Playlist);
        var two = Run(group, other);
        _hub.Mark(Joe, new[] { one }, new[] { ids[0] });
        Assert.Equal(new[] { ids[0] }, Watched(group, Playlist));
        Assert.Empty(Watched(group, other));
        Assert.Equal(ids[0], _hub.Progress(Sam, other).Single().NextId);
        // Said only for the group: where it's next, else the first that has it.
        _hub.MarkTogether(Joe, ids[0], group);
        Assert.Equal(new[] { ids[0] }, Watched(group, other));
        _hub.MarkTogether(Joe, ids[1], two);
        Assert.Equal(ids.Take(2), Watched(group, other));
        Assert.Equal(new[] { ids[0] }, Watched(group, Playlist));
        // A playback together counts in the one it was started in.
        _hub.SessionFor(Joe, two, "live");
        _hub.RecordLive(ids[2], new[] { Joe, Sam }, "live");
        Assert.Equal(ids.Take(3), Watched(group, other));
        Assert.Equal(new[] { ids[0] }, Watched(group, Playlist));
        // Its own numbers: each title by itself, an episode watched in both once.
        var stats = _hub.Stats(Joe, group, TimeSpan.Zero);
        Assert.Equal(3, stats.Parts);
        Assert.Equal(new[] { 0, 3 }, stats.Titles.Select(t => t.Everyone));
        Assert.Equal(new[] { 1, 0 }, stats.Titles.Select(t => t.Some));
    }

    [Fact]
    public void OneTitleAfterAnotherGoesByEachOnesOwnProgress()
    {
        var ids = _library.Ids(Playlist);
        var other = _library.Add(ids.Take(3));
        var schedule = new GroupSchedule { Cadence = GroupSchedule.Weekly, Sequential = true };
        var group = Together(schedule, other, Playlist);
        // The first title done: the second begins at its own beginning, though the same episodes were watched in the first.
        _time.Advance(TimeSpan.FromDays(1));
        _hub.Mark(Joe, new[] { Run(group, other) }, ids.Take(3).ToList());
        _time.Advance(TimeSpan.FromDays(8));
        Assert.Null(Title(group, other).LockedFromId);
        Assert.Equal(ids[1], Title(group, Playlist).LockedFromId);
    }

    [Fact]
    public void AGroupsProgressIsNamedByItsTitle()
    {
        var group = Guid.NewGuid();
        foreach (var r in new[] { new GroupRef(group), new GroupRef(group, Playlist), new GroupRef(group, Playlist, true) })
        {
            Assert.Equal(r, GroupRef.Parse(r.ToString()));
            Assert.Equal(r, System.Text.Json.JsonSerializer.Deserialize<GroupRef>(System.Text.Json.JsonSerializer.Serialize(r)));
        }

        Assert.Equal($"{group:D}~{Playlist:D}~broadcast", new GroupRef(group, Playlist, true).ToString());
        Assert.False(GroupRef.TryParse($"{group}~nonsense", null, out _));
        Assert.False(GroupRef.TryParse(null, null, out _));
    }
}
