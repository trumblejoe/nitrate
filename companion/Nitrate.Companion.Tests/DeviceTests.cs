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

    private const string Summary = """
        {"DeviceName":"Joe's living room","Model":"AFTKRT","App":"Nitrate 0.1.124",
         "Converted":[{"ItemId":"abc","Name":"A Secret Film","Delivery":"Converted"}],
         "Tests":[{"ItemId":"abc","Name":"A Secret Film","Summary":"ok","Ok":true}],
         "Output":{"Name":"DENON-AVR","Kind":"HDMI","MaxChannels":8,"Claims":["ac3","dts","dtshd"],"Wiring":"receiver-tv",
           "Reported":{"Name":"DENON-AVR","Maker":"DON","VideoLatencyMs":80,"AudioLatencyMs":20,"Formats":["dts","eac3joc","aac"],"PcmChannels":8,"Address":"2.3.0.0","DtsX":true,"TruehdAtmos":false,"Serial":"123456"}},
         "Sound":{"DecodeHere":["dts"],"DtsCoreOnly":false},
         "Plays":[{"Label":"DENON-AVR (HDMI) · DTS-HD MA / DTS:X untouched","Value":"4 plays: 3 drifted"}],
         "Measured":[{"Label":"DENON-AVR (HDMI)","Value":"Decoded here · 5.1 +165 ms"}],
         "Delays":{"Sound":{"pcm6":165,"dts":-60,"bad key!":5},"Picture":{"2160":-30,"60":9999}},
         "Picture":{"Tv":"Toshiba 55LF621U19","TvHdr":"HLG,HDR10"},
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
        Assert.Equal("receiver-tv", record.Wiring);
        Assert.Equal("HDR10,HLG", record.TvHdr);
        Assert.Equal("none", ReceiverSharing.TvHdrOf("none"));
        Assert.Equal(string.Empty, ReceiverSharing.WiringOf("under the sofa"));
        Assert.Equal("4 plays: 3 drifted", Assert.Single(record.Plays).Value);
        // The phone's measured delays as numbers, kept within what the repository's check accepts.
        Assert.Equal(new Dictionary<string, int> { ["pcm6"] = 165, ["dts"] = -60 }, record.Delays.Sound);
        Assert.Equal(new Dictionary<string, int> { ["2160"] = -30 }, record.Delays.Picture);
        // The HDMI device's own report: its name, latencies and formats, never its place on the chain or anything else it sent.
        var reported = record.Reported!;
        Assert.Equal(80, reported.VideoLatencyMs);
        Assert.Equal(new[] { "dts", "eac3joc" }, reported.Formats);
        Assert.True(reported.DtsX);
        Assert.DoesNotContain("2.3.0.0", JsonSerializer.Serialize(record));
        Assert.DoesNotContain("123456", JsonSerializer.Serialize(record));
        var text = JsonSerializer.Serialize(record);
        foreach (var never in new[] { "joe", "Joe's", "living room", "tv-1", "Secret", "abc", "sam" })
        {
            Assert.DoesNotContain(never, text, StringComparison.OrdinalIgnoreCase);
        }
    }

    [Fact]
    public void SharedOnlyThroughAGitHubIssueTheAdminSubmits()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json(Summary));
        var shared = Assert.Single(ReceiverSharing.Shared(hub.All()));
        var url = new Uri(shared.ShareUrl);
        Assert.Equal("github.com", url.Host);
        Assert.Equal("/trumblejoe/nitrate/issues/new", url.AbsolutePath);
        var query = System.Web.HttpUtility.ParseQueryString(url.Query);
        Assert.Equal("receiver-data.yml", query["template"]);
        Assert.Equal("[Receiver] DENON-AVR · AFTKRT", query["title"]);
        // The form's Record field holds exactly the record, and the link fits in a browser's address.
        var record = JsonSerializer.Deserialize<SharedReceiverRecord>(query["record"]!);
        Assert.Equal("DENON-AVR", record!.Receiver);
        Assert.Equal(new[] { "dts" }, record.DecodedHere);
        Assert.True(shared.ShareUrl.Length < 8_000, shared.ShareUrl.Length.ToString(System.Globalization.CultureInfo.InvariantCulture));
        Assert.True(shared.InLink);
    }

    /// <summary>A record too long for a link: its long lists cut first, else copied and pasted into the form.</summary>
    [Fact]
    public void ALongRecordStillReachesTheForm()
    {
        static string Lines(int n, int width) => "[" + string.Join(",", Enumerable.Range(0, n).Select(i => $$"""{"Label":"Line {{i}} {{new string('x', width)}}","Value":"{{new string('y', width)}}"}""")) + "]";
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        var summary = $$"""{"Model":"AFTKRT","Output":{"Name":"DENON-AVR","Kind":"HDMI"},"Plays":{{Lines(40, 50)}},"Seen":{{Lines(40, 50)}}}""";
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json(summary));
        var cut = Assert.Single(ReceiverSharing.Shared(hub.All()));
        Assert.True(cut.InLink);
        Assert.True(cut.ShareUrl.Length <= ReceiverSharing.MaxLinkLength);
        Assert.True(cut.Record.Plays.Count < 40, "the long lists are cut to their first lines");
        Assert.Equal("DENON-AVR", cut.Record.Receiver);

        // Even four lines each too long for a link (accented text escapes long): copied and pasted into the form.
        var wide = Enumerable.Repeat(new SharedLine(new string('é', 120), new string('é', 120)), 4).ToList();
        var offer = ReceiverSharing.Offer(cut.Record with { Plays = wide, Measured = wide, Checked = wide });
        Assert.False(offer.InLink);
        Assert.Equal(string.Empty, offer.ShareUrl);
        Assert.DoesNotContain("record=", offer.FormUrl, StringComparison.Ordinal);
        Assert.Equal("DENON-AVR", JsonSerializer.Deserialize<SharedReceiverRecord>(offer.RecordText)!.Receiver);
    }

    [Fact]
    public void RecordsStayWithinWhatTheRepositoryAccepts()
    {
        var long_ = new string('x', 500);
        var lines = string.Join(',', Enumerable.Range(0, 60).Select(i => $$"""{"Label":"L{{i}}","Value":"{{long_}}"}"""));
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json($$"""{"Model":"AFTKRT","Output":{"Name":"DENON-AVR","Claims":["dts","not-a-format"],"MaxChannels":99},"Plays":[{{lines}}]}"""));
        var r = Assert.Single(ReceiverSharing.Records(hub.All()));
        Assert.Equal(ReceiverSharing.MaxLines, r.Plays.Count);
        Assert.All(r.Plays, l => Assert.True(l.Value.Length <= ReceiverSharing.MaxText));
        Assert.Equal(new[] { "dts" }, r.Claims);
        Assert.Null(r.MaxChannels);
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

    [Fact]
    public void RecordsCarryThePlaybackTestsToneMappingOnlyForHdr10AndHlg()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json("""{"Model":"AFTKRT","Output":{"Name":"DENON-AVR"},"Picture":{"ToneMaps":{"HDR10":true,"HLG":false,"DOVI":true,"Name":"x"}}}"""));
        var r = Assert.Single(ReceiverSharing.Records(hub.All()));
        Assert.Equal(new Dictionary<string, bool> { ["HDR10"] = true, ["HLG"] = false }, r.ToneMaps);
    }

    [Fact]
    public void RecordsCarryTheReceiversFirmwareOnlyAsAPlainVersion()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json("""{"Model":"AFTKRT","Output":{"Name":"DENON-AVR","Firmware":"0013-7642-2030"}}"""));
        hub.Report(Guid.NewGuid(), "ann", "tv-2", "TV", Json("""{"Model":"AFTKRT","Output":{"Name":"DENON-AVR","Firmware":"joe's receiver at 192.168.1.4"}}"""));
        var records = ReceiverSharing.Records(hub.All());
        Assert.Contains(records, r => r.Firmware == "0013-7642-2030");
        Assert.Contains(records, r => r.Firmware == string.Empty);
    }

    private sealed class FakeGitHub : HttpMessageHandler
    {
        public Dictionary<string, string> Files { get; } = new();

        public List<string> Fetched { get; } = new();

        public bool Down { get; set; }

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var url = request.RequestUri!.ToString();
            Fetched.Add(url);
            Assert.Null(request.Headers.Authorization);
            return Task.FromResult(Down || !Files.TryGetValue(url, out var body)
                ? new HttpResponseMessage(System.Net.HttpStatusCode.ServiceUnavailable)
                : new HttpResponseMessage(System.Net.HttpStatusCode.OK) { Content = new StringContent(body) });
        }
    }

    private const string CommunitySummary = """
        {"Receivers":[{"Receiver":"DENON-AVR","Records":5,"Claims":{"dts":5,"dtshd":4},"DecodedHere":{"dts":3},"DtsCoreOnly":1,
          "Models":[{"Model":"AVR-S540BT","Records":3,"DecodedHere":{"dts":3},"DtsCoreOnly":0,"Devices":[{"Device":"AFTKRT","Records":2,"DecodedHere":{"dts":2},"DtsCoreOnly":0}]}],
          "Devices":[{"Device":"AFTKRT","Records":3,"DecodedHere":{"dts":2},"DtsCoreOnly":0}]}],
         "Boxes":[{"Device":"AFTKRT","Records":4,"ServerConverts":{"vc1":1},"EightBitOnly":{"hevc":3},"HeightLimited":{},"ToneMapTried":{"HDR10":3},"ToneMapped":{"HDR10":3},
           "Tvs":[{"Tv":"OLED C3","Records":2,"ServerConverts":{},"EightBitOnly":{"hevc":2},"HeightLimited":{}}]}],
         "Delays":[
           {"Key":"DENON-AVR|AVRS540BT|OLEDC3|AFTKRT","Receiver":"DENON-AVR","Model":"AVR-S540BT","Tv":"OLED C3","Device":"AFTKRT","Records":2,"Sound":{"pcm2":-40},"Picture":{"2160":-30}},
           {"Key":"DENON-AVR||OLEDC3|","Receiver":"DENON-AVR","Model":"","Tv":"OLED C3","Device":"","Records":5,"Sound":{"pcm2":-50},"Picture":{},"ReportedRecords":3,"ReportedVideoMs":90,"ReportedAudioMs":20}]}
        """;

    private const string CommunityModels = """
        {"Brands":[{"Brand":"Sony","Hdmi":["SONY"],"Models":["STR-DH590"]},{"Brand":"Denon","Hdmi":["DENON"],"Models":["AVR-S540BT","AVR-X3800H"]}],
         "Tvs":[{"Brand":"LG","Hdmi":["LG"],"Models":["OLED C3"]},{"Brand":"Sony","Hdmi":["SONY"],"Models":["A80L"]}]}
        """;

    [Fact]
    public async Task SharedDelaysPreferTheSameReceiverFirmware()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000_000));
        var github = new FakeGitHub();
        github.Files[ReceiverCommunity.SummaryUrl] = """
            {"Receivers":[],"Delays":[
              {"Key":"DENON-AVR|AVRX3800H|OLEDC3|AFTKRT","Receiver":"DENON-AVR","Model":"AVR-X3800H","Tv":"OLED C3","Device":"AFTKRT","Records":3,"Sound":{"ac3":60},"Picture":{}},
              {"Key":"DENON-AVR|AVRX3800H|OLEDC3|AFTKRT|1.31","Receiver":"DENON-AVR","Model":"AVR-X3800H","Tv":"OLED C3","Device":"AFTKRT","Firmware":"1.31","Records":1,"Sound":{"ac3":40},"Picture":{}}
            ]}
            """;
        github.Files[ReceiverCommunity.ModelsUrl] = CommunityModels;
        using var db = new Nitrate.Companion.Storage.CompanionDb(":memory:");
        var community = new ReceiverCommunity(new HttpClient(github), time, db);

        // Measured on the same firmware first.
        var same = await community.Delays("DENON-AVR", "AVR-X3800H", "OLED C3", "AFTKRT", "1.31");
        Assert.Equal(40, same!.Sound["ac3"]);
        Assert.Equal("1.31", same.Firmware);
        // Another firmware, or none said: every firmware together.
        Assert.Equal(60, (await community.Delays("DENON-AVR", "AVR-X3800H", "OLED C3", "AFTKRT", "1.40"))!.Sound["ac3"]);
        Assert.Equal(60, (await community.Delays("DENON-AVR", "AVR-X3800H", "OLED C3", "AFTKRT"))!.Sound["ac3"]);
        // A firmware with anything but a plain version in it is left out.
        Assert.Equal(string.Empty, ReceiverSharing.FirmwareOf("<script>"));
        Assert.Equal("0013-7642", ReceiverSharing.FirmwareOf(" 0013-7642 "));
    }

    [Fact]
    public async Task SharedDelaysPreferTheSameWiring()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000_000));
        var github = new FakeGitHub();
        github.Files[ReceiverCommunity.SummaryUrl] = """
            {"Receivers":[],"Delays":[
              {"Key":"DENON-AVR|AVRX3800H|OLEDC3|AFTKRT","Receiver":"DENON-AVR","Model":"AVR-X3800H","Tv":"OLED C3","Device":"AFTKRT","Records":3,"Sound":{"ac3":60},"Picture":{}},
              {"Key":"DENON-AVR|AVRX3800H|OLEDC3|AFTKRT|W:tv-receiver","Receiver":"DENON-AVR","Model":"AVR-X3800H","Tv":"OLED C3","Device":"AFTKRT","Wiring":"tv-receiver","Records":1,"Sound":{"ac3":110},"Picture":{}}
            ]}
            """;
        github.Files[ReceiverCommunity.ModelsUrl] = CommunityModels;
        using var db = new Nitrate.Companion.Storage.CompanionDb(":memory:");
        var community = new ReceiverCommunity(new HttpClient(github), time, db);

        // Sound back through the TV's ARC: those setups first.
        Assert.Equal(110, (await community.Delays("DENON-AVR", "AVR-X3800H", "OLED C3", "AFTKRT", string.Empty, "tv-receiver"))!.Sound["ac3"]);
        // Wired another way, or not said: every wiring together.
        Assert.Equal(60, (await community.Delays("DENON-AVR", "AVR-X3800H", "OLED C3", "AFTKRT", string.Empty, "receiver-tv"))!.Sound["ac3"]);
        Assert.Equal(60, (await community.Delays("DENON-AVR", "AVR-X3800H", "OLED C3", "AFTKRT"))!.Sound["ac3"]);
    }

    [Fact]
    public async Task ATvsHdrFromDevicesIsWhatMostSetupsFound()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000_000));
        var github = new FakeGitHub();
        github.Files[ReceiverCommunity.SummaryUrl] = """
            {"Receivers":[],"Tvs":[
              {"Key":"55LF621U19","Tv":"55LF621U19","Hdr":"none","Records":3,"Results":{"none":2,"HDR10,HLG":1}},
              {"Key":"BAD","Tv":"Bad","Hdr":"HDR11","Records":1,"Results":{"HDR11":1}}
            ]}
            """;
        github.Files[ReceiverCommunity.ModelsUrl] = CommunityModels;
        using var db = new Nitrate.Companion.Storage.CompanionDb(":memory:");
        var community = new ReceiverCommunity(new HttpClient(github), time, db);

        // However it's typed.
        var tv = await community.Tv("55lf621u19");
        Assert.NotNull(tv);
        Assert.Equal("none", tv!.Hdr);
        Assert.Equal(3, tv.Records);
        Assert.Equal(2, tv.Agreeing);
        // A value a record may not hold isn't passed on; a TV nobody tested is null.
        Assert.Null(await community.Tv("Bad"));
        Assert.Null(await community.Tv("OLED C3"));
        Assert.Equal("HDR10,HLG", ReceiverSharing.TvHdrOf("HLG, HDR10"));
        Assert.Equal(string.Empty, ReceiverSharing.TvHdrOf("SDR"));
    }

    [Fact]
    public async Task TheSharedSummaryIsFetchedOnceADayAndKept()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000_000));
        var github = new FakeGitHub();
        github.Files[ReceiverCommunity.SummaryUrl] = CommunitySummary;
        github.Files[ReceiverCommunity.ModelsUrl] = CommunityModels;
        using var db = new Nitrate.Companion.Storage.CompanionDb(":memory:");
        var community = new ReceiverCommunity(new HttpClient(github), time, db);

        var denon = await community.Find(" denon-avr ");
        Assert.NotNull(denon);
        Assert.Equal(5, denon!.Records);
        Assert.Equal(3, denon.DecodedHere["dts"]);
        var model = Assert.Single(denon.Models);
        Assert.Equal("AVR-S540BT", model.Name);
        Assert.Equal(2, Assert.Single(model.Devices).Records);
        Assert.Equal("AFTKRT", Assert.Single(denon.Devices).Name);
        Assert.Null(await community.Find("SONY TV"));
        var box = await community.Box("aftkrt");
        Assert.Equal(3, box!.EightBitOnly["hevc"]);
        Assert.Equal("OLED C3", Assert.Single(box.Tvs).Tv);
        // HDR to SDR on the box's own decoder: tried and done, per kind.
        Assert.Equal(3, box.ToneMapTried!["HDR10"]);
        Assert.Equal(3, box.ToneMapped!["HDR10"]);
        // The TVs to choose from: the brand the TV's HDMI name names first.
        Assert.Equal(new[] { "LG", "Sony" }, (await community.Models("LG TV SSCR2", tvs: true)).Select(b => b.Brand));
        Assert.Null(await community.Box("SHIELD"));
        // Audio sync: the narrowest setup the database has, however the models are typed.
        var exact = await community.Delays("denon-avr", "avr s540bt", "oled-c3", "aftkrt");
        Assert.Equal(2, exact!.Records);
        Assert.Equal(-30, exact.Picture["2160"]);
        var wider = await community.Delays("DENON-AVR", "AVR-X3800H", "OLED C3", "SHIELD");
        Assert.Equal(5, wider!.Records);
        Assert.Equal(string.Empty, wider.Model);
        Assert.Equal(3, wider.ReportedRecords);
        Assert.Equal(90, wider.ReportedVideoMs);
        // Without the TV's model there's no starting point: the TV decides most of the delay.
        Assert.Null(await community.Delays("DENON-AVR", "AVR-S540BT", string.Empty, "AFTKRT"));
        Assert.Null(await community.Delays("DENON-AVR", "AVR-S540BT", "A80L", "AFTKRT"));
        Assert.Single(github.Fetched, ReceiverCommunity.SummaryUrl);

        // The models: the brands the HDMI name names first.
        var brands = await community.Models("DENON-AVR");
        Assert.Equal(new[] { "Denon", "Sony" }, brands.Select(b => b.Brand));
        Assert.True(brands[0].Matches);
        Assert.False(brands[1].Matches);

        // GitHub away a day later: the copies kept stand, and a restart reads them from the database.
        time.Advance(TimeSpan.FromDays(1));
        github.Down = true;
        Assert.NotNull(await community.Find("DENON-AVR"));
        Assert.Equal(2, github.Fetched.Count(u => u == ReceiverCommunity.SummaryUrl));
        var restarted = new ReceiverCommunity(new HttpClient(github), time, db);
        Assert.Equal(1, (await restarted.Find("DENON-AVR"))!.DtsCoreOnly);
        Assert.Equal(2, (await restarted.Models("")).Count);
        Assert.Null(ReceiverCommunity.Parse("not json"));
    }

    [Fact]
    public void ATvBoxStraightIntoATvSharesWithoutAReceiver()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json("""{"Model":"AFTKRT","Picture":{"Tv":"OLED C3","Hdr":["HDR10"]}}"""));
        hub.Report(Guid.NewGuid(), "joe", "tv-2", "TV", Json("""{"Output":{"Name":""}}"""));
        var shared = Assert.Single(ReceiverSharing.Shared(hub.All()));
        Assert.Equal("", shared.Record.Receiver);
        Assert.Equal("OLED C3", shared.Record.Tv);
        Assert.Equal("[Receiver] OLED C3 · AFTKRT", System.Web.HttpUtility.ParseQueryString(new Uri(shared.ShareUrl).Query)["title"]);
    }

    [Fact]
    public void TheModelChosenGoesInTheRecordAndTitle()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json("""{"Model":"AFTKRT","Output":{"Name":"DENON-AVR","Model":"AVR-S540BT"}}"""));
        var shared = Assert.Single(ReceiverSharing.Shared(hub.All()));
        Assert.Equal("AVR-S540BT", shared.Record.Model);
        Assert.Equal("[Receiver] AVR-S540BT · AFTKRT", System.Web.HttpUtility.ParseQueryString(new Uri(shared.ShareUrl).Query)["title"]);
    }

    [Fact]
    public void PictureFactsGoInTheRecordWithinTheLimits()
    {
        var hub = new DeviceHub(new MemoryStorage(), new FakeTimeProvider());
        hub.Report(Guid.NewGuid(), "joe", "tv-1", "TV", Json("""
            {"Model":"AFTKRT","Output":{"Name":"DENON-AVR"},
             "Picture":{"Hdr":["DOVI","HDR10","no spaces allowed"],"DolbyVision":[5,8,99],"Rates":["23.976","60","fast"],"FrameRateMatch":"Always",
               "Choices":{"ServerConverts":["vc1"],"EightBitOnly":["hevc"],"HeightLimits":{"hevc":1080,"av1":99999}}}}
            """));
        var r = Assert.Single(ReceiverSharing.Records(hub.All()));
        Assert.Equal(new[] { "DOVI", "HDR10" }, r.DisplayHdr);
        Assert.Equal(new[] { 5, 8 }, r.DolbyVision);
        Assert.Equal(new[] { "23.976", "60" }, r.Rates);
        Assert.Equal("Always", r.FrameRateMatch);
        Assert.Equal(new[] { "vc1" }, r.ServerConverts);
        Assert.Equal(new[] { "hevc" }, r.EightBitOnly);
        Assert.Equal(1080, Assert.Single(r.HeightLimits).Value);
    }
}
