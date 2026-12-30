using Raven.Companion.Channels;
using Raven.Companion.Partners;
using Raven.Companion.Playlists;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>Channels made by themselves, what the guide says, and what each person is given as they tune in.</summary>
public partial class ChannelTests
{
    private static AutoTitle Film(int n, string genre, int year = 1984, int? age = 13, double hours = 2) =>
        new(new Guid(n, 0, 0, new byte[8]), false, "Film " + n, year, new[] { genre }, age, (long)(hours * 3_600_000));

    private static AutoLibrary Lists(IEnumerable<AutoTitle> titles, IEnumerable<Guid>? listed = null, IReadOnlyList<AutoFranchise>? franchises = null, params AutoPerson[] people)
    {
        var all = titles.ToDictionary(t => t.Id);
        return new AutoLibrary(all, (listed ?? Array.Empty<Guid>()).ToHashSet(), franchises ?? Array.Empty<AutoFranchise>(), people);
    }

    private static IReadOnlyList<AutoPlan> Plan(AutoLibrary library, params string[] kept) => AutoChannels.Plan(library, kept.ToHashSet());

    /// <summary>The Wire (6 hours), scheduled from its first episode at 07:00.</summary>
    private (ChannelHub Hub, StoredChannel Channel, List<Guid> Wire) Wire(ChannelPlaces? places = null)
    {
        var wire = _library.Show(ShowA, "The Wire", 6, 60);
        _library.Run(ShowA, "The Wire", ChannelRun.Series, wire);
        var hub = new ChannelHub(_storage, _library, _time, TimeZoneInfo.Utc, places);
        return (hub, hub.Create(Edit(ShowA), Admin, true), wire);
    }

    [Fact]
    public void TheGuideNamesTheShowAndNeverTheEpisode()
    {
        var (hub, _, wire) = Wire();
        var from = _time.GetUtcNow();
        var programs = hub.Guide(Guest, false, from, from.AddHours(3)).Single().Programs;
        Assert.Equal(4, programs.Count);
        Assert.All(programs, p => Assert.Equal(("The Wire", null, "Series", ShowA), (p.Title, p.Subtitle, p.Kind, p.ItemId)));
        Assert.DoesNotContain(programs, p => wire.Contains(p.ItemId));
    }

    [Fact]
    public void APlaylistHoldingATitleTwiceGoesOnPastTheSecond()
    {
        var ids = _library.Show(ShowA, "A", 3, 30);
        _library.Sources[ShowA] = new List<PlayItem> { new(ids[0], 1_800_000), new(ids[1], 1_800_000), new(ids[0], 1_800_000), new(ids[2], 1_800_000) };
        var c = Hub().Create(Edit(ShowA), Admin, true);
        Assert.Equal(new[] { "A 1", "A 2", "A 1", "A 3", "A 1", "A 2" }, c.Playout.Programs.Take(6).Select(p => _library.Names[p.ItemId]));
    }

    [Fact]
    public void ASourceWithNothingToPlayPassesItsTurn()
    {
        _library.Show(ShowB, "B", 5, 30);
        var c = Hub().Create(Edit(ShowA, ShowB, Cartoons), Admin, true);
        Assert.Equal(new[] { "B 1", "B 2", "B 3" }, c.Playout.Programs.Take(3).Select(p => _library.Names[p.ItemId]));
    }

    [Fact]
    public void ChannelsComeFromTheWholeLibrary()
    {
        var titles = Enumerable.Range(1, 30).Select(n => Film(n, "Science Fiction"))
            .Concat(Enumerable.Range(101, 26).Select(n => Film(n, "Animation", 2015, 0)))
            // Too few hours for a channel of their own.
            .Concat(Enumerable.Range(201, 10).Select(n => Film(n, "Western", 1962))).ToList();
        titles.Add(new AutoTitle(Guid.NewGuid(), true, "The Expanse", 2015, new[] { "Sci-Fi & Fantasy" }, 16, 60 * 3_600_000L));
        var plans = Plan(Lists(titles, franchises: new[] { new AutoFranchise("f", "Star Saga", titles.Take(9).Select(t => t.Id).ToList()) }));
        Assert.Equal(new[] { "genre:science fiction", "decade:1980", "decade:2010", "family", "franchise:f" }, plans.Select(p => p.Key));
        // Shows' genres count with films', and a show plays as a show.
        Assert.Equal(31, plans[0].Sources.Count);
        Assert.Single(plans[0].Sources, s => s.Kind == SourceKind.Series);
        // A franchise stays in its own order.
        Assert.Equal(titles.Take(9).Select(t => t.Id), plans[^1].Sources.Select(s => s.Id));
        // The same every night.
        Assert.Equal(plans.SelectMany(p => p.Sources), Plan(Lists(titles)).SelectMany(p => p.Sources).Concat(plans[^1].Sources));
    }

    [Fact]
    public void AChannelStaysUntilItHasLessThanHalfOfWhatANewOneNeeds()
    {
        var titles = Enumerable.Range(1, 14).Select(n => Film(n, "Horror")).ToList();
        Assert.Empty(Plan(Lists(titles)));
        Assert.Equal("genre:horror", Assert.Single(Plan(Lists(titles), "genre:horror")).Key);
        Assert.Empty(Plan(Lists(titles.Take(11)), "genre:horror"));
    }

    [Fact]
    public void GenresOfTheSameTitlesAreOneChannel()
    {
        var titles = Enumerable.Range(1, 30).Select(n => Film(n, "Action") with { Genres = n <= 26 ? new[] { "Action", "Thriller" } : new[] { "Action" } });
        Assert.Equal(new[] { "genre:action", "decade:1980" }, Plan(Lists(titles)).Select(p => p.Key));
    }

    [Fact]
    public void WhatsInCollectionsComesFirstWhenNotEverythingFits()
    {
        var titles = Enumerable.Range(1, 500).Select(n => Film(n, "Drama")).Append(Film(501, "Drama", hours: 0)).ToList();
        var listed = titles.Skip(400).Select(t => t.Id).ToList();
        var drama = Plan(Lists(titles, listed)).First();
        Assert.Equal(300, drama.Sources.Count);
        Assert.Equal(100, drama.Sources.Count(s => listed.Contains(s.Id)));
        // Mixed in with the rest, not all at the start.
        Assert.Contains(drama.Sources.Take(100), s => !listed.Contains(s.Id));
    }

    [Fact]
    public void SomeonesOwnPlaylistChangesNothingInTheSharedGuide()
    {
        var titles = Enumerable.Range(1, 400).Select(n => Film(n, "Romance")).ToList();
        var secret = titles.Take(40).Select(t => t.Id).ToHashSet();
        var plans = Plan(Lists(titles, null, null,
            new AutoPerson(Kid, secret, secret, titles.Take(10).Select(t => t.Id).ToHashSet()),
            new AutoPerson(Guest, new HashSet<Guid>(), new HashSet<Guid>(), new HashSet<Guid>())));
        Assert.Equal(new[] { ("yours", (Guid?)Kid, 40), ("new", (Guid?)Kid, 30) }, plans.Where(p => p.Person != null).Select(p => (p.Word!, p.Person, p.Sources.Count)));
        Assert.Equal(Plan(Lists(titles)).SelectMany(p => p.Sources), plans.Where(p => p.Person == null).SelectMany(p => p.Sources));
    }

    private AutoPlan Auto(string key, Guid show, Guid? person = null) => new(key, "Science Fiction", null, person, new[] { new ChannelSource(SourceKind.Series, show, "Show") });

    [Fact]
    public void AutomaticChannelsComeAndGoWithTheirPlans()
    {
        _library.Show(ShowA, "A", 5, 30);
        var hub = Hub();
        hub.KeepAutomatic(new[] { Auto("genre:x", ShowA) });
        hub.Refresh();
        var made = hub.List(Guest, false).Single();
        Assert.Equal(3, made.Number);
        Assert.NotEmpty(made.Playout.Programs);
        // The next night: the same channel, and the same guide.
        var before = made.Playout.Programs.Select(p => (p.ItemId, p.Start)).ToList();
        hub.KeepAutomatic(new[] { Auto("genre:x", ShowA) });
        hub.Refresh();
        Assert.Equal(made.Id, hub.List(Guest, false).Single().Id);
        Assert.Equal(before, made.Playout.Programs.Select(p => (p.ItemId, p.Start)));
        hub.KeepAutomatic(Array.Empty<AutoPlan>());
        Assert.Empty(hub.List(Admin, true));
        Assert.Empty(_storage.Saved);
    }

    [Fact]
    public void AnAdminsChangesToAnAutomaticChannelStay()
    {
        _library.Show(ShowA, "A", 5, 30);
        _library.Show(ShowB, "B", 5, 30);
        var hub = Hub();
        var plans = new[] { Auto("genre:x", ShowA) };
        hub.KeepAutomatic(plans);
        var id = hub.List(Admin, true).Single().Id;
        // Another name: it keeps up with the library under it.
        hub.Update(id, Edit(ShowA) with { Name = "Space" }, true);
        hub.KeepAutomatic(new[] { Auto("genre:x", ShowB) });
        var c = hub.List(Admin, true).Single();
        Assert.Equal(("Space", ShowB), (c.Name, c.Sources.Single().Id));
        // Another lineup: it's theirs, and isn't made again beside it.
        hub.Update(id, Edit(ShowA, ShowB), true);
        hub.KeepAutomatic(plans);
        Assert.Equal(2, hub.List(Admin, true).Single().Sources.Count);
    }

    [Fact]
    public void ADeletedAutomaticChannelIsNotMadeAgain()
    {
        var hub = Hub();
        hub.KeepAutomatic(new[] { Auto("genre:x", ShowA) });
        hub.Delete(hub.List(Admin, true).Single().Id, true);
        hub.KeepAutomatic(new[] { Auto("genre:x", ShowA) });
        Assert.Empty(hub.List(Admin, true));
    }

    [Fact]
    public void APersonalChannelIsSeenByNobodyElseNotEvenAnAdmin()
    {
        _library.Show(ShowA, "A", 5, 30);
        var hub = Hub();
        hub.KeepAutomatic(new[] { Auto("new:k", ShowA, Kid) });
        hub.Refresh();
        var c = hub.List(Kid, false).Single();
        Assert.Equal(1, c.Number);
        Assert.Empty(hub.List(Admin, true));
        Assert.Empty(hub.Guide(Admin, true, _time.GetUtcNow(), _time.GetUtcNow().AddHours(1)));
        Assert.Equal(ChannelError.NotFound, Assert.Throws<ChannelException>(() => hub.Tune(c.Id, Admin, true)).Error);
        Assert.Equal(ChannelError.NotFound, Assert.Throws<ChannelException>(() => hub.Update(c.Id, Edit(ShowA), true)).Error);
        Assert.Equal(ChannelError.NotFound, Assert.Throws<ChannelException>(() => hub.Delete(c.Id, true)).Error);
    }

    [Fact]
    public void AnAutomaticChannelNamesNothingAPersonMayNotWatch()
    {
        var ids = _library.Show(ShowA, "A", 4, 30);
        var hub = Hub();
        hub.KeepAutomatic(new[] { Auto("genre:x", ShowA) });
        hub.Refresh();
        _library.HiddenFromKid.Add(ids[1]);
        var from = _time.GetUtcNow();
        Assert.Equal(new[] { "A 1", "A 3", "A 4" }, Titles(hub.Guide(Kid, false, from, from.AddMinutes(100)).Single().Programs));
        // Mostly not for them: no such channel in their guide.
        _library.HiddenFromKid.UnionWith(ids.Take(3));
        Assert.Empty(hub.Guide(Kid, false, from, from.AddHours(2)));
        Assert.Single(hub.Guide(Guest, false, from, from.AddHours(2)));
    }
}
