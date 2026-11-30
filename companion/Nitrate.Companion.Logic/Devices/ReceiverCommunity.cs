using System.Text.Json;

namespace Nitrate.Companion.Devices;

/// <summary>What everyone who shared a receiver's record says about it (the shared database's summary.json).</summary>
/// <param name="Receiver">The HDMI device's name as shared.</param>
/// <param name="Records">How many records were shared for it.</param>
/// <param name="Claims">How many of them say it takes each format untouched.</param>
/// <param name="DecodedHere">How many decode each codec on the device rather than sending it untouched.</param>
/// <param name="DtsCoreOnly">How many send DTS-HD as its DTS core.</param>
public record CommunityReceiver(string Receiver, int Records, IReadOnlyDictionary<string, int> Claims, IReadOnlyDictionary<string, int> DecodedHere, int DtsCoreOnly);

/// <summary>
/// The shared receiver database read back: this server fetches its public summary from Nitrate's
/// repository (the `receivers-db` branch) at most once a day, keeps the last good copy, and
/// answers the apps for one receiver at a time. Only the server fetches it (the apps never reach
/// GitHub for it), and it sends nothing: a plain download of a public file.
/// </summary>
public class ReceiverCommunity
{
    /// <summary>Where the summary is published (tools/receivers.py build, .github/workflows/receivers.yml).</summary>
    public const string SummaryUrl = "https://raw.githubusercontent.com/trumblejoe/nitrate/receivers-db/summary.json";

    /// <summary>How long a fetched summary is used before fetching again.</summary>
    public static readonly TimeSpan Every = TimeSpan.FromDays(1);

    /// <summary>After a failed fetch, how long before trying again.</summary>
    public static readonly TimeSpan RetryAfter = TimeSpan.FromHours(1);

    /// <summary>The largest summary read.</summary>
    public const int MaxBytes = 8 * 1024 * 1024;

    private const string PairKind = "receivers";
    private const string PairKey = "summary";

    private readonly HttpClient _http;
    private readonly TimeProvider _time;
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly SemaphoreSlim _fetching = new(1, 1);
    private IReadOnlyDictionary<string, CommunityReceiver>? _summary;
    private DateTimeOffset _nextFetch = DateTimeOffset.MinValue;

    /// <summary>Initializes a new instance of the <see cref="ReceiverCommunity"/> class.</summary>
    public ReceiverCommunity(HttpClient http, TimeProvider time, Nitrate.Companion.Storage.CompanionDb? db = null)
    {
        _http = http;
        _time = time;
        _db = db;
    }

    /// <summary>What the shared database says about <paramref name="receiver"/>, or null when nobody shared one (or it can't be read).</summary>
    public async Task<CommunityReceiver?> Find(string receiver, CancellationToken cancel = default)
    {
        var name = receiver.Trim();
        if (name.Length == 0)
        {
            return null;
        }

        var summary = await Summary(cancel).ConfigureAwait(false);
        return summary is not null && summary.TryGetValue(name.ToUpperInvariant(), out var found) ? found : null;
    }

    private async Task<IReadOnlyDictionary<string, CommunityReceiver>?> Summary(CancellationToken cancel)
    {
        if (_time.GetUtcNow() < _nextFetch && _summary is not null)
        {
            return _summary;
        }

        await _fetching.WaitAsync(cancel).ConfigureAwait(false);
        try
        {
            if (_time.GetUtcNow() < _nextFetch && _summary is not null)
            {
                return _summary;
            }

            // The copy kept from before a restart, until a fresh one comes.
            if (_summary is null && _db?.Pair(PairKind, PairKey) is { } kept)
            {
                _summary = Parse(kept);
            }

            if (_time.GetUtcNow() >= _nextFetch)
            {
                try
                {
                    using var response = await _http.GetAsync(SummaryUrl, HttpCompletionOption.ResponseHeadersRead, cancel).ConfigureAwait(false);
                    if (response.IsSuccessStatusCode && (response.Content.Headers.ContentLength ?? 0) <= MaxBytes)
                    {
                        var json = await response.Content.ReadAsStringAsync(cancel).ConfigureAwait(false);
                        if (json.Length <= MaxBytes && Parse(json) is { } fresh)
                        {
                            _summary = fresh;
                            _db?.PutPair(PairKind, PairKey, json);
                            _nextFetch = _time.GetUtcNow() + Every;
                            return _summary;
                        }
                    }
                }
                catch (Exception e) when (e is HttpRequestException or TaskCanceledException)
                {
                    // Offline or GitHub unreachable: the kept copy stands, and it's tried again later.
                }

                _nextFetch = _time.GetUtcNow() + RetryAfter;
            }

            return _summary;
        }
        finally
        {
            _fetching.Release();
        }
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
                if (r.ValueKind != JsonValueKind.Object || !r.TryGetProperty("Receiver", out var n) || n.ValueKind != JsonValueKind.String || n.GetString() is not { Length: > 0 } name)
                {
                    continue;
                }

                found[name.Trim().ToUpperInvariant()] = new CommunityReceiver(
                    name.Trim(), Count(r, "Records"), Counts(r, "Claims"), Counts(r, "DecodedHere"), Count(r, "DtsCoreOnly"));
            }

            return found;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private static int Count(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number && v.TryGetInt32(out var n) && n >= 0 ? n : 0;

    private static IReadOnlyDictionary<string, int> Counts(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Object
            ? v.EnumerateObject().Where(p => p.Value.ValueKind == JsonValueKind.Number && p.Value.TryGetInt32(out var n) && n > 0).ToDictionary(p => p.Name, p => p.Value.GetInt32(), StringComparer.Ordinal)
            : new Dictionary<string, int>();
}
