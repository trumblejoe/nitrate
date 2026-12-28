using MediaBrowser.Controller.Entities.Movies;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Franchises;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Which collections a library gets for its franchises, and how people's changes to them stay.</summary>
public class FranchiseTests
{
    private static readonly IReadOnlyDictionary<string, string> None = new Dictionary<string, string>();

    private static Guid Id(int n) => new(n, 0, 0, new byte[8]);

    private static IReadOnlyDictionary<string, string> Ids(params (string Source, string Id)[] ids) => ids.ToDictionary(i => i.Source, i => i.Id);

    private static LibraryTitle Film(int n, string name, (string, string)[] ids, string? tmdbCollection = null, string? collection = null, params string[] tvdb) =>
        new(Id(n), "movie", name, (1980 + n).ToString(System.Globalization.CultureInfo.InvariantCulture), Ids(ids), tmdbCollection, collection, tvdb);

    private static LibraryTitle Show(int n, string name, params (string, string)[] ids) => new(Id(n), "series", name, "2019-11-12", Ids(ids));

    private static FeedCollection Collection(string id, string kind, string name, FeedItem[] items, string? tmdb = null, params (string Key, string[] Items)[] orders) =>
        new(id, kind, name, name + " overview", tmdb is null ? None : Ids(("tmdb", tmdb)), items, orders.ToDictionary(o => o.Key, o => new FeedOrder(o.Key, o.Items)));

    private static FeedItem Here(string id, string type, string released, params (string, string)[] ids) => new(id, type, id, released, Ids(ids));

    private static FeedItem Inside(string id) => new(id, "collection", null, null, None);

    /// <summary>Space: a show, a film nobody has, and its film series of two (TMDB's collection 10). And a studio's list.</summary>
    private static readonly FranchiseFeed Feed = new(1, new[]
    {
        Collection("co-space", "franchise", "Space", new[] { Here("tv-1", "series", "2019-11-12", ("tvdb", "900")), new FeedItem(null, "movie", "Lost", "1990", Ids(("wikidata", "Q9"), ("tmdb", "99"))), Inside("co-films") }, orders: ("story", new[] { "tv-1", "Q9", "mv-1", "mv-2" })),
        Collection("co-films", "series", "Space films", new[] { Here("mv-1", "movie", "1977-05-25", ("tmdb", "11")), Here("mv-2", "movie", "1980", ("tmdb", "12"), ("imdb", "tt12")) }, "10"),
        Collection("co-studio", "list", "Studio films", new[] { Here("mv-1", "movie", "1977", ("tmdb", "11")), Here("mv-3", "movie", "1981", ("tmdb", "13")), Inside("co-space") }),
    });

    private static readonly LibraryTitle[] Space =
    {
        Film(1, "Space", new[] { ("nitrate", "mv-1") }),
        Film(2, "Space II", new[] { ("imdb", "TT12") }),
        Show(3, "Space: The Show", ("tvdb", "900")),
    };

    private static readonly FranchiseSettings On = new(On: true);

    [Fact]
    public void AFranchiseIsOneCollectionWithItsFilmSeriesInside()
    {
        var plan = Assert.Single(FranchisePlanner.Plan(Feed, Space, On));
        Assert.Equal(("co-space", "franchise", "Space"), (plan.Key, plan.Kind, plan.Name));
        // In release order, at any depth, with what's missing named; matched by the database's id or an outside one.
        Assert.Equal(new[] { "mv-1", "mv-2", "Q9", "tv-1" }, plan.Titles.Select(t => t.Key));
        Assert.Equal(new[] { Id(1), Id(2), Id(3) }, plan.Items());
        Assert.Equal(new[] { "mv-1", "mv-2" }, Assert.Single(plan.Parts).Titles);
        Assert.Equal(new[] { "tv-1", "Q9", "mv-1", "mv-2" }, Assert.Single(plan.Orders).Titles);
        Assert.Empty(FranchisePlanner.Plan(Feed, Space, On with { Least = 4 }));
        Assert.Equal(new[] { "co-space" }, FranchisePlanner.Plan(Feed, Space.Append(Film(4, "Other", new[] { ("tmdb", "13") })).ToList(), On).Select(p => p.Key));
        Assert.Equal(new[] { "co-space", "co-studio" }, FranchisePlanner.Plan(Feed, Space.Append(Film(4, "Other", new[] { ("tmdb", "13") })).ToList(), On with { Lists = true }).Select(p => p.Key));
    }

    [Fact]
    public void ATitleTheDatabasePutsNowhereGoesByTmdbThenTheTvdb()
    {
        var library = Space.Concat(new[]
        {
            // TMDB's number is the film series inside Space.
            Film(4, "Space III", new[] { ("tmdb", "14") }, "10", "Space Collection"),
            // On the same TheTVDB list as the show and film already there.
            Film(5, "Space Special", new[] { ("tvdb", "5") }, null, null, "700"),
            Film(1, "Space", new[] { ("nitrate", "mv-1") }, null, null, "700"),
            // Known to nobody: TMDB's name, and the words the names share.
            Film(6, "Kick", new[] { ("tmdb", "61") }, "60", "Kick Collection"),
            Film(7, "Kick 2", new[] { ("tmdb", "62") }, "60", "Kick Collection"),
            Film(8, "The Bakers: Part 1", new[] { ("tvdb", "81") }, null, null, "800"),
            Film(9, "The Bakers: Part 2", new[] { ("tvdb", "82") }, null, null, "800"),
            Film(10, "Apples", new[] { ("tvdb", "83") }, null, null, "801"),
            Film(11, "Oranges", new[] { ("tvdb", "84") }, null, null, "801"),
        }).DistinctBy(t => (t.Id, t.TvdbCollections?.Count)).ToList();
        var plans = FranchisePlanner.Plan(Feed, library, On);
        Assert.Equal(new[] { ("co-space", "Space"), ("tmdb:60", "Kick"), ("tvdb:800", "The Bakers") }, plans.Select(p => (p.Key, p.Name)));
        Assert.Contains(Id(4), plans[0].Items());
        Assert.Contains(Id(5), plans[0].Items());
        Assert.Equal("60", plans[1].Tmdb);
        // Without the database, TMDB and TheTVDB alone.
        Assert.Equal(new[] { "tmdb:60", "tvdb:700", "tvdb:800" }, FranchisePlanner.Plan(null, library, On).Select(p => p.Key));
    }

    [Fact]
    public void TheFeedIsReadOnlyInAShapeItKnows()
    {
        var json = System.Text.Json.JsonSerializer.Serialize(Feed);
        Assert.Equal(3, FranchiseFeed.Read(json)?.Collections.Count);
        Assert.Null(FranchiseFeed.Read(json.Replace("\"Contract\":1", "\"Contract\":2", StringComparison.Ordinal)));
        Assert.Null(FranchiseFeed.Read("nonsense"));
        Assert.Null(FranchiseFeed.Read(null));
    }

    private sealed class Shelf : ICollectionShelf, IFranchiseSource
    {
        public List<LibraryTitle> Titles { get; } = Space.ToList();

        public Dictionary<Guid, ShelfCollection> Sets { get; } = new();

        public FranchiseFeed? Now { get; set; } = Feed;

        public int Writes { get; private set; }

        public string? Language => "en";

        public FranchiseFeed? Read(string? language) => Now;

        public IReadOnlyList<LibraryTitle> Library() => Titles;

        // As Jellyfin's: a title gone from the library is gone from its collections.
        public IReadOnlyList<ShelfCollection> Collections() => Sets.Values.Select(s => s with { Titles = s.Titles.Where(t => Titles.Any(l => l.Id == t)).ToHashSet() }).ToList();

        public Task<Guid> CreateAsync(FranchisePlan plan, IReadOnlyList<Guid> titles)
        {
            Writes++;
            var id = Id(1000 + Writes);
            Sets[id] = new ShelfCollection(id, plan.Name, plan.Overview, titles.ToHashSet(), plan.Key, plan.Tmdb, plan.Tmdb is not null, Rating: Lowest(titles));
            return Task.FromResult(id);
        }

        public Task ChangeAsync(Guid collection, IReadOnlyList<Guid> add, IReadOnlyList<Guid> remove)
        {
            Writes++;
            var titles = Sets[collection].Titles.Except(remove).Union(add).ToHashSet();
            Sets[collection] = Sets[collection] with { Titles = titles, Rating = Lowest(titles) };
            return Task.CompletedTask;
        }

        public Task DescribeAsync(Guid collection, string name, string? overview)
        {
            Writes++;
            Sets[collection] = Sets[collection] with { Name = name, Overview = overview };
            return Task.CompletedTask;
        }

        public Dictionary<Guid, TitleRating> Rated { get; } = new();

        // As Jellyfin's: whatever changes in one, it takes the lowest.
        private string? Lowest(IEnumerable<Guid> titles) => Ratings(titles).OrderBy(r => r.Score).FirstOrDefault()?.Rating;

        public IReadOnlyList<TitleRating> Ratings(IEnumerable<Guid> titles) => titles.Where(Rated.ContainsKey).Select(t => Rated[t]).ToList();

        public Task RateAsync(Guid collection, string rating)
        {
            Writes++;
            Sets[collection] = Sets[collection] with { Rating = rating, RatingLocked = true };
            return Task.CompletedTask;
        }

        public Task PictureAsync(Guid collection)
        {
            Sets[collection] = Sets[collection] with { Pictured = true };
            return Task.CompletedTask;
        }

        public void Delete(Guid collection) => Sets.Remove(collection);

        public void Edit(Guid id, params int[] titles) => Sets[id] = Sets[id] with { Titles = titles.Select(Id).ToHashSet() };
    }

    private readonly Shelf _shelf = new();
    private readonly FranchiseStore _store = new(null) { Settings = On };

    private Task Run() => new FranchiseKeeper(_store, _shelf, _shelf, NullLogger<FranchiseKeeper>.Instance).RunAsync(null, CancellationToken.None);

    private ShelfCollection Only => Assert.Single(_shelf.Sets.Values);

    private void Add(ShelfCollection set) => _shelf.Sets[set.Id] = set;

    [Fact]
    public void ACollectionIsPg13UnlessAllOfItIsBelowOrAllOfItIsRestricted()
    {
        TitleRating kids = new("TV-Y7", 7, 0), pg = new("PG", 10, 0), teen = new("PG-13", 13, 0), tv = new("TV-14", 14, 0), r = new("R", 17, 0), nc = new("NC-17", 17, 1), odd = new("Not rated", null);
        Assert.Equal("NC-17", CollectionRating.Of(new[] { r, nc, r }));
        Assert.Equal("R", CollectionRating.Of(new[] { r, odd }));
        Assert.Equal("PG-13", CollectionRating.Of(new[] { kids, teen, tv }));
        Assert.Equal("PG-13", CollectionRating.Of(new[] { r, r, kids }));
        Assert.Equal("PG-13", CollectionRating.Of(new[] { r, tv }));
        Assert.Equal("PG-13", CollectionRating.Of(new[] { tv, tv }));
        Assert.Equal("PG", CollectionRating.Of(new[] { kids, pg, kids }));
        Assert.Null(CollectionRating.Of(new[] { odd }));
        Assert.True(CollectionRating.IsJellyfins("tv-y7", new[] { teen, kids }));
        Assert.True(CollectionRating.IsJellyfins(null, new[] { teen }));
        Assert.False(CollectionRating.IsJellyfins("PG-13", new[] { teen, kids }));
        Assert.False(CollectionRating.IsJellyfins("R", new[] { teen, kids }));
    }

    [Fact]
    public async Task OneChildrensShowDoesntRateTheWholeCollection()
    {
        _shelf.Rated[Id(1)] = new("TV-Y7", 7);
        _shelf.Rated[Id(2)] = _shelf.Rated[Id(3)] = new("PG-13", 13);
        await Run();
        Assert.Equal("PG-13", Only.Rating);
        var writes = _shelf.Writes;
        await Run();
        Assert.Equal(writes, _shelf.Writes);

        // One made before this was looked after: Jellyfin's own choice is put right.
        var (key, kept) = Assert.Single(_store.All());
        _store.Put(key, kept with { Rating = null });
        _shelf.Sets[Only.Id] = Only with { Rating = "TV-Y7", RatingLocked = false };
        await Run();
        Assert.Equal("PG-13", Only.Rating);

        // A person's stays, also when a title joins and Jellyfin works it out again.
        _shelf.Sets[Only.Id] = Only with { Rating = "R" };
        _shelf.Titles.Add(Film(4, "Lost", new[] { ("tmdb", "99") }));
        await Run();
        Assert.Contains(Id(4), Only.Titles);
        Assert.Equal("R", Only.Rating);

        // Even when it's the lowest in it, which is also what Jellyfin would choose.
        _shelf.Sets[Only.Id] = Only with { Rating = "TV-Y7" };
        await Run();
        Assert.Equal("TV-Y7", Only.Rating);
    }

    [Fact]
    public async Task ACollectionIsMadeOnceAndFollowsTheLibrary()
    {
        await Run();
        Assert.Equal(new[] { Id(1), Id(2), Id(3) }, Only.Titles.Order());
        var writes = _shelf.Writes;
        await Run();
        Assert.Equal(writes, _shelf.Writes);
        _shelf.Sets[Only.Id] = Only with { Pictured = false };
        await Run();
        Assert.True(Only.Pictured);

        _shelf.Titles.Add(Film(4, "Lost", new[] { ("tmdb", "99") }));
        await Run();
        Assert.Contains(Id(4), Only.Titles);

        // Too few left: the collection goes; back again: so does it.
        _shelf.Titles.RemoveAll(t => t.Id != Id(1));
        await Run();
        Assert.Empty(_shelf.Sets);
        _shelf.Titles.Add(Space[1]);
        await Run();
        Assert.Equal(new[] { Id(1), Id(2) }, Only.Titles.Order());
    }

    [Fact]
    public async Task PeoplesChangesStay()
    {
        await Run();
        _shelf.Titles.Add(Film(50, "Unrelated", Array.Empty<(string, string)>()));
        _shelf.Edit(Only.Id, 1, 3, 50);
        _shelf.Sets[Only.Id] = Only with { Name = "My space" };
        await Run();
        await Run();
        Assert.Equal("My space", Only.Name);
        Assert.Equal(new[] { Id(1), Id(3), Id(50) }, Only.Titles.Order());

        // Put back by hand: wanted again.
        _shelf.Edit(Only.Id, 1, 2, 3, 50);
        await Run();
        Assert.Empty(_store.All()["co-space"].KeptOut);

        // The franchise gone from the library, but not what a person put in: the collection stays.
        _shelf.Titles.RemoveAll(t => t.Id != Id(50));
        await Run();
        Assert.Equal(new[] { Id(50) }, Assert.Single(_shelf.Collections()).Titles);
    }

    [Fact]
    public async Task ADeletedCollectionIsNotMadeAgainUntilTurnedOffAndOn()
    {
        await Run();
        _shelf.Sets.Clear();
        await Run();
        await Run();
        Assert.Empty(_shelf.Sets);
        _store.Settings = On with { On = false };
        await Run();
        _store.Settings = On;
        await Run();
        Assert.Equal("co-space", Only.Key);
    }

    [Fact]
    public async Task NearlyAllGoneAtOnceIsALostFolder()
    {
        for (var g = 0; g < 5; g++)
        {
            _shelf.Titles.Add(Film(100 + (2 * g), "A", Array.Empty<(string, string)>(), "c" + g, "Set " + g));
            _shelf.Titles.Add(Film(101 + (2 * g), "B", Array.Empty<(string, string)>(), "c" + g, "Set " + g));
        }

        await Run();
        Assert.Equal(6, _shelf.Sets.Count);
        _shelf.Sets.Clear();
        await Run();
        Assert.Equal(6, _shelf.Sets.Count);
    }

    [Fact]
    public async Task WithoutTheDatabaseWhatWasMadeFromItStays()
    {
        await Run();
        _shelf.Now = null;
        _shelf.Titles.RemoveAll(t => t.Id == Id(2) || t.Id == Id(3));
        await Run();
        Assert.Equal("co-space", Only.Key);
    }

    [Fact]
    public async Task TurningOffLeavesOrDeletesThem()
    {
        await Run();
        _store.Settings = On with { On = false };
        await Run();
        Assert.Equal("Space", Only.Name);
        Assert.Empty(_store.All());

        // On again: the same collection, not a second one.
        _store.Settings = On;
        await Run();
        Assert.Equal(3, Only.Titles.Count);
        _store.Settings = new FranchiseSettings(DeleteWhenOff: true);
        await Run();
        Assert.Empty(_shelf.Sets);
    }

    [Fact]
    public async Task ACollectionAlreadyThereIsUsedAndOnlyAddedTo()
    {
        Add(new ShelfCollection(Id(500), "Space Collection", "Mine", new[] { Id(1), Id(60) }.ToHashSet()));
        Add(new ShelfCollection(Id(501), "Space", null, new[] { Id(60) }.ToHashSet()));
        _shelf.Titles.Add(Film(60, "Unrelated", Array.Empty<(string, string)>()));
        await Run();
        await Run();
        Assert.Equal(2, _shelf.Sets.Count);
        Assert.Equal(("Space Collection", "Mine"), (_shelf.Sets[Id(500)].Name, _shelf.Sets[Id(500)].Overview));
        Assert.Equal(new[] { Id(1), Id(2), Id(3), Id(60) }, _shelf.Sets[Id(500)].Titles.Order());

        // Not made here, so never deleted here.
        _shelf.Titles.RemoveAll(t => t.Id == Id(2) || t.Id == Id(3));
        await Run();
        Assert.Equal(2, _shelf.Sets.Count);
    }

    [Fact]
    public async Task OtherToolsCollectionsAreReplacedOnlyWhenAskedAndHeldWhole()
    {
        ShelfCollection Other(int id, string name, bool automatic, bool used, params int[] titles) => new(Id(id), name, null, titles.Select(Id).ToHashSet(), null, automatic ? "10" : null, automatic, used);
        Add(Other(500, "Space Collection", true, false, 1, 2));
        Add(Other(501, "Watched by a group", true, true, 1, 2));
        Add(Other(502, "Made by hand", false, false, 1));
        Add(Other(503, "Holds more", true, false, 1, 60));
        _shelf.Titles.Add(Film(60, "Unrelated", Array.Empty<(string, string)>()));
        await Run();
        Assert.Equal(4, _shelf.Sets.Count);
        Assert.False(_store.All()["co-space"].Made);

        _store.Settings = On with { Replace = true };
        await Run();
        await Run();
        Assert.Equal(new[] { "Holds more", "Made by hand", "Space", "Watched by a group" }, _shelf.Sets.Values.Select(s => s.Name).Order());
        Assert.True(_store.All()["co-space"].Made);
    }

    [Fact]
    public async Task ACollectionKnownByItsTmdbNumberGoesOnUnderTheDatabasesEntry()
    {
        _shelf.Titles.Clear();
        _shelf.Titles.AddRange(new[] { Film(6, "Kick", new[] { ("tmdb", "61") }, "60", "Kick Collection"), Film(7, "Kick 2", new[] { ("tmdb", "62") }, "60", "Kick Collection") });
        await Run();
        var before = Only.Id;
        _shelf.Now = new FranchiseFeed(1, Feed.Collections.Append(Collection("co-kick", "series", "Kickers", new[] { Here("mv-6", "movie", "1986", ("tmdb", "61")) }, "60")).ToList());
        await Run();
        Assert.Equal((before, "Kickers", 2), (Only.Id, Only.Name, Only.Titles.Count));
        Assert.Equal(new[] { "co-kick" }, _store.All().Keys);
    }

    [Fact]
    public void WhatIsKeptSurvivesARestart()
    {
        var path = Path.Combine(Path.GetTempPath(), Guid.NewGuid().ToString("N") + ".db");
        try
        {
            using (var db = new Nitrate.Companion.Storage.CompanionDb(path))
            {
                var plan = FranchisePlanner.Plan(Feed, Space, On).Single();
                var store = new FranchiseStore(db) { Settings = On with { Least = 1 } };
                store.Put(plan.Key, new KeptFranchise(Id(9), true, "Space", null, new[] { Id(1) }, new[] { Id(2) }, false, plan));
            }

            using (var db = new Nitrate.Companion.Storage.CompanionDb(path))
            {
                var store = new FranchiseStore(db);
                Assert.Equal(On, store.Settings);
                Assert.Equal(4, store.Of(Id(9))?.Plan?.Titles.Count);
                Assert.Equal(new[] { Id(2) }, store.Of(Id(9))?.KeptOut);
            }
        }
        finally
        {
            Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
            File.Delete(path);
        }
    }

    [Fact]
    public void AShowIsWatchedOnceEveryEpisodeIs()
    {
        var at = new DateTime(2026, 1, 2, 0, 0, 0, DateTimeKind.Utc);
        var marks = new Dictionary<Guid, PlayMark> { [Id(1)] = new(true, 0, at), [Id(2)] = new(false, 5, at.AddDays(1)) };
        var ms = new DateTimeOffset(at.AddDays(1)).ToUnixTimeMilliseconds();
        Assert.Equal((false, 2, ms), CollectionReader.ShowOf(new[] { Id(1), Id(2), Id(3) }, marks));
        Assert.True(CollectionReader.ShowOf(new[] { Id(1) }, marks).Played);
        // Nothing to watch isn't watched, and never played has no date.
        Assert.Equal((false, 0, null), CollectionReader.ShowOf(Array.Empty<Guid>(), marks));
        Assert.Equal((false, 1, null), CollectionReader.ShowOf(new[] { Id(9) }, marks));
    }

    [Fact]
    public void EachCollectionSaysWhatSortItIs()
    {
        var plan = FranchisePlanner.Plan(Feed, Space, On).Single();
        BoxSet Set(params (string, string)[] ids) => new() { Id = Id(1), ProviderIds = ids.ToDictionary(i => i.Item1, i => i.Item2) };
        Assert.Equal("franchise", CollectionReader.KindOf(Set(), plan, new HashSet<Guid>()));
        Assert.Equal("series", CollectionReader.KindOf(Set(("Tmdb", "10")), null, new HashSet<Guid>()));
        Assert.Equal("smart", CollectionReader.KindOf(Set(), null, new HashSet<Guid> { Id(1) }));
        Assert.Equal("own", CollectionReader.KindOf(Set(), null, new HashSet<Guid>()));
    }
}
