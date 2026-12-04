using System.Text.Json;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Family;
using Nitrate.Companion.Storage;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Children's screen time across devices: limits per account and profile, every device's minutes added up, time given.</summary>
public class FamilyTests
{
    private static readonly Guid Family = Guid.NewGuid();
    private static readonly Guid Other = Guid.NewGuid();
    private static readonly JsonElement Limits = JsonDocument.Parse("""{"schoolDayMinutes":90,"bedtime":1170}""").RootElement;
    private readonly FakeTimeProvider _time = new(DateTimeOffset.Parse("2026-12-04T18:00:00Z", System.Globalization.CultureInfo.InvariantCulture));

    [Fact]
    public void LimitsBelongToTheirAccountAndProfile()
    {
        using var db = new CompanionDb(":memory:");
        var hub = new FamilyHub(db, _time);
        Assert.True(hub.SetLimits(Family, "mia", new ChildProfile(" Mia ", Limits)));
        Assert.Equal("Mia", hub.Limits(Family)["mia"].Name);
        Assert.Equal(90, hub.Limits(Family)["mia"].Limits.GetProperty("schoolDayMinutes").GetInt32());
        Assert.Empty(hub.Limits(Other));
        var listed = Assert.Single(hub.Children());
        Assert.Equal((Family, "mia"), (listed.UserId, listed.ProfileId));
        Assert.True(hub.SetLimits(Family, "mia", null));
        Assert.Empty(hub.Limits(Family));
    }

    [Fact]
    public void RefusesWhatCantBeAProfileOrLimits()
    {
        using var db = new CompanionDb(":memory:");
        var hub = new FamilyHub(db, _time);
        Assert.False(hub.SetLimits(Family, "../x", new ChildProfile("Mia", Limits)));
        Assert.False(hub.SetLimits(Family, "mia", new ChildProfile("Mia", JsonDocument.Parse("[]").RootElement)));
        Assert.False(hub.SetLimits(Family, "mia", new ChildProfile("Mia", JsonDocument.Parse("{\"x\":\"" + new string('a', 5000) + "\"}").RootElement)));
        Assert.False(hub.Report(Family, "mia", "4 December", "tv", 60_000, false, 0));
        Assert.False(hub.Give(Family, "mia", "2026-12-04", 0));
    }

    [Fact]
    public void EveryDevicesMinutesAddUpAndNeverGoBack()
    {
        using var db = new CompanionDb(":memory:");
        var hub = new FamilyHub(db, _time);
        Assert.True(hub.Report(Family, "mia", "2026-12-04", "tv", 30 * 60_000, false, 0));
        Assert.True(hub.Report(Family, "mia", "2026-12-04", "tablet", 20 * 60_000, false, 0));
        // The TV restarted and says less: kept at its highest.
        Assert.True(hub.Report(Family, "mia", "2026-12-04", "tv", 5 * 60_000, false, 0));
        var day = hub.Day(Family, "mia", "2026-12-04");
        Assert.Equal(50 * 60_000, day.WatchedMs);
        Assert.Equal(2, day.Devices.Count);
        Assert.Equal(0, hub.Day(Family, "mia", "2026-12-05").WatchedMs);
        Assert.Equal(0, hub.Day(Other, "mia", "2026-12-04").WatchedMs);
    }

    [Fact]
    public void TimeGivenAndOneMoreCountForTheDay()
    {
        using var db = new CompanionDb(":memory:");
        var hub = new FamilyHub(db, _time);
        Assert.True(hub.Give(Family, "mia", "2026-12-04", 15));
        Assert.True(hub.Report(Family, "mia", "2026-12-04", "tv", 0, usedOneMore: true, oneMoreMs: 11 * 60_000));
        // Taken once: a second report doesn't add it again.
        Assert.True(hub.Report(Family, "mia", "2026-12-04", "tv", 0, usedOneMore: true, oneMoreMs: 11 * 60_000));
        var day = hub.Day(Family, "mia", "2026-12-04");
        Assert.Equal(26 * 60_000, day.ExtraMs);
        Assert.True(day.UsedOneMore);
        Assert.False(day.FreeUntilMorning);
        Assert.True(hub.Give(Family, "mia", "2026-12-04", null));
        Assert.True(hub.Day(Family, "mia", "2026-12-04").FreeUntilMorning);
    }

    [Fact]
    public void OldDaysAreForgotten()
    {
        using var db = new CompanionDb(":memory:");
        var hub = new FamilyHub(db, _time);
        hub.Report(Family, "mia", "2026-12-04", "tv", 60_000, false, 0);
        _time.Advance(TimeSpan.FromDays(15));
        hub.Report(Family, "mia", "2026-12-19", "tv", 60_000, false, 0);
        Assert.Equal(0, hub.Day(Family, "mia", "2026-12-04").WatchedMs);
        Assert.Equal(60_000, hub.Day(Family, "mia", "2026-12-19").WatchedMs);
    }
}
