using Microsoft.Data.Sqlite;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Diary;
using Raven.Companion.Playlists;
using Raven.Companion.Storage;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>companion.db's copies, its layout's version, coming back from damage, and never deleting what can't be read.</summary>
public class DatabaseCopiesTests
{
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-30T20:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly string _path = Path.Combine(Directory.CreateTempSubdirectory().FullName, "companion.db");

    private static void Close(CompanionDb db)
    {
        db.Dispose();
        SqliteConnection.ClearAllPools();
    }

    [Fact]
    public void ACopyHoldsEverythingButTheFingerprints()
    {
        using var db = new CompanionDb(_path);
        db.PutPair("state", "partners", "groups");
        db.PutRecord("diary", "sam", "1", "{}", 5);
        db.PutPrint(Guid.NewGuid(), true, "v1", [1, 2, 3]);
        // A store's own tables too, however they're named and numbered.
        db.Execute("CREATE TABLE \"odd name\"(id INTEGER PRIMARY KEY AUTOINCREMENT, t TEXT)");
        db.Execute("CREATE UNIQUE INDEX odd_t ON \"odd name\"(t)");
        db.Execute("INSERT INTO \"odd name\"(t) VALUES ('kept')");

        using var copy = new CompanionDb(db.Copies!.Make(_time.GetUtcNow()));
        Assert.Equal("groups", copy.Pair("state", "partners"));
        Assert.Equal("{}", copy.Record("diary", "sam", "1"));
        Assert.Empty(copy.PrintItems(true));
        Assert.Equal("kept", copy.Rows("SELECT id, t FROM \"odd name\"").Single().Value);
        Assert.Equal(3, copy.Rows("SELECT name, name FROM sqlite_master WHERE name IN ('records_at', 'odd_t', 'prints')").Count);
        Assert.Equal(db.Version, copy.Version);
    }

    [Fact]
    public void OneIsMadeADayAndOnlyTheNewestAreKept()
    {
        using var db = new CompanionDb(_path);
        var copier = new DatabaseCopier(db, _time, NullLogger<DatabaseCopier>.Instance);
        Assert.True(copier.CopyIfDue());
        _time.Advance(TimeSpan.FromHours(23));
        // Restarted meanwhile: still not due.
        Assert.False(new DatabaseCopier(db, _time, NullLogger<DatabaseCopier>.Instance).CopyIfDue());
        for (var day = 0; day < 7; day++)
        {
            _time.Advance(TimeSpan.FromDays(1));
            Assert.True(copier.CopyIfDue());
        }

        Assert.Equal(DatabaseCopies.Kept, db.Copies!.All().Count);
        Assert.Equal(_time.GetUtcNow(), db.Copies.NewestAt());
    }

    [Fact]
    public void ADamagedDatabaseIsReplacedByItsNewestWholeCopyAndKept()
    {
        var db = new CompanionDb(_path);
        db.PutPair("a", "b", "older");
        db.Copies!.Make(_time.GetUtcNow());
        db.PutPair("a", "b", "newer");
        db.Copies.Make(_time.GetUtcNow().AddDays(1));
        var torn = db.Copies.Make(_time.GetUtcNow().AddDays(2));
        Close(db);
        File.WriteAllText(torn, "not a database at all, however long it goes on for");
        File.WriteAllText(_path, new string('x', 5000));

        using var back = new CompanionDb(_path);
        Assert.Equal("newer", back.Pair("a", "b"));
        Assert.Single(Directory.GetFiles(Path.GetDirectoryName(_path)!, "companion.db.damaged-*"), f => File.ReadAllText(f).StartsWith("xxx", StringComparison.Ordinal));
    }

    [Fact]
    public void WithNoCopyADamagedDatabaseIsKeptAndANewOneStarted()
    {
        File.WriteAllText(_path, new string('x', 5000));
        using var db = new CompanionDb(_path);
        db.PutPair("a", "b", "c");
        Assert.Equal("c", db.Pair("a", "b"));
        Assert.Single(Directory.GetFiles(Path.GetDirectoryName(_path)!, "companion.db.damaged-*"), f => new FileInfo(f).Length == 5000);
    }

    [Fact]
    public void DamageInsideNeverPushesAGoodCopyOut()
    {
        var db = new CompanionDb(_path);
        for (var i = 0; i < 2000; i++)
        {
            db.PutRecord("diary", "sam", i.ToString(System.Globalization.CultureInfo.InvariantCulture), new string('a', 200), i);
        }

        var good = db.Copies!.Make(_time.GetUtcNow());
        db.Execute("PRAGMA wal_checkpoint(TRUNCATE)");
        Close(db);
        using (var file = File.OpenWrite(_path))
        {
            // Everything after the first pages (the layout, which opening it reads).
            file.Seek(4096 * 20, SeekOrigin.Begin);
            file.Write(Enumerable.Repeat((byte)0xFF, 4096 * 40).ToArray());
        }

        using var damaged = new CompanionDb(_path);
        _time.Advance(TimeSpan.FromDays(2));
        Assert.False(new DatabaseCopier(damaged, _time, NullLogger<DatabaseCopier>.Instance).CopyIfDue());
        Assert.Equal(new[] { good }, Directory.GetFiles(Path.GetDirectoryName(good)!));
    }

    [Fact]
    public void AChangeOfLayoutIsMadeOnceAfterACopy()
    {
        string[] one = ["CREATE TABLE pairs(kind TEXT, key TEXT, value TEXT, PRIMARY KEY(kind, key))"];
        string[] two = [one[0], "ALTER TABLE pairs ADD COLUMN at INTEGER"];
        var db = new CompanionDb(_path, null, one);
        db.PutPair("a", "b", "c");
        Assert.Equal((1, 0), (db.Version, db.Copies!.All().Count));
        Close(db);

        db = new CompanionDb(_path, null, two);
        Assert.Equal((2, 1, "c"), (db.Version, db.Copies!.All().Count, db.Pair("a", "b")));
        Close(db);

        // Gone back to the logic before: left as it is.
        db = new CompanionDb(_path, null, one);
        Assert.Equal((2, 1), (db.Version, db.Copies!.All().Count));
        Close(db);

        // A step that fails leaves the layout, and its version, as they were.
        Assert.Throws<SqliteException>(() => new CompanionDb(_path, null, [.. two, "CREATE TABLE extra(a TEXT); NONSENSE"]));
        SqliteConnection.ClearAllPools();
        db = new CompanionDb(_path, null, two);
        Assert.Equal(2, db.Version);
        Assert.Empty(db.Rows("SELECT name, name FROM sqlite_master WHERE name = 'extra'"));
        Close(db);
    }

    [Fact]
    public void ADatabaseFromBeforeVersionsKeepsWhatItHolds()
    {
        var db = new CompanionDb(_path);
        db.PutPair("a", "b", "c");
        db.Execute("PRAGMA user_version = 0");
        Close(db);
        using var now = new CompanionDb(_path);
        Assert.Equal((1, "c"), (now.Version, now.Pair("a", "b")));
    }

    [Fact]
    public void ADiaryEntryThatCantBeReadIsNeverDeleted()
    {
        using var db = new CompanionDb(":memory:");
        var sam = Guid.NewGuid();
        db.PutRecord("diary", sam.ToString("N"), "torn", "{\"Id\":", 1);
        DiaryTitle Title(string name) => new(Guid.NewGuid(), "Movie", name, null, null, null, null, null, null, []);
        var hub = new DiaryHub(new DbDiaryStorage(db), _time);
        var entry = hub.Finished(sam, Title("Heat"))!;
        hub.Finished(sam, Title("Ronin"));
        Assert.Equal("{\"Id\":", db.Record("diary", sam.ToString("N"), "torn"));

        // What the person deletes still goes, and saving without loading first is as careful.
        var storage = new DbDiaryStorage(db);
        storage.Save(sam, storage.Load(sam).Where(e => e.Id != entry.Id).ToList());
        new DbDiaryStorage(db).Save(sam, []);
        Assert.Equal("torn", db.Records("diary", sam.ToString("N")).Single().Key);
    }

    [Fact]
    public void APlaylistRecordThatCantBeReadIsSetAsideBeforeANewOneTakesItsPlace()
    {
        using var db = new CompanionDb(":memory:");
        var (sam, list) = (Guid.NewGuid(), Guid.NewGuid());
        db.PutRecord("plrecord", sam.ToString("N"), list.ToString("N"), "{torn", 1);
        var book = new PlaylistRecordBook(db);
        Assert.NotNull(book.Stopped(sam, list, Guid.NewGuid(), 100, 100, true, 9));
        Assert.NotNull(book.Get(sam, list));
        Assert.Equal("{torn", db.Record("damaged", "plrecord|" + sam.ToString("N"), list.ToString("N")));
    }
}
