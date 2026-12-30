using System.Text.Json;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Channels;
using Raven.Companion.Storage;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>Channels in the database, and the files they were.</summary>
public sealed class ChannelStorageTests : IDisposable
{
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-31T10:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
    private readonly CompanionDb _db = new(":memory:");
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "channels-" + Guid.NewGuid().ToString("N"));

    public ChannelStorageTests() => Directory.CreateDirectory(_dir);

    public void Dispose()
    {
        _db.Dispose();
        if (Directory.Exists(_dir))
        {
            Directory.Delete(_dir, true);
        }
    }

    private DbChannelStorage Storage() => new(_db, _dir, _time);

    private string PathOf(Guid id) => Path.Combine(_dir, id.ToString("N") + ".json");

    private StoredChannel Filed(StoredChannel c)
    {
        File.WriteAllText(PathOf(c.Id), JsonSerializer.Serialize(c));
        File.SetLastWriteTimeUtc(PathOf(c.Id), _time.GetUtcNow().UtcDateTime);
        return c;
    }

    private static StoredChannel Channel(string name, string? automatic = null) => new()
    {
        Id = Guid.NewGuid(), Name = name, Number = 7, Automatic = automatic, Everyone = false, Users = [Guid.NewGuid()],
        Sources = [new(default, Guid.NewGuid(), "Heat")],
        Playout = new() { Seed = 5, Turns = { ["a"] = 2 }, Cursors = { ["x"] = new() { LastId = Guid.NewGuid(), Index = 3, Cycle = 1 } } },
    };

    [Fact]
    public void FilesMoveInWholeAndGoAfterAWeek()
    {
        var a = Filed(Channel("Films"));
        File.WriteAllText(Path.Combine(_dir, "torn.json"), "{torn");
        Assert.Equal(JsonSerializer.Serialize(a), JsonSerializer.Serialize(Storage().LoadAll().Single()));

        // Changed and made here since: the files, older, change nothing.
        _time.Advance(TimeSpan.FromHours(1));
        a.Name = "Movies";
        Storage().Save(a);
        var b = Channel("Shows");
        Storage().Save(b);
        Assert.Equal(new[] { "Movies", "Shows" }, Storage().LoadAll().Select(c => c.Name).Order());
        Assert.True(File.Exists(PathOf(a.Id)));

        _time.Advance(DbChannelStorage.KeepFiles);
        Assert.Equal(2, Storage().LoadAll().Count());
        Assert.False(File.Exists(PathOf(a.Id)));
        Assert.True(File.Exists(Path.Combine(_dir, "torn.json")));
        File.Delete(Path.Combine(_dir, "torn.json"));
        Storage().LoadAll();
        Assert.False(Directory.Exists(_dir));
        Assert.Equal(2, Storage().LoadAll().Count());
        Storage().Delete(a.Id);
        Assert.Equal("Shows", Storage().LoadAll().Single().Name);
    }

    [Fact]
    public void WhatTheLogicBeforeChangedIsTakenIn()
    {
        var (a, auto) = (Filed(Channel("Films")), Filed(Channel("Comedy", "genre:comedy")));
        Storage().LoadAll();
        _time.Advance(TimeSpan.FromDays(6));
        a.Name = "Changed";
        Filed(a);
        // The automatic one, made anew there.
        File.Delete(PathOf(auto.Id));
        var anew = Filed(Channel("Comedy", "genre:comedy"));
        var there = Storage().LoadAll().ToList();
        Assert.Equal(new[] { a.Id, anew.Id }.ToHashSet(), there.Select(c => c.Id).ToHashSet());
        Assert.Contains(there, c => c.Name == "Changed");
        Assert.Equal(2, _db.Records("channel", "all").Count);

        // Kept a week from then.
        _time.Advance(TimeSpan.FromDays(2));
        Storage().LoadAll();
        Assert.True(File.Exists(PathOf(a.Id)));

        // Deleted here: not back from its file.
        Storage().Delete(a.Id);
        Assert.Equal(anew.Id, Storage().LoadAll().Single().Id);
    }

    [Fact]
    public void ADamagedRowIsMadeGoodFromItsFileOrLeftAsItIs()
    {
        var a = Filed(Channel("Films"));
        Storage().LoadAll();
        var lost = Guid.NewGuid().ToString("N");
        _db.PutRecord("channel", "all", a.Id.ToString("N"), "{torn", _time.GetUtcNow().ToUnixTimeMilliseconds());
        _db.PutRecord("channel", "all", lost, "{torn too", 1);
        Assert.Equal("Films", Storage().LoadAll().Single().Name);
        Assert.Equal("{torn", _db.Records("damaged", null).Single().Value);
        Assert.Equal("{torn too", _db.Record("channel", "all", lost));
    }
}
