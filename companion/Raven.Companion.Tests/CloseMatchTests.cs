using System.Diagnostics;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Drawing;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Raven.Companion.Search;
using Xunit;

namespace Raven.Companion.Tests;

public class CloseMatchTests
{
    private static readonly string[] Shelf =
    [
        "The Godfather", "The Godfather Part II", "Spider-Man", "The Amazing Spider-Man", "Amélie", "The Lord of the Rings: The Fellowship of the Ring",
        "The Lord of the Rings: The Two Towers", "Rocky II", "Rocky", "Ocean's Eleven", "Fast & Furious", "Gravity", "Gone Girl", "Have a Nice Day", "Raven",
        "Interstellar", "Inception", "Breaking Bad", "Better Call Saul", "The Office", "Up", "It", "Alien", "Aliens", "WALL·E", "Schindler's List", "Star Trek: The Next Generation",
    ];

    private static string? Best(string typed) => CloseMatch.Query(typed) is not { } q ? null
        : Shelf.Select(n => (n, s: CloseMatch.Score(q, CloseName.Of(n)!, true))).Where(x => x.s > 0).OrderByDescending(x => x.s).Select(x => x.n).FirstOrDefault();

    [Theory]
    [InlineData("godfahter", "The Godfather")]
    [InlineData("teh godfather", "The Godfather")]
    [InlineData("godfather 2", "The Godfather Part II")]
    [InlineData("spiderman", "Spider-Man")]
    [InlineData("spidermna", "Spider-Man")]
    [InlineData("amazing spidrman", "The Amazing Spider-Man")]
    [InlineData("ameile", "Amélie")]
    [InlineData("lotr", "The Lord of the Rings: The Fellowship of the Ring")]
    [InlineData("next generation star trek", "Star Trek: The Next Generation")]
    [InlineData("rocky 2", "Rocky II")]
    [InlineData("oceans elevn", "Ocean's Eleven")]
    [InlineData("fast and furios", "Fast & Furious")]
    [InlineData("intersteler", "Interstellar")]
    [InlineData("incpetion", "Inception")]
    [InlineData("bad braking", "Breaking Bad")]
    [InlineData("beter call sal", "Better Call Saul")]
    [InlineData("shindlers list", "Schindler's List")]
    [InlineData("walle", "WALL·E")]
    [InlineData("gravty", "Gravity")]
    public void FindsWhatWasMeant(string typed, string? meant) => Assert.Equal(meant, Best(typed));

    [Theory]
    [InlineData("rave", "Have a Nice Day")]
    [InlineData("cat", "Gravity")]
    [InlineData("the", "Rocky")]
    [InlineData("zzzzzz", "Raven")]
    [InlineData("sleepless", "Interstellar")]
    public void LeavesAloneWhatIsNot(string typed, string other) => Assert.Equal(0, CloseMatch.Score(CloseMatch.Query(typed)!, CloseName.Of(other)!, true));

    [Fact]
    public void TooLittleIsNotGuessedFrom()
    {
        Assert.Null(CloseMatch.Query("it"));
        Assert.Null(CloseMatch.Query(" ?! "));
        Assert.Null(CloseMatch.Query(null));
    }

    [Theory]
    [InlineData("abcd", "abcd", 0)]
    [InlineData("abdc", "abcd", 1)]
    [InlineData("abd", "abcd", 1)]
    [InlineData("abxcd", "abcd", 1)]
    [InlineData("wxyz", "abcd", 3)]
    public void CountsMistakes(string a, string b, int mistakes) => Assert.Equal(mistakes, CloseMatch.Mistakes(a, b, 2, start: false));

    /// <summary>A big server's names, compared as someone types: well inside the pause between letters.</summary>
    [Fact]
    public void ComparesABigLibraryQuickly()
    {
        var letters = new Random(1);
        string Word() => string.Concat(Enumerable.Range(0, letters.Next(3, 10)).Select(_ => (char)('a' + letters.Next(26))));
        var names = Enumerable.Range(0, 100_000).Select(_ => CloseName.Of($"{Word()} {Word()}")!).ToArray();
        var query = CloseMatch.Query("leonardo dicapiro")!;
        names.Count(n => CloseMatch.Score(query, n, false) > 0);
        var clock = Stopwatch.StartNew();
        names.Count(n => CloseMatch.Score(query, n, false) > 0);
        Assert.True(clock.ElapsedMilliseconds < 2_000, $"{clock.ElapsedMilliseconds} ms");
    }

    private sealed class Film(bool hidden) : Movie
    {
        public override bool IsVisibleStandalone(User user) => !hidden;
    }

    private static Film Named(string name, bool hidden = false) => new(hidden) { Id = Guid.NewGuid(), Name = name };

    /// <summary>Read once, then kept in step with what's added, renamed and removed; hidden titles, and people only in them, are never given.</summary>
    [Fact]
    public async Task KeepsTheLibrarysNames()
    {
        var alien = Named("Alien");
        var hidden = Named("Aliens", hidden: true);
        var items = new Dictionary<Guid, BaseItem> { [alien.Id] = alien, [hidden.Id] = hidden };
        var weaver = new Person { Id = Guid.NewGuid(), Name = "Sigourney Weaver" };
        var other = new Person { Id = Guid.NewGuid(), Name = "Sigourny Weever" };
        var reads = 0;
        EventHandler<ItemChangeEventArgs>? added = null, updated = null, removed = null;
        var library = SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(f =>
        {
            f.Answers["GetItemList"] = _ => { reads++; return (IReadOnlyList<BaseItem>)items.Values.ToList(); };
            f.Answers["GetItemById"] = a => items.GetValueOrDefault((Guid)a![0]!);
            f.Answers["GetPeopleNames"] = _ => (IReadOnlyList<string>)[weaver.Name, other.Name];
            f.Answers["GetPerson"] = a => (string)a![0]! == weaver.Name ? weaver : other;
            f.Answers["GetItemIds"] = a => (IReadOnlyList<Guid>)(((InternalItemsQuery)a![0]!).PersonIds[0] == weaver.Id ? [alien.Id] : []);
            f.Answers["add_ItemAdded"] = a => { added += (EventHandler<ItemChangeEventArgs>)a![0]!; return null; };
            f.Answers["add_ItemUpdated"] = a => { updated += (EventHandler<ItemChangeEventArgs>)a![0]!; return null; };
            f.Answers["add_ItemRemoved"] = a => { removed += (EventHandler<ItemChangeEventArgs>)a![0]!; return null; };
        });
        var index = new TitleIndex(library, SmartCollectionTriggerTests.Fake.Of<IImageProcessor>(_ => { }), TimeProvider.System);
        await index.StartAsync(CancellationToken.None);
        var user = new User("sam", "p", "r");
        IReadOnlyList<Guid> Titles(string typed) => index.Find(user, typed, 12, 6, CancellationToken.None).Titles;

        Assert.Equal([alien.Id], Titles("alein"));
        Assert.Equal([weaver.Id], index.Find(user, "sigorney weaver", 12, 6, CancellationToken.None).People.Select(p => p.Id));

        var gravity = Named("Gravity");
        items[gravity.Id] = gravity;
        added!(null, new ItemChangeEventArgs { Item = gravity });
        Assert.Equal([gravity.Id], Titles("gravty"));
        gravity.Name = "Solaris";
        updated!(null, new ItemChangeEventArgs { Item = gravity });
        Assert.Empty(Titles("gravty"));
        Assert.Equal([gravity.Id], Titles("solarsi"));
        removed!(null, new ItemChangeEventArgs { Item = gravity });
        Assert.Empty(Titles("solarsi"));
        Assert.Equal(1, reads);
    }
}
