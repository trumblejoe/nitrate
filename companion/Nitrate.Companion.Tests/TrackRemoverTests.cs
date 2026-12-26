using System.Reflection;
using System.Text.Json;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Storage;
using Nitrate.Companion.Unwanted;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Putting originals back, deleting them when their time is up, and what a stop part-way leaves. The removal itself is run against a real server.</summary>
public sealed class TrackRemoverTests : IDisposable
{
    private readonly string _folder = Directory.CreateTempSubdirectory().FullName;
    private readonly FakeTimeProvider _time = new(DateTimeOffset.UnixEpoch.AddDays(20_000));
    private readonly CompanionDb _db;
    private readonly TrackRemover _remover;
    private readonly string _film;

    public TrackRemoverTests()
    {
        _db = new CompanionDb(Path.Combine(_folder, "companion.db"));
        _remover = new TrackRemover(null!, Nothing.Of<ILibraryManager>(), Nothing.Of<ILibraryMonitor>(), Nothing.Of<ISessionManager>(), Nothing.Of<IMediaEncoder>(), null!, _db, _time, NullLogger<TrackRemover>.Instance);
        _film = Path.Combine(_folder, "film.mkv");
    }

    private string Original => _film + TrackRemover.OriginalEnd;

    private string Copy => _film + TrackRemover.NewEnd;

    public void Dispose()
    {
        _remover.Dispose();
        _db.Dispose();
        Directory.Delete(_folder, recursive: true);
    }

    /// <summary>A removal of a five-byte original that left a three-byte file.</summary>
    private void Recorded(string state, long written = 0)
    {
        var now = _time.GetUtcNow();
        var removal = new TrackRemoval("r1", Guid.NewGuid(), "Film", 2020, null, null, _film, "joe", now.ToUnixTimeMilliseconds(), [], 5, 3, written, (now + TrackRemover.Kept).ToUnixTimeMilliseconds(), state);
        _db.PutPair("trackremovals", removal.Id, JsonSerializer.Serialize(removal));
    }

    private void Removed()
    {
        File.WriteAllText(Original, "whole");
        File.WriteAllText(_film, "new");
        Recorded("kept", new FileInfo(_film).LastWriteTimeUtc.Ticks);
    }

    [Fact]
    public async Task UndoPutsTheOriginalBack()
    {
        Removed();
        Assert.Equal("undone", (await _remover.UndoAsync("r1", CancellationToken.None)).State);
        Assert.Equal("whole", File.ReadAllText(_film));
        Assert.False(File.Exists(Original));
        Assert.Equal("unwanted_original_gone", (await Assert.ThrowsAsync<UnwantedException>(() => _remover.UndoAsync("r1", CancellationToken.None))).Said.Code);
    }

    [Fact]
    public async Task UndoNeverWritesOverAFilePutThereSince()
    {
        Removed();
        File.WriteAllText(_film, "a better copy");
        Assert.Equal("unwanted_replaced_since", (await Assert.ThrowsAsync<UnwantedException>(() => _remover.UndoAsync("r1", CancellationToken.None))).Said.Code);
        Assert.Equal("a better copy", File.ReadAllText(_film));
        Assert.True(File.Exists(Original));
    }

    [Fact]
    public async Task AnOriginalIsKeptItsWholeTimeThenDeleted()
    {
        Removed();
        _time.Advance(TrackRemover.Kept - TimeSpan.FromMinutes(1));
        await _remover.TidyAsync();
        Assert.True(File.Exists(Original));
        _time.Advance(TimeSpan.FromMinutes(2));
        await _remover.TidyAsync();
        Assert.False(File.Exists(Original));
        Assert.Equal("new", File.ReadAllText(_film));
        Assert.Equal("deleted", _remover.All.Single().State);
    }

    [Fact]
    public async Task StoppedBetweenTheTwoRenamesTheOriginalGoesBack()
    {
        File.WriteAllText(Original, "whole");
        File.WriteAllText(Copy, "new");
        Recorded("swapping");
        _db.PutPair("trackremoving", _film, string.Empty);
        await _remover.TidyAsync();
        Assert.Equal("whole", File.ReadAllText(_film));
        Assert.False(File.Exists(Original) || File.Exists(Copy));
        Assert.Empty(_remover.All);
        Assert.Empty(_db.Pairs("trackremoving"));
    }

    [Fact]
    public async Task StoppedBeforeTheFirstRenameNothingHasHappened()
    {
        File.WriteAllText(_film, "whole");
        File.WriteAllText(Copy, "new");
        Recorded("swapping");
        _db.PutPair("trackremoving", _film, string.Empty);
        await _remover.TidyAsync();
        Assert.Equal("whole", File.ReadAllText(_film));
        Assert.False(File.Exists(Copy));
        Assert.Empty(_remover.All);
    }

    [Fact]
    public async Task StoppedAfterBothRenamesItIsDoneAndCanBeUndone()
    {
        File.WriteAllText(Original, "whole");
        File.WriteAllText(_film, "new");
        Recorded("swapping");
        await _remover.TidyAsync();
        Assert.Equal("kept", _remover.All.Single().State);
        await _remover.UndoAsync("r1", CancellationToken.None);
        Assert.Equal("whole", File.ReadAllText(_film));
    }

    /// <summary>A service that knows nothing and does nothing.</summary>
    public class Nothing : DispatchProxy
    {
        public static T Of<T>()
            where T : class => Create<T, Nothing>();

        protected override object? Invoke(MethodInfo? targetMethod, object?[]? args) => null;
    }
}
