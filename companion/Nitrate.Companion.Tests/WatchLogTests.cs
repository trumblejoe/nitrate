using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Partners;
using Nitrate.Companion.Playlists;
using Nitrate.Companion.Storage;
using Nitrate.Companion.WatchLog;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>The log of what changed someone's watched marks: what's written, what isn't, and what's flagged.</summary>
public sealed class WatchLogTests : IDisposable
{
    private static readonly Guid Sam = Guid.Parse("00000000-0000-0000-0000-0000000000a1");
    private static readonly Guid Alex = Guid.Parse("00000000-0000-0000-0000-0000000000a2");
    private static readonly Guid Film = Guid.Parse("00000000-0000-0000-0000-0000000000e1");
    private static readonly Guid Group = Guid.Parse("00000000-0000-0000-0000-0000000000f1");
    private static readonly OwnState Unwatched = new(false, 0, 0, null);

    private readonly CompanionDb _db = new(":memory:");
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-27T20:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly WatchLogBook _log;
    private readonly GroupPlays _groups;
    private readonly WatchLogRecorder _recorder;

    public WatchLogTests()
    {
        _log = new WatchLogBook(_db, _time);
        _groups = new GroupPlays(null!, null!, null!, null!, _time, _log);
        var sittings = new PlaylistSittings(null!, null!, null!, null!, null!, _time, null, _log);
        // No live session on anything: nothing of a group is ever asked.
        _recorder = new WatchLogRecorder(_log, null!, null!, _groups, sittings, new WatchSessions(null!, _time), _time);
    }

    public void Dispose() => _db.Dispose();

    [Fact]
    public void AGroupPlayStartedAgainAsTheirOwnIsFlagged()
    {
        _groups.Playing(Sam, Film, new[] { Group }, Unwatched);
        _recorder.Stopped(Sam, Film, 600_000, false, "Living Room", "Nitrate");
        _groups.NotForGroups(Sam, Film);
        _time.Advance(TimeSpan.FromMinutes(1));
        _recorder.Stopped(Sam, Film, 6_000_000, true, "Living Room", "Nitrate");

        var lines = _log.Read(Sam, 7, 100);
        Assert.Equal(new[] { WatchLogBook.Said, WatchLogBook.Stopped, WatchLogBook.Said, WatchLogBook.Stopped }, lines.Select(l => l.Kind));
        Assert.Equal(new[] { Group }, lines[1].GroupIds);
        Assert.Null(lines[1].Flag);
        Assert.Null(lines[3].GroupIds);
        Assert.Equal(WatchLogBook.AfterGroup, lines[3].Flag);
        // Nobody else's log says any of it.
        Assert.Empty(_log.Read(Alex, 7, 100));
    }

    [Fact]
    public void OnlyWhatChangesAMarkIsWritten()
    {
        _recorder.Saved(Sam, Film, Unwatched, UserDataSaveReason.PlaybackStart);
        _recorder.Saved(Sam, Film, Unwatched with { PositionMs = 60_000 }, UserDataSaveReason.PlaybackProgress);
        _recorder.Saved(Sam, Film, Unwatched with { PositionMs = 70_000 }, UserDataSaveReason.PlaybackProgress);
        Assert.Empty(_log.Read(Sam, 7, 100));

        _recorder.Saved(Sam, Film, new OwnState(true, 0, 1, 5), UserDataSaveReason.PlaybackFinished);
        WatchLogBook.Saving(WatchLogBook.PutBack, () => _recorder.Saved(Sam, Film, Unwatched, UserDataSaveReason.UpdateUserData));
        _recorder.Saved(Sam, Film, Unwatched, UserDataSaveReason.UpdateUserData);
        var lines = _log.Read(Sam, 7, 100);
        Assert.Equal(new[] { WatchLogBook.Changed, WatchLogBook.PutBack }, lines.Select(l => l.Kind));
        Assert.Equal("PlaybackFinished", lines[0].Reason);
        Assert.Equal(70_000, lines[0].Before!.PositionMs);
        Assert.True(lines[0].After!.Played);
        Assert.Null(WatchLogBook.Cause);
    }

    [Fact]
    public void OldLinesGoAndTheNewestAreRead()
    {
        _log.Note(Sam, WatchLogBook.Started, Film);
        _log.Read(Sam, 1, 1);
        _time.Advance(TimeSpan.FromDays(WatchLogBook.KeepDays + 1));
        for (var i = 0; i < 250; i++)
        {
            _log.Note(Sam, WatchLogBook.Stopped, Film, e => e with { PositionMs = i });
        }

        Assert.Equal(new long?[] { 248, 249 }, _log.Read(Sam, 30, 2).Select(l => l.PositionMs));
        Assert.Equal(250, _db.Records("watchlog", Sam.ToString("N")).Count);
    }
}
