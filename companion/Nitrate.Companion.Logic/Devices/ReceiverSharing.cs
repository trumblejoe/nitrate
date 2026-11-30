using System.Net.Http.Json;
using System.Text.Json;

namespace Nitrate.Companion.Devices;

/// <summary>A label and its value, as the apps' summaries carry them.</summary>
/// <param name="Label">What it is.</param>
/// <param name="Value">What it says.</param>
public record SharedLine(string Label, string Value);

/// <summary>
/// One receiver's technical data as it would go to Nitrate's shared database: the receiver and what
/// it claims over HDMI, the playing device's model and Nitrate's version, how sound is sent to it,
/// how real plays went, what the phone measured and what the TV and receiver check saw. Never a
/// person, a device's own name or id, a title, or the server.
/// </summary>
/// <param name="Receiver">The HDMI device's own name ("DENON-AVR").</param>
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
public record SharedReceiverRecord(
    string Receiver,
    string Connection,
    int? MaxChannels,
    IReadOnlyList<string> Claims,
    string Device,
    string App,
    IReadOnlyList<string> DecodedHere,
    bool DtsCoreOnly,
    IReadOnlyList<SharedLine> Plays,
    IReadOnlyList<SharedLine> Measured,
    IReadOnlyList<SharedLine> Checked);

/// <summary>What would be shared, whether the admin agreed, and whether the database is there to take it.</summary>
/// <param name="Consent">The admin ticked the box (the plugin's settings).</param>
/// <param name="Running">Nitrate's shared database is taking data (none yet: nothing is sent).</param>
/// <param name="LastSentAt">When it was last sent (Unix ms), if ever.</param>
/// <param name="Records">Exactly what would be sent.</param>
public record SharedReceivers(bool Consent, bool Running, long? LastSentAt, IReadOnlyList<SharedReceiverRecord> Records);

/// <summary>
/// Receivers' technical data for Nitrate's shared database, only with the admin's consent (off by
/// default): built from the household devices' summaries with everything about people, devices'
/// names and titles left out, shown to the admin exactly as it would be sent, and sent at most once
/// a day when the database has an address. It has none yet, so nothing leaves the server.
/// </summary>
public class ReceiverSharing
{
    /// <summary>Where the shared database takes data. Empty until it's running: nothing is sent.</summary>
    public const string DatabaseAddress = "";

    /// <summary>The least time between two sendings.</summary>
    public static readonly TimeSpan Every = TimeSpan.FromDays(1);

    /// <summary>Where the admin's consent is kept (the plugin database's pairs).</summary>
    public const string ConsentKind = "settings";

    /// <summary>The consent's key (<see cref="Api.SettingsController"/> draws it as a check box).</summary>
    public const string ConsentKey = "Receivers.Share";

    private readonly string _address;
    private readonly HttpClient _http;
    private readonly TimeProvider _time;
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private bool _consent;
    private readonly object _lock = new();
    private long? _lastSentAt;
    private bool _sending;

    /// <summary>Initializes a new instance of the <see cref="ReceiverSharing"/> class.</summary>
    public ReceiverSharing(string address, HttpClient http, TimeProvider time, Nitrate.Companion.Storage.CompanionDb? db = null)
    {
        _address = address;
        _http = http;
        _time = time;
        _db = db;
    }

    /// <summary>Gets a value indicating whether the admin agreed to share (off until they tick it).</summary>
    public bool Consent => _db is null ? _consent : _db.Pair(ConsentKind, ConsentKey) == "true";

    /// <summary>Keeps the admin's answer.</summary>
    public void SetConsent(bool consent)
    {
        _consent = consent;
        _db?.PutPair(ConsentKind, ConsentKey, consent ? "true" : "false");
    }

    /// <summary>Gets a value indicating whether the shared database has an address to send to.</summary>
    public bool Running => _address.Length > 0;

    /// <summary>What would be shared from <paramref name="reports"/>.</summary>
    public SharedReceivers Preview(IEnumerable<DeviceReport> reports) => new(Consent, Running, _lastSentAt, Records(reports));

    /// <summary>
    /// Sends the records when the admin agreed, the database has an address, there's something to
    /// send and a day has passed since the last time. Answers whether it sent.
    /// </summary>
    public async Task<bool> SendIfDue(IEnumerable<DeviceReport> reports, CancellationToken cancel = default)
    {
        if (!Consent || !Running)
        {
            return false;
        }

        var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
        lock (_lock)
        {
            if (_sending || (_lastSentAt is { } last && now - last < (long)Every.TotalMilliseconds))
            {
                return false;
            }

            _sending = true;
        }

        try
        {
            var records = Records(reports);
            if (records.Count == 0)
            {
                return false;
            }

            using var response = await _http.PostAsJsonAsync(_address, records, cancel).ConfigureAwait(false);
            if (!response.IsSuccessStatusCode)
            {
                return false;
            }

            _lastSentAt = now;
            return true;
        }
        catch (HttpRequestException)
        {
            return false;
        }
        finally
        {
            lock (_lock)
            {
                _sending = false;
            }
        }
    }

    /// <summary>One record per device summary that names an HDMI device, with nothing about people, names or titles.</summary>
    public static IReadOnlyList<SharedReceiverRecord> Records(IEnumerable<DeviceReport> reports) =>
        reports.Select(r => Record(r.Summary)).OfType<SharedReceiverRecord>().ToList();

    private static SharedReceiverRecord? Record(JsonElement s)
    {
        if (DeviceHub.ReceiverOf(s) is not { } receiver || !s.TryGetProperty("Output", out var output))
        {
            return null;
        }

        var sound = s.TryGetProperty("Sound", out var so) && so.ValueKind == JsonValueKind.Object ? so : default;
        return new SharedReceiverRecord(
            receiver,
            Text(output, "Kind"),
            output.TryGetProperty("MaxChannels", out var m) && m.ValueKind == JsonValueKind.Number ? m.GetInt32() : null,
            Strings(output, "Claims"),
            Text(s, "Model"),
            Text(s, "App"),
            sound.ValueKind == JsonValueKind.Object ? Strings(sound, "DecodeHere") : [],
            sound.ValueKind == JsonValueKind.Object && sound.TryGetProperty("DtsCoreOnly", out var c) && c.ValueKind == JsonValueKind.True,
            Lines(s, "Plays"),
            Lines(s, "Measured"),
            Lines(s, "Seen"));
    }

    private static string Text(JsonElement e, string name) =>
        e.ValueKind == JsonValueKind.Object && e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() ?? string.Empty : string.Empty;

    private static IReadOnlyList<string> Strings(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Array
            ? v.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.String).Select(x => x.GetString()!).ToList()
            : [];

    private static IReadOnlyList<SharedLine> Lines(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Array
            ? v.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.Object).Select(x => new SharedLine(Text(x, "Label"), Text(x, "Value"))).ToList()
            : [];
}
