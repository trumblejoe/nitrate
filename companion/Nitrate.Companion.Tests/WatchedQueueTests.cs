using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Time.Testing;
using MediaBrowser.Model.Entities;
using Nitrate.Companion.Partners;
using Nitrate.Companion.Storage;
using Nitrate.Companion.Watched;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Watched/Unwatched answered at once, saved to Jellyfin a moment later, in order, with nothing lost.</summary>
public class WatchedQueueTests
{
    private static readonly Guid Sam = Guid.Parse("00000000-0000-0000-0000-0000000000a1");
    private static readonly Guid Alex = Guid.Parse("00000000-0000-0000-0000-0000000000a2");
    private static readonly Guid One = Guid.Parse("00000000-0000-0000-0000-0000000000e1");
    private static readonly Guid Two = Guid.Parse("00000000-0000-0000-0000-0000000000e2");
    private static readonly Guid Hidden = Guid.Parse("00000000-0000-0000-0000-0000000000e9");
    private static readonly Guid Show = Guid.Parse("00000000-0000-0000-0000-0000000000f1");

    /// <summary>Stands in for Jellyfin's mark: what was saved, in order, each title's state, and saves that fail on demand.</summary>
    private sealed class Marker : IWatchMarker
    {
        public List<(Guid User, Guid Item, bool Played)> Saved { get; } = new();

        public List<(Guid User, Guid Item, OwnState State)> Put { get; } = new();

        public Dictionary<(Guid User, Guid Item), OwnState> States { get; } = new();

        public long Now { get; set; } = 1_000_000;

        public int FailNext { get; set; }

        public Action? DuringSave { get; set; }

        public bool Visible(Guid user, Guid itemId) => itemId != Hidden;

        public bool Mark(Guid user, Guid itemId, bool played)
        {
            if (FailNext > 0)
            {
                FailNext--;
                throw new InvalidOperationException("database is locked");
            }

            DuringSave?.Invoke();
            Saved.Add((user, itemId, played));
            if (itemId != Show)
            {
                States[(user, itemId)] = StateOf(user, itemId).Marked(played, Now);
            }

            return true;
        }

        public OwnState? State(Guid user, Guid itemId) => itemId == Show ? null : StateOf(user, itemId);

        bool IWatchMarker.Put(Guid user, Guid itemId, OwnState state)
        {
            Put.Add((user, itemId, state));
            States[(user, itemId)] = state;
            return true;
        }

        private OwnState StateOf(Guid user, Guid itemId) => States.TryGetValue((user, itemId), out var s) ? s : new OwnState(false, 0, 0, null);
    }

    private static (WatchedQueue Queue, Marker Marker, FakeTimeProvider Time) Make(CompanionDb db)
    {
        var marker = new Marker();
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000_000));
        return (new WatchedQueue(db, marker, null, time, NullLogger.Instance), marker, time);
    }

    [Fact]
    public void SavesInTheOrderPressedAndANewerPressReplacesOneWaiting()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        Assert.Equal([Hidden], queue.Press(Sam, [One, Hidden], played: true));
        time.Advance(TimeSpan.FromSeconds(1));
        queue.Press(Alex, [Two], played: true);
        time.Advance(TimeSpan.FromSeconds(1));
        // Changed their mind before it was saved: only the last press counts.
        queue.Press(Sam, [One], played: false);
        Assert.False(queue.Waiting(Sam)[One].Played);
        Assert.DoesNotContain(Hidden, queue.Waiting(Sam).Keys);

        Assert.Equal(2, queue.SaveDue());
        // Watched never reached Jellyfin: the title is put back as it was (an undo, not a watch).
        Assert.Equal([(Alex, Two, true)], marker.Saved);
        Assert.Equal([(Sam, One, new OwnState(false, 0, 0, null))], marker.Put);
        Assert.Empty(queue.Waiting(Sam));
    }

    [Fact]
    public void AFailedSaveIsTriedAgainLaterAndNothingIsLostAcrossARestart()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        marker.FailNext = 1;
        queue.Press(Sam, [One], played: true);
        Assert.Equal(0, queue.SaveDue());
        Assert.Equal(1, queue.Waiting(Sam)[One].Tries);
        // Not again straight away.
        Assert.Equal(0, queue.SaveDue());

        // A new logic (or a restart) finds it in the database.
        var (next, nextMarker, nextTime) = Make(db);
        nextTime.Advance(TimeSpan.FromMinutes(1));
        Assert.Equal(1, next.SaveDue());
        Assert.Equal([(Sam, One, true)], nextMarker.Saved);
        Assert.Empty(next.Waiting(Sam));
    }

    [Fact]
    public void GivesUpAfterManyFailures()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        marker.FailNext = WatchedQueue.MaxTries;
        queue.Press(Sam, [One], played: true);
        for (var i = 0; i < WatchedQueue.MaxTries; i++)
        {
            queue.SaveDue();
            time.Advance(TimeSpan.FromMinutes(10));
        }

        Assert.Empty(queue.Waiting(Sam));
        Assert.Empty(marker.Saved);
    }

    [Fact]
    public void AChangeMadeElsewhereMeanwhileWins()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        queue.Press(Sam, [One, Two], played: true);
        time.Advance(TimeSpan.FromSeconds(1));
        // Jellyfin's web app marked One unwatched after the press: that's the newer change.
        queue.SavedElsewhere(Sam, One, time.GetUtcNow().ToUnixTimeMilliseconds(), MediaBrowser.Model.Entities.UserDataSaveReason.TogglePlayed);
        // Its own saves (heard while saving) don't count as elsewhere.
        marker.DuringSave = () => queue.SavedElsewhere(Sam, Two, time.GetUtcNow().ToUnixTimeMilliseconds(), MediaBrowser.Model.Entities.UserDataSaveReason.TogglePlayed);
        Assert.Equal(1, queue.SaveDue());
        Assert.Equal([(Sam, Two, true)], marker.Saved);
    }

    /// <summary>Pressed Watched, then played it straight away: the playback starting doesn't undo the press.</summary>
    [Fact]
    public void APlaybackStartingDoesntCancelAPress()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        queue.Press(Sam, [One], played: true);
        time.Advance(TimeSpan.FromSeconds(1));
        queue.SavedElsewhere(Sam, One, time.GetUtcNow().ToUnixTimeMilliseconds(), MediaBrowser.Model.Entities.UserDataSaveReason.PlaybackStart);
        queue.SavedElsewhere(Sam, One, time.GetUtcNow().ToUnixTimeMilliseconds(), MediaBrowser.Model.Entities.UserDataSaveReason.PlaybackProgress);
        queue.SavedElsewhere(Sam, One, time.GetUtcNow().ToUnixTimeMilliseconds(), MediaBrowser.Model.Entities.UserDataSaveReason.UpdateUserRating);
        Assert.Equal(1, queue.SaveDue());
        Assert.Equal([(Sam, One, true)], marker.Saved);
    }

    /// <summary>
    /// Pressed Watched, then a playlist sitting or a group play of it starts before the press was saved:
    /// the press is saved first, and the state put back when that playback stops is the pressed one.
    /// </summary>
    [Fact]
    public void APressWaitingIsSavedBeforeAPlaybackCountedApart()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        queue.Press(Sam, [One], played: true);
        var pressed = queue.SaveNow(Sam, One);
        Assert.True(pressed!.Played);
        Assert.Equal([(Sam, One, true)], marker.Saved);
        Assert.Empty(queue.Waiting(Sam));
        Assert.Null(queue.SaveNow(Sam, One));
        // The app's copy of the state from before (read before the press reached the server).
        var before = new Nitrate.Companion.Partners.OwnState(false, 600_000, 0, null).Marked(pressed.Played, 5);
        Assert.Equal(new Nitrate.Companion.Partners.OwnState(true, 0, 1, 5), before);
        Assert.Equal(new Nitrate.Companion.Partners.OwnState(false, 0, 0, null), before.Marked(false, 9));
    }

    /// <summary>
    /// Watched and then Unwatched to take a half-watched title off Continue Watching: no watch is counted
    /// and its history stays, only the resume point goes; whether or not the first press was saved yet.
    /// </summary>
    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public void WatchedThenUnwatchedIsAnUndoNotAWatch(bool savedBetween)
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        marker.States[(Sam, One)] = new OwnState(false, 600_000, 2, 500);
        queue.Press(Sam, [One], played: true);
        if (savedBetween)
        {
            Assert.Equal(1, queue.SaveDue());
            Assert.Equal(new OwnState(true, 0, 2, 500), marker.States[(Sam, One)]);
        }

        time.Advance(TimeSpan.FromSeconds(20));
        queue.Press(Sam, [One], played: false);
        Assert.Equal(1, queue.SaveDue());
        Assert.Equal(new OwnState(false, 0, 2, 500), marker.States[(Sam, One)]);
        Assert.Equal([(Sam, One, new OwnState(false, 0, 2, 500))], marker.Put);
        Assert.Equal(savedBetween ? 1 : 0, marker.Saved.Count);

        // Undone once: pressing Watched again is a new press.
        time.Advance(TimeSpan.FromSeconds(5));
        queue.Press(Sam, [One], played: true);
        queue.SaveDue();
        Assert.Single(marker.Put);
        Assert.True(marker.States[(Sam, One)].Played);
    }

    /// <summary>Unwatched pressed by mistake on a watched film, then Watched: its play count and date come back.</summary>
    [Fact]
    public void UnwatchedThenWatchedPutsTheHistoryBack()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        marker.States[(Sam, One)] = new OwnState(true, 0, 3, 400);
        queue.Press(Sam, [One], played: false);
        queue.SaveDue();
        Assert.Equal(new OwnState(false, 0, 0, null), marker.States[(Sam, One)]);
        time.Advance(TimeSpan.FromMinutes(1));
        queue.Press(Sam, [One], played: true);
        queue.SaveDue();
        Assert.Equal(new OwnState(true, 0, 3, 400), marker.States[(Sam, One)]);
    }

    /// <summary>The same press twice, then the opposite: still an undo of the first, from the state before it.</summary>
    [Fact]
    public void ARepeatedPressKeepsTheStateFromBeforeTheFirst()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        marker.States[(Sam, One)] = new OwnState(false, 90_000, 0, 700);
        queue.Press(Sam, [One], played: true);
        queue.SaveDue();
        time.Advance(TimeSpan.FromSeconds(3));
        queue.Press(Sam, [One], played: true);
        queue.SaveDue();
        time.Advance(TimeSpan.FromSeconds(3));
        queue.Press(Sam, [One], played: false);
        queue.SaveDue();
        Assert.Equal(new OwnState(false, 0, 0, 700), marker.States[(Sam, One)]);
    }

    /// <summary>What isn't an undo is marked as Jellyfin marks it.</summary>
    [Fact]
    public void OnlyAReturnToHowItWasIsAnUndo()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);

        // Already watched: Watched changes nothing, so Unwatched after it is a real Unwatched.
        marker.States[(Sam, One)] = new OwnState(true, 0, 2, 300);
        queue.Press(Sam, [One], played: true);
        queue.SaveDue();
        queue.Press(Sam, [One], played: false);
        queue.SaveDue();
        Assert.Equal(new OwnState(false, 0, 0, null), marker.States[(Sam, One)]);

        // Too long after.
        marker.States[(Sam, Two)] = new OwnState(false, 60_000, 1, 300);
        queue.Press(Sam, [Two], played: true);
        queue.SaveDue();
        time.Advance(WatchedQueue.UndoWindow);
        queue.Press(Sam, [Two], played: false);
        queue.SaveDue();
        Assert.Equal(new OwnState(false, 0, 0, null), marker.States[(Sam, Two)]);

        // Someone else's undo doesn't count.
        marker.States[(Alex, Two)] = new OwnState(false, 60_000, 1, 300);
        queue.Press(Alex, [Two], played: true);
        queue.SaveDue();
        queue.Press(Sam, [Two], played: true);
        queue.Press(Alex, [Two], played: false);
        queue.SaveDue();
        Assert.Equal(new OwnState(false, 0, 1, 300), marker.States[(Alex, Two)]);

        // A show or season is marked as Jellyfin marks it: the last press wins.
        queue.Press(Sam, [Show], played: true);
        queue.SaveDue();
        queue.Press(Sam, [Show], played: false);
        queue.SaveDue();
        Assert.Equal([(Sam, Show, true), (Sam, Show, false)], marker.Saved.Where(s => s.Item == Show));
        Assert.DoesNotContain(marker.Put, p => p.Item == Show);
    }

    /// <summary>Played, or marked in another app, between the two presses: the state from before is out of date, so no undo.</summary>
    [Theory]
    [InlineData(UserDataSaveReason.PlaybackStart)]
    [InlineData(UserDataSaveReason.PlaybackProgress)]
    [InlineData(UserDataSaveReason.TogglePlayed)]
    [InlineData(UserDataSaveReason.UpdateUserData)]
    public void AChangeElsewhereEndsTheUndo(UserDataSaveReason reason)
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        marker.States[(Sam, One)] = new OwnState(false, 60_000, 1, 300);
        queue.Press(Sam, [One], played: true);
        queue.SaveDue();
        time.Advance(TimeSpan.FromSeconds(5));
        queue.SavedElsewhere(Sam, One, time.GetUtcNow().ToUnixTimeMilliseconds(), reason);
        queue.Press(Sam, [One], played: false);
        queue.SaveDue();
        Assert.Empty(marker.Put);
        Assert.Equal([(Sam, One, true), (Sam, One, false)], marker.Saved);
    }

    /// <summary>An undo still waiting when a group play or playlist sitting starts: saved first, and its state is the one put back afterwards.</summary>
    [Fact]
    public void AnUndoWaitingIsWhatsPutBackAfterAPlaybackCountedApart()
    {
        using var db = new CompanionDb(":memory:");
        var (queue, marker, time) = Make(db);
        marker.States[(Sam, One)] = new OwnState(false, 60_000, 1, 300);
        queue.Press(Sam, [One], played: true);
        queue.Press(Sam, [One], played: false);
        var pressed = queue.SaveNow(Sam, One);
        Assert.Equal(new OwnState(false, 0, 1, 300), marker.States[(Sam, One)]);
        // The app's copy of the state from before, read before either press reached the server.
        Assert.Equal(new OwnState(false, 0, 1, 300), pressed!.Over(new OwnState(false, 60_000, 1, 300), 9));
    }
}
