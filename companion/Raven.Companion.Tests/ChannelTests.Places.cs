using Raven.Companion.Channels;
using Raven.Companion.Partners;
using Raven.Companion.Playlists;
using Raven.Companion.Storage;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>Each channel's own places, alone and with each group, and nobody given what they haven't got to.</summary>
public partial class ChannelTests
{
    private static readonly Guid Family = Guid.NewGuid();

    private static ChannelUse Alone(StoredChannel c) => new(c.Id);

    private static StoredChannel Make(ChannelHub hub, params ChannelSource[] sources) => hub.Create(Edit() with { Sources = sources }, Admin, true);

    private static ChannelSource Playlist(Guid id) => new(SourceKind.Playlist, id, "Our list");

    [Fact]
    public void AShowStartsFromItsBeginningAndGoesOnFromWhatWasWatchedHere()
    {
        var (hub, c, wire) = Wire();
        _time.Advance(TimeSpan.FromHours(3)); // 10:10: the fourth episode's hour.
        Assert.Equal(wire.Take(3), Through(hub, c, Guest, 3).Select(p => p.ItemId));
        Assert.Equal(wire[3], hub.Tune(c.Id, Guest, false)!.ItemId);
        // Each person's own.
        Assert.Equal(wire[0], hub.Tune(c.Id, Kid, false)!.ItemId);
        // Watched here already: a repeat is fine. The next hour's they haven't.
        hub.Watched(Kid, Alone(c), wire[3]);
        Assert.Equal(new[] { wire[3], wire[0] }, Through(hub, c, Kid, 2).Select(p => p.ItemId));
        // All of it watched here: what's scheduled.
        wire.ForEach(e => hub.Watched(Guest, Alone(c), e));
        Assert.Equal(wire[3], hub.Tune(c.Id, Guest, false)!.ItemId);
    }

    [Fact]
    public void LeftUnfinishedItComesAgainNeverTheNext()
    {
        var (hub, c, wire) = Wire();
        var on = hub.Tune(c.Id, Guest, false)!;
        // The next program without having finished this one.
        Assert.Equal(wire[0], hub.Tune(c.Id, Guest, false, null, on.Start)!.ItemId);
        // Its end, before the server was told of it.
        var next = hub.Tune(c.Id, Guest, false, null, on.Start, on.ItemId)!;
        Assert.Equal((wire[1], true), (next.ItemId, next.Start > on.Start));
        // A later program: still theirs, not the schedule's.
        Assert.Equal(wire[0], hub.Tune(c.Id, Guest, false, _time.GetUtcNow().AddHours(2))!.ItemId);
    }

    [Fact]
    public void EachChannelHasItsOwnPlaceAndEachGroupAnother()
    {
        var (hub, c, wire) = Wire();
        var other = hub.Create(Edit(ShowA), Admin, true);
        _time.Advance(TimeSpan.FromHours(3));
        Through(hub, c, Guest, 2);
        Assert.Equal(wire[2], hub.Tune(c.Id, Guest, false)!.ItemId);
        Assert.Equal(wire[0], hub.Tune(other.Id, Guest, false)!.ItemId);
        Assert.Equal(wire[0], hub.Choose(c.Id, wire[2], "main|", new[] { Guest }, Family)!.ItemId);
        hub.Watched(Guest, new ChannelUse(c.Id, Family), wire[0]);
        Assert.Equal(wire[1], hub.Choose(c.Id, wire[2], "main|", new[] { Guest }, Family)!.ItemId);
        // Somebody new to it with them: from what they've both watched.
        Assert.Equal(wire[0], hub.Choose(c.Id, wire[2], "main|", new[] { Guest, Kid }, Family)!.ItemId);
        Assert.Equal(wire[2], hub.Tune(c.Id, Guest, false)!.ItemId);
    }

    [Fact]
    public void AnEpisodeHiddenFromOneOfThemStopsTheShowForThemTogether()
    {
        var (hub, c, wire) = Wire();
        _library.HiddenFromKid.Add(wire[1]);
        _time.Advance(TimeSpan.FromHours(3));
        Through(hub, c, Kid, 1);
        // Never to come for the child, who goes on past it alone; together, the other would miss it.
        Assert.Equal(wire[2], hub.Tune(c.Id, Kid, false)!.ItemId);
        hub.Watched(Kid, new ChannelUse(c.Id, Family), wire[0]);
        hub.Watched(Guest, new ChannelUse(c.Id, Family), wire[0]);
        Assert.Null(hub.Choose(c.Id, wire[2], "main|", new[] { Kid, Guest }, Family));
        hub.Watched(Guest, new ChannelUse(c.Id, Family), wire[1]);
        Assert.Equal(wire[2], hub.Choose(c.Id, wire[2], "main|", new[] { Kid, Guest }, Family)!.ItemId);
    }

    [Fact]
    public void AFilmFurtherIntoAFranchiseIsRecommendedAsTheFranchise()
    {
        var films = _library.Show(ShowB, "Marvel", 4, 60);
        _library.Run(ShowB, "Marvel Cinematic Universe", ChannelRun.Franchise, films);
        var hub = Hub();
        var c = hub.Create(Edit(ShowB), Admin, true);
        hub.Watched(Guest, Alone(c), films[2]);
        var from = _time.GetUtcNow();
        // The first film, one further on, one they've watched here, one further on.
        Assert.Equal(new[] { "Marvel 1", "Marvel Cinematic Universe", "Marvel 3", "Marvel Cinematic Universe" }, Titles(hub.Guide(Guest, false, from, from.AddHours(3)).Single().Programs));
        Assert.Equal("Marvel Cinematic Universe", Titles(hub.Guide(Guest, false, from, from.AddHours(3), Family).Single().Programs)[2]);
        _time.Advance(TimeSpan.FromHours(3));
        Assert.Equal(films[0], hub.Tune(c.Id, Guest, false)!.ItemId);
    }

    [Fact]
    public void APlaylistOnAChannelIsWatchedInItsOwnOrder()
    {
        // Its order isn't the films' own: the playlist's is the one followed.
        var films = _library.Show(ShowB, "Star", 4, 60);
        _library.Run(ShowB, "Star Saga", ChannelRun.Franchise, films);
        var list = Guid.NewGuid();
        var order = new[] { films[3], films[0], films[1], films[2] };
        _library.Sources[list] = order.Select(f => new PlayItem(f, 3_600_000)).ToList();
        _library.Lists.Add(list);
        var hub = Hub();
        var c = Make(hub, Playlist(list) with { Shuffle = true });
        _time.Advance(TimeSpan.FromHours(2));
        // Repeats may come between, never one ahead.
        Assert.Equal(order, Through(hub, c, Guest, 40).Select(p => p.ItemId).Distinct());
    }

    [Fact]
    public void ATitleWaitsForWhatComesBeforeItInTheirPlaylist()
    {
        var films = _library.Show(ShowB, "Film", 3, 60);
        var elsewhere = Guid.NewGuid();
        _library.Names[elsewhere] = "Elsewhere";
        var hub = Hub();
        var c = Make(hub, films.Select(f => new ChannelSource(SourceKind.Item, f, "Film")).ToArray());
        foreach (var f in films)
        {
            _library.Sources[f] = new List<PlayItem> { new(f, 3_600_000) };
        }

        c = Make(hub, c.Sources.ToArray());
        // The other order round, all of it on this channel: that order is kept.
        _library.Own.Add((Guest, new ChannelOrder(ShowA, films.AsEnumerable().Reverse().ToList(), new HashSet<Guid>(), true)));
        Assert.Equal(films.AsEnumerable().Reverse(), Through(hub, c, Guest, 9).Select(p => p.ItemId).Distinct());

        // One the channel hasn't comes before the second: that waits until they've reached it in the playlist.
        _library.Own.Clear();
        var reached = new HashSet<Guid>();
        _library.Own.Add((Kid, new ChannelOrder(ShowA, new[] { elsewhere, films[1] }, reached, true)));
        Assert.Equal(new[] { films[0], films[2] }, Through(hub, c, Kid, 2).Select(p => p.ItemId));
        var from = _time.GetUtcNow();
        var second = hub.Guide(Kid, false, from, from.AddHours(3)).Single(g => g.Channel.Id == c.Id).Programs[1];
        Assert.Equal(("Film 2", false, true), (second.Title, second.Available, second.Later));
        // Nobody else's playlist holds anything back, unless they're watching together.
        Assert.Equal(films[1], hub.Choose(c.Id, films[1], "main|", new[] { Guest }, Family)!.ItemId);
        Assert.Null(hub.Choose(c.Id, films[1], "main|", new[] { Guest, Kid }, Family));
        reached.Add(elsewhere);
        Assert.Equal(films[1], hub.Tune(c.Id, Kid, false, from.AddHours(1))!.ItemId);
    }

    [Fact]
    public void OrdersThatContradictEachOtherGiveWayToTheShows()
    {
        var (hub, c, wire) = Wire();
        _library.Own.Add((Guest, new ChannelOrder(ShowB, wire.AsEnumerable().Reverse().ToList())));
        Assert.Equal(wire, Through(hub, c, Guest, 6).Select(p => p.ItemId));
    }

    [Fact]
    public void StartingOverIsForThatChannelAndThatCompanyOnly()
    {
        var (hub, c, wire) = Wire();
        var other = hub.Create(Edit(ShowA), Admin, true);
        Through(hub, c, Guest, 2);
        Through(hub, other, Guest, 3);
        hub.Watched(Guest, new ChannelUse(c.Id, Family), wire[0]);
        var place = hub.Places(Guest, false).Single(p => p.ChannelId == c.Id);
        Assert.Equal(("The Wire", "Series", 2, 6), (place.Title, place.Kind, place.Watched, place.Total));
        Assert.Equal(1, hub.Places(Guest, false, Family).Single().Watched);

        hub.StartOver(Guest, false, Alone(c), place.ItemId);
        Assert.Equal(wire[0], hub.Tune(c.Id, Guest, false)!.ItemId);
        Assert.Equal(other.Id, hub.Places(Guest, false).Single().ChannelId);
        Assert.Equal(1, hub.Places(Guest, false, Family).Single().Watched);
        // The channel gone, so are its places.
        hub.Delete(other.Id, true);
        Assert.Empty(hub.Places(Guest, false));
    }

    [Fact]
    public void AListsNameIsOnlyForThoseWhoCanOpenIt()
    {
        var films = _library.Show(ShowB, "Film", 3, 60);
        _library.Lists.Add(ShowB);
        _library.HiddenFromKid.Add(ShowB);
        var hub = Hub();
        var c = Make(hub, Playlist(ShowB));
        hub.Watched(Kid, Alone(c), films[0]);
        hub.Watched(Guest, Alone(c), films[0]);
        Assert.Equal((string.Empty, "List", 1, 3), hub.Places(Kid, false).Select(p => (p.Title, p.Kind, p.Watched, p.Total)).Single());
        Assert.Equal("Our list", hub.Places(Guest, false).Single().Title);
    }

    [Fact]
    public void PlacesAreKeptBetweenRestarts()
    {
        var file = Path.Combine(Path.GetTempPath(), Guid.NewGuid() + ".db");
        try
        {
            var (one, two) = (new ChannelUse(Guid.NewGuid()), new ChannelUse(Guid.NewGuid(), Family));
            var (a, b) = (Guid.NewGuid(), Guid.NewGuid());
            using (var db = new CompanionDb(file))
            {
                var places = new ChannelPlaces(db, _time);
                places.Add(Guest, one, a);
                places.Add(Guest, one, b);
                places.Add(Guest, two, a);
                places.Clear(Guest, one, new[] { b });
            }

            using (var db = new CompanionDb(file))
            {
                var places = new ChannelPlaces(db, _time);
                Assert.Equal(new[] { a }, places.Watched(Guest, one));
                Assert.Equal(new[] { a }, places.Watched(Guest, two));
                Assert.Empty(places.Watched(Guest, two with { Group = null }));
                places.Forget(one.Channel);
            }

            using (var db = new CompanionDb(file))
            {
                var places = new ChannelPlaces(db, _time);
                Assert.Empty(places.Watched(Guest, one));
                Assert.Single(places.Watched(Guest, two));
            }
        }
        finally
        {
            File.Delete(file);
        }
    }

    [Fact]
    public void ASittingOnAChannelSaysWhichChannel()
    {
        var book = new PlaylistSittings(null!, null!, null!, null!, null!, _time, new ChannelPlaces(null, _time));
        book.OnChannel(Guest, ShowA, Family, new OwnState(false, 0, 0, null));
        // The diary's: watched, but in no playlist.
        Assert.Null(book.For(Guest, ShowA));
        Assert.Equal((true, Family), (book.ExportState().Single().Channel, book.ExportState().Single().PlaylistId));
    }
}
