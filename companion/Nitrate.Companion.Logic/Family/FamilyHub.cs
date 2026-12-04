using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Family;

/// <summary>A child's display profile: its name and its limits as the apps write them (kept as they came, at most 4 KB).</summary>
public record ChildProfile(string Name, JsonElement Limits);

/// <summary>A child's day across every device: minutes watched (each device's total, added up), extra time given, "No limits until morning", tonight's "One more" used.</summary>
public record ChildDayTotal(long WatchedMs, long ExtraMs, bool FreeUntilMorning, bool UsedOneMore, IReadOnlyDictionary<string, long> Devices);

/// <summary>Who a child's profile belongs to (for the parent's list).</summary>
public record ChildListed(Guid UserId, string ProfileId, ChildProfile Profile);

/// <summary>
/// Children's screen time across their devices: each child's limits (per account and display profile,
/// written only by accounts that manage the server; the controller checks), and each day's minutes from
/// every device, the extra time given and tonight's "One more". Never a PIN: those stay on the devices.
/// Days older than two weeks are forgotten.
/// </summary>
public sealed class FamilyHub
{
    private const string LimitsKind = "childlimits";
    private const string MinutesKind = "childminutes";
    private const string DayKind = "childday";
    private const int MaxLimitsBytes = 4096;
    private static readonly Regex Id = new("^[A-Za-z0-9_-]{1,64}$", RegexOptions.Compiled);
    private static readonly Regex DayText = new("^[0-9]{4}-[0-9]{2}-[0-9]{2}$", RegexOptions.Compiled);
    private readonly CompanionDb _db;
    private readonly TimeProvider _time;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="FamilyHub"/> class.</summary>
    public FamilyHub(CompanionDb db, TimeProvider time)
    {
        _db = db;
        _time = time;
    }

    private record DayExtras(long ExtraMs, bool FreeUntilMorning, bool UsedOneMore);

    private static string Owner(Guid user) => user.ToString("N", CultureInfo.InvariantCulture);

    private static bool Valid(string profileId) => Id.IsMatch(profileId);

    /// <summary>Whether [day] reads as a day ("2026-12-04").</summary>
    public static bool ValidDay(string day) => DayText.IsMatch(day) && DateOnly.TryParseExact(day, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out _);

    /// <summary>One account's children's profiles (profile id → profile).</summary>
    public IReadOnlyDictionary<string, ChildProfile> Limits(Guid user)
    {
        lock (_lock)
        {
            return _db.Records(LimitsKind, Owner(user))
                .Select(r => (r.Key, Profile: Read<ChildProfile>(r.Value)))
                .Where(r => r.Profile is not null)
                .ToDictionary(r => r.Key, r => r.Profile!);
        }
    }

    /// <summary>Every account's children's profiles, for a parent's list.</summary>
    public IReadOnlyList<ChildListed> Children()
    {
        lock (_lock)
        {
            return _db.Records(LimitsKind, null).Select(r =>
            {
                var at = r.Key.IndexOf('|', StringComparison.Ordinal);
                return at > 0 && Guid.TryParseExact(r.Key[..at], "N", out var user) && Read<ChildProfile>(r.Value) is { } p
                    ? new ChildListed(user, r.Key[(at + 1)..], p)
                    : null;
            }).OfType<ChildListed>().ToList();
        }
    }

    /// <summary>Keeps [profile] as a child's (or, with null, not a child's any more). False when it can't be kept.</summary>
    public bool SetLimits(Guid user, string profileId, ChildProfile? profile)
    {
        if (!Valid(profileId))
        {
            return false;
        }

        lock (_lock)
        {
            if (profile is null)
            {
                _db.DeleteRecord(LimitsKind, Owner(user), profileId);
                return true;
            }

            var json = JsonSerializer.Serialize(profile with { Name = profile.Name.Trim() });
            if (profile.Limits.ValueKind != JsonValueKind.Object || json.Length > MaxLimitsBytes || profile.Name.Trim().Length is 0 or > 100)
            {
                return false;
            }

            _db.PutRecord(LimitsKind, Owner(user), profileId, json, _time.GetUtcNow().ToUnixTimeMilliseconds());
            return true;
        }
    }

    /// <summary>A child's [day] so far, every device's minutes added up.</summary>
    public ChildDayTotal Day(Guid user, string profileId, string day)
    {
        lock (_lock)
        {
            var prefix = profileId + "|" + day + "|";
            var devices = _db.Records(MinutesKind, Owner(user))
                .Where(r => r.Key.StartsWith(prefix, StringComparison.Ordinal))
                .ToDictionary(r => r.Key[prefix.Length..], r => long.TryParse(r.Value, NumberStyles.Integer, CultureInfo.InvariantCulture, out var ms) ? ms : 0);
            var extras = Read<DayExtras>(_db.Record(DayKind, Owner(user), profileId + "|" + day)) ?? new DayExtras(0, false, false);
            return new ChildDayTotal(devices.Values.Sum(), extras.ExtraMs, extras.FreeUntilMorning, extras.UsedOneMore, devices);
        }
    }

    /// <summary>
    /// A device's total for a child's [day] (never lowered: a device that restarted says less), and
    /// whether tonight's "One more" was taken there. False for anything that can't be a profile, day or device.
    /// </summary>
    public bool Report(Guid user, string profileId, string day, string deviceId, long watchedMs, bool usedOneMore, long oneMoreMs)
    {
        if (!Valid(profileId) || !ValidDay(day) || !Id.IsMatch(deviceId) || watchedMs < 0)
        {
            return false;
        }

        lock (_lock)
        {
            var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
            var key = profileId + "|" + day + "|" + deviceId;
            var before = long.TryParse(_db.Record(MinutesKind, Owner(user), key), NumberStyles.Integer, CultureInfo.InvariantCulture, out var b) ? b : 0;
            _db.PutRecord(MinutesKind, Owner(user), key, Math.Max(before, Math.Min(watchedMs, TimeSpan.FromDays(1).Ticks / TimeSpan.TicksPerMillisecond)).ToString(CultureInfo.InvariantCulture), now);
            if (usedOneMore)
            {
                ChangeDay(user, profileId, day, d => d.UsedOneMore ? d : d with { UsedOneMore = true, ExtraMs = d.ExtraMs + Math.Clamp(oneMoreMs, 0, TimeSpan.FromHours(1).Ticks / TimeSpan.TicksPerMillisecond) });
            }

            Forget(now);
            return true;
        }
    }

    /// <summary>More time for a child's [day] ([minutes]; null: no limits until morning).</summary>
    public bool Give(Guid user, string profileId, string day, int? minutes)
    {
        if (!Valid(profileId) || !ValidDay(day) || minutes is < 1 or > 600)
        {
            return false;
        }

        lock (_lock)
        {
            ChangeDay(user, profileId, day, d => minutes is { } m ? d with { ExtraMs = d.ExtraMs + (m * 60_000L) } : d with { FreeUntilMorning = true });
            return true;
        }
    }

    private void ChangeDay(Guid user, string profileId, string day, Func<DayExtras, DayExtras> change)
    {
        var key = profileId + "|" + day;
        var now = Read<DayExtras>(_db.Record(DayKind, Owner(user), key)) ?? new DayExtras(0, false, false);
        _db.PutRecord(DayKind, Owner(user), key, JsonSerializer.Serialize(change(now)), _time.GetUtcNow().ToUnixTimeMilliseconds());
    }

    private void Forget(long now)
    {
        var before = now - (long)TimeSpan.FromDays(14).TotalMilliseconds;
        _db.DeleteOlder(MinutesKind, before);
        _db.DeleteOlder(DayKind, before);
    }

    private static T? Read<T>(string? json)
        where T : class
    {
        if (json is null)
        {
            return null;
        }

        try
        {
            return JsonSerializer.Deserialize<T>(json);
        }
        catch (JsonException)
        {
            return null;
        }
    }
}
