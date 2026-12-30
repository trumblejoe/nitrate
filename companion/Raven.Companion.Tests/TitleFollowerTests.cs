using Microsoft.Extensions.Logging.Abstractions;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Accounts;
using Raven.Companion.Channels;
using Raven.Companion.Diary;
using Raven.Companion.Insights;
using Raven.Companion.Partners;
using Raven.Companion.Playlists;
using Raven.Companion.Storage;
using Raven.Companion.Titles;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>What's kept by a title follows it to another id, and a deleted account's own goes.</summary>
public class TitleFollowerTests
{
    private static readonly Guid Films = Guid.NewGuid();
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-30T20:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly CompanionDb _db = new(":memory:");
    private readonly Library _library = new();
    private readonly Guid _sam = Guid.NewGuid();
    private readonly Guid _kim = Guid.NewGuid();
    private readonly Guid _show = Guid.NewGuid();
    private readonly Guid _old = Guid.NewGuid();
    private readonly Guid _new = Guid.NewGuid();

    private sealed class Library : ITitleLibrary
    {
        public Dictionary<Guid, TitleIdentity> Items { get; } = new();

        public int Asked { get; private set; }

        public TitleIdentity? Of(Guid id)
        {
            Asked++;
            return Items.GetValueOrDefault(id);
        }

        public bool Has(Guid id) => Items.ContainsKey(id);

        public IEnumerable<(Guid Id, TitleIdentity Identity)> Like(TitleIdentity title) => Items.Select(i => (i.Key, i.Value));
    }

    private static Work Named(string name, int? year = 2020, string? tmdb = null) => new(name, year, tmdb is null ? new Dictionary<string, string>() : new() { ["Tmdb"] = tmdb });

    private static TitleIdentity Film(Work work, Guid? library = null) => new("Movie", work, [library ?? Films]);

    private TitleIdentity Part(int season, int episode, int? last = null, Guid? show = null) => new("Episode", Named("Severance"), [Films], show ?? _show, season, episode, last);

    [Fact]
    public void ATitleIsKnownByItsIdsAndElseByNameAndYear()
    {
        var film = Film(Named("Heat", 1995, "949"));
        Assert.True(film.Is(Film(Named("Heat (Director's Cut)", 1996, "949"))));
        Assert.False(film.Is(Film(Named("Heat", 1995, "1"))));
        Assert.True(film.Is(Film(Named("heat", 1995))));
        Assert.False(film.Is(Film(Named("Heat", 2013))));
        Assert.False(Film(Named("Heat", null)).Is(Film(Named("Heat", null))));
        // A copy in another library is another copy.
        Assert.False(film.Is(Film(Named("Heat", 1995, "949"), Guid.NewGuid())));

        Assert.True(Part(1, 2).Is(Part(1, 2, show: Guid.NewGuid())));
        Assert.False(Part(1, 2).Is(Part(1, 3)));
        Assert.False(Part(1, 2).Is(Part(1, 2, last: 3)));
        Assert.False(Part(1, 2).Is(Film(Named("Severance"))));
    }

    [Fact]
    public void EverythingKeptFollowsAReplacedFile()
    {
        var group = new WatchGroup
        {
            Id = Guid.NewGuid(), SeriesId = _show, Titles = [new() { Id = _show, Name = "Severance" }], Members = [_sam, _kim], Since = _time.GetUtcNow(), RecordKept = true,
            Watched = [new() { Member = _sam, ItemId = _old, TitleId = _show, At = _time.GetUtcNow() }],
            Resume = [new() { Member = _kim, ItemId = _old, TitleId = _show, PositionMs = 90_000, At = _time.GetUtcNow() }],
        };
        new DbPartnerStorage(_db, null, _time).Load();
        var storage = new DbPartnerStorage(_db, null, _time);
        storage.Save(new PartnerState { Groups = [group] });
        var partners = new PartnerHub(new DbPartnerStorage(_db, null, _time), new Nobody(), new Unwatched(), _time);
        var (list, begun) = (Guid.NewGuid(), Guid.NewGuid());
        var records = new PlaylistRecordBook(_db);
        records.Put(_sam, new(list, [_old, begun], new Dictionary<Guid, long> { [_old] = 70_000 }, _old, 5));
        records.Put(_sam, new(_old, [_old], new Dictionary<Guid, long>(), _old, 5, List: "l1"));
        var diary = new DiaryHub(new DbDiaryStorage(_db), _time);
        diary.Finished(_sam, new(_old, "Episode", "Half Loop", _show, "Severance", 1, 2, 2022, null, []));
        var places = new ChannelPlaces(_db, _time);
        var use = new ChannelUse(Guid.NewGuid());
        places.Add(_sam, use, _old);
        var threads = new ThreadBook(_db, new TimelineNoteBook(_db, _time), _time);
        threads.SoloCurrentOrNew(_sam, _old);

        _library.Items[_show] = new("Series", Named("Severance"), [Films]);
        _library.Items[_old] = Part(1, 2);
        var follower = new TitleFollower(_db, _library, [partners, records, diary, places, threads], () => [], NullLogger.Instance);
        Assert.Equal(0, follower.Look());

        // Gone, and nothing like it back yet: everything stays for later.
        _library.Items.Remove(_old);
        Assert.Equal(0, follower.Look());
        _library.Items[_new] = Part(1, 2);
        Assert.Equal(1, follower.Look());
        Assert.Equal(0, follower.Look());

        var state = new DbPartnerStorage(_db, null, _time).Load();
        Assert.Equal((_new, _new, _show), (state.Groups[0].Watched.Single().ItemId, state.Groups[0].Resume.Single().ItemId, state.Groups[0].Titles.Single().Id));
        var record = records.Get(_sam, list)!;
        Assert.Equal(new[] { _new, begun }, record.Watched);
        Assert.Equal((_new, 70_000L), (record.LastId!.Value, record.Resume[_new]));
        // The apps' watchlist still names the old one.
        Assert.NotNull(records.Get(_sam, _old, list: "l1"));
        Assert.Contains(_new.ToString("D"), _db.Records("diary", _sam.ToString("N")).Single().Value, StringComparison.Ordinal);
        Assert.Equal(new[] { _new }, places.Watched(_sam, use));
        Assert.Equal(new[] { _new }, new ChannelPlaces(_db, _time).Watched(_sam, use));
        Assert.Single(threads.SoloOf(_sam, _new));
        Assert.Empty(threads.SoloOf(_sam, _old));
    }

    [Fact]
    public void WhatWasBegunUnderTheNewIdIsJoined()
    {
        var records = new PlaylistRecordBook(_db);
        var (one, two) = (Guid.NewGuid(), Guid.NewGuid());
        records.Put(_sam, new(_old, [one], new Dictionary<Guid, long>(), one, 5, Rewatch: true));
        records.Put(_sam, new(_new, [two], new Dictionary<Guid, long>(), two, 9, Rewatch: true));
        records.MoveTitle(_old, _new);
        var record = records.All(_sam).Single();
        Assert.Equal((_new, two), (record.PlaylistId, record.LastId!.Value));
        Assert.Equal(new[] { one, two }.ToHashSet(), record.Watched.ToHashSet());
    }

    [Fact]
    public void ChannelsFollowTooAndIdsThatAreNoTitlesAreAskedAboutOnce()
    {
        var channels = new List<StoredChannel> { new() { Id = Guid.NewGuid(), Name = "Films", Sources = [new(default, _old, "Heat")], Playout = new() { Cursors = new() { [$"Title:{_old:N}"] = new() { LastId = _old } } } } };
        var kept = new Channels(channels);
        var hub = new ChannelHub(kept, System.Reflection.DispatchProxy.Create<IChannelLibrary, Hosting.NullServer>(), _time);
        _library.Items[_old] = Film(Named("Heat"));
        _db.PutRecord("note", Guid.NewGuid().ToString("N"), Guid.NewGuid().ToString("N"), "{}", 1);
        var follower = new TitleFollower(_db, _library, [hub], hub.Titles, NullLogger.Instance);
        follower.Look();
        var asked = _library.Asked;
        follower.Look();
        Assert.Equal(asked + 1, _library.Asked);
        follower.Look(onlyNew: true);
        Assert.Equal(asked + 1, _library.Asked);

        _library.Items.Remove(_old);
        _library.Items[_new] = Film(Named("Heat"));
        Assert.Equal(1, follower.Look());
        Assert.Equal(new[] { _new }, hub.Titles());
        Assert.Equal(_new, kept.Saved!.Playout.Cursors[$"Title:{_new:N}"].LastId);
    }

    [Fact]
    public void ADeletedAccountsOwnGoesAfterADayAndTheRestStays()
    {
        var group = new WatchGroup
        {
            Id = Guid.NewGuid(), Titles = [new() { Id = _show, Name = "Severance" }], SeriesId = _show, Members = [_sam, _kim], RecordKept = true,
            Watched = [new() { Member = _kim, ItemId = _old, TitleId = _show }],
            Resume = [new() { Member = _kim, ItemId = _old, TitleId = _show, PositionMs = 1, At = _time.GetUtcNow() }, new() { Member = _sam, ItemId = _old, TitleId = _show, PositionMs = 1, At = _time.GetUtcNow() }],
        };
        new DbPartnerStorage(_db, null, _time).Save(new PartnerState { Groups = [group] });
        var partners = new PartnerHub(new DbPartnerStorage(_db, null, _time), new Nobody(), new Unwatched(), _time);
        var diary = new DiaryHub(new DbDiaryStorage(_db), _time);
        foreach (var who in new[] { _sam, _kim })
        {
            diary.Finished(who, new(_old, "Movie", "Heat", null, null, null, null, 1995, null, []));
            new PlaylistRecordBook(_db).Put(who, new(_show, [_old], new Dictionary<Guid, long>(), _old, 5));
        }

        _db.PutRecord("diary", _kim.ToString("N"), "torn", "{torn", 1);
        _db.PutRecord("catalog-place", _kim.ToString("N"), "c|b", "4", 1);
        _db.PutRecord("note", _old.ToString("N"), "n1", $"{{\"UserId\":\"{_kim:D}\"}}", 1);
        List<Guid> accounts = [_sam, _kim];
        var keeper = new AccountKeeper(_db, () => accounts, diary, partners, _time);
        Assert.Empty(keeper.Look());

        // No account readable at all: nothing is decided, however long.
        accounts.Clear();
        Assert.Empty(keeper.Look());
        _time.Advance(TimeSpan.FromDays(3));
        Assert.Empty(keeper.Look());

        // Missing once, then back: the day starts again.
        accounts.Add(_sam);
        Assert.Empty(keeper.Look());
        accounts.Add(_kim);
        _time.Advance(TimeSpan.FromDays(2));
        Assert.Empty(keeper.Look());
        accounts.Remove(_kim);
        Assert.Empty(keeper.Look());
        Assert.Equal(2, _db.Records("diary", _kim.ToString("N")).Count);

        _time.Advance(AccountKeeper.Wait);
        Assert.Equal(new[] { _kim }, keeper.Look());
        Assert.Empty(keeper.Look());
        foreach (var kind in new[] { "diary", "plrecord", "catalog-place" })
        {
            Assert.Empty(_db.Records(kind, _kim.ToString("N")));
        }

        Assert.Single(_db.Records("diary", _sam.ToString("N")));
        Assert.Single(_db.Records("plrecord", _sam.ToString("N")));
        Assert.Single(_db.Records("note", null));
        var state = new DbPartnerStorage(_db, null, _time).Load();
        Assert.Equal(_sam, state.Groups.Single().Resume.Single().Member);
        Assert.Single(state.Groups[0].Watched);
    }

    private sealed class Channels(List<StoredChannel> all) : IChannelStorage
    {
        public StoredChannel? Saved { get; private set; }

        public IEnumerable<StoredChannel> LoadAll() => all;

        public void Save(StoredChannel channel) => Saved = channel;

        public void Delete(Guid id)
        {
        }
    }

    private sealed class Nobody : IPartnerDirectory
    {
        public IReadOnlyList<(Guid Id, string Name)> Users() => [];

        public (Guid Id, string Name)? Find(string name) => null;

        public string? NameOf(Guid id) => null;

        public bool AdminPrivate(Guid id) => false;
    }

    private sealed class Unwatched : IWatchState
    {
        public ShowProgress Progress(Guid userId, Guid titleId) => new([], null, null);

        public bool Belongs(Guid titleId, Guid itemId, Guid userId) => false;
    }
}
