using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Playlists;
using Nitrate.Companion.Storage;
using Nitrate.Companion.WatchOrders;
using Xunit;

namespace Nitrate.Companion.Tests.WatchOrders;

/// <summary>The admins' side of watch orders, and what each person is told of how far they are. Made-up titles only.</summary>
public sealed class WatchOrderDeskTests : IDisposable
{
    private const string Release = "b02e30b2-9810-4053-a0b6-ceb47ddcff43";
    private readonly string _folder = Directory.CreateTempSubdirectory("desk").FullName;
    private readonly WatchOrderTests.Shelf _shelf = new();
    private readonly WatchOrderStore _store = new(null) { Settings = new WatchOrderSettings(true) };
    private readonly CompanionDb _db;
    private readonly PlaylistRecordBook _records;
    private readonly OrderLists _lists;
    private readonly WatchOrderKeeper _keeper;
    private readonly WatchOrderDesk _desk;

    public WatchOrderDeskTests()
    {
        _db = new CompanionDb(Path.Combine(_folder, "companion.db"));
        _records = new PlaylistRecordBook(_db);
        Directory.CreateDirectory(Path.Combine(_folder, "lists"));
        File.WriteAllText(
            Path.Combine(_folder, "lists", "island-release.txt"),
            $"# id: {Release}\nplaylist: Island Release\ndescription: As it came out.\n@ Island (2010)\nS01E01-E05\nbreak: 1 week\nmovie: Island Film (2012)\nmovie: Lost Film (2013)\n@ Harbor\nS01E01-E02\nS02E01");
        File.WriteAllText(Path.Combine(_folder, "lists", "elsewhere.txt"), "# id: 82d4f4e3-bd8d-4d98-aa1d-2ba120e04df3\nplaylist: Elsewhere\n@ Not Here\nS01E01-E02");
        _lists = new OrderLists(_folder, null, new FakeTimeProvider(DateTimeOffset.Parse("2026-12-28T12:00:00Z")));
        _keeper = new(_store, _lists, _shelf, _records, new OldPlugin(() => false, Path.Combine(_folder, "old.xml"), Path.Combine(_folder, "old")), NullLogger<WatchOrderKeeper>.Instance);
        _desk = new(_store, _lists, _keeper);
    }

    public void Dispose()
    {
        _db.Dispose();
        Directory.Delete(_folder, true);
    }

    [Fact]
    public void SaysWhatAnOrderLacksByNumbersOnly()
    {
        var read = _desk.Read();
        // An order with nothing here isn't listed, nor are its shows.
        var order = Assert.Single(read.Orders);
        Assert.Equal(("Island Release", 10, 4, false, true), (order.Name, order.Titles, order.Here, order.Recommended, order.ShowMissing));
        Assert.Equal(["Harbor"], read.NotFound);

        var detail = _desk.Detail(Release)!;
        Assert.Equal((1, 1), (detail.Films, detail.Breaks));
        Assert.Equal(("Harbor", false, 3), (detail.Shows[0].Name, detail.Shows[0].Here, detail.Shows[0].Episodes));
        Assert.Equal(["S01E01-E02", "S02E01"], detail.Shows[0].Codes);
        Assert.Equal(("Island (2010)", true), (detail.Shows[1].Name, detail.Shows[1].Here));
        Assert.Equal(["S01E04-E05"], detail.Shows[1].Codes);
        Assert.Null(_desk.Detail("Nothing"));
    }

    [Fact]
    public void MarksAreKeptApart()
    {
        Assert.True(_desk.Mark(Release, true, null));
        Assert.True(_desk.Mark(Release, null, false));
        var order = _desk.Read().Orders[0];
        Assert.True(order.Recommended && !order.ShowMissing);
        _desk.Mark(Release, false, null);
        Assert.False(_desk.Read().Orders[0].Recommended);
        Assert.False(_desk.Mark("Nothing", true, null));
    }

    [Fact]
    public void AShowUnderAnotherNameIsFoundAtOnce()
    {
        _desk.Name("Harbor", "Island");
        var read = _desk.Read();
        Assert.Equal([new ShowName("Harbor", "Island")], read.Names);
        Assert.Empty(read.NotFound);
        Assert.Equal(6, read.Orders[0].Here);
        _desk.Name("harbor", null);
        Assert.Empty(_desk.Read().Names);
        Assert.Equal(4, _desk.Read().Orders[0].Here);
    }

    [Fact]
    public async Task ListsOfTheirOwnAreMadeChangedAndDeleted()
    {
        await _desk.SaveAsync(new("Quiet Island", "A short one.", ["@ Island (2010)", "S01E01-E02", "break: 1 week", "movie: Island Film (2012)"]), default);
        var made = _desk.Read().Orders.Single(o => o.Own);
        Assert.Equal(("Quiet Island", 3, 3), (made.Name, made.Titles, made.Here));
        Assert.Equal(["@ Island (2010)", "S01E01-E02", "break: 1 week", "movie: Island Film (2012)"], _desk.Own(made.Id)!.Lines);

        var joe = Guid.NewGuid();
        await _keeper.FollowAsync(joe, made.Id, true, default);
        // Another name, in any script: the same list, still followed.
        Assert.Equal(made.Id, await _desk.SaveAsync(new("島", null, ["@ Island (2010)", "S01E01"], made.Id), default));
        var changed = _desk.Read().Orders.Single(o => o.Own);
        Assert.Equal((made.Id, "島", 1), (changed.Id, changed.Name, changed.Titles));
        Assert.True(_keeper.Orders(joe).Single(o => o.Id == made.Id).Following);

        Assert.True(_desk.Delete(made.Id));
        Assert.False(_desk.Delete(Release));
        // The playlist stays, as an ordinary one nobody follows.
        Assert.Single(_shelf.All);
        Assert.Empty(_store.Of(joe).Lists);
        Assert.Empty(_store.Playlists());
    }

    [Theory]
    [InlineData(" ", "S01E01", "order_name")]
    [InlineData("Island release", "S01E01", "order_name_taken")]
    [InlineData("Mine", "break: 1 week", "order_empty")]
    [InlineData("Mine", "what is this", "order_line")]
    public async Task WhatCantBeSavedSaysWhy(string name, string line, string code) =>
        Assert.Equal(code, (await Assert.ThrowsAsync<SaidException>(() => _desk.SaveAsync(new(name, null, ["@ Island (2010)", line]), default))).Said.Code);

    [Fact]
    public async Task ToldHowFarTheyAreAlsoOnceTheyStopped()
    {
        var joe = Guid.NewGuid();
        Assert.Null(_keeper.Orders(joe)[0].Watched);
        var order = await _keeper.FollowAsync(joe, Release, true, default);
        Assert.Equal(0, order!.Watched);
        _records.Put(joe, PlaylistRecord.Empty(order.PlaylistId!.Value) with { Watched = [_shelf.Episodes[0], _shelf.Episodes[1]] });
        var left = await _keeper.FollowAsync(joe, Release, false, default);
        Assert.Equal((false, null, 2), (left!.Following, left.PlaylistId, left.Watched));
        var again = await _keeper.FollowAsync(joe, Release, true, default);
        Assert.Equal((true, 2), (again!.Following, again.Watched));
        Assert.NotEqual(order.PlaylistId, again.PlaylistId);
    }

    [Fact]
    public void NothingIsListedWhileOff()
    {
        _desk.Turn(false);
        var read = _desk.Read();
        Assert.False(read.On);
        Assert.Empty(read.Orders);
        Assert.Null(_desk.Detail(Release));
    }
}
