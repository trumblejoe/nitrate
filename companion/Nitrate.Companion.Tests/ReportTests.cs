using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Reports;
using Nitrate.Companion.Storage;
using Xunit;

namespace Nitrate.Companion.Tests;

public class ReportTests
{
    private static ReportPost Post(string number = "7KQ2", bool crash = true, long? crashAt = null, string text = "Nitrate's log") =>
        new(number, "pc-1", "Living room PC", "Nitrate 0.0.0-dev.146 (desktop)", crash, crashAt, "It closed as the film started", text);

    [Fact]
    public void AReportIsKeptWithTheServersLinesFromThoseMinutes()
    {
        var time = new FakeTimeProvider(DateTimeOffset.Parse("2026-12-05T12:40:00Z"));
        (DateTimeOffset From, DateTimeOffset To, string? Address, string User)? asked = null;
        var hub = new ReportHub(new CompanionDb(":memory:"), time, (from, to, address, user) =>
        {
            asked = (from, to, address, user);
            return "[WRN] WS closed";
        });
        var crashAt = DateTimeOffset.Parse("2026-12-05T12:35:28Z");
        var number = hub.Keep(Guid.NewGuid(), "joey", "192.168.0.105", Post(crashAt: crashAt.ToUnixTimeMilliseconds()));

        Assert.Equal("7KQ2", number);
        Assert.Equal(crashAt - TimeSpan.FromMinutes(5), asked!.Value.From);
        Assert.Equal(time.GetUtcNow(), asked.Value.To);
        Assert.Equal("192.168.0.105", asked.Value.Address);
        var listed = Assert.Single(hub.All());
        Assert.False(listed.Read);
        Assert.Equal("joey", listed.UserName);
        Assert.True(listed.Crash);
        var opened = hub.Open("7KQ2")!;
        Assert.Equal("Nitrate's log", opened.Text);
        Assert.Equal("[WRN] WS closed", opened.ServerLines);
        Assert.True(Assert.Single(hub.All()).Read);
    }

    [Fact]
    public void ATakenNumberGetsANewOneAndOldReportsGo()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000_000));
        var hub = new ReportHub(new CompanionDb(":memory:"), time, (_, _, _, _) => string.Empty);
        hub.Keep(Guid.NewGuid(), "joey", null, Post());
        var second = hub.Keep(Guid.NewGuid(), "sam", null, Post());
        Assert.NotEqual("7KQ2", second);
        Assert.Equal(4, second.Length);
        Assert.Equal(2, hub.All().Count);

        time.Advance(ReportHub.KeepFor + TimeSpan.FromHours(1));
        hub.Keep(Guid.NewGuid(), "joey", null, Post("ABCD"));
        Assert.Equal("ABCD", Assert.Single(hub.All()).Number);
        Assert.True(hub.Forget("ABCD"));
        Assert.False(hub.Forget("ABCD"));
        Assert.Null(hub.Open("ABCD"));
    }

    [Fact]
    public void AnEmptyReportIsRefused()
    {
        var hub = new ReportHub(new CompanionDb(":memory:"), TimeProvider.System, (_, _, _, _) => string.Empty);
        Assert.Throws<ReportException>(() => hub.Keep(Guid.NewGuid(), "joey", null, Post(text: " ")));
    }

    [Fact]
    public void TheServersLinesKeepWarningsAndTheDevicesOwnEntriesWhole()
    {
        var lines = new[]
        {
            "[2026-12-05 07:33:00.000 -05:00] [WRN] [1] Too early",
            "[2026-12-05 07:34:20.638 -05:00] [INF] [27] UserManager: Authentication request for \"joey\" has succeeded.",
            "[2026-12-05 07:34:21.182 -05:00] [INF] [28] WebSocketManager: WS \"192.168.0.105\" request",
            "[2026-12-05 07:34:42.408 -05:00] [INF] [83] TaskManager: \"Webhook Item Added Notifier\" Completed",
            "[2026-12-05 07:35:28.991 -05:00] [WRN] [24] WebSocketConnection: WS \"192.168.0.50\" error receiving data",
            "[2026-12-05 07:35:30.000 -05:00] [ERR] [24] Something failed",
            "System.Exception: boom",
            "   at Somewhere()",
            "[2026-12-05 07:35:31.000 -05:00] [INF] [24] Unrelated " + new string('x', 2_000),
            "[2026-12-05 08:30:00.000 -05:00] [ERR] [1] Too late",
        };
        var from = DateTimeOffset.Parse("2026-12-05T07:34:00-05:00");
        var to = DateTimeOffset.Parse("2026-12-05T07:40:00-05:00");
        var kept = ServerLogWindow.Pick(lines, from, to, "192.168.0.105", "joey").Split('\n');

        Assert.Equal(
            new[] { lines[1], lines[2], lines[4], lines[5], lines[6], lines[7] },
            kept);
    }
}
