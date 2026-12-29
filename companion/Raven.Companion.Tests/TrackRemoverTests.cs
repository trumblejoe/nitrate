using System.Reflection;
using System.Text.Json;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Storage;
using Raven.Companion.Unwanted;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>Putting removed tracks back, deleting them when their time is up, and what a stop part-way leaves. The removal itself is run against a real server.</summary>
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

    private string Aside => _film + TrackRemover.AsideEnd;

    private string Left => _film + TrackRemover.RemovedEnd;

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
        var removal = new TrackRemoval("r1", Guid.NewGuid(), "Film", 2020, null, null, _film, now.ToUnixTimeMilliseconds(), [], 5, 3, written, (now + TrackRemover.Kept).ToUnixTimeMilliseconds(), state, 9, DateTime.UnixEpoch.AddDays(9_000).Ticks);
        _db.PutPair("trackremovals", removal.Id, JsonSerializer.Serialize(removal));
    }

    private void Removed(string state = "kept")
    {
        _remover.Save(new SpaceRules(0, 0));
        using (var left = File.Create(Left))
        {
            RemovedTracks.Write(new MemoryStream("whole"u8.ToArray()), 3, [], left, CancellationToken.None);
        }

        File.WriteAllText(_film, "new");
        Recorded(state, new FileInfo(_film).LastWriteTimeUtc.Ticks);
    }

    private async Task<RemovalRun> Undone()
    {
        _remover.Undo("r1");
        for (var i = 0; i < 500 && _remover.Run!.Running; i++)
        {
            await Task.Delay(10);
        }

        return _remover.Run!;
    }

    private string Refused() => Assert.Throws<UnwantedException>(() => _remover.Undo("r1")).Said.Code;

    private (UnwantedTracks Tracks, TrackRemover Remover) Set(TrackTasks tasks, TrackRules? rules = null, Guid[]? checkedLibraries = null)
    {
        var tracks = new UnwantedTracks(Nothing.Of<ILibraryManager>(), Nothing.Of<IMediaSourceManager>(), English.Of(), null!, null!, null!, null!, _db, _time, NullLogger<UnwantedTracks>.Instance);
        tracks.Save(new TrackRules(["eng"], ["eng"]));
        if (checkedLibraries != null)
        {
            var plan = new FilePlan(Guid.NewGuid(), "Film", 2020, null, null, "change", null, 5, [new TrackVerdict(new FileTrack(1, true, "fra"), true, "other_language")]);
            _db.PutPair("unwantedtracks", "run", JsonSerializer.Serialize(new DryRun(false, false, checkedLibraries, 25, tracks.Rules, ["eng"], 1, 1, 1, new DryRunCounts(1), [plan])));
            tracks = new UnwantedTracks(Nothing.Of<ILibraryManager>(), Nothing.Of<IMediaSourceManager>(), English.Of(), null!, null!, null!, null!, _db, _time, NullLogger<UnwantedTracks>.Instance);
        }

        tracks.Save(tasks);
        if (rules != null)
        {
            tracks.Save(rules);
        }

        return (tracks, new TrackRemover(tracks, Nothing.Of<ILibraryManager>(), Nothing.Of<ILibraryMonitor>(), Nothing.Of<ISessionManager>(), Nothing.Of<IMediaEncoder>(), null!, _db, _time, NullLogger<TrackRemover>.Instance));
    }

    private static readonly Guid Films = Guid.NewGuid();

    [Fact]
    public async Task NothingIsRemovedUntilAnAdminAllowsIt()
    {
        Assert.False(UnwantedTracks.ReadTasks(null).Allowed);
        Assert.False(UnwantedTracks.ReadTasks("{\"Allowed\":true}").Allowed);
        Assert.False(UnwantedTracks.ReadTasks("damaged").Allowed);
        var (_, remover) = Set(new TrackTasks(false, [Films], 25), checkedLibraries: [Films]);
        using (remover)
        {
            Assert.Null(await remover.RemoveAsync(null, CancellationToken.None));
            Assert.Null(remover.Run);
        }
    }

    [Fact]
    public async Task OnlyACheckWithTheChoicesAsTheyAreNowIsRemovedFrom()
    {
        async Task Refused(TrackRemover remover)
        {
            using (remover)
            {
                Assert.Equal("unwanted_dry_run_again", (await Assert.ThrowsAsync<UnwantedException>(() => remover.RemoveAsync(null, CancellationToken.None))).Said.Code);
                Assert.Null(remover.Run);
            }
        }

        await Refused(Set(new TrackTasks(true, [Films], 25)).Remover);
        await Refused(Set(new TrackTasks(true, [Guid.NewGuid()], 25), checkedLibraries: [Films]).Remover);
        await Refused(Set(new TrackTasks(true, [Films], 25), new TrackRules(["eng", "deu"], ["eng"]), [Films]).Remover);

        // The same choices: it begins (and the self-test, with no such title here, stops it).
        var (tracks, remover) = Set(new TrackTasks(true, [Films], 25), checkedLibraries: [Films]);
        using (remover)
        {
            Assert.False(tracks.Outdated);
            Assert.NotNull(await remover.RemoveAsync(null, CancellationToken.None));
        }
    }

    [Theory]
    [InlineData(24, 0, true)] // Last night's, still writing hours after it began: tonight has the whole amount again.
    [InlineData(24, 40, true)]
    [InlineData(4, 0, false)] // This evening's by hand counts tonight.
    public async Task ANightlyRunHasTheWholeDaysAmountEachNight(int hoursAgo, int secondsLate, bool goes)
    {
        var (tracks, remover) = Set(new TrackTasks(true, [Films], 25), checkedLibraries: [Films]);
        using (remover)
        {
            remover.Save(new SpaceRules(100, 0));
            var now = _time.GetUtcNow();
            var begun = now.AddHours(-hoursAgo).AddSeconds(secondsLate).ToUnixTimeMilliseconds();
            var removal = new TrackRemoval("r1", Guid.NewGuid(), "Film", 2020, null, null, _film, now.AddHours(-1).ToUnixTimeMilliseconds(), [], 100, 3, 0, now.AddDays(1).ToUnixTimeMilliseconds(), "kept", Begun: begun);
            _db.PutPair("trackremovals", removal.Id, JsonSerializer.Serialize(removal));

            var run = await remover.RemoveAsync(null, CancellationToken.None);

            // It gets as far as the self-test (which this library with nothing in it can't finish), or ends before it.
            Assert.Equal(goes ? "running" : null, run!.Test);
            Assert.Equal(!goes, run.Note?.Code == "unwanted_day_reached");
            if (!goes)
            {
                // And that is no failed task.
                await new TrackRemoveJob(tracks, remover, NullLogger<TrackRemoveJob>.Instance).ExecuteAsync(new Progress<double>(), CancellationToken.None);
            }
        }
    }

    [Fact]
    public async Task RemovingWaitsForACheckUnderWay()
    {
        var (tracks, remover) = Set(new TrackTasks(true, [Films], 25), checkedLibraries: [Films]);
        using (remover)
        {
            var field = typeof(UnwantedTracks).GetField("_run", BindingFlags.NonPublic | BindingFlags.Instance)!;
            var done = tracks.Run!;
            field.SetValue(tracks, done with { Running = true });
            var removing = remover.RemoveAsync(null, CancellationToken.None);
            Assert.False(removing.IsCompleted);
            Assert.Null(remover.Run);
            field.SetValue(tracks, done);
            Assert.Equal("running", (await removing)!.Test);
        }
    }

    [Fact]
    public async Task NoLibraryIsCheckedUntilOneIsChosen() =>
        Assert.Equal("unwanted_choose_library", (await Assert.ThrowsAsync<UnwantedException>(() => Set(TrackTasks.Unset).Tracks.CheckAsync(null, CancellationToken.None))).Said.Code);

    [Fact]
    public async Task UndoMakesTheOriginalAgain()
    {
        Removed();
        Assert.Empty((await Undone()).Left);
        Assert.Equal("whole", File.ReadAllText(_film));
        Assert.Equal(DateTime.UnixEpoch.AddDays(9_000), File.GetLastWriteTimeUtc(_film));
        Assert.Equal(["companion.db", "film.mkv"], Directory.GetFiles(_folder).Select(f => Path.GetFileName(f)!).Where(f => !f.Contains(".db-", StringComparison.Ordinal)).Order());
        Assert.Equal("undone", _remover.All.Single().State);
        Assert.Equal("unwanted_removed_gone", Refused());
    }

    /// <summary>Tracks removed before the plugin was called Raven, or a swap stopped then, are under the first name beside the film.</summary>
    [Theory]
    [InlineData("kept", false)]
    [InlineData("swapping", true)]
    public async Task WhatWasKeptUnderTheFirstNameCanStillBePutBack(string state, bool stopped)
    {
        Removed(state);
        var bytes = File.ReadAllBytes(Left);
        "NITRATE1"u8.CopyTo(bytes);
        File.Delete(Left);
        File.WriteAllBytes(_film + ".nitrate-removed", bytes);
        if (stopped)
        {
            File.WriteAllText(_film + ".nitrate-original", "whole");
        }

        await _remover.TidyAsync();
        Assert.Empty((await Undone()).Left);
        Assert.Equal("whole", File.ReadAllText(_film));
        Assert.DoesNotContain(Directory.GetFiles(_folder), f => f.Contains(".nitrate-", StringComparison.Ordinal) || f.Contains(".raven-", StringComparison.Ordinal));
    }

    [Fact]
    public async Task UndoWithDamagedTracksChangesNothing()
    {
        Removed();
        var bytes = File.ReadAllBytes(Left);
        bytes[^20] ^= 1;
        File.WriteAllBytes(Left, bytes);
        Assert.Equal("unwanted_check_failed", (await Undone()).Left.Single().Note.Code);
        Assert.Equal("new", File.ReadAllText(_film));
        Assert.False(File.Exists(Copy));
    }

    [Fact]
    public async Task WithoutRoomNothingBegins()
    {
        Removed();
        _remover.Save(new SpaceRules(0, long.MaxValue / 2));
        var run = await Undone();
        Assert.True(run.Stopped);
        Assert.Equal("unwanted_no_space", run.Note?.Code);
        Assert.Equal("new", File.ReadAllText(_film));
    }

    [Fact]
    public void UndoNeverWritesOverAFilePutThereSince()
    {
        Removed();
        File.WriteAllText(_film, "a better copy");
        Assert.Equal("unwanted_replaced_since", Refused());
        Assert.Equal("a better copy", File.ReadAllText(_film));
    }

    [Fact]
    public async Task RemovedTracksAreKeptTheirWholeTimeThenDeleted()
    {
        Removed();
        _time.Advance(TrackRemover.Kept - TimeSpan.FromMinutes(1));
        await _remover.TidyAsync();
        Assert.True(File.Exists(Left));
        _time.Advance(TimeSpan.FromMinutes(2));
        await _remover.TidyAsync();
        Assert.False(File.Exists(Left));
        Assert.Equal("new", File.ReadAllText(_film));
        Assert.Equal("deleted", _remover.All.Single().State);
    }

    [Fact]
    public async Task RemovedTracksCanBeDeletedAtOnce()
    {
        Removed();
        await _remover.DeleteKeptAsync(CancellationToken.None);
        Assert.False(File.Exists(Left));
        Assert.Equal("new", File.ReadAllText(_film));
        Assert.Equal("unwanted_removed_gone", Refused());
    }

    /// <summary>A server stopped at any moment of a swap leaves one whole file: the one before, or the new one with its record.</summary>
    [Theory]
    [InlineData("swapping", "whole", null, "whole", null)]
    [InlineData("swapping", null, "whole", "whole", null)]
    [InlineData("swapping", "new", "whole", "new", "kept")]
    [InlineData("swapping", "new", null, "new", "kept")]
    [InlineData("restoring", "new", null, "new", "kept")]
    [InlineData("restoring", null, "new", "new", "kept")]
    [InlineData("restoring", "whole", "new", "whole", "undone")]
    [InlineData("restoring", "whole", null, "whole", "undone")]
    public async Task StoppedPartWayItIsPutRight(string state, string? here, string? aside, string then, string? recorded)
    {
        Removed(state);
        File.WriteAllText(Copy, "part of a copy");
        _db.PutPair("trackremoving", _film, string.Empty);
        File.Delete(_film);
        if (here != null)
        {
            File.WriteAllText(_film, here);
        }

        if (aside != null)
        {
            File.WriteAllText(Aside, aside);
        }

        await _remover.TidyAsync();
        Assert.Equal(then, File.ReadAllText(_film));
        Assert.False(File.Exists(Aside) || File.Exists(Copy));
        Assert.Equal(recorded, _remover.All.SingleOrDefault()?.State);
        Assert.Equal(recorded == "kept", File.Exists(Left));
        Assert.Empty(_db.Pairs("trackremoving"));
    }

    [Fact]
    public async Task AFilePutThereMeanwhileIsNeverTouched()
    {
        Removed("swapping");
        File.WriteAllText(_film, "a better copy");
        File.WriteAllText(Aside, "whole");
        await _remover.TidyAsync();
        Assert.Equal("a better copy", File.ReadAllText(_film));
        Assert.True(File.Exists(Aside));
    }

    /// <summary>The self-test on real storage here, with a real ffmpeg: it passes, and leaves nothing behind.</summary>
    [Fact]
    public async Task TheSelfTestPassesAndLeavesNothing()
    {
        var ffmpeg = (Environment.GetEnvironmentVariable("PATH") ?? string.Empty).Split(Path.PathSeparator).Select(d => Path.Combine(d, "ffmpeg")).FirstOrDefault(File.Exists);
        if (ffmpeg == null || !OperatingSystem.IsLinux())
        {
            return;
        }

        File.WriteAllText(_film, "a real film");
        using var remover = With(ffmpeg);
        await remover.TestAsync(_folder, _film, CancellationToken.None);
        Assert.Empty(Directory.GetDirectories(_folder));
        Assert.Equal("a real film", File.ReadAllText(_film));
    }

    [Fact]
    public async Task AFailedSelfTestSaysWhyAndLeavesNothing()
    {
        File.WriteAllText(_film, "a real film");
        using var remover = With("/no/such/ffmpeg");
        Assert.Equal("unwanted_test_error", (await Assert.ThrowsAsync<NoRoomException>(() => remover.TestAsync(_folder, _film, CancellationToken.None))).Said.Code);
        Assert.Empty(Directory.GetDirectories(_folder));
    }

    /// <summary>A folder with something of someone else's in it is never cleared: the test fails instead.</summary>
    [Fact]
    public async Task TheSelfTestDeletesOnlyItsOwn()
    {
        var place = Directory.CreateDirectory(Path.Combine(_folder, TrackRemover.TestFolder)).FullName;
        File.WriteAllText(Path.Combine(place, "mine.txt"), "mine");
        await Assert.ThrowsAsync<NoRoomException>(() => _remover.TestAsync(_folder, _film, CancellationToken.None));
        Assert.Equal("mine", File.ReadAllText(Path.Combine(place, "mine.txt")));
    }

    [Fact]
    public void EachLibraryFolderIsTestedOnce() =>
        Assert.Equal(
            [("/media/tv", "/media/tv/A/1.mkv"), ("/media/tv/4k", "/media/tv/4k/B/1.mkv"), ("/other/C", "/other/C/1.mkv")],
            TrackRemover.Folders(["/media/tv/A/1.mkv", "/media/tv/A/2.mkv", "/media/tv/4k/B/1.mkv", "/other/C/1.mkv"], ["/media/tv/", "/media/tv/4k", "/med"]));

    private TrackRemover With(string ffmpeg) =>
        new(null!, Nothing.Of<ILibraryManager>(), Nothing.Of<ILibraryMonitor>(), Nothing.Of<ISessionManager>(), SmartCollectionTriggerTests.Fake.Of<IMediaEncoder>(f => f.Answers["EncoderPath"] = _ => ffmpeg), null!, _db, _time, NullLogger<TrackRemover>.Instance);

    /// <summary>A service that knows nothing and does nothing.</summary>
    /// <summary>A server whose preferred language is English.</summary>
    public class English : Nothing
    {
        public static MediaBrowser.Controller.Configuration.IServerConfigurationManager Of() => Create<MediaBrowser.Controller.Configuration.IServerConfigurationManager, English>();

        protected override object? Invoke(MethodInfo? targetMethod, object?[]? args) =>
            targetMethod!.Name == "get_Configuration" ? new MediaBrowser.Model.Configuration.ServerConfiguration { PreferredMetadataLanguage = "en" } : base.Invoke(targetMethod, args);
    }

    public class Nothing : DispatchProxy
    {
        public static T Of<T>()
            where T : class => Create<T, Nothing>();

        protected override object? Invoke(MethodInfo? targetMethod, object?[]? args) => targetMethod!.ReturnType is { IsValueType: true } type && type != typeof(void) ? Activator.CreateInstance(type) : null;
    }
}
