using System.Text.Json;

namespace Nitrate.Companion.Devices;

/// <summary>A label and its value, as the apps' summaries carry them.</summary>
/// <param name="Label">What it is.</param>
/// <param name="Value">What it says.</param>
public record SharedLine(string Label, string Value);

/// <summary>
/// One receiver's technical data as it would go to Nitrate's shared receiver database: the receiver
/// and what it claims over HDMI, the playing device's model and Nitrate's version, how sound is sent
/// to it, how real plays went, what the phone measured and what the TV and receiver check saw.
/// Never a person, a device's own name or id, a title, or the server. The fields are the ones
/// tools/receivers.py accepts (names, sizes): keep them in step.
/// </summary>
/// <param name="Receiver">The HDMI device's own name ("DENON-AVR").</param>
/// <param name="Model">Its model as the person chose or typed it ("AVR-S540BT"), empty when not said.</param>
/// <param name="Tv">The TV's model as the person chose or typed it ("OLED C3"), empty when not said.</param>
/// <param name="Connection">"HDMI", "HDMI eARC"….</param>
/// <param name="MaxChannels">The most PCM channels it takes.</param>
/// <param name="Claims">Formats it says it takes untouched.</param>
/// <param name="Device">The playing device's model ("AFTKRT").</param>
/// <param name="App">Nitrate and its version.</param>
/// <param name="DecodedHere">Codecs decoded on the device rather than sent untouched.</param>
/// <param name="DtsCoreOnly">DTS-HD sent as its DTS core.</param>
/// <param name="Plays">How real plays went, per way out.</param>
/// <param name="Measured">The phone's audio sync check, per output.</param>
/// <param name="Checked">The TV and receiver check's answers (the plugin's clips, by their own titles).</param>
/// <param name="DisplayHdr">HDR formats Android reports for the display.</param>
/// <param name="DolbyVision">Its Dolby Vision decoder profiles.</param>
/// <param name="Rates">The display's refresh rates ("23.976"…).</param>
/// <param name="FrameRateMatch">Match frame rate's choice.</param>
/// <param name="ServerConverts">Picture formats set to Server converts.</param>
/// <param name="EightBitOnly">Codecs converted when 10-bit.</param>
/// <param name="HeightLimits">Codecs converted above a height.</param>
/// <param name="Delays">The phone's measured audio sync on this output, as numbers (never a shared starting point).</param>
/// <param name="Reported">What the HDMI device says of itself in its EDID, where the box could read it (never its serial number or place on the chain).</param>
/// <param name="Firmware">The receiver's firmware version as it reports it over the home network ("1234-5678-9012"), empty when it doesn't say.</param>
/// <param name="Wiring">How the TV box was wired: "tv" (straight into the TV), "tv-receiver" (into the TV, sound back to the receiver over ARC or eARC), "receiver-tv" (through the receiver), empty when not known.</param>
/// <param name="ToneMaps">The playback test's finding on the playing device: "HDR10"/"HLG" → whether its decoder turned HDR into SDR when asked.</param>
/// <param name="TvHdr">What HDR the TV takes from devices, from the box plugged straight into it: "none", HDR kinds joined by commas ("HDR10,HLG"), empty when not known.</param>
public record SharedReceiverRecord(
    string Receiver,
    string Model,
    string Tv,
    string Connection,
    int? MaxChannels,
    IReadOnlyList<string> Claims,
    string Device,
    string App,
    IReadOnlyList<string> DecodedHere,
    bool DtsCoreOnly,
    IReadOnlyList<SharedLine> Plays,
    IReadOnlyList<SharedLine> Measured,
    IReadOnlyList<SharedLine> Checked,
    IReadOnlyList<string> DisplayHdr,
    IReadOnlyList<int> DolbyVision,
    IReadOnlyList<string> Rates,
    string FrameRateMatch,
    IReadOnlyList<string> ServerConverts,
    IReadOnlyList<string> EightBitOnly,
    IReadOnlyDictionary<string, int> HeightLimits,
    SharedDelays Delays,
    SharedReported? Reported,
    string Firmware = "",
    IReadOnlyDictionary<string, bool>? ToneMaps = null,
    string Wiring = "",
    string TvHdr = "");

/// <summary>What an HDMI device's EDID says: its name, lip-sync latencies and sound formats.</summary>
/// <param name="Name">The name it gives.</param>
/// <param name="VideoLatencyMs">How long its picture takes, ms.</param>
/// <param name="AudioLatencyMs">How long its sound takes, ms.</param>
/// <param name="Formats">The sound formats it lists.</param>
/// <param name="PcmChannels">The most PCM channels it takes.</param>
/// <param name="DtsX">Its DTS-HD entry says DTS:X.</param>
/// <param name="TruehdAtmos">Its MAT entry says TrueHD with Atmos.</param>
public record SharedReported(string Name, int? VideoLatencyMs, int? AudioLatencyMs, IReadOnlyList<string> Formats, int? PcmChannels, bool DtsX, bool TruehdAtmos);

/// <summary>Audio sync the phone measured: per way the sound goes out and per picture, in ms.</summary>
/// <param name="Sound">"pcm2", "dts"… to ms.</param>
/// <param name="Picture">"60", "2160", "hdr10"… to ms.</param>
public record SharedDelays(IReadOnlyDictionary<string, int> Sound, IReadOnlyDictionary<string, int> Picture);

/// <summary>A record and the link that opens it as a GitHub issue to check and submit.</summary>
/// <param name="Record">Exactly what would be shared.</param>
/// <param name="ShareUrl">GitHub's "new issue" page with the "Receiver data" form filled in, or empty when the record is too long for a link.</param>
/// <param name="InLink">Whether the link carries the record (else: copy <see cref="RecordText"/> and paste it into the form <see cref="FormUrl"/> opens).</param>
/// <param name="RecordText">The record as the form's Record field takes it (compact JSON).</param>
/// <param name="FormUrl">The form with its title filled in and the Record field empty.</param>
public record SharedReceiver(SharedReceiverRecord Record, string ShareUrl, bool InLink, string RecordText, string FormUrl);

/// <summary>
/// Nitrate's shared receiver database lives in Nitrate's own GitHub repository, with no service
/// and nothing sent from the server: each receiver's record (built from the household devices'
/// summaries, with everything about people, devices' names and titles left out) is shown to the
/// admin with a link that opens it as a GitHub issue ("Receiver data" form); they check it and
/// submit it themselves, and the repository's workflow checks it again and adds it.
/// </summary>
public static class ReceiverSharing
{
    /// <summary>Nitrate's repository, where the database and its issue form live.</summary>
    public const string Repository = "https://github.com/trumblejoe/nitrate";

    /// <summary>The issue form's file (.github/ISSUE_TEMPLATE).</summary>
    public const string Form = "receiver-data.yml";

    /// <summary>The longest text and the most lines a record field may hold (tools/receivers.py's limits).</summary>
    public const int MaxText = 120;

    /// <summary>The longest model name.</summary>
    public const int MaxModel = 60;

    /// <summary>The most lines in each list.</summary>
    public const int MaxLines = 40;

    private static readonly HashSet<string> Formats = new(StringComparer.Ordinal) { "ac3", "eac3", "eac3joc", "dts", "dtshd", "dtsuhd", "truehd", "mat" };

    private static readonly JsonSerializerOptions Compact = new() { WriteIndented = false };

    /// <summary>
    /// The longest link offered: GitHub refuses very long addresses (the limit isn't documented;
    /// around 8,000 characters), so a record longer than this is copied and pasted instead.
    /// </summary>
    public const int MaxLinkLength = 7000;

    /// <summary>
    /// Each record with its link, one per device summary that names an HDMI device: the whole record
    /// in the link when it fits, else with its long lists cut to their first lines, else a form to
    /// paste it into.
    /// </summary>
    public static IReadOnlyList<SharedReceiver> Shared(IEnumerable<DeviceReport> reports) =>
        Records(reports).Select(Offer).ToList();

    /// <summary>The link for <paramref name="record"/> as <see cref="Shared"/> offers it.</summary>
    public static SharedReceiver Offer(SharedReceiverRecord record)
    {
        var full = ShareUrl(record);
        if (full.Length <= MaxLinkLength)
        {
            return new SharedReceiver(record, full, true, JsonSerializer.Serialize(record, Compact), FormUrl(record));
        }

        // Plays, measurements and check answers cut to their first lines: the rest of the record stands.
        foreach (var keep in new[] { 15, 8, 4 })
        {
            var shorter = record with { Plays = record.Plays.Take(keep).ToList(), Measured = record.Measured.Take(keep).ToList(), Checked = record.Checked.Take(keep).ToList() };
            var url = ShareUrl(shorter);
            if (url.Length <= MaxLinkLength)
            {
                return new SharedReceiver(shorter, url, true, JsonSerializer.Serialize(shorter, Compact), FormUrl(shorter));
            }
        }

        return new SharedReceiver(record, string.Empty, false, JsonSerializer.Serialize(record, Compact), FormUrl(record));
    }

    /// <summary>The "Receiver data" form with its title filled in and the Record field left to paste into.</summary>
    public static string FormUrl(SharedReceiverRecord record) => $"{Repository}/issues/new?template={Form}&title={Uri.EscapeDataString(Title(record))}";

    private static string Title(SharedReceiverRecord record)
    {
        var named = new[] { record.Model, record.Receiver, record.Tv }.FirstOrDefault(n => n.Length > 0) ?? "No receiver";
        return "[Receiver] " + named + (record.Device.Length > 0 ? " · " + record.Device : string.Empty);
    }

    /// <summary>
    /// GitHub's "new issue" page with the form filled in: the title names the receiver and the
    /// device's model, the Record field holds the record as compact JSON.
    /// </summary>
    public static string ShareUrl(SharedReceiverRecord record)
    {
        var json = JsonSerializer.Serialize(record, Compact);
        return $"{FormUrl(record)}&record={Uri.EscapeDataString(json)}";
    }

    /// <summary>One record per device summary that names an HDMI device, with nothing about people, names or titles.</summary>
    public static IReadOnlyList<SharedReceiverRecord> Records(IEnumerable<DeviceReport> reports) =>
        reports.Select(r => Record(r.Summary)).OfType<SharedReceiverRecord>().ToList();

    private static SharedReceiverRecord? Record(JsonElement s)
    {
        // A receiver (its HDMI name), or with none (a TV box straight into a TV, or the TV's own
        // speakers) the TV box and what it knows of the picture.
        var picture = s.TryGetProperty("Picture", out var pi) && pi.ValueKind == JsonValueKind.Object ? pi : default;
        var receiver = DeviceHub.ReceiverOf(s) ?? string.Empty;
        var tv = Fit(Text(picture, "Tv"));
        if (receiver.Length == 0 && (picture.ValueKind != JsonValueKind.Object || Text(s, "Model").Length == 0))
        {
            return null;
        }

        var output = s.TryGetProperty("Output", out var o) && o.ValueKind == JsonValueKind.Object ? o : default;
        var sound = s.TryGetProperty("Sound", out var so) && so.ValueKind == JsonValueKind.Object ? so : default;
        var choices = picture.ValueKind == JsonValueKind.Object && picture.TryGetProperty("Choices", out var ch) && ch.ValueKind == JsonValueKind.Object ? ch : default;
        var channels = output.ValueKind == JsonValueKind.Object && output.TryGetProperty("MaxChannels", out var m) && m.ValueKind == JsonValueKind.Number && m.TryGetInt32(out var c) && c is >= 1 and <= 32 ? c : (int?)null;
        var model = Fit(Text(output, "Model"));
        return new SharedReceiverRecord(
            Fit(receiver),
            model.Length <= MaxModel ? model : model[..MaxModel],
            tv.Length <= MaxModel ? tv : tv[..MaxModel],
            Fit(Text(output, "Kind")),
            channels,
            output.ValueKind == JsonValueKind.Object ? FormatsOf(output, "Claims") : [],
            Fit(Text(s, "Model")),
            Fit(Text(s, "App")),
            sound.ValueKind == JsonValueKind.Object ? FormatsOf(sound, "DecodeHere") : [],
            sound.ValueKind == JsonValueKind.Object && sound.TryGetProperty("DtsCoreOnly", out var core) && core.ValueKind == JsonValueKind.True,
            Lines(s, "Plays"),
            Lines(s, "Measured"),
            Lines(s, "Seen"),
            Tokens(picture, "Hdr"),
            picture.ValueKind == JsonValueKind.Object && picture.TryGetProperty("DolbyVision", out var dv) && dv.ValueKind == JsonValueKind.Array
                ? dv.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.Number && x.TryGetInt32(out var p) && p is >= 0 and <= 20).Select(x => x.GetInt32()).Distinct().Take(MaxTokens).ToList()
                : [],
            Tokens(picture, "Rates").Where(r => RateName.IsMatch(r)).ToList(),
            Fit(Text(picture, "FrameRateMatch")),
            Tokens(choices, "ServerConverts"),
            Tokens(choices, "EightBitOnly"),
            choices.ValueKind == JsonValueKind.Object && choices.TryGetProperty("HeightLimits", out var hl) && hl.ValueKind == JsonValueKind.Object
                ? hl.EnumerateObject().Where(p => TokenName.IsMatch(p.Name) && p.Value.ValueKind == JsonValueKind.Number && p.Value.TryGetInt32(out var h) && h is >= 1 and <= 4320).Take(MaxTokens).ToDictionary(p => p.Name, p => p.Value.GetInt32(), StringComparer.Ordinal)
                : new Dictionary<string, int>(),
            DelaysOf(s),
            ReportedOf(output),
            FirmwareOf(Text(output, "Firmware")),
            ToneMapsOf(picture),
            WiringOf(Text(output, "Wiring")),
            TvHdrOf(Text(picture, "TvHdr")));
    }

    /// <summary>The HDR kinds a record may say a TV takes from devices (tools/receivers.py's TV_HDR).</summary>
    public static readonly IReadOnlySet<string> TvHdrKinds = new HashSet<string>(StringComparer.Ordinal) { "HDR10", "HLG", "DOVI", "HDR10Plus" };

    /// <summary>"none", or known HDR kinds sorted and joined by commas; empty for anything else.</summary>
    public static string TvHdrOf(string value)
    {
        var v = value.Trim();
        if (v == "none")
        {
            return v;
        }

        var kinds = v.Split(',', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
        return kinds.Length > 0 && kinds.All(TvHdrKinds.Contains) ? string.Join(',', kinds.Distinct().OrderBy(k => k, StringComparer.Ordinal)) : string.Empty;
    }

    /// <summary>The wirings a record may name (tools/receivers.py's WIRINGS).</summary>
    public static readonly IReadOnlySet<string> Wirings = new HashSet<string>(StringComparer.Ordinal) { "tv", "tv-receiver", "receiver-tv" };

    /// <summary>[wiring] when it's one a record may name, else empty.</summary>
    public static string WiringOf(string wiring) => Wirings.Contains(wiring.Trim()) ? wiring.Trim() : string.Empty;

    /// <summary>The playback test's HDR to SDR finding, HDR10 and HLG only, from the summary's picture facts.</summary>
    public static IReadOnlyDictionary<string, bool> ToneMapsOf(JsonElement picture)
    {
        var found = new Dictionary<string, bool>(StringComparer.Ordinal);
        if (picture.ValueKind != JsonValueKind.Object || !picture.TryGetProperty("ToneMaps", out var t) || t.ValueKind != JsonValueKind.Object)
        {
            return found;
        }

        foreach (var p in t.EnumerateObject())
        {
            if ((p.Name == "HDR10" || p.Name == "HLG") && (p.Value.ValueKind == JsonValueKind.True || p.Value.ValueKind == JsonValueKind.False))
            {
                found[p.Name] = p.Value.ValueKind == JsonValueKind.True;
            }
        }

        return found;
    }

    /// <summary>The longest firmware version kept.</summary>
    public const int MaxFirmware = 40;

    private static readonly System.Text.RegularExpressions.Regex FirmwareText = new("^[A-Za-z0-9 ._:/-]{1,40}$");

    /// <summary>A firmware version as kept: short, plain characters only; anything else is left out.</summary>
    public static string FirmwareOf(string text)
    {
        var t = text.Trim();
        return FirmwareText.IsMatch(t) ? t : string.Empty;
    }

    /// <summary>The longest lip-sync latency an EDID can give (HDMI: 251 means 500 ms).</summary>
    public const int MaxLatencyMs = 500;

    private static SharedReported? ReportedOf(JsonElement output)
    {
        if (output.ValueKind != JsonValueKind.Object || !output.TryGetProperty("Reported", out var r) || r.ValueKind != JsonValueKind.Object)
        {
            return null;
        }

        int? Ms(string name) => r.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number && v.TryGetInt32(out var ms) && ms is >= 0 and <= MaxLatencyMs ? ms : null;
        var name = Fit(Text(r, "Name"));
        var channels = r.TryGetProperty("PcmChannels", out var c) && c.ValueKind == JsonValueKind.Number && c.TryGetInt32(out var n) && n is >= 1 and <= 32 ? n : (int?)null;
        return new SharedReported(
            name.Length <= MaxModel ? name : name[..MaxModel],
            Ms("VideoLatencyMs"),
            Ms("AudioLatencyMs"),
            FormatsOf(r, "Formats"),
            channels,
            r.TryGetProperty("DtsX", out var x) && x.ValueKind == JsonValueKind.True,
            r.TryGetProperty("TruehdAtmos", out var t) && t.ValueKind == JsonValueKind.True);
    }

    /// <summary>The longest audio sync a record may hold (tools/receivers.py's limit, the apps' too).</summary>
    public const int MaxDelayMs = 2000;

    private static SharedDelays DelaysOf(JsonElement s)
    {
        var d = s.TryGetProperty("Delays", out var v) && v.ValueKind == JsonValueKind.Object ? v : default;
        IReadOnlyDictionary<string, int> Part(string name) =>
            d.ValueKind == JsonValueKind.Object && d.TryGetProperty(name, out var p) && p.ValueKind == JsonValueKind.Object
                ? p.EnumerateObject()
                    .Where(e => TokenName.IsMatch(e.Name) && e.Value.ValueKind == JsonValueKind.Number && e.Value.TryGetInt32(out var ms) && ms is >= -MaxDelayMs and <= MaxDelayMs)
                    .Take(MaxTokens)
                    .ToDictionary(e => e.Name, e => e.Value.GetInt32(), StringComparer.Ordinal)
                : new Dictionary<string, int>();
        return new SharedDelays(Part("Sound"), Part("Picture"));
    }

    // Short names only (codecs, "range:DOVI", rates), as tools/receivers.py accepts them.
    private static readonly System.Text.RegularExpressions.Regex TokenName = new("^[A-Za-z0-9:+_.-]{1,30}$");
    private static readonly System.Text.RegularExpressions.Regex RateName = new(@"^\d{1,3}(\.\d{1,3})?$");

    /// <summary>The most short names in a list.</summary>
    public const int MaxTokens = 20;

    private static IReadOnlyList<string> Tokens(JsonElement e, string name) =>
        e.ValueKind == JsonValueKind.Object && e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Array
            ? v.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.String).Select(x => x.GetString()!).Where(x => TokenName.IsMatch(x)).Distinct().Take(MaxTokens).ToList()
            : [];

    // Kept within what the repository's check accepts, so a record never comes back refused.
    private static string Fit(string text)
    {
        var one = string.Join(' ', text.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));
        return one.Length <= MaxText ? one : one[..MaxText];
    }

    private static string Text(JsonElement e, string name) =>
        e.ValueKind == JsonValueKind.Object && e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() ?? string.Empty : string.Empty;

    private static IReadOnlyList<string> FormatsOf(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Array
            ? v.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.String).Select(x => x.GetString()!).Where(Formats.Contains).Distinct().Order(StringComparer.Ordinal).ToList()
            : [];

    private static IReadOnlyList<SharedLine> Lines(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Array
            ? v.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.Object).Take(MaxLines).Select(x => new SharedLine(Fit(Text(x, "Label")), Fit(Text(x, "Value")))).ToList()
            : [];
}
