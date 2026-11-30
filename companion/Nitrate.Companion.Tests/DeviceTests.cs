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

    private sealed class Recorder : HttpMessageHandler
    {
        public List<string> Sent { get; } = new();

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Sent.Add(await request.Content!.ReadAsStringAsync(cancellationToken));
            return new HttpResponseMessage(System.Net.HttpStatusCode.OK);
        }
    }

    private const string Summary = """
        {"DeviceName":"Joe's living room","Model":"AFTKRT","App":"Nitrate 0.1.124",
         "Converted":[{"ItemId":"abc","Name":"A Secret Film","Delivery":"Converted"}],
         "Tests":[{"ItemId":"abc","Name":"A Secret Film","Summary":"ok","Ok":true}],
         "Output":{"Name":"DENON-AVR","Kind":"HDMI","MaxChannels":8,"Claims":["ac3","dts","dtshd"]},
         "Sound":{"DecodeHere":["dts"],"DtsCoreOnly":false},
         "Plays":[{"Label":"DENON-AVR (HDMI) · DTS-HD MA / DTS:X untouched","Value":"4 plays: 3 drifted"}],
         "Measured":[{"Label":"DENON-AVR (HDMI)","Value":"Decoded here · 5.1 +165 ms"}],
         "Seen":[{"Label":"DTS 5.1","Value":"Yes (sent untouched) · receiver said DTS SURROUND"}]}
        """;

    [Fact]
    public void SharedRecordsCarryNoPeopleNamesOrTitles()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "Joe's living room", Json(Summary));
        hub.Report(Guid.NewGuid(), "sam", "phone-1", "Sam's phone", Json("""{"Model":"Pixel 9","Output":{"Name":"","Kind":"Bluetooth"}}"""));
        var record = Assert.Single(ReceiverSharing.Records(hub.All()));
        Assert.Equal("DENON-AVR", record.Receiver);
        Assert.Equal("AFTKRT", record.Device);
        Assert.Equal(new[] { "ac3", "dts", "dtshd" }, record.Claims);
        Assert.Equal(new[] { "dts" }, record.DecodedHere);
        Assert.Equal("4 plays: 3 drifted", Assert.Single(record.Plays).Value);
        var text = JsonSerializer.Serialize(record);
        foreach (var never in new[] { "joe", "Joe's", "living room", "tv-1", "Secret", "abc", "sam" })
        {
            Assert.DoesNotContain(never, text, StringComparison.OrdinalIgnoreCase);
        }
    }

    [Fact]
    public async Task NothingIsSentWithoutConsentAndADatabase()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json(Summary));
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000_000));
        var recorder = new Recorder();

        // No database yet: never sent, whatever the admin says.
        var none = new ReceiverSharing(ReceiverSharing.DatabaseAddress, new HttpClient(recorder), time);
        none.SetConsent(true);
        Assert.False(none.Running);
        Assert.False(await none.SendIfDue(hub.All()));

        // A database, but the admin hasn't ticked it: off by default.
        var sharing = new ReceiverSharing("https://example.invalid/receivers", new HttpClient(recorder), time);
        Assert.False(sharing.Consent);
        Assert.False(await sharing.SendIfDue(hub.All()));
        Assert.Empty(recorder.Sent);

        // Ticked: sent, then not again within a day.
        sharing.SetConsent(true);
        Assert.True(await sharing.SendIfDue(hub.All()));
        Assert.False(await sharing.SendIfDue(hub.All()));
        time.Advance(TimeSpan.FromDays(1));
        Assert.True(await sharing.SendIfDue(hub.All()));
        Assert.Equal(2, recorder.Sent.Count);
        Assert.Contains("DENON-AVR", recorder.Sent[0], StringComparison.Ordinal);
        Assert.DoesNotContain("joe", recorder.Sent[0], StringComparison.OrdinalIgnoreCase);
        Assert.Equal(1_000_000 + 86_400_000, sharing.Preview(hub.All()).LastSentAt);
    }

    [Fact]
    public void TheConsentIsAChoiceOnTheSettingsPage()
    {
        var page = Nitrate.Companion.Api.SettingsController.Page(new Nitrate.Companion.Insights.ChatKeepingSettings(), [], shareReceivers: false);
        var share = page.Sections.Single(s => s.Title == "Shared receiver database").Fields.Single();
        Assert.Equal(ReceiverSharing.ConsentKey, share.Key);
        Assert.Equal("check", share.Type);
        Assert.False(share.Value.GetBoolean());
        // Without the sharing service (an older setup), the section isn't there.
        Assert.DoesNotContain(Nitrate.Companion.Api.SettingsController.Page(new Nitrate.Companion.Insights.ChatKeepingSettings(), []).Sections, s => s.Title == "Shared receiver database");
    }
}
