using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Partners;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>A group's own copy of a playlist the Watch Order plugin keeps for each person: made, used and deleted as groups come and go.</summary>
public class GroupCopyTests
{
    private const string Order = "Release order";
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Sam = Guid.NewGuid();
    private static readonly Guid Kim = Guid.NewGuid();
    private static readonly Guid[] Parts = { Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid() };

    private readonly Storage _storage = new();
    private readonly Copies _copies = new();
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-01T18:00:00Z"));
    private readonly List<(Guid Group, Guid From, Guid To)> _moved = new();
    private readonly Guid _joes = Guid.NewGuid();
    private readonly Guid _sams = Guid.NewGuid();
    private readonly Guid _handmade = Guid.NewGuid();

    public GroupCopyTests()
    {
        _copies.Playlists[_joes] = (Order, null, Joe);
        _copies.Playlists[_sams] = (Order, null, Sam);
        _copies.Playlists[_handmade] = (null, null, Joe);
    }

    private PartnerHub Hub() => new(_storage, new People(), new Watch(), _time, null, _copies, (g, a, b) => _moved.Add((g, a, b)));

    private static Guid Together(PartnerHub hub, params Guid[] titles) =>
        hub.Accept(Sam, hub.Request(Joe, Sam, null, titles[0], "It", titles: titles.Select(t => new GroupTitle { Id = t, Name = "It" }).ToList()).Id).Id;

    [Fact]
    public void AGroupHasItsOwnCopyAsSoonAsItIsMade()
    {
        var hub = Hub();
        hub.Request(Joe, Sam, null, _joes, "It");
        Assert.Empty(_copies.OfGroups);
        var view = hub.Accept(Sam, hub.Incoming(Sam).Single().Id);
        var copy = Assert.Single(_copies.OfGroups);
        Assert.Equal(copy, view.Titles!.Single().Id);
        Assert.Equal(copy, view.SeriesId);
        Assert.Equal(new[] { Joe, Sam }, _copies.Shares[copy]);
        // Each is told their own playlist of it, where their page's Individual is.
        Assert.Equal(_joes, hub.Groups(Joe).Single().Titles!.Single().OwnId);
        Assert.Equal(_sams, hub.Groups(Sam).Single().Titles!.Single().OwnId);
    }

    [Fact]
    public void AnyonesPlaylistOfTheSameListIsTheSameTitle()
    {
        var hub = Hub();
        var group = Together(hub, _joes, _handmade);
        hub.AddTitle(Sam, group, _sams, "It");
        Assert.Equal(2, hub.Groups(Sam).Single().Titles!.Count);
        // One made by hand is shared as it is.
        Assert.Contains(hub.Groups(Sam).Single().Titles!, t => t.Id == _handmade && t.OwnId is null);
        Assert.Single(_copies.OfGroups);
        // Both people's at once, too.
        var both = Together(hub, _joes, _sams);
        Assert.Single(hub.Groups(Joe).Single(g => g.Id == both).Titles!);
    }

    [Fact]
    public void ItGoesWithTheTitleAndWithTheGroup()
    {
        var hub = Hub();
        var group = Together(hub, _handmade);
        hub.AddTitle(Joe, group, _joes, "It");
        var copy = Assert.Single(_copies.OfGroups);
        hub.RemoveTitle(Sam, group, copy);
        Assert.Empty(_copies.OfGroups);
        hub.AddTitle(Joe, group, _joes, "It");
        Assert.Single(_copies.OfGroups);
        hub.Leave(Sam, group);
        Assert.Empty(_copies.OfGroups);
        // Nobody's own was touched.
        Assert.Equal(3, _copies.Playlists.Count);
    }

    [Fact]
    public void AGroupFromBeforeKeepsEverythingItHad()
    {
        // The plugin doesn't mark its playlists yet: shared as they are.
        _copies.Playlists[_joes] = (null, null, Joe);
        var hub = Hub();
        var group = Together(hub, _joes);
        Assert.Empty(_copies.OfGroups);
        hub.Mark(Sam, new GroupRef[] { new(group, _joes) }, new[] { Parts[0] }, true);
        // Updated since: the next look (within the hour) makes the copy.
        _copies.Playlists[_joes] = (Order, null, Joe);
        _time.Advance(TimeSpan.FromMinutes(61));
        var title = hub.Groups(Sam).Single().Titles!.Single();
        Assert.Equal(Assert.Single(_copies.OfGroups), title.Id);
        Assert.Equal(new[] { Parts[0] }, title.Mine);
        Assert.Equal((group, _joes, title.Id), Assert.Single(_moved));
    }

    [Fact]
    public void ACopyWhoseListGoesByItsIdNowIsStillTheSameOne()
    {
        var hub = Hub();
        Together(hub, _joes);
        var copy = Assert.Single(_copies.OfGroups);
        foreach (var (id, p) in _copies.Playlists.Where(p => p.Value.List is not null).ToList())
        {
            _copies.Playlists[id] = p with { List = "release-order" };
        }

        _time.Advance(TimeSpan.FromMinutes(61));
        var title = hub.Groups(Joe).Single().Titles!.Single();
        Assert.Equal((copy, _joes), (title.Id, title.OwnId!.Value));
        Assert.Equal(copy, Assert.Single(_copies.OfGroups));
    }

    [Fact]
    public void ADeletedCopyIsMadeAgainWithTheGroupsRecord()
    {
        var hub = Hub();
        var group = Together(hub, _joes);
        var copy = Assert.Single(_copies.OfGroups);
        hub.Mark(Joe, new GroupRef[] { new(group, copy) }, new[] { Parts[0], Parts[1] }, true);
        _copies.Playlists.Remove(copy);
        _time.Advance(TimeSpan.FromMinutes(61));
        var title = hub.Groups(Joe).Single().Titles!.Single();
        Assert.NotEqual(copy, title.Id);
        Assert.Equal(2, title.Mine.Count);
    }

    [Fact]
    public void SomeoneJoiningLaterCanOpenItAndEachGroupHasItsOwn()
    {
        var hub = Hub();
        var group = Together(hub, _joes);
        var copy = Assert.Single(_copies.OfGroups);
        hub.Request(Joe, Kim, null, copy, "It", groupId: group);
        hub.Accept(Kim, hub.Incoming(Kim).Single().Id);
        Assert.Contains(PlaylistShare(copy, Kim), _storage.State.PlaylistShares);
        // A second group started from the first one's page has a copy of its own.
        Together(hub, copy);
        Assert.Equal(2, _copies.OfGroups.Count);
        // Someone with none of their own is told so.
        Assert.Null(hub.Groups(Kim).Single().Titles!.Single().OwnId);
    }

    private static string PlaylistShare(Guid title, Guid user) => title.ToString("N") + ":" + user.ToString("N");

    private sealed class Storage : IPartnerStorage
    {
        public PartnerState State { get; private set; } = new();

        public PartnerState Load() => State;

        public void Save(PartnerState state) => State = state;
    }

    private sealed class People : IPartnerDirectory
    {
        private readonly Dictionary<Guid, string> _names = new() { [Joe] = "joe", [Sam] = "sam", [Kim] = "kim" };

        public IReadOnlyList<(Guid Id, string Name)> Users() => _names.Select(p => (p.Key, p.Value)).ToList();

        public (Guid Id, string Name)? Find(string name) => _names.Where(p => p.Value == name).Select(p => ((Guid, string)?)(p.Key, p.Value)).FirstOrDefault();

        public string? NameOf(Guid id) => _names.GetValueOrDefault(id);

        public bool AdminPrivate(Guid id) => false;
    }

    /// <summary>Every title holds the same three parts; nobody watched anything of their own; what isn't shared is hidden.</summary>
    private sealed class Watch : IWatchState
    {
        private readonly HashSet<(Guid, Guid)> _shared = new();

        public ShowProgress Progress(Guid userId, Guid titleId) => new(Array.Empty<Guid>(), null, Parts[0], Parts);

        public bool Belongs(Guid titleId, Guid itemId, Guid userId) => Parts.Contains(itemId);

        public bool HiddenFrom(Guid titleId, Guid userId) => !_shared.Contains((titleId, userId));

        public void ShareWith(Guid titleId, Guid userId) => _shared.Add((titleId, userId));

        public void Unshare(Guid titleId, Guid userId) => _shared.Remove((titleId, userId));
    }

    private sealed class Copies : IGroupCopies
    {
        public Dictionary<Guid, (string? List, Guid? Group, Guid Owner)> Playlists { get; } = new();

        public Dictionary<Guid, IReadOnlyList<Guid>> Shares { get; } = new();

        public List<Guid> OfGroups => Playlists.Where(p => p.Value.Group is not null).Select(p => p.Key).ToList();

        public string? ListOf(Guid titleId) => Playlists.GetValueOrDefault(titleId).List;

        public bool IsCopyOf(Guid titleId, Guid groupId) => Playlists.GetValueOrDefault(titleId).Group == groupId;

        public bool Exists(Guid titleId) => Playlists.ContainsKey(titleId);

        public IReadOnlyDictionary<string, Guid> Own(Guid userId) =>
            Playlists.Where(p => p.Value.Owner == userId && p.Value.List is not null && p.Value.Group is null).ToDictionary(p => p.Value.List!, p => p.Key);

        public Guid? Make(Guid sourceId, Guid groupId, IReadOnlyList<Guid> members)
        {
            var id = Guid.NewGuid();
            Playlists[id] = (ListOf(sourceId), groupId, Guid.Empty);
            Shares[id] = members;
            return id;
        }

        public void DeleteUnused(IReadOnlySet<Guid> used)
        {
            foreach (var id in OfGroups.Where(id => !used.Contains(id)))
            {
                Playlists.Remove(id);
            }
        }
    }
}
