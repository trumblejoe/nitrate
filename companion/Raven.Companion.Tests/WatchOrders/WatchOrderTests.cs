using System.IO.Compression;
using System.Net;
using System.Text;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Playlists;
using Raven.Companion.Storage;
using Raven.Companion.WatchOrders;
using Xunit;

namespace Raven.Companion.Tests.WatchOrders;

/// <summary>Playlists kept in watch orders: whole or from the next unwatched title, followed and left, and taken over from the old plugin. Made-up titles only.</summary>
public sealed class WatchOrderTests : IDisposable
{
    private const string ReleaseName = "Island Release";
    private const string StoryName = "Island Story";

    /// <summary>Their ids, as inside their files.</summary>
    private const string Release = "b02e30b2-9810-4053-a0b6-ceb47ddcff43";
    private const string Story = "fa8ed93d-964b-439c-ada6-52670db1fc4e";
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Sam = Guid.NewGuid();
    private readonly string _folder = Directory.CreateTempSubdirectory("orders").FullName;
    private readonly Shelf _shelf = new();
    private readonly WatchOrderStore _store = new(null);
    private readonly CompanionDb _db;
    private readonly PlaylistRecordBook _records;
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-28T12:00:00Z"));
    private bool _oldRuns;

    public WatchOrderTests()
    {
        _db = new CompanionDb(Path.Combine(_folder, "companion.db"));
        _records = new PlaylistRecordBook(_db);
        List("island-release-order", $"# id: {Release}\nplaylist: {ReleaseName}\ndescription: As it came out.\n@ Island (2010)\nS01E01-E03\nbreak: 1 week\nmovie: Island Film (2012) | raven:mv-00000001\n@ Island (2010)\nS02E01");
        List("island-story", $"# id: {Story}\nplaylist: {StoryName}\nmovie: Island Film (2012) | raven:mv-00000001\n@ Island (2010)\nS01E01-E03");
    }

    private Guid[] Whole => [_shelf.Episodes[0], _shelf.Episodes[1], _shelf.Episodes[2], _shelf.Film];

    public void Dispose()
    {
        _db.Dispose();
        Directory.Delete(_folder, true);
    }

    [Fact]
    public async Task FollowingAnOrderMakesThePlaylistAndLeavingItDeletesIt()
    {
        var keeper = On();
        var order = await keeper.FollowAsync(Joe, Release, true, default);
        Assert.True(order!.Following);
        // S02E01 isn't in the library.
        Assert.Equal((5, 4), (order.Titles, order.Here));
        var playlist = Assert.Single(_shelf.All.Values);
        Assert.Equal((order.PlaylistId, Release, Joe), (playlist.Id, playlist.List, playlist.Owner));
        Assert.Equal(Whole, playlist.Items);
        Assert.Equal("As it came out.", _shelf.Descriptions[playlist.Id]);

        Assert.False((await keeper.FollowAsync(Joe, Release, false, default))!.Following);
        Assert.Empty(_shelf.All);
        Assert.Null(await keeper.FollowAsync(Joe, "No such order", true, default));
    }

    [Fact]
    public async Task BreaksRecommendedAndForAdminsWhatIsMissing()
    {
        var keeper = On();
        _store.Settings = _store.Settings with { Recommended = [Release] };
        var id = (await keeper.FollowAsync(Joe, Release, true, default))!.PlaylistId!.Value;
        await keeper.FollowAsync(Sam, Story, true, default);
        var guide = Assert.Single(keeper.Guides(Joe, admin: true));
        Assert.Equal((id, true, 1), (guide.PlaylistId, guide.Recommended, guide.Missing));
        Assert.Equal(new PlacedBreak(_shelf.Episodes[2], 1, "Week"), Assert.Single(guide.Breaks));
        Assert.Equal(0, Assert.Single(keeper.Guides(Joe, admin: false)).Missing);
        _store.Settings = _store.Settings with { HideMissing = [Release] };
        Assert.Equal(0, Assert.Single(keeper.Guides(Joe, admin: true)).Missing);
    }

    [Fact]
    public async Task ItIsWholeUnlessItsOwnerStartsAtTheNextTitle()
    {
        var keeper = On();
        var id = (await keeper.FollowAsync(Joe, Release, true, default))!.PlaylistId!.Value;
        _shelf.Marks.UnionWith([_shelf.Episodes[0], _shelf.Film]);
        await keeper.RunAsync(default);
        Assert.Equal(Whole, _shelf.All[id].Items);

        // Watched further down stays in its place; what's playing isn't taken from under anyone.
        await keeper.StartAtNextAsync(Joe, true, default);
        Assert.Equal(Whole[1..], _shelf.All[id].Items);
        _shelf.Marks.Add(_shelf.Episodes[1]);
        _shelf.Now.Add(_shelf.Episodes[1]);
        await keeper.WatchedAsync(Joe, default);
        Assert.Equal(Whole[1..], _shelf.All[id].Items);
        _shelf.Now.Clear();
        await keeper.WatchedAsync(Joe, default);
        Assert.Equal(Whole[2..], _shelf.All[id].Items);

        // Whole again: what was taken off is watched in the playlist, the film further on isn't.
        await keeper.StartAtNextAsync(Joe, false, default);
        Assert.Equal(Whole, _shelf.All[id].Items);
        Assert.Equal(Whole[..2], _records.Get(Joe, id)!.Watched);
    }

    [Fact]
    public async Task OnesDeletedInJellyfinStayDeletedButManyGoneAtOnceComeBack()
    {
        var keeper = On();
        await keeper.FollowAsync(Joe, Release, true, default);
        await keeper.FollowAsync(Joe, Story, true, default);
        await keeper.FollowAsync(Sam, Release, true, default);
        await keeper.FollowAsync(Sam, Story, true, default);
        _shelf.All.Remove(_shelf.All.Values.Single(p => p.Owner == Joe && p.List == Story).Id);
        await keeper.RunAsync(default);
        Assert.Equal(3, _shelf.All.Count);
        Assert.Equal([Release], _store.Of(Joe).Lists);

        await keeper.FollowAsync(Joe, Story, true, default);
        _shelf.All.Clear();
        await keeper.RunAsync(default);
        Assert.Equal(4, _shelf.All.Count);
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task OneBroughtBackCarriesOnWhereItWasAndNobodyElsesIsTouched(bool deletedInJellyfin)
    {
        var keeper = On();
        var mine = (await keeper.FollowAsync(Joe, Release, true, default))!.PlaylistId!.Value;
        var sams = (await keeper.FollowAsync(Sam, Release, true, default))!.PlaylistId!.Value;
        _records.Stopped(Joe, mine, Whole[0], 1, 1, true, 5);
        _records.Stopped(Joe, mine, Whole[1], 600_000, 3_000_000, false, 6);
        if (deletedInJellyfin)
        {
            _shelf.All.Remove(mine);
            await keeper.RunAsync(default);
        }
        else
        {
            await keeper.FollowAsync(Joe, Release, false, default);
        }

        Assert.Equal(sams, Assert.Single(_shelf.All.Values).Id);
        Assert.Equal([Release], _store.Of(Sam).Lists);

        var again = (await keeper.FollowAsync(Joe, Release, true, default))!.PlaylistId!.Value;
        Assert.NotEqual(mine, again);
        var record = _records.Get(Joe, again)!;
        Assert.Equal((Whole[0], Whole[1], 600_000), (Assert.Single(record.Watched), record.LastId!.Value, record.Resume[Whole[1]]));
        Assert.Null(_records.Get(Sam, sams));
    }

    [Fact]
    public async Task ALibraryThatIsAwayEmptiesNothing()
    {
        var keeper = On();
        var id = (await keeper.FollowAsync(Joe, Release, true, default))!.PlaylistId!.Value;
        _shelf.Away = true;
        await keeper.RunAsync(default);
        Assert.Equal(Whole, _shelf.All[id].Items);
        Assert.Equal([Release], _store.Of(Joe).Lists);
    }

    [Fact]
    public async Task ACollectionsOrdersAreThoseMostlyMadeOfIt()
    {
        List("harbour-order", "# id: 0b52f9d5-32ff-4dec-bfc7-093cdeb648f6\nplaylist: Harbour Release\nmovie: Harbour Film (2015)\nmovie: Island Film (2012) | raven:mv-00000001");
        var keeper = On();
        await keeper.RunAsync(default);
        Assert.Equal(["0b52f9d5-32ff-4dec-bfc7-093cdeb648f6", Release, Story], keeper.Orders(Joe).Select(o => o.Id));
        Assert.Equal([Release, Story], keeper.Orders(Joe, new HashSet<Guid> { _shelf.Film, _shelf.Show }).Select(o => o.Id));

        // Someone who can't see the film is told of nothing they lack, and not of an order they have nothing of.
        _shelf.Hidden[Sam] = [_shelf.Film];
        Assert.Equal((3, 3), keeper.Orders(Sam).Where(o => o.Id == Release).Select(o => (o.Titles, o.Here)).Single());
    }

    [Fact]
    public async Task AListGivenAnotherNameKeepsItsFollowersAndTheirPlace()
    {
        var keeper = On();
        _store.Settings = _store.Settings with { Recommended = [Release] };
        var mine = (await keeper.FollowAsync(Joe, Release, true, default))!.PlaylistId!.Value;
        var sams = (await keeper.FollowAsync(Sam, Release, true, default))!.PlaylistId!.Value;
        var group = _shelf.Add(Release, Guid.Empty);
        await keeper.RunAsync(default);
        _records.Stopped(Joe, mine, Whole[0], 1, 1, true, 5);
        // Sam named theirs, and it stays.
        _shelf.Names[sams] = "Sam's islands";

        var file = Path.Combine(_folder, "lists", "island-release-order.txt");
        File.WriteAllText(file, File.ReadAllText(file).Replace(ReleaseName, "The Islands as Released", StringComparison.Ordinal));
        keeper.LookAgain();
        await keeper.RunAsync(default);
        var order = keeper.Orders(Joe).Single(o => o.Id == Release);
        Assert.Equal(("The Islands as Released", true, true, mine, 1), (order.Name, order.Following, order.Recommended, order.PlaylistId, order.Watched));
        Assert.Equal(3, _shelf.All.Count);
        Assert.Equal(["The Islands as Released", "Sam's islands", "The Islands as Released"], new[] { mine, sams, group }.Select(p => _shelf.Names[p]));
    }

    [Fact]
    public async Task NothingIsTakenOverUntilTheListsAreHere()
    {
        File.WriteAllText(Path.Combine(_folder, "old.xml"), $"<PluginConfiguration><EnabledLists><string>{ReleaseName}</string></EnabledLists></PluginConfiguration>");
        Directory.Move(Path.Combine(_folder, "lists"), Path.Combine(_folder, "away"));
        var keeper = Keeper();
        await keeper.RunAsync(default);
        Assert.False(_store.Settings.TookOver);
        Directory.Move(Path.Combine(_folder, "away"), Path.Combine(_folder, "lists"));
        keeper.LookAgain();
        await keeper.RunAsync(default);
        Assert.Equal([Release], _store.Of(Joe).Lists);
    }

    [Fact]
    public async Task AWatchGroupsCopyIsAlwaysTheWholeList()
    {
        var keeper = On();
        await keeper.RunAsync(default);
        var copy = _shelf.Add(Release, Guid.Empty, _shelf.Film);
        _shelf.Marks.UnionWith(Whole);
        Assert.True(await keeper.CopiedAsync(copy, default));
        Assert.Equal(Whole, _shelf.All[copy].Items);
        Assert.False(await keeper.CopiedAsync(copy, default));
        Assert.Contains(keeper.Guides(Sam, false), g => g.PlaylistId == copy);
    }

    [Fact]
    public async Task TheOldPluginsPlaylistsAreTakenOverOnceItIsGone()
    {
        File.WriteAllText(Path.Combine(_folder, "old.xml"), $"""
            <?xml version="1.0" encoding="utf-8"?>
            <PluginConfiguration>
              <UserIds><string>{Joe:N}</string><string>{Sam:N}</string></UserIds>
              <RemoveWatched>true</RemoveWatched>
              <ExcludedUserPlaylists><string>{Sam:N}|{ReleaseName}</string></ExcludedUserPlaylists>
              <RecommendedPlaylists><string>{ReleaseName}</string></RecommendedPlaylists>
              <EnableArrowverse>false</EnableArrowverse>
              <EnableMcuRelease>false</EnableMcuRelease>
              <EnabledLists><string>{ReleaseName}</string><string>Our Own</string></EnabledLists>
            </PluginConfiguration>
            """);
        Directory.CreateDirectory(Path.Combine(_folder, "old", "own"));
        File.WriteAllText(Path.Combine(_folder, "old", "own", "our-own.txt"), "playlist: Our Own\nmovie: Harbour Film (2015)");
        _shelf.Marks.UnionWith([_shelf.Episodes[0], _shelf.Episodes[1]]);
        // The old plugin took the first two off as they were watched.
        var mine = _shelf.Add(ReleaseName, Joe, _shelf.Episodes[2], _shelf.Film);
        var group = _shelf.Add(ReleaseName, Guid.Empty, Whole);
        var keeper = Keeper();

        _oldRuns = true;
        await keeper.RunAsync(default);
        Assert.False(keeper.Working);
        Assert.False(_store.Settings.TookOver);
        Assert.Equal(2, _shelf.All.Count);

        _oldRuns = false;
        Assert.True(keeper.Due);
        await keeper.RunAsync(default);
        Assert.True(keeper.Working);
        // The same playlist, whole, carrying on where it stood.
        Assert.Equal(Whole, _shelf.All[mine].Items);
        Assert.Equal(Whole[..2], _records.Get(Joe, mine)!.Watched);
        Assert.Null(_records.Get(Guid.Empty, group));
        // The old plugin's own list was given an id, for good.
        var own = _store.Of(Sam).Lists[0];
        Assert.StartsWith($"# id: {own}\n", File.ReadAllText(Path.Combine(_folder, "own", "our-own.txt")));
        Assert.Equal([Release, own], _store.Of(Joe).Lists);
        Assert.Single(_store.Of(Sam).Lists);
        Assert.Equal(2, _shelf.All.Values.Count(p => p.List == own));
        // It knew them by name; from now on each goes by its list's id, a group's copy too.
        Assert.Equal((Release, Release), (_shelf.All[mine].List, _shelf.All[group].List));
        Assert.True(keeper.Guides(Joe, false).Single(g => g.PlaylistId == mine).Recommended);

        // Turned off afterwards, it stays off.
        _store.Settings = _store.Settings with { On = false };
        Assert.False(keeper.Due);
    }

    [Fact]
    public async Task TheListsAreFetchedOnceADayAndOnlyWhenChanged()
    {
        var web = new Web(Archive(("lists/harbour.txt", "# id: 0b52f9d5-32ff-4dec-bfc7-093cdeb648f6\nplaylist: Harbour Release\nmovie: Harbour Film (2015)\nmovie: Harbour Two (2016)"), ("lists/covers/harbour-release.jpg", "not a picture"), ("lists/../../evil.txt", "playlist: Evil\nmovie: X (2000)")));
        var lists = new OrderLists(Path.Combine(_folder, "fetched"), new OwnLists(new(":memory:"), Path.Combine(_folder, "fetched", "own"), _time), new HttpClient(web), _time);
        Assert.Null(await lists.RefreshAsync(default));
        var harbour = Assert.Single(lists.All());
        Assert.Equal(("0b52f9d5-32ff-4dec-bfc7-093cdeb648f6", "Harbour Release"), (harbour.Id, harbour.PlaylistName));
        Assert.Null(lists.Cover(harbour));
        Assert.False(File.Exists(Path.Combine(_folder, "evil.txt")));
        await lists.RefreshAsync(default);
        Assert.Equal(1, web.Asked);
        _time.Advance(TimeSpan.FromDays(1));
        await lists.RefreshAsync(default);
        Assert.Equal((2, 1), (web.Asked, web.Unchanged));

        // One that can't be read, or lost most of its titles, never replaces a good one.
        foreach (var broken in new[] { "playlist: Harbour Release\nwhat is this", "playlist: Harbour Release\nmovie: Harbour Film (2015)" })
        {
            lists.Take(new MemoryStream(Archive(("lists/harbour.txt", broken))));
            lists.ReadAgain();
            Assert.Equal(2, Assert.Single(lists.All()).Entries.Count);
        }

        // Its file and its name changed: the same list, once. One without an id can't be kept.
        lists.Take(new MemoryStream(Archive(("lists/port.txt", "# id: 0b52f9d5-32ff-4dec-bfc7-093cdeb648f6\nplaylist: Port Release\nmovie: Harbour Film (2015)"), ("lists/none.txt", "playlist: No Id\nmovie: Harbour Film (2015)"))));
        lists.ReadAgain();
        Assert.Equal(("0b52f9d5-32ff-4dec-bfc7-093cdeb648f6", "Port Release"), (Assert.Single(lists.All()).Id, lists.All()[0].PlaylistName));

        _time.Advance(TimeSpan.FromDays(1));
        web.Down = true;
        Assert.NotNull(await lists.RefreshAsync(default));
        Assert.Single(lists.All());
    }

    private static byte[] Archive(params (string Name, string Text)[] files)
    {
        using var bytes = new MemoryStream();
        using (var zip = new ZipArchive(bytes, ZipArchiveMode.Create))
        {
            foreach (var (name, text) in files)
            {
                using var to = zip.CreateEntry("orders-data/" + name).Open();
                to.Write(Encoding.UTF8.GetBytes(text));
            }
        }

        return bytes.ToArray();
    }

    private void List(string key, string text)
    {
        Directory.CreateDirectory(Path.Combine(_folder, "lists"));
        File.WriteAllText(Path.Combine(_folder, "lists", key + ".txt"), text);
    }

    private WatchOrderKeeper On()
    {
        _store.Settings = new WatchOrderSettings(true);
        return Keeper();
    }

    private WatchOrderKeeper Keeper() =>
        new(_store, new OrderLists(_folder, new OwnLists(_db, Path.Combine(_folder, "own"), _time), null, _time), _shelf, _records, new OldPlugin(() => _oldRuns, Path.Combine(_folder, "old.xml"), Path.Combine(_folder, "old")), NullLogger<WatchOrderKeeper>.Instance);

    private sealed class Web(byte[] archive) : HttpMessageHandler
    {
        public int Asked { get; private set; }

        public int Unchanged { get; private set; }

        public bool Down { get; set; }

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Asked++;
            if (Down)
            {
                return Task.FromResult(new HttpResponseMessage(HttpStatusCode.BadGateway));
            }

            if (request.Headers.IfNoneMatch.Any(t => t.Tag == "\"one\""))
            {
                Unchanged++;
                return Task.FromResult(new HttpResponseMessage(HttpStatusCode.NotModified));
            }

            var answer = new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(archive) };
            answer.Headers.ETag = new("\"one\"");
            return Task.FromResult(answer);
        }
    }

    internal sealed class Shelf : IOrderShelf
    {
        private readonly Series _show = new() { Id = Guid.NewGuid(), Name = "Island", ProductionYear = 2010 };
        private readonly List<Episode> _episodes;
        private readonly List<Movie> _films;

        public Shelf()
        {
            _episodes = Enumerable.Range(1, 3).Select(n => new Episode { Id = Guid.NewGuid(), SeriesId = _show.Id, ParentIndexNumber = 1, IndexNumber = n }).ToList();
            _films =
            [
                new Movie { Id = Guid.NewGuid(), Name = "Island Film", ProductionYear = 2012, ProviderIds = new() { ["RavenDb"] = "mv-00000001" } },
                new Movie { Id = Guid.NewGuid(), Name = "Harbour Film", ProductionYear = 2015 },
            ];
        }

        public Guid Show => _show.Id;

        public Guid Film => _films[0].Id;

        public List<Guid> Episodes => _episodes.Select(e => e.Id).ToList();

        public Dictionary<Guid, OrderPlaylist> All { get; } = new();

        public Dictionary<Guid, string> Names { get; } = new();

        public Dictionary<Guid, string?> Descriptions { get; } = new();

        public Dictionary<Guid, HashSet<Guid>> Hidden { get; } = new();

        public HashSet<Guid> Marks { get; } = new();

        public HashSet<Guid> Now { get; } = new();

        public bool Away { get; set; }

        public Guid Add(string list, Guid owner, params Guid[] items)
        {
            var id = Guid.NewGuid();
            All[id] = new OrderPlaylist(id, list, owner, items);
            Names[id] = ReleaseName;
            return id;
        }

        public IReadOnlyList<Guid> People() => [Joe, Sam];

        public IReadOnlyList<OrderPlaylist> Playlists() => All.Values.ToList();

        public IReadOnlySet<Guid> Open(Guid person) => All.Values.Where(p => p.Owner == person || p.Owner == Guid.Empty).Select(p => p.Id).ToHashSet();

        public LibraryMatcher Library(Guid? person, string aliases, IdStore ids)
        {
            var hidden = person is { } p ? Hidden.GetValueOrDefault(p) ?? [] : [];
            return Away ? new([], [], [], aliases, ids) : new([_show], _episodes, _films.Where(f => !hidden.Contains(f.Id)), aliases, ids);
        }

        public IReadOnlySet<Guid> Watched(Guid person, IReadOnlyList<Guid> items) => items.Where(Marks.Contains).ToHashSet();

        public IReadOnlySet<Guid> Playing(Guid person) => Now;

        public Task<OrderPlaylist?> MakeAsync(Guid person, WatchOrderList list, CancellationToken cancellationToken)
        {
            var id = Add(list.Id, person);
            Names[id] = list.PlaylistName;
            return Task.FromResult<OrderPlaylist?>(All[id]);
        }

        public Task MarkAsync(Guid playlist, string id, CancellationToken cancellationToken)
        {
            All[playlist] = All[playlist] with { List = id };
            return Task.CompletedTask;
        }

        public Task RenameAsync(Guid playlist, string from, string to, CancellationToken cancellationToken)
        {
            Names[playlist] = Names[playlist] == from ? to : Names[playlist];
            return Task.CompletedTask;
        }

        public Task FillAsync(OrderPlaylist playlist, IReadOnlyList<Guid> items, CancellationToken cancellationToken)
        {
            All[playlist.Id] = playlist with { Items = items };
            return Task.CompletedTask;
        }

        public Task DressAsync(Guid playlist, string? description, string? cover, CancellationToken cancellationToken)
        {
            Descriptions[playlist] = description;
            return Task.CompletedTask;
        }

        public void Delete(Guid playlist) => All.Remove(playlist);
    }
}
