using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Storage;
using Raven.Companion.WatchOrders;
using Xunit;

namespace Raven.Companion.Tests.WatchOrders;

/// <summary>Watch orders made on this server, in the database, and the files they were.</summary>
public sealed class OwnListsTests : IDisposable
{
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-31T10:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly CompanionDb _db = new(":memory:");
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "own-" + Guid.NewGuid().ToString("N"));

    public void Dispose()
    {
        _db.Dispose();
        if (Directory.Exists(_dir))
        {
            Directory.Delete(_dir, true);
        }
    }

    private OwnLists Lists() => new(_db, _dir, _time);

    private string Filed(string name, string text)
    {
        Directory.CreateDirectory(_dir);
        var path = Path.Combine(_dir, name);
        File.WriteAllText(path, text);
        File.SetLastWriteTimeUtc(path, _time.GetUtcNow().UtcDateTime);
        return path;
    }

    [Fact]
    public void SavedReadBackAndChecked()
    {
        var id = OwnLists.NewId();
        Assert.True(Lists().Save(id, "Our Family Order", "For\nSundays", ["@ Show A", "S01E01-E03", "break: 1 week", "movie: Movie B (2001)"]).Own);
        var read = Assert.Single(Lists().Load());
        Assert.Equal((id, "Our Family Order", "For Sundays", 4, true), (read.Id, read.PlaylistName, read.Description, read.Entries.Count, read.Own));
        Assert.Equal(["@ Show A", "S01E01-E03", "break: 1 week", "movie: Movie B (2001)"], Lists().Lines(id));

        Assert.Throws<InvalidDataException>(() => Lists().Save(OwnLists.NewId(), "Empty", null, []));
        Assert.Throws<FormatException>(() => Lists().Save("../..", "Up", null, ["movie: Movie B (2001)"]));
        Assert.Throws<InvalidDataException>(() => Lists().Save(OwnLists.NewId(), "Sneaky", null, ["playlist: MCU Release", "movie: Movie B (2001)"]));
        Assert.Single(Lists().Load());
        Assert.False(Directory.Exists(_dir));
        Lists().Delete(id);
        Assert.Empty(Lists().Load());
    }

    [Fact]
    public void FilesMoveInAndGoAfterAWeek()
    {
        var id = OwnLists.NewId();
        var file = Filed("a.txt", $"# id: {id}\r\nplaylist: Sundays\r\nmovie: Movie B (2001)\r\n");
        var torn = Filed("torn.txt", "S01E01");
        Assert.Equal(id, Assert.Single(Lists().Load()).Id);
        Assert.Equal(["movie: Movie B (2001)"], Lists().Lines(id));

        // Changed here since: the file, older, changes nothing.
        _time.Advance(TimeSpan.FromHours(1));
        Lists().Save(id, "Mondays", null, ["movie: Movie B (2001)"]);
        Assert.Equal("Mondays", Assert.Single(Lists().Load()).PlaylistName);

        // Changed by the logic before: taken in, and kept a week from then.
        _time.Advance(TimeSpan.FromDays(6));
        Filed("a.txt", $"# id: {id}\nplaylist: Tuesdays\nmovie: Movie B (2001)\n");
        Assert.Equal("Tuesdays", Assert.Single(Lists().Load()).PlaylistName);
        _time.Advance(TimeSpan.FromDays(2));
        Lists().Load();
        Assert.True(File.Exists(file));
        _time.Advance(OwnLists.KeepFiles);
        Assert.Equal("Tuesdays", Assert.Single(Lists().Load()).PlaylistName);
        Assert.False(File.Exists(file));
        Assert.True(File.Exists(torn));
    }

    [Fact]
    public void ADeletedListIsNotBackFromItsFile()
    {
        Filed("by-hand.txt", "playlist: Sundays\nmovie: Movie B (2001)");
        var id = Assert.Single(Lists().Load()).Id;
        Lists().Delete(id);
        Assert.Empty(Lists().Load());
        Assert.Empty(Directory.GetFiles(_dir));
    }

    [Fact]
    public void ADamagedRowIsMadeGoodFromItsFileOrLeftAsItIs()
    {
        var id = OwnLists.NewId();
        Filed("a.txt", $"# id: {id}\nplaylist: Sundays\nmovie: Movie B (2001)");
        Lists().Load();
        var lost = Guid.NewGuid().ToString("N");
        _db.PutRecord("own-order", "all", Guid.Parse(id).ToString("N"), "{torn", _time.GetUtcNow().ToUnixTimeMilliseconds());
        _db.PutRecord("own-order", "all", lost, "{torn too", 1);
        Assert.Equal("Sundays", Assert.Single(Lists().Load()).PlaylistName);
        Assert.Equal("{torn", _db.Records("damaged", null).Single().Value);
        Assert.Equal("{torn too", _db.Record("own-order", "all", lost));
    }
}
