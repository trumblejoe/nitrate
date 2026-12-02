using System.Text.Json;

namespace Nitrate.Companion.Devices;

/// <summary>What the shared records of one model, or one playing device, chose.</summary>
/// <param name="Name">The model ("AVR-S540BT") or the playing device's model ("AFTKRT").</param>
/// <param name="Records">How many records.</param>
/// <param name="DecodedHere">How many decode each codec on the device rather than sending it untouched.</param>
/// <param name="DtsCoreOnly">How many send DTS-HD as its DTS core.</param>
/// <param name="Devices">For a model: the same per playing device.</param>
public record CommunityGroup(string Name, int Records, IReadOnlyDictionary<string, int> DecodedHere, int DtsCoreOnly, IReadOnlyList<CommunityGroup> Devices);

/// <summary>What everyone who shared a receiver's record says about it (the shared database's summary.json).</summary>
/// <param name="Receiver">The HDMI device's name as shared.</param>
/// <param name="Records">How many records were shared for it.</param>
/// <param name="Claims">How many of them say it takes each format untouched.</param>
/// <param name="DecodedHere">How many decode each codec on the device rather than sending it untouched.</param>
/// <param name="DtsCoreOnly">How many send DTS-HD as its DTS core.</param>
/// <param name="Models">The same per model people named.</param>
/// <param name="Devices">The same per playing device.</param>
public record CommunityReceiver(
    string Receiver,
    int Records,
    IReadOnlyDictionary<string, int> Claims,
    IReadOnlyDictionary<string, int> DecodedHere,
    int DtsCoreOnly,
    IReadOnlyList<CommunityGroup> Models,
    IReadOnlyList<CommunityGroup> Devices);

/// <summary>What everyone who shared a record from one playing device (TV box model) has the server convert for its picture.</summary>
/// <param name="Device">The playing device's model ("AFTKRT").</param>
/// <param name="Records">How many records.</param>
/// <param name="ServerConverts">How many set each format to Server converts.</param>
/// <param name="EightBitOnly">How many convert each codec when 10-bit.</param>
/// <param name="HeightLimited">How many convert each codec above 1080p.</param>
/// <param name="Tvs">The same per TV it's plugged into.</param>
/// <param name="ToneMapTried">How many ran the playback test's HDR to SDR on this box, per kind ("HDR10", "HLG").</param>
/// <param name="ToneMapped">How many of those saw its decoder turn HDR into SDR.</param>
public record BoxCommunity(string Device, int Records, IReadOnlyDictionary<string, int> ServerConverts, IReadOnlyDictionary<string, int> EightBitOnly, IReadOnlyDictionary<string, int> HeightLimited, IReadOnlyList<BoxTv> Tvs, IReadOnlyDictionary<string, int>? ToneMapTried = null, IReadOnlyDictionary<string, int>? ToneMapped = null);

/// <summary>What everyone with one TV box and one TV has the server convert.</summary>
/// <param name="Tv">The TV's model.</param>
/// <param name="Records">How many records.</param>
/// <param name="ServerConverts">How many set each format to Server converts.</param>
/// <param name="EightBitOnly">How many convert each codec when 10-bit.</param>
/// <param name="HeightLimited">How many convert each codec above 1080p.</param>
public record BoxTv(string Tv, int Records, IReadOnlyDictionary<string, int> ServerConverts, IReadOnlyDictionary<string, int> EightBitOnly, IReadOnlyDictionary<string, int> HeightLimited);

/// <summary>Audio sync measured with one receiver and TV (and, when narrowed, one receiver model and TV box): each part's median.</summary>
/// <param name="Receiver">The receiver's HDMI name.</param>
/// <param name="Model">Its model, or empty when not narrowed to one.</param>
/// <param name="Tv">The TV's model.</param>
/// <param name="Device">The TV box's model, or empty when not narrowed to one.</param>
/// <param name="Records">How many records it's from.</param>
/// <param name="Sound">Per way the sound goes out, in ms.</param>
/// <param name="Picture">Per picture (rate, 4K, HDR), in ms.</param>
/// <param name="ReportedRecords">How many shared what the HDMI device reports of its lip-sync.</param>
/// <param name="ReportedVideoMs">Their reported picture latency's median.</param>
/// <param name="ReportedAudioMs">Their reported sound latency's median.</param>
public record CommunityDelays(
    string Receiver, string Model, string Tv, string Device, int Records, IReadOnlyDictionary<string, int> Sound, IReadOnlyDictionary<string, int> Picture,
    int ReportedRecords = 0, int? ReportedVideoMs = null, int? ReportedAudioMs = null, string Firmware = "", string Wiring = "");

/// <summary>What one TV model takes from devices, as setups tested it straight in: the answer most gave.</summary>
/// <param name="Tv">The TV's model.</param>
/// <param name="Hdr">"none", or HDR kinds joined by commas ("HDR10,HLG").</param>
/// <param name="Records">How many setups tested it.</param>
/// <param name="Agreeing">How many of them gave [Hdr].</param>
public record CommunityTv(string Tv, string Hdr, int Records, int Agreeing);

/// <summary>A brand's models to choose from, and whether the HDMI device's name says it's this brand.</summary>
/// <param name="Brand">"Denon".</param>
/// <param name="Models">Its models, from the starting list and every one people shared.</param>
/// <param name="Matches">The receiver's HDMI name names this brand (listed first).</param>
public record ModelBrand(string Brand, IReadOnlyList<string> Models, bool Matches);

/// <summary>
/// The shared receiver database read back: this server fetches its public summary and model list
/// from Nitrate's repository (the `receivers-db` branch) at most once a day each, keeps the last
/// good copies, and answers the apps. Only the server fetches them (the apps never reach GitHub for
/// them), and nothing is sent: plain downloads of public files.
/// </summary>
public class ReceiverCommunity
{
    /// <summary>Where the summary is published (tools/receivers.py build, .github/workflows/receivers.yml).</summary>
    public const string SummaryUrl = "https://raw.githubusercontent.com/trumblejoe/nitrate/receivers-db/summary.json";

    /// <summary>Where the list of models is published.</summary>
    public const string ModelsUrl = "https://raw.githubusercontent.com/trumblejoe/nitrate/receivers-db/models.json";

    /// <summary>How long a fetched file is used before fetching again.</summary>
    public static readonly TimeSpan Every = TimeSpan.FromDays(1);

    /// <summary>After a failed fetch, how long before trying again.</summary>
    public static readonly TimeSpan RetryAfter = TimeSpan.FromHours(1);

    /// <summary>The largest file read.</summary>
    public const int MaxBytes = 8 * 1024 * 1024;

    private readonly Published<Summary> _summary;
    private readonly Published<ModelLists> _models;

    /// <summary>Initializes a new instance of the <see cref="ReceiverCommunity"/> class.</summary>
    public ReceiverCommunity(HttpClient http, TimeProvider time, Nitrate.Companion.Storage.CompanionDb? db = null)
    {
        _summary = new(http, time, db, SummaryUrl, "summary", ParseSummary);
        _models = new(http, time, db, ModelsUrl, "models", ParseModels);
    }

    /// <summary>What the shared database says about <paramref name="receiver"/>, or null when nobody shared one (or it can't be read).</summary>
    public async Task<CommunityReceiver?> Find(string receiver, CancellationToken cancel = default)
    {
        var name = receiver.Trim();
        if (name.Length == 0)
        {
            return null;
        }

        var summary = await _summary.Get(cancel).ConfigureAwait(false);
        return summary is not null && summary.Receivers.TryGetValue(name.ToUpperInvariant(), out var found) ? found : null;
    }

    /// <summary>What the shared database says about the playing device <paramref name="model"/>'s picture choices, or null when nobody shared one.</summary>
    public async Task<BoxCommunity?> Box(string model, CancellationToken cancel = default)
    {
        var name = model.Trim();
        if (name.Length == 0)
        {
            return null;
        }

        var summary = await _summary.Get(cancel).ConfigureAwait(false);
        return summary is not null && summary.Boxes.TryGetValue(name.ToUpperInvariant(), out var found) ? found : null;
    }

    /// <summary>
    /// Audio sync measured with the same receiver (its HDMI name) and TV model, as narrow as the
    /// database has it: the receiver's model and the TV box too, then the model only, then the box
    /// only, then any. Null without the TV's model, or when nobody measured such a setup.
    /// </summary>
    public async Task<CommunityDelays?> Delays(string receiver, string model, string tv, string device, CancellationToken cancel = default) =>
        await Delays(receiver, model, tv, device, string.Empty, cancel).ConfigureAwait(false);

    /// <summary>
    /// As [Delays], measured on the same receiver [firmware] first (a firmware update can change its
    /// lip-sync), then on any.
    /// </summary>
    public async Task<CommunityDelays?> Delays(string receiver, string model, string tv, string device, string firmware, CancellationToken cancel = default) =>
        await Delays(receiver, model, tv, device, firmware, string.Empty, cancel).ConfigureAwait(false);

    /// <summary>
    /// As [Delays], wired the same way first ([wiring]: "tv-receiver", "receiver-tv"…; the delays
    /// add up differently through the TV and through the receiver), then however wired.
    /// </summary>
    public async Task<CommunityDelays?> Delays(string receiver, string model, string tv, string device, string firmware, string wiring, CancellationToken cancel = default)
    {
        if (receiver.Trim().Length == 0 || ModelKey(tv).Length == 0)
        {
            return null;
        }

        var summary = await _summary.Get(cancel).ConfigureAwait(false);
        if (summary is null)
        {
            return null;
        }

        var fw = ReceiverSharing.FirmwareOf(firmware);
        var wired = ReceiverSharing.WiringOf(wiring);
        foreach (var w in wired.Length > 0 ? new[] { wired, string.Empty } : new[] { string.Empty })
        {
            foreach (var f in fw.Length > 0 ? new[] { fw, string.Empty } : new[] { string.Empty })
            {
                foreach (var (m, d) in new[] { (model, device), (model, string.Empty), (string.Empty, device), (string.Empty, string.Empty) })
                {
                    if (summary.Delays.TryGetValue(DelayKey(receiver, m, tv, d, f, w), out var found))
                    {
                        return found;
                    }
                }
            }
        }

        return null;
    }

    /// <summary>One model however it's typed ("avr s540bt" and "AVR-S540BT" are both AVRS540BT), as tools/receivers.py keys it.</summary>
    public static string ModelKey(string model) => System.Text.RegularExpressions.Regex.Replace(model.ToUpperInvariant(), "[^A-Z0-9]+", string.Empty);

    /// <summary>A setup's key in summary.json's Delays (tools/receivers.py's delay_key).</summary>
    public static string DelayKey(string receiver, string model, string tv, string device, string firmware = "", string wiring = "") =>
        string.Join('|', receiver.Trim().ToUpperInvariant(), ModelKey(model), ModelKey(tv), device.Trim().ToUpperInvariant())
        + (firmware.Trim().Length > 0 ? "|" + firmware.Trim().ToUpperInvariant() : string.Empty)
        + (wiring.Trim().Length > 0 ? "|W:" + wiring.Trim() : string.Empty);

    private sealed record Summary(IReadOnlyDictionary<string, CommunityReceiver> Receivers, IReadOnlyDictionary<string, BoxCommunity> Boxes, IReadOnlyDictionary<string, CommunityDelays> Delays, IReadOnlyDictionary<string, CommunityTv> Tvs);

    private static Summary? ParseSummary(string json) => Parse(json) is { } receivers ? new Summary(receivers, ParseBoxes(json), ParseDelays(json), ParseTvs(json)) : null;

    /// <summary>What setups with this TV model found it takes from devices, or null when none tested one.</summary>
    public async Task<CommunityTv?> Tv(string tv, CancellationToken cancel = default)
    {
        var key = ModelKey(tv);
        if (key.Length == 0)
        {
            return null;
        }

        var summary = await _summary.Get(cancel).ConfigureAwait(false);
        return summary is not null && summary.Tvs.TryGetValue(key, out var found) ? found : null;
    }

    /// <summary>The summary's TVs by their model key ([ModelKey]); empty when it has none.</summary>
    public static IReadOnlyDictionary<string, CommunityTv> ParseTvs(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("Tvs", out var list) || list.ValueKind != JsonValueKind.Array)
            {
                return new Dictionary<string, CommunityTv>();
            }

            return list.EnumerateArray()
                .Where(t => t.ValueKind == JsonValueKind.Object && Text(t, "Tv") is { Length: > 0 })
                .Select(t =>
                {
                    var hdr = ReceiverSharing.TvHdrOf(Text(t, "Hdr") ?? string.Empty);
                    var agreeing = t.TryGetProperty("Results", out var r) && r.ValueKind == JsonValueKind.Object && r.TryGetProperty(hdr, out var n) && n.ValueKind == JsonValueKind.Number && n.TryGetInt32(out var c) ? c : 0;
                    return new CommunityTv(Text(t, "Tv")!, hdr, Count(t, "Records"), agreeing);
                })
                .Where(t => t.Hdr.Length > 0)
                .GroupBy(t => ModelKey(t.Tv))
                .ToDictionary(g => g.Key, g => g.First(), StringComparer.Ordinal);
        }
        catch (JsonException)
        {
            return new Dictionary<string, CommunityTv>();
        }
    }

    /// <summary>The summary's measured setups by their key ([DelayKey]); empty when it has none.</summary>
    public static IReadOnlyDictionary<string, CommunityDelays> ParseDelays(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("Delays", out var list) || list.ValueKind != JsonValueKind.Array)
            {
                return new Dictionary<string, CommunityDelays>();
            }

            static int? Latency(JsonElement e, string name) =>
                e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number && v.TryGetInt32(out var ms) && ms is >= 0 and <= ReceiverSharing.MaxLatencyMs ? ms : null;
            static IReadOnlyDictionary<string, int> Ms(JsonElement e, string name) =>
                e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Object
                    ? v.EnumerateObject()
                        .Where(p => p.Value.ValueKind == JsonValueKind.Number && p.Value.TryGetInt32(out var ms) && Math.Abs(ms) <= ReceiverSharing.MaxDelayMs)
                        .ToDictionary(p => p.Name, p => p.Value.GetInt32(), StringComparer.Ordinal)
                    : new Dictionary<string, int>();
            return list.EnumerateArray()
                .Where(t => t.ValueKind == JsonValueKind.Object && Text(t, "Key") is { Length: > 0 } && Text(t, "Receiver") is { Length: > 0 })
                .Select(t => new CommunityDelays(
                    Text(t, "Receiver")!, Text(t, "Model") ?? string.Empty, Text(t, "Tv") ?? string.Empty, Text(t, "Device") ?? string.Empty, Count(t, "Records"), Ms(t, "Sound"), Ms(t, "Picture"),
                    Count(t, "ReportedRecords"), Latency(t, "ReportedVideoMs"), Latency(t, "ReportedAudioMs"), ReceiverSharing.FirmwareOf(Text(t, "Firmware") ?? string.Empty),
                    ReceiverSharing.WiringOf(Text(t, "Wiring") ?? string.Empty)))
                .GroupBy(t => DelayKey(t.Receiver, t.Model, t.Tv, t.Device, t.Firmware, t.Wiring))
                .ToDictionary(g => g.Key, g => g.First(), StringComparer.Ordinal);
        }
        catch (JsonException)
        {
            return new Dictionary<string, CommunityDelays>();
        }
    }

    /// <summary>The summary's playing devices by their upper-case model; empty when it has none.</summary>
    public static IReadOnlyDictionary<string, BoxCommunity> ParseBoxes(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("Boxes", out var list) || list.ValueKind != JsonValueKind.Array)
            {
                return new Dictionary<string, BoxCommunity>();
            }

            return list.EnumerateArray()
                .Where(b => b.ValueKind == JsonValueKind.Object && Text(b, "Device") is { Length: > 0 })
                .Select(b => new BoxCommunity(
                    Text(b, "Device")!, Count(b, "Records"), Counts(b, "ServerConverts"), Counts(b, "EightBitOnly"), Counts(b, "HeightLimited"),
                    b.TryGetProperty("Tvs", out var tvs) && tvs.ValueKind == JsonValueKind.Array
                        ? tvs.EnumerateArray()
                            .Where(t => t.ValueKind == JsonValueKind.Object && Text(t, "Tv") is { Length: > 0 })
                            .Select(t => new BoxTv(Text(t, "Tv")!, Count(t, "Records"), Counts(t, "ServerConverts"), Counts(t, "EightBitOnly"), Counts(t, "HeightLimited")))
                            .ToList()
                        : [],
                    Counts(b, "ToneMapTried"), Counts(b, "ToneMapped")))
                .GroupBy(b => b.Device.ToUpperInvariant())
                .ToDictionary(g => g.Key, g => g.First(), StringComparer.Ordinal);
        }
        catch (JsonException)
        {
            return new Dictionary<string, BoxCommunity>();
        }
    }

    /// <summary>
    /// The models to choose from (receivers and soundbars, or with <paramref name="tvs"/> TVs), the
    /// brands the HDMI name <paramref name="receiver"/> names first; empty when the list can't be read.
    /// </summary>
    public async Task<IReadOnlyList<ModelBrand>> Models(string receiver, bool tvs = false, CancellationToken cancel = default)
    {
        var lists = await _models.Get(cancel).ConfigureAwait(false);
        var brands = tvs ? lists?.Tvs : lists?.Brands;
        if (brands is null)
        {
            return [];
        }

        var upper = receiver.Trim().ToUpperInvariant();
        return brands
            .Select(b => new ModelBrand(b.Brand, b.Models, upper.Length > 0 && b.Hdmi.Any(h => h.Length > 0 && upper.Contains(h.ToUpperInvariant(), StringComparison.Ordinal))))
            .OrderByDescending(b => b.Matches)
            .ToList();
    }

    /// <summary>The summary's receivers by their upper-case name; null when it isn't the summary's shape.</summary>
    public static IReadOnlyDictionary<string, CommunityReceiver>? Parse(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("Receivers", out var list) || list.ValueKind != JsonValueKind.Array)
            {
                return null;
            }

            var found = new Dictionary<string, CommunityReceiver>(StringComparer.Ordinal);
            foreach (var r in list.EnumerateArray())
            {
                if (Text(r, "Receiver") is not { Length: > 0 } name)
                {
                    continue;
                }

                found[name.Trim().ToUpperInvariant()] = new CommunityReceiver(
                    name.Trim(), Count(r, "Records"), Counts(r, "Claims"), Counts(r, "DecodedHere"), Count(r, "DtsCoreOnly"),
                    Groups(r, "Models", "Model"), Groups(r, "Devices", "Device"));
            }

            return found;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    /// <summary>The model lists: receivers and soundbars (Brands) and TVs (Tvs).</summary>
    public sealed record ModelLists(
        IReadOnlyList<(string Brand, IReadOnlyList<string> Hdmi, IReadOnlyList<string> Models)> Brands,
        IReadOnlyList<(string Brand, IReadOnlyList<string> Hdmi, IReadOnlyList<string> Models)> Tvs);

    /// <summary>The model lists; null when it isn't the list's shape.</summary>
    public static ModelLists? ParseModels(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("Brands", out var list) || list.ValueKind != JsonValueKind.Array)
            {
                return null;
            }

            static IReadOnlyList<(string, IReadOnlyList<string>, IReadOnlyList<string>)> Read(JsonElement l) =>
                l.EnumerateArray()
                    .Where(b => Text(b, "Brand") is { Length: > 0 })
                    .Select(b => (Text(b, "Brand")!, Strings(b, "Hdmi"), Strings(b, "Models")))
                    .ToList();
            return new ModelLists(Read(list), doc.RootElement.TryGetProperty("Tvs", out var tvs) && tvs.ValueKind == JsonValueKind.Array ? Read(tvs) : []);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private static IReadOnlyList<CommunityGroup> Groups(JsonElement e, string name, string key) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Array
            ? v.EnumerateArray()
                .Where(g => g.ValueKind == JsonValueKind.Object && Text(g, key) is { Length: > 0 })
                .Select(g => new CommunityGroup(Text(g, key)!, Count(g, "Records"), Counts(g, "DecodedHere"), Count(g, "DtsCoreOnly"), key == "Model" ? Groups(g, "Devices", "Device") : []))
                .ToList()
            : [];

    private static string? Text(JsonElement e, string name) =>
        e.ValueKind == JsonValueKind.Object && e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString()?.Trim() : null;

    private static IReadOnlyList<string> Strings(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Array
            ? v.EnumerateArray().Where(x => x.ValueKind == JsonValueKind.String).Select(x => x.GetString()!.Trim()).Where(x => x.Length > 0).ToList()
            : [];

    private static int Count(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number && v.TryGetInt32(out var n) && n >= 0 ? n : 0;

    private static IReadOnlyDictionary<string, int> Counts(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Object
            ? v.EnumerateObject().Where(p => p.Value.ValueKind == JsonValueKind.Number && p.Value.TryGetInt32(out var n) && n > 0).ToDictionary(p => p.Name, p => p.Value.GetInt32(), StringComparer.Ordinal)
            : new Dictionary<string, int>();

    /// <summary>One published file: fetched at most once a day, the last good copy kept (also across restarts).</summary>
    private sealed class Published<T>(HttpClient http, TimeProvider time, Nitrate.Companion.Storage.CompanionDb? db, string url, string key, Func<string, T?> parse)
        where T : class
    {
        private const string PairKind = "receivers";
        private readonly SemaphoreSlim _fetching = new(1, 1);
        private T? _value;
        private DateTimeOffset _nextFetch = DateTimeOffset.MinValue;

        public async Task<T?> Get(CancellationToken cancel)
        {
            if (time.GetUtcNow() < _nextFetch && _value is not null)
            {
                return _value;
            }

            await _fetching.WaitAsync(cancel).ConfigureAwait(false);
            try
            {
                if (time.GetUtcNow() < _nextFetch && _value is not null)
                {
                    return _value;
                }

                // The copy kept from before a restart, until a fresh one comes.
                if (_value is null && db?.Pair(PairKind, key) is { } kept)
                {
                    _value = parse(kept);
                }

                if (time.GetUtcNow() >= _nextFetch)
                {
                    try
                    {
                        using var response = await http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, cancel).ConfigureAwait(false);
                        if (response.IsSuccessStatusCode && (response.Content.Headers.ContentLength ?? 0) <= MaxBytes)
                        {
                            var json = await response.Content.ReadAsStringAsync(cancel).ConfigureAwait(false);
                            if (json.Length <= MaxBytes && parse(json) is { } fresh)
                            {
                                _value = fresh;
                                db?.PutPair(PairKind, key, json);
                                _nextFetch = time.GetUtcNow() + Every;
                                return _value;
                            }
                        }
                    }
                    catch (Exception e) when (e is HttpRequestException or TaskCanceledException)
                    {
                        // Offline or GitHub unreachable: the kept copy stands, and it's tried again later.
                    }

                    _nextFetch = time.GetUtcNow() + RetryAfter;
                }

                return _value;
            }
            finally
            {
                _fetching.Release();
            }
        }
    }
}
