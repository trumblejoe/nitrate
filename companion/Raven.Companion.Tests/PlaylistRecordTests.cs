using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Partners;
using Raven.Companion.Playlists;
using Raven.Companion.Storage;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>A playlist's own record, apart from the person's own state, and sittings of it.</summary>
public class PlaylistRecordTests
{
    private static readonly Guid Sam = Guid.Parse("00000000-0000-0000-0000-0000000000a1");
    private static readonly Guid Alex = Guid.Parse("00000000-0000-0000-0000-0000000000a2");
    private static readonly Guid Playlist = Guid.Parse("00000000-0000-0000-0000-0000000000b1");
    private static readonly Guid One = Guid.Parse("00000000-0000-0000-0000-0000000000e1");
    private static readonly Guid Two = Guid.Parse("00000000-0000-0000-0000-0000000000e2");

    [Fact]
    public void ASittingMovesTheRecordOn()
    {
        var r = PlaylistRecord.Empty(Playlist);
        // Stopped part-way: a resume point, and where the playlist carries on from.
        r = PlaylistRules.Stopped(r, One, 600_000, 1_200_000, ended: false, atMs: 10);
        Assert.Equal(600_000, r.Resume[One]);
        Assert.Empty(r.Watched);
        Assert.Equal((One, 10L), (r.LastId!.Value, r.LastAtMs));
        // Past nine tenths: watched, its resume point gone.
        r = PlaylistRules.Stopped(r, One, 1_100_000, 1_200_000, ended: false, atMs: 20);
        Assert.Equal([One], r.Watched);
        Assert.Empty(r.Resume);
        // Barely started: no resume point; played to the end with no length known: watched.
        r = PlaylistRules.Stopped(r, Two, 30_000, null, ended: false, atMs: 30);
        Assert.Empty(r.Resume);
        Assert.DoesNotContain(Two, r.Watched);
        r = PlaylistRules.Stopped(r, Two, 30_000, null, ended: true, atMs: 40);
        Assert.Equal([One, Two], r.Watched);
    }

    [Fact]
    public void RecordsAreEachPersonsOwn()
    {
        using var db = new CompanionDb(":memory:");
        var book = new PlaylistRecordBook(db);
        var started = new PlaylistRecord(Playlist, [One], new Dictionary<Guid, long>(), One, 5);
        book.Put(Sam, started);
        Assert.Equal([One], book.Get(Sam, Playlist)!.Watched);
        Assert.Null(book.Get(Alex, Playlist));
        Assert.Empty(book.All(Alex));

        book.Stopped(Sam, Playlist, Two, 300_000, 1_200_000, ended: false, atMs: 50);
        var now = Assert.Single(book.All(Sam));
        Assert.Equal(300_000, now.Resume[Two]);
        Assert.Equal(Two, now.LastId);

        // Its broadcast schedule beside it: a record of its own, whose year carries on through a sitting.
        book.Put(Sam, new PlaylistRecord(Playlist, [], new Dictionary<Guid, long>(), null, 0, StartYear: 2027, Broadcast: true));
        book.Stopped(Sam, Playlist, One, 1_200_000, 1_200_000, ended: true, atMs: 60, broadcast: true);
        var aired = book.Get(Sam, Playlist, broadcast: true)!;
        Assert.Equal((2027, One), (aired.StartYear, Assert.Single(aired.Watched)));
        Assert.Equal(Two, book.Get(Sam, Playlist)!.LastId);
        Assert.Equal(2, book.All(Sam).Count);
        Assert.Throws<ArgumentException>(() => book.Put(Sam, aired with { StartYear = 12 }));

        // An app's record of absurd size is refused.
        Assert.Throws<ArgumentException>(() => book.Put(Sam, new PlaylistRecord(Playlist, Enumerable.Range(0, PlaylistRecordBook.MaxEntries + 1).Select(_ => Guid.NewGuid()).ToList(), new Dictionary<Guid, long>(), null, 0)));
    }

    [Fact]
    public void ARewatchIsThereOnlyWhileItsUnderWay()
    {
        using var db = new CompanionDb(":memory:");
        var book = new PlaylistRecordBook(db);

        // Never started: a stop doesn't make one.
        Assert.Null(book.Stopped(Sam, Playlist, One, 1_200_000, 1_200_000, ended: true, atMs: 10, rewatch: true));
        Assert.Empty(book.All(Sam));

        // Started beside a playlist's record of the same id: each its own.
        book.Put(Sam, new PlaylistRecord(Playlist, [Two], new Dictionary<Guid, long>(), Two, 5));
        book.Put(Sam, new PlaylistRecord(Playlist, [], new Dictionary<Guid, long>(), One, 20, Rewatch: true));
        book.Stopped(Sam, Playlist, One, 1_200_000, 1_200_000, ended: true, atMs: 30, rewatch: true);
        Assert.Equal([One], book.Get(Sam, Playlist, rewatch: true)!.Watched);
        Assert.Equal([Two], book.Get(Sam, Playlist)!.Watched);

        // Stopped by its owner only, and a playback still going doesn't bring it back.
        Assert.False(book.End(Alex, Playlist));
        Assert.True(book.End(Sam, Playlist));
        Assert.False(book.End(Sam, Playlist));
        Assert.Null(book.Stopped(Sam, Playlist, Two, 1_200_000, 1_200_000, ended: true, atMs: 40, rewatch: true));
        Assert.Equal([Two], Assert.Single(book.All(Sam)).Watched);
    }

    [Fact]
    public void ATitleKeepsItsOwnPlaceOnEachWatchlist()
    {
        using var db = new CompanionDb(":memory:");
        var book = new PlaylistRecordBook(db);

        // Not on the list: a stop doesn't put it there.
        Assert.Null(book.Stopped(Sam, Playlist, One, 1_200_000, 1_200_000, ended: true, atMs: 10, list: "mornings"));

        // The same show on two lists, and being watched again besides: each its own record.
        PlaylistRecord On(string? list, bool rewatch = false) => new(Playlist, [], new Dictionary<Guid, long>(), null, 5, Rewatch: rewatch, List: list);
        book.Put(Sam, On("mornings"));
        book.Put(Sam, On("evenings.playlist"));
        book.Put(Sam, On(null, rewatch: true));
        book.Stopped(Sam, Playlist, One, 1_200_000, 1_200_000, ended: true, atMs: 20, list: "mornings");
        Assert.Equal([One], book.Get(Sam, Playlist, list: "mornings")!.Watched);
        Assert.Empty(book.Get(Sam, Playlist, list: "evenings.playlist")!.Watched);
        Assert.Empty(book.Get(Sam, Playlist, rewatch: true)!.Watched);
        Assert.Null(book.Get(Sam, Playlist));
        Assert.Equal(3, book.All(Sam).Count);

        // Taken off one list: the other and the rewatch stay, and nobody else can do it.
        Assert.False(book.End(Alex, Playlist, "mornings"));
        Assert.True(book.End(Sam, Playlist, "mornings"));
        Assert.Null(book.Stopped(Sam, Playlist, Two, 1_200_000, 1_200_000, ended: true, atMs: 30, list: "mornings"));
        Assert.Equal(2, book.All(Sam).Count);

        // Only an id the apps make names a list.
        Assert.Throws<ArgumentException>(() => book.Put(Sam, On("Mornings~rewatch")));
        Assert.Throws<ArgumentException>(() => book.Put(Sam, On(string.Empty)));
    }

    [Fact]
    public void WhatsWatchedFromAWatchlistNeverCountsAsTheirOwn()
    {
        var at = DateTimeOffset.UnixEpoch;
        var fresh = new OwnState(false, 0, 0, null);

        // New to them or not, their own state is put back; the diary has it as a viewing of theirs.
        Assert.False(PlaylistSittings.CountsAsOwn(new PlaylistSittingState(Sam, One, Playlist, fresh, at, List: "mornings")));
        var sittings = new PlaylistSittings(null!, null!, null!, null!, null!, new FakeTimeProvider(at));
        sittings.Playing(Sam, One, Playlist, fresh, list: "mornings");
        Assert.True(sittings.OwnViewing(Sam, One));

        // Started again as their own rewatch: the list is out of it.
        sittings.Playing(Sam, One, Playlist, fresh, rewatch: true);
        Assert.Null(Assert.Single(sittings.ExportState()).List);
    }

    [Fact]
    public void OnlyAnEpisodeNewToThemCountsAsTheirOwnInARewatch()
    {
        var at = DateTimeOffset.UnixEpoch;
        var seen = new OwnState(true, 0, 2, 20);
        var fresh = new OwnState(false, 0, 0, null);
        Assert.False(PlaylistSittings.CountsAsOwn(new PlaylistSittingState(Sam, One, Playlist, seen, at, Rewatch: true)));
        Assert.True(PlaylistSittings.CountsAsOwn(new PlaylistSittingState(Sam, One, Playlist, fresh, at, Rewatch: true)));
        Assert.False(PlaylistSittings.CountsAsOwn(new PlaylistSittingState(Sam, One, Playlist, fresh, at)));

        // A viewing of their own in the diary, unlike a playlist's.
        var sittings = new PlaylistSittings(null!, null!, null!, null!, null!, new FakeTimeProvider(at));
        sittings.Playing(Sam, One, Playlist, seen, rewatch: true);
        sittings.Playing(Sam, Two, Playlist, seen);
        Assert.True(sittings.OwnViewing(Sam, One));
        Assert.False(sittings.OwnViewing(Sam, Two));
    }

    [Fact]
    public void TheOldRecordsAreDropped()
    {
        // The old records started from each person's own watching: none is read, and they're gone.
        using var db = new CompanionDb(":memory:");
        db.PutRecord("plrec", Sam.ToString("N"), Playlist.ToString("N"), "{}", 5);
        var book = new PlaylistRecordBook(db);
        Assert.Empty(book.All(Sam));
        Assert.Empty(db.Records("plrec", null));
    }

    [Fact]
    public void ASittingKeepsTheStateFromBeforeItsFirstSaying()
    {
        var time = new FakeTimeProvider(DateTimeOffset.UnixEpoch);
        var sittings = new PlaylistSittings(null!, null!, null!, null!, null!, time);
        sittings.Playing(Sam, One, Playlist, new OwnState(false, 120_000, 1, 10));
        sittings.Playing(Sam, One, Playlist, new OwnState(true, 0, 2, 20));
        Assert.Equal(Playlist, sittings.For(Sam, One));
        Assert.Null(sittings.For(Alex, One));
        Assert.False(sittings.ExportState().Single().Before.Played);

        // Played on its own after all: nothing is put back or recorded.
        sittings.NotInPlaylist(Sam, One);
        Assert.Null(sittings.For(Sam, One));
        Assert.False(sittings.Stopped(Sam, One, 0, ended: true));
    }

    [Fact]
    public void ForgetsSittingsThatNeverStopped()
    {
        var time = new FakeTimeProvider(DateTimeOffset.UnixEpoch);
        var sittings = new PlaylistSittings(null!, null!, null!, null!, null!, time);
        sittings.Playing(Sam, One, Playlist, new OwnState(false, 0, 0, null));
        time.Advance(PlaylistSittings.Keep + TimeSpan.FromMinutes(1));
        Assert.Null(sittings.For(Sam, One));
        Assert.False(sittings.Stopped(Sam, One, 0, ended: true));

        // Handed to the next logic.
        var next = new PlaylistSittings(null!, null!, null!, null!, null!, time);
        sittings.Playing(Alex, Two, Playlist, new OwnState(false, 0, 0, null));
        next.ImportState(sittings.ExportState());
        Assert.Equal(Playlist, next.For(Alex, Two));
    }
}
