using System.Text.Json;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Devices;
using Xunit;

namespace Nitrate.Companion.Tests;

public class DeviceTests
{
    private sealed class MemoryStorage : IDeviceReportStorage
    {
        private List<DeviceReport> _reports = new();

        public List<DeviceReport> Load() => _reports.ToList();

        public void Save(List<DeviceReport> reports) => _reports = reports.ToList();
    }

    private static JsonElement Json(string text) => JsonDocument.Parse(text).RootElement;

    [Fact]
    public void EachDeviceKeepsItsLatestSummary()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000));
        var hub = new DeviceHub(new MemoryStorage(), time);
        var joe = Guid.NewGuid();
        var sam = Guid.NewGuid();
        hub.Report(joe, "joe", "tv-1", "Living room", Json("""{"converted":3}"""));
        time.Advance(TimeSpan.FromSeconds(5));
        hub.Report(sam, "sam", "phone-1", "Sam's phone", Json("""{"converted":0}"""));
        time.Advance(TimeSpan.FromSeconds(5));
        hub.Report(joe, "joe", "tv-1", "Living room", Json("""{"converted":1}"""));
        var all = hub.All();
        Assert.Equal(2, all.Count);
        Assert.Equal("tv-1", all[0].DeviceId);
        Assert.Equal(1, all[0].Summary.GetProperty("converted").GetInt32());
        Assert.True(hub.Forget(sam, "phone-1"));
        Assert.Single(hub.All());
    }

    [Fact]
    public void OnlyObjectsOfAReasonableSizeAreKept()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        Assert.Throws<DeviceReportException>(() => hub.Report(Guid.NewGuid(), "joe", "tv", "TV", Json("[1,2]")));
        Assert.Throws<DeviceReportException>(() => hub.Report(Guid.NewGuid(), "joe", "", "TV", Json("{}")));
        var big = "{\"x\":\"" + new string('a', DeviceHub.MaxSummaryBytes) + "\"}";
        Assert.Throws<DeviceReportException>(() => hub.Report(Guid.NewGuid(), "joe", "tv", "TV", Json(big)));
    }

    [Fact]
    public void SoundChoicesFollowTheReceiver()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        var joe = Guid.NewGuid();
        var sam = Guid.NewGuid();
        hub.Report(joe, "joe", "tv-1", "Living room", Json("""{"Output":{"Name":"DENON-AVR"},"Sound":{"DecodeHere":["dts"],"DtsCoreOnly":false}}"""));
        hub.Report(sam, "sam", "tv-2", "Den", Json("""{"Output":{"Name":"DENON-AVR"},"Sound":{"DecodeHere":[],"DtsCoreOnly":false}}"""));
        hub.Report(sam, "sam", "tv-3", "Bedroom", Json("""{"Output":{"Name":"SONY TV"},"Sound":{"DecodeHere":["truehd"]}}"""));

        // A new device on the Denon hears what the living room TV chose, and nothing else.
        var others = hub.SameReceiver(" denon-avr ", sam, "tv-new");
        var only = Assert.Single(others);
        Assert.Equal("dts", only.GetProperty("DecodeHere")[0].GetString());
        Assert.DoesNotContain("joe", only.GetRawText(), StringComparison.Ordinal);

        // A device never hears its own choices back.
        Assert.Empty(hub.SameReceiver("DENON-AVR", joe, "tv-1"));
        Assert.Empty(hub.SameReceiver("", sam, "tv-new"));
    }

    [Fact]
    public void AnAdminsCheckupAskStaysUntilAskedAgain()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(5_000));
        var hub = new DeviceHub(new MemoryStorage(), time);
        var joe = Guid.NewGuid();
        Assert.False(hub.AskCheckup(joe, "tv-1"));
        hub.Report(joe, "joe", "tv-1", "TV", Json("""{"Model":"AFTKRT"}"""));
        Assert.Null(hub.CheckupAsked(joe, "tv-1"));
        Assert.True(hub.AskCheckup(joe, "tv-1"));
        Assert.Equal(5_000, hub.CheckupAsked(joe, "tv-1"));
        // The device's next report keeps it; another device of the same person isn't asked.
        time.Advance(TimeSpan.FromSeconds(1));
        hub.Report(joe, "joe", "tv-1", "TV", Json("""{"Model":"AFTKRT"}"""));
        Assert.Equal(5_000, hub.CheckupAsked(joe, "tv-1"));
        Assert.Null(hub.CheckupAsked(joe, "tv-2"));
        Assert.Null(hub.CheckupAsked(Guid.NewGuid(), "tv-1"));
    }
}
