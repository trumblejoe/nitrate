using System.Text.Json;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Devices;
using Xunit;

namespace Raven.Companion.Tests;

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
        const string Home = "192.168.1.0/24";
        const string Denon = """{"Output":{"Name":"DENON-AVR"},"Sound":{"DecodeHere":["dts"],"DtsCoreOnly":false}}""";
        hub.Report(sam, "sam", "tv-1", "Living room", Json(Denon), Home);
        hub.Report(sam, "sam", "tv-2", "Den", Json("""{"Output":{"Name":"DENON-AVR"},"Sound":{"DecodeHere":[],"DtsCoreOnly":false}}"""), Home);
        hub.Report(sam, "sam", "tv-3", "Bedroom", Json("""{"Output":{"Name":"SONY TV"},"Sound":{"DecodeHere":["truehd"]}}"""), Home);
        // Receivers of the same name elsewhere: Sam's own in another home, one whose network isn't known, and Joe's.
        hub.Report(sam, "sam", "tv-4", "Cabin", Json(Denon), "203.0.113.7");
        hub.Report(sam, "sam", "tv-5", "Somewhere", Json(Denon));
        hub.Report(joe, "joe", "tv-6", "Joe's", Json(Denon), Home);

        // A new device on the Denon hears what the living room TV chose, and nothing else.
        var others = hub.SameReceiver(" denon-avr ", sam, "tv-new", Home);
        var only = Assert.Single(others);
        Assert.Equal("dts", only.GetProperty("DecodeHere")[0].GetString());

        // A device never hears its own choices back.
        Assert.Empty(hub.SameReceiver("DENON-AVR", sam, "tv-1", Home));
        Assert.Empty(hub.SameReceiver("DENON-AVR", joe, "tv-6", Home));
        Assert.Empty(hub.SameReceiver("", sam, "tv-new", Home));
        // Where the server can't tell which network it is, nothing is offered.
        Assert.Empty(hub.SameReceiver("DENON-AVR", sam, "tv-new", null));
        // The network is kept for this alone, never handed out.
        Assert.All(hub.All(), r => Assert.Null(r.Network));
    }

    [Theory]
    [InlineData("192.168.1.20", "192.168.1.0/24")]
    [InlineData("::ffff:192.168.1.20", "192.168.1.0/24")]
    [InlineData("172.20.3.4", "172.20.3.0/24")]
    [InlineData("203.0.113.7", "203.0.113.7")]
    [InlineData("100.100.5.6", "100.100.5.6")]
    [InlineData("2001:db8:1:2:3:4:5:6", "20010DB800010002/64")]
    [InlineData("127.0.0.1", null)]
    [InlineData("::1", null)]
    public void AHomeNetworkIsToldFromTheAddress(string address, string? network) =>
        Assert.Equal(network, DeviceHub.NetworkOf(System.Net.IPAddress.Parse(address)));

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
