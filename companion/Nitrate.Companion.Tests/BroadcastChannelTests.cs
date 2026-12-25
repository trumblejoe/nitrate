using System.Globalization;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Channels;
using Nitrate.Companion.Partners;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Channels at broadcast pace: their guide, who sees what, and watch groups following one.</summary>
public class BroadcastChannelTests
{
    private static readonly Guid Admin = Guid.NewGuid();
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Sam = Guid.NewGuid();
    private static readonly Guid Playlist = Guid.NewGuid();
    private static readonly Guid Story = Guid.NewGuid();

    // Monday 8 March 2027, noon: the day the first title comes round.
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2027-03-08T12:00:00Z", CultureInfo.InvariantCulture));
    private readonly Library _library = new();
    private readonly ChannelStorage _channels = new();
    private readonly GroupStorage _groups = new();
    private readonly ChannelHub _hub;

    public BroadcastChannelTests() => _hub = new ChannelHub(_channels, _library, _time, TimeZoneInfo.Utc);

    private sealed class ChannelStorage : IChannelStorage
    {
        public Dictionary<Guid, StoredChannel> Saved { get; } = new();

        public IEnumerable<StoredChannel> LoadAll() => Saved.Values;

        public void Save(StoredChannel channel) => Saved[channel.Id] = channel;

        public void Delete(Guid id) => Saved.Remove(id);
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

    /// <summary>A playlist of five weekly episodes from Monday 10 March 1997 (two on the fourth night), and one in story order.</summary>
    private sealed class Library : IChannelLibrary, IWatchState
    {
        public List<BroadcastTitle> Weekly { get; } = new[] { 0, 7, 14, 21, 21 }.Select(d => new BroadcastTitle(Guid.NewGuid(), new DateOnly(1997, 3, 10).AddDays(d), Playlist, 1, 45 * 60_000)).ToList();

        public HashSet<(Guid User, Guid Item)> Hidden { get; } = new();

        public IReadOnlyList<PlayItem> Expand(ChannelSource source) => Titles(source).Select(t => new PlayItem(t.Id, t.RuntimeMs)).ToList();

        public IReadOnlyList<BroadcastTitle> Titles(ChannelSource source) =>
            source.Id == Playlist ? Weekly
            : source.Id == Story ? new[] { 0, 9, 2, 7, 1, 8 }.Select(y => new BroadcastTitle(Guid.NewGuid(), new DateOnly(2000 + y, 6, 1))).ToList()
            : new List<BroadcastTitle>();

        public bool CanSee(Guid itemId, Guid userId) => !Hidden.Contains((userId, itemId));

        public ProgramLabel? Describe(Guid itemId) => new("Title", null, "Episode");

        public ShowProgress Progress(Guid userId, Guid titleId) => new(Array.Empty<Guid>(), null, null, Order(titleId, userId));

        public bool Belongs(Guid titleId, Guid itemId, Guid userId) => Order(titleId, userId).Contains(itemId);

        public IReadOnlyList<Guid> Order(Guid titleId, Guid userId) => titleId == Playlist ? Weekly.Select(t => t.Id).ToList() : Array.Empty<Guid>();
    }

    private static ChannelEdit Edit(int? year = 2027, Guid? source = null) =>
        new("Broadcast", 4, new[] { new ChannelSource(SourceKind.Playlist, source ?? Playlist, "The playlist") }, ChannelMix.Rotate, 0, null, true, null, year);

    private PartnerHub Partners() => new(_groups, new People(), new BroadcastWatchState(_library, _hub, id => id == Admin), _time);

    private Guid Together(PartnerHub hub, Guid title, GroupSchedule? schedule = null) =>
        hub.Accept(Sam, hub.Request(Joe, Sam, null, title, "It", schedule: schedule).Id).Id;

    private static DateTimeOffset At(string time) => DateTimeOffset.Parse(time, CultureInfo.InvariantCulture);

    [Fact]
    public void TheGuideHasEachDaysTitlesFromTheEvening()
    {
        var c = _hub.Create(Edit(), Admin, true);
        Assert.Empty(c.Playout.Programs);
        Assert.Equal(_library.Weekly[0].Id, _hub.Tune(c.Id, Joe, false, 5).Single().ItemId);
        _time.SetUtcNow(At("2027-03-28T12:00:00Z"));
        var week = _hub.Guide(Joe, false, At("2027-03-29T00:00:00Z"), At("2027-03-30T00:00:00Z")).Single().Programs;
        Assert.Equal(new[] { At("2027-03-29T20:00:00Z"), At("2027-03-29T20:45:00Z") }, week.Select(p => p.Start));
        Assert.Equal(_library.Weekly.Skip(3).Select(t => t.Id), week.Select(p => p.ItemId));
        // Never the round-the-clock schedule.
        Assert.Empty(_channels.Saved[c.Id].Playout.Programs);
    }

    [Fact]
    public void ItsPartsAreForWhoeverCanWatchThem()
    {
        var c = _hub.Create(Edit() with { Everyone = false, Users = new[] { Joe } }, Admin, true);
        _library.Hidden.Add((Joe, _library.Weekly[1].Id));
        var parts = _hub.Broadcast(c.Id, Joe);
        Assert.Equal(new[] { 0, 2, 3, 4 }.Select(i => _library.Weekly[i].Id), parts.Select(p => p.Id));
        Assert.Equal(new DateOnly(2027, 3, 22), parts[1].Day);
        Assert.Empty(_hub.Broadcast(c.Id, Sam));
        Assert.Equal(5, _hub.Broadcast(c.Id, Admin, true).Count);
    }

    [Fact]
    public void ANewStartYearMovesTheDates()
    {
        var c = _hub.Create(Edit(), Admin, true);
        Assert.Equal(new DateOnly(2027, 3, 8), _hub.Broadcast(c.Id, Joe)[0].Day);
        _hub.Update(c.Id, Edit(2028), true);
        Assert.Equal(new DateOnly(2028, 3, 13), _hub.Broadcast(c.Id, Joe)[0].Day);
    }

    [Fact]
    public void OnlyOnePlaylistOrShowInReleaseOrderFollowsBroadcastPace()
    {
        string Refused(ChannelEdit e) => Assert.Throws<ChannelException>(() => _hub.Create(e, Admin, true)).Said.Code;
        Assert.Equal("channel_broadcast_not_release_order", Refused(Edit(source: Story)));
        Assert.Equal("channel_broadcast_one_source", Refused(Edit() with { Sources = Edit().Sources.Concat(Edit(source: Story).Sources).ToList() }));
        Assert.Equal("channel_broadcast_year", Refused(Edit(1200)));
        Assert.Empty(_channels.Saved);
        Assert.Equal(ChannelError.NotAdmin, Assert.Throws<ChannelException>(() => _hub.Preview(Edit().Sources[0], 2027, false)).Error);
        Assert.False(_hub.Preview(Edit(source: Story).Sources[0], 2027, true).Suits);
        Assert.Equal(new BroadcastPreview(true, 5, new DateOnly(2027, 3, 8), new DateOnly(2027, 3, 29)), _hub.Preview(Edit().Sources[0], 2027, true));
        // An ordinary channel stays one, and the other way about.
        var c = _hub.Create(Edit(), Admin, true);
        Assert.Equal("channel_broadcast_kind_stays", Assert.Throws<ChannelException>(() => _hub.Update(c.Id, Edit(null), true)).Said.Code);
    }

    [Fact]
    public void AGroupFollowsTheChannelsDates()
    {
        var c = _hub.Create(Edit(), Admin, true);
        var hub = Partners();
        var group = Together(hub, c.Id);
        var ids = _library.Weekly.Select(t => t.Id).ToList();
        var view = hub.Groups(Joe).Single();
        Assert.Equal(GroupSchedule.Broadcast, view.Schedule!.Cadence);
        var title = view.Titles!.Single();
        Assert.Equal(ids[1], title.LockedFromId);
        Assert.Equal(At("2027-03-15T00:00:00Z"), title.OpensAt);
        Assert.Equal(new DateOnly(2027, 3, 15).DayNumber - new DateOnly(1970, 1, 1).DayNumber, title.OpensOn);
        // Behind or not, the next opens on its day.
        _time.SetUtcNow(At("2027-03-15T08:00:00Z"));
        Assert.Equal(ids[2], hub.Groups(Joe).Single().Titles!.Single().LockedFromId);
        // What one of them watched ahead stays open to the others.
        hub.Mark(Sam, new[] { group }, ids.Take(3).ToList(), true);
        Assert.Equal(ids[3], hub.Groups(Joe).Single().Titles!.Single().LockedFromId);
        // Everything is out.
        _time.SetUtcNow(At("2027-04-15T08:00:00Z"));
        Assert.Null(hub.Groups(Joe).Single().Titles!.Single().LockedFromId);
    }

    [Fact]
    public void AGroupsChannelIsAGroupOfItsOwnWithItsOwnRecord()
    {
        var c = _hub.Create(Edit(), Admin, true);
        var hub = Partners();
        var usual = Together(hub, Playlist, new GroupSchedule { Cadence = GroupSchedule.Weekly, Locked = true });
        hub.Mark(Joe, new[] { usual }, new[] { _library.Weekly[0].Id, _library.Weekly[1].Id }, true);
        hub.AddTitle(Joe, usual, c.Id, "Broadcast");
        hub.AddTitle(Sam, usual, c.Id, "Broadcast");
        var groups = hub.Groups(Sam);
        Assert.Equal(2, groups.Count);
        var own = groups.Single(g => g.Id != usual);
        Assert.Equal(c.Id, own.Titles!.Single().Id);
        Assert.Equal("joe", own.Others.Single().Name);
        Assert.True(own.Schedule!.Locked);
        // What was watched of the playlist doesn't count on the channel, nor the other way about.
        Assert.Empty(hub.Progress(Sam, c.Id).Single().Watched);
        hub.Mark(Joe, new[] { own.Id }, new[] { _library.Weekly[0].Id }, true);
        Assert.Single(hub.Progress(Sam, c.Id).Single().Watched);
        Assert.Equal(2, hub.Progress(Sam, Playlist).Single().Watched.Count);
        // Nothing else goes in it, and its dates stay the channel's whatever is asked.
        Assert.Equal("partner_broadcast_alone", Assert.Throws<PartnerException>(() => hub.AddTitle(Joe, own.Id, Playlist, "It")).Said.Code);
        hub.ProposeSchedule(Joe, own.Id, new GroupSchedule { Cadence = GroupSchedule.Daily, Together = true });
        hub.Vote(Sam, own.Id, hub.Groups(Sam).Single(g => g.Id == own.Id).Pending!.Id, true);
        var schedule = hub.Groups(Sam).Single(g => g.Id == own.Id).Schedule!;
        Assert.Equal(GroupSchedule.Broadcast, schedule.Cadence);
        Assert.True(schedule.Together);
        // And no other group can ask for the channel's dates.
        Assert.Throws<PartnerException>(() => hub.ProposeSchedule(Joe, usual, new GroupSchedule { Cadence = GroupSchedule.Broadcast }));
    }

    [Fact]
    public void AMemberTheChannelIsNotForIsToldApart()
    {
        var c = _hub.Create(Edit() with { Everyone = false, Users = new[] { Joe } }, Admin, true);
        var hub = Partners();
        Together(hub, c.Id);
        var reach = hub.Groups(Joe).Single().Titles!.Single().Reach.Single();
        Assert.Equal(("sam", 0), (reach.Name, reach.Parts));
    }
}
