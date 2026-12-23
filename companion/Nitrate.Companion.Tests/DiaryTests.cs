using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Library;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Diary;
using Nitrate.Companion.Partners;
using Nitrate.Companion.Playlists;
using Xunit;

namespace Nitrate.Companion.Tests;

public class DiaryTests
{
    private sealed class MemoryStorage : IDiaryStorage
    {
        public Dictionary<Guid, List<DiaryEntry>> Saved { get; } = new();

        public List<DiaryEntry> Load(Guid userId) => Saved.TryGetValue(userId, out var l) ? l.ToList() : new();

        public void Save(Guid userId, List<DiaryEntry> entries) => Saved[userId] = entries.ToList();
    }

    private static readonly Guid Ann = Guid.NewGuid();
    private static readonly Guid Bob = Guid.NewGuid();
    private static readonly DiaryTitle Film = new(Guid.NewGuid(), "Movie", "Silver Screen", null, null, null, null, 2021, 6_000_000, new[] { "Drama" });

    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-03-01T20:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly MemoryStorage _storage = new();

    [Fact]
    public void APlaylistSittingSaysWhichPlaylist()
    {
        var diary = new DiaryHub(_storage, _time);
        var playlist = Guid.NewGuid();
        Assert.Equal(playlist, diary.Finished(Ann, Film, null, playlist)!.PlaylistId);
        _time.Advance(TimeSpan.FromDays(1));
        Assert.Null(diary.Finished(Ann, Film)!.PlaylistId);
    }

    [Fact]
    public void OnlyAPlaybackThatReachedTheEndIsAWatch()
    {
        var diary = new DiaryHub(_storage, _time);
        var groups = new GroupPlays(null!, null!, null!, null!, _time);
        var sittings = new PlaylistSittings(null!, null!, null!, null!, null!, _time);
        var recorder = new DiaryRecorder(diary, null!, groups, sittings);
        var ann = new User("ann", "p", "p");
        var film = new Movie { Id = Guid.NewGuid(), Name = "Silver Screen" };
        PlaybackStopEventArgs Stop(bool ended) => new() { Item = film, Users = new List<User> { ann }, PlayedToCompletion = ended };

        // Opened and stopped (a title already Watched included): nothing.
        recorder.Stopped(Stop(false));
        Assert.Empty(diary.List(ann.Id, null, null));

        recorder.Stopped(Stop(true));
        Assert.Equal(1, diary.Watches(ann.Id, film.Id).Count);

        // With a group: in the diary, as the group's.
        _time.Advance(TimeSpan.FromDays(1));
        var group = Guid.NewGuid();
        groups.Playing(ann.Id, film.Id, new[] { group }, new OwnState(true, 0, 1, 10));
        recorder.Stopped(Stop(true));
        Assert.Equal(group, diary.List(ann.Id, null, null)[0].GroupIds!.Single());
        Assert.Equal(1, diary.Watches(ann.Id, film.Id).Count);
    }

    [Fact]
    public void TheRecorderHearsAStopBeforeWhomItWasForIsForgotten()
    {
        var services = new ServiceCollection();
        Nitrate.Companion.Logic.LogicServices.Register(services, new ServiceCollection().BuildServiceProvider(), Microsoft.Extensions.Logging.Abstractions.NullLoggerFactory.Instance);
        var hosted = services.Where(s => s.ServiceType == typeof(IHostedService)).ToList();
        // Group plays and playlist sittings are registered by a factory; the recorder by its type.
        var recorder = hosted.FindIndex(s => s.ImplementationType == typeof(DiaryRecorder));
        var groups = hosted.FindIndex(s => s.ImplementationFactory?.Method.ReturnType == typeof(GroupPlays));
        var sittings = hosted.FindIndex(s => s.ImplementationFactory?.Method.ReturnType == typeof(PlaylistSittings));
        Assert.InRange(recorder, 0, Math.Min(groups, sittings) - 1);
    }

    [Fact]
    public void CountsTheirOwnWatchesOfATitle()
    {
        var diary = new DiaryHub(_storage, _time);
        Assert.Equal(new DiaryWatches(0, null), diary.Watches(Ann, Film.ItemId));
        diary.Log(Ann, Film, 100, null, null);
        diary.Log(Ann, Film, 300, null, null);
        diary.Finished(Ann, Film, new[] { Guid.NewGuid() });
        _time.Advance(TimeSpan.FromDays(1));
        diary.Finished(Ann, Film, null, Guid.NewGuid());
        Assert.Equal(new DiaryWatches(2, 300), diary.Watches(Ann, Film.ItemId));
        Assert.Equal(0, diary.Watches(Bob, Film.ItemId).Count);
    }

    [Fact]
    public void RecordsEachWatchOnce()
    {
        var diary = new DiaryHub(_storage, _time);
        Assert.NotNull(diary.Finished(Ann, Film));
        // Another stop report for the same watch.
        _time.Advance(TimeSpan.FromMinutes(2));
        Assert.Null(diary.Finished(Ann, Film));
        // Watched again the next day: a second entry, so the diary knows it's a rewatch.
        _time.Advance(TimeSpan.FromDays(1));
        Assert.NotNull(diary.Finished(Ann, Film));
        Assert.Equal(2, diary.List(Ann, null, null).Count);
        Assert.Empty(diary.List(Bob, null, null));
        Assert.Equal(2, _storage.Saved[Ann].Count);
    }

    [Fact]
    public void RatingsNotesAndDates()
    {
        var diary = new DiaryHub(_storage, _time);
        var e = diary.Log(Ann, Film, 1_000, rating: 14, note: "  Loved it  ");
        Assert.Equal(10, e.Rating);
        Assert.Equal("Loved it", e.Note);
        Assert.True(e.Logged);
        var edited = diary.Edit(Ann, e.Id, new DiaryEdit(7, null, null))!;
        Assert.Equal(7, edited.Rating);
        Assert.Equal("Loved it", edited.Note);
        var cleared = diary.Edit(Ann, e.Id, new DiaryEdit(0, string.Empty, 2_000))!;
        Assert.Null(cleared.Rating);
        Assert.Null(cleared.Note);
        Assert.Equal(2_000, cleared.WatchedAt);
        // Nobody else's.
        Assert.Null(diary.Edit(Bob, e.Id, new DiaryEdit(3, null, null)));
        Assert.False(diary.Delete(Bob, e.Id));
        Assert.True(diary.Delete(Ann, e.Id));
        Assert.Empty(diary.List(Ann, null, null));
    }

    [Fact]
    public void BetweenDatesNewestFirst()
    {
        var diary = new DiaryHub(_storage, _time);
        diary.Log(Ann, Film, 100, null, null);
        diary.Log(Ann, Film, 300, null, null);
        diary.Log(Ann, Film, 200, null, null);
        Assert.Equal(new long[] { 300, 200 }, diary.List(Ann, 150, null).Select(e => e.WatchedAt));
        Assert.Equal(new long[] { 200, 100 }, diary.List(Ann, null, 300).Select(e => e.WatchedAt));
        // Kept across restarts.
        Assert.Equal(3, new DiaryHub(_storage, _time).List(Ann, null, null).Count);
    }
}
