using System.Text.Json;

namespace Nitrate.Companion.Devices;

/// <summary>
/// One device's latest playback summary, as its app sent it: how its library plays there, its test
/// plays and what its user saw at the TV and receiver. The summary itself is the app's own JSON,
/// kept as it came (only its size is limited), so newer apps can add to it without a plugin update.
/// </summary>
/// <param name="CheckupAsked">When an admin last asked this device to run its checks (ms), if ever: the device's Checkup shows it.</param>
public record DeviceReport(Guid UserId, string UserName, string DeviceId, string DeviceName, long At, JsonElement Summary, long? CheckupAsked = null);

/// <summary>Where the reports are kept.</summary>
public interface IDeviceReportStorage
{
    /// <summary>Every report.</summary>
    List<DeviceReport> Load();

    /// <summary>Saves every report.</summary>
    void Save(List<DeviceReport> reports);
}

/// <summary>One JSON file in the server's data folder.</summary>
public class FileDeviceReportStorage : IDeviceReportStorage
{
    private readonly string _path;

    /// <summary>Initializes a new instance of the <see cref="FileDeviceReportStorage"/> class.</summary>
    public FileDeviceReportStorage(string path)
    {
        _path = path;
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
    }

    /// <inheritdoc />
    public List<DeviceReport> Load()
    {
        try
        {
            return File.Exists(_path) ? JsonSerializer.Deserialize<List<DeviceReport>>(File.ReadAllText(_path)) ?? new() : new();
        }
        catch (JsonException)
        {
            return new();
        }
    }

    /// <inheritdoc />
    public void Save(List<DeviceReport> reports)
    {
        var temp = _path + ".tmp";
        File.WriteAllText(temp, JsonSerializer.Serialize(reports));
        File.Move(temp, _path, overwrite: true);
    }
}

/// <summary>A report was refused.</summary>
public class DeviceReportException(Said said) : SaidException(said);

/// <summary>
/// Household devices: each signed-in device sends its latest playback summary (one per person and
/// device, replacing the last); admins read them all, so they can see how every TV and phone in the
/// house plays the library without asking anyone to read a screen out.
/// </summary>
public class DeviceHub
{
    /// <summary>Largest summary kept (the overview lists converted titles; a big library stays well under this).</summary>
    public const int MaxSummaryBytes = 512 * 1024;

    /// <summary>Most reports kept; the oldest go first.</summary>
    public const int MaxReports = 200;

    private readonly IDeviceReportStorage _storage;
    private readonly TimeProvider _time;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="DeviceHub"/> class.</summary>
    public DeviceHub(IDeviceReportStorage storage, TimeProvider time)
    {
        _storage = storage;
        _time = time;
    }

    /// <summary>Keeps <paramref name="summary"/> as this person's report for <paramref name="deviceId"/>.</summary>
    public DeviceReport Report(Guid userId, string userName, string deviceId, string deviceName, JsonElement summary)
    {
        if (string.IsNullOrWhiteSpace(deviceId) || deviceId.Length > 200)
        {
            throw new DeviceReportException(Said.It("device_device_id_required", "A device id is required."));
        }

        if (summary.ValueKind != JsonValueKind.Object)
        {
            throw new DeviceReportException(Said.It("device_summary_must_json_object", "The summary must be a JSON object."));
        }

        if (summary.GetRawText().Length > MaxSummaryBytes)
        {
            throw new DeviceReportException(Said.It("device_summary_too_large", "The summary is too large."));
        }

        var report = new DeviceReport(userId, userName, deviceId, deviceName.Length > 200 ? deviceName[..200] : deviceName, _time.GetUtcNow().ToUnixTimeMilliseconds(), summary.Clone());
        lock (_lock)
        {
            var all = _storage.Load();
            // An admin's ask outlives the device's next report: the device clears it by running its checks.
            var asked = all.FirstOrDefault(r => r.UserId == userId && r.DeviceId == deviceId)?.CheckupAsked;
            all.RemoveAll(r => r.UserId == userId && r.DeviceId == deviceId);
            report = report with { CheckupAsked = asked };
            all.Add(report);
            if (all.Count > MaxReports)
            {
                all = all.OrderByDescending(r => r.At).Take(MaxReports).ToList();
            }

            _storage.Save(all);
        }

        return report;
    }

    /// <summary>Every device's latest report, newest first.</summary>
    public IReadOnlyList<DeviceReport> All()
    {
        lock (_lock)
        {
            return _storage.Load().OrderByDescending(r => r.At).ToList();
        }
    }

    /// <summary>
    /// How other devices playing through the HDMI device named <paramref name="receiver"/> send their
    /// sound: the "Sound" part of each one's summary (codecs decoded there, DTS-HD as its core) where
    /// it chose anything, every device but <paramref name="deviceId"/> of <paramref name="userId"/>.
    /// Nothing says whose devices they are.
    /// </summary>
    public IReadOnlyList<JsonElement> SameReceiver(string receiver, Guid userId, string deviceId)
    {
        var name = receiver.Trim();
        if (name.Length == 0)
        {
            return Array.Empty<JsonElement>();
        }

        lock (_lock)
        {
            return _storage.Load()
                .Where(r => !(r.UserId == userId && r.DeviceId == deviceId))
                .Where(r => ReceiverOf(r.Summary) is { } n && string.Equals(n, name, StringComparison.OrdinalIgnoreCase))
                .Select(r => r.Summary.TryGetProperty("Sound", out var sound) && sound.ValueKind == JsonValueKind.Object ? sound.Clone() : (JsonElement?)null)
                .OfType<JsonElement>()
                .Where(Chose)
                .ToList();
        }
    }

    /// <summary>The HDMI device a summary's sound goes to ("Output"."Name"), if it named one.</summary>
    public static string? ReceiverOf(JsonElement summary) =>
        summary.TryGetProperty("Output", out var output) && output.ValueKind == JsonValueKind.Object
            && output.TryGetProperty("Name", out var name) && name.ValueKind == JsonValueKind.String
            && name.GetString() is { Length: > 0 } n ? n.Trim() : null;

    private static bool Chose(JsonElement sound) =>
        (sound.TryGetProperty("DecodeHere", out var d) && d.ValueKind == JsonValueKind.Array && d.GetArrayLength() > 0)
        || (sound.TryGetProperty("DtsCoreOnly", out var c) && c.ValueKind == JsonValueKind.True);

    /// <summary>An admin asks this device to run its checks; false when it never sent a report.</summary>
    public bool AskCheckup(Guid userId, string deviceId)
    {
        lock (_lock)
        {
            var all = _storage.Load();
            var at = all.FindIndex(r => r.UserId == userId && r.DeviceId == deviceId);
            if (at < 0)
            {
                return false;
            }

            all[at] = all[at] with { CheckupAsked = _time.GetUtcNow().ToUnixTimeMilliseconds() };
            _storage.Save(all);
            return true;
        }
    }

    /// <summary>When an admin last asked this person's device to run its checks, if ever.</summary>
    public long? CheckupAsked(Guid userId, string deviceId)
    {
        lock (_lock)
        {
            return _storage.Load().FirstOrDefault(r => r.UserId == userId && r.DeviceId == deviceId)?.CheckupAsked;
        }
    }

    /// <summary>Forgets one report.</summary>
    public bool Forget(Guid userId, string deviceId)
    {
        lock (_lock)
        {
            var all = _storage.Load();
            var removed = all.RemoveAll(r => r.UserId == userId && r.DeviceId == deviceId) > 0;
            if (removed)
            {
                _storage.Save(all);
            }

            return removed;
        }
    }
}
