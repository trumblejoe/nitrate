using System.Text.Json;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Partners;
using Raven.Companion.Storage;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>Watch groups in the database, a row for each thing: moved in whole, written by what changed, and one damaged row costing only itself.</summary>
public class PartnerStorageTests
{
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-30T20:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly CompanionDb _db = new(":memory:");
    private readonly Guid _sam = Guid.NewGuid();
    private readonly Guid _kim = Guid.NewGuid();

    private static string Json(PartnerState s) => JsonSerializer.Serialize(s);

    private WatchGroup Group(string name, int day)
    {
        var title = Guid.NewGuid();
        var at = _time.GetUtcNow().AddDays(-day);
        return new WatchGroup
        {
            Id = Guid.NewGuid(), Name = name, SeriesId = title, SeriesName = "Severance", CreatedBy = _sam, Since = at, RecordKept = true,
            Titles = [new() { Id = title, Name = "Severance" }, new() { Id = title, Name = "Severance", Broadcast = true }, new() { Id = Guid.NewGuid(), Name = "Lists", List = "l1" }],
            Members = [_sam, _kim],
            Schedule = new GroupSchedule { Since = at, Together = true },
            Passed = [new(title, false, Guid.NewGuid())],
            Watched =
            [
                new() { Member = _sam, ItemId = Guid.NewGuid(), TitleId = title, At = null },
                new() { Member = _sam, ItemId = Guid.NewGuid(), TitleId = title, At = at.AddTicks(1234567) },
                new() { Member = _kim, ItemId = Guid.NewGuid(), TitleId = title, At = at.AddHours(1), Broadcast = true },
            ],
            Resume = [new() { Member = _kim, ItemId = Guid.NewGuid(), TitleId = title, PositionMs = 90_000, At = at }],
        };
    }

    private PartnerState State()
    {
        var (first, second) = (Group("Sunday", 9), Group("Kitchen", 2));
        return new PartnerState
        {
            SelfPrivate = [_kim],
            Groups = [first, second],
            Requests = [new() { Id = Guid.NewGuid(), From = _sam, To = Guid.Empty, ToLabel = "tommy", At = _time.GetUtcNow(), Titles = [first.Titles[0]] }],
            Parties = [new() { GroupId = first.Id, TitleId = first.SeriesId, At = _time.GetUtcNow(), Minutes = 60, Skipped = true }],
            PlaylistShares = ["a:b"],
        };
    }

    private DbPartnerStorage Storage() => new(_db, null, _time);

    [Fact]
    public void ExistingGroupsAreMovedInWhole()
    {
        var before = Json(State());
        _db.PutPair("state", "partners", before);
        Assert.Equal(before, Json(Storage().Load()));
        // From the rows alone, the next time.
        Assert.Equal(before, Json(Storage().Load()));
        Assert.Equal(6, _db.Records("group-watched", null).Count);

        // The logic before still finds it, for a while.
        Assert.Equal(before, _db.Pair("state", "partners"));
        _time.Advance(DbPartnerStorage.KeepFormer);
        Assert.Equal(before, Json(Storage().Load()));
        Assert.Null(_db.Pair("state", "partners"));
        Assert.Equal(before, Json(Storage().Load()));
    }

    [Fact]
    public void WhatTheLogicBeforeChangedMeanwhileIsTakenIn()
    {
        var state = State();
        _db.PutPair("state", "partners", Json(state));
        var storage = Storage();
        var now = storage.Load();
        now.Groups[0].Watched.Add(new() { Member = _kim, ItemId = Guid.NewGuid(), TitleId = now.Groups[0].SeriesId, At = _time.GetUtcNow() });
        now.Groups.Add(Group("Made since", 0));
        storage.Save(now);

        // Gone back to: renamed there, and one more watched.
        state.Groups[0].Name = "Monday";
        state.Groups[0].Watched.Add(new() { Member = _sam, ItemId = Guid.NewGuid(), TitleId = state.Groups[0].SeriesId, At = _time.GetUtcNow() });
        _db.PutPair("state", "partners", Json(state));

        var back = Storage().Load();
        Assert.Equal(new[] { "Monday", "Kitchen", "Made since" }, back.Groups.Select(g => g.Name));
        Assert.Equal(5, back.Groups[0].Watched.Count);
        Assert.Single(back.Requests);
        var again = Storage().Load();
        Assert.Equal(back.Groups.Select(g => (g.Name, g.Watched.Count, g.Resume.Count)), again.Groups.Select(g => (g.Name, g.Watched.Count, g.Resume.Count)));
    }

    [Fact]
    public void OnlyWhatChangedIsWritten()
    {
        var storage = Storage();
        var state = storage.Load();
        var full = State();
        (state.Groups, state.Requests, state.SelfPrivate, state.Parties, state.PlaylistShares) = (full.Groups, full.Requests, full.SelfPrivate, full.Parties, full.PlaylistShares);
        storage.Save(state);
        long Changes() => long.Parse(_db.Rows("SELECT total_changes(), ''").Single().Key, System.Globalization.CultureInfo.InvariantCulture);

        var before = Changes();
        storage.Save(state);
        Assert.Equal(before, Changes());
        state.Groups[1].Resume[0].PositionMs = 120_000;
        storage.Save(state);
        Assert.Equal(before + 1, Changes());

        // Someone leaves, an account is public again, an invite is answered, a group ends.
        state.Groups[0].Watched.RemoveAll(w => w.Member == _kim);
        state.SelfPrivate.Clear();
        state.Requests.Clear();
        state.Groups.RemoveAt(1);
        storage.Save(state);
        Assert.Equal(Json(state), Json(Storage().Load()));
        Assert.Equal(2, _db.Records("group-watched", null).Count);
        Assert.Empty(_db.Records("private-account", null));
    }

    [Fact]
    public void AGroupThatCantBeReadCostsOnlyItselfAndKeepsWhatItHolds()
    {
        Storage().Load();
        var all = State();
        var storage = Storage();
        storage.Load();
        storage.Save(all);
        var (torn, fine) = (all.Groups[0].Id.ToString("N"), all.Groups[1]);
        var good = _db.Record("group", "all", torn)!;
        _db.PutRecord("group", "all", torn, "{torn", 0);

        storage = Storage();
        var state = storage.Load();
        Assert.True(state.Incomplete);
        Assert.Equal(fine.Id, state.Groups.Single().Id);
        state.Groups[0].Name = "Still going";
        state.Parties.Clear();
        storage.Save(state);
        Assert.Equal(3, _db.Records("group-watched", torn).Count);

        // Put right by hand: it's back with everything in it.
        _db.PutRecord("group", "all", torn, good, all.Groups[0].Since.ToUnixTimeMilliseconds());
        state = Storage().Load();
        Assert.False(state.Incomplete);
        Assert.Equal(new[] { "Sunday", "Still going" }, state.Groups.Select(g => g.Name));
        Assert.Equal((3, 1, 1), (state.Groups[0].Watched.Count, state.Groups[0].Resume.Count, state.Parties.Count));
    }

    [Fact]
    public void AMarkThatCantBeReadIsSetAsideWhenItsMadeAgain()
    {
        var storage = Storage();
        storage.Load();
        var all = State();
        storage.Save(all);
        var group = all.Groups[0].Id.ToString("N");
        var key = _db.Records("group-watched", group)[0].Key;
        _db.PutRecord("group-watched", group, key, "{torn", 0);

        storage = Storage();
        var state = storage.Load();
        Assert.Equal(2, state.Groups[0].Watched.Count);
        storage.Save(all);
        Assert.Equal("{torn", _db.Record("damaged", "group-watched|" + group, key));
        Assert.Equal(Json(all), Json(Storage().Load()));
    }

    [Fact]
    public void AFormerRowThatCantBeReadIsKeptAndNotTriedAgain()
    {
        _db.PutPair("state", "partners", "{torn");
        Assert.Empty(Storage().Load().Groups);
        Assert.Equal("{torn", _db.Pair("state", "partners.damaged"));
        var storage = Storage();
        storage.Load();
        var state = State();
        storage.Save(state);
        Assert.Equal(Json(state), Json(Storage().Load()));
    }
}
