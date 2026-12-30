using System.Collections.Concurrent;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Raven.Companion.Sso;
using Raven.Companion.Storage;

namespace Raven.Companion.Trusted;

/// <summary>What the server knows of an account when one of its devices asks to come back.</summary>
/// <param name="Name">Its user name.</param>
/// <param name="Admin">Whether it runs the server: never signed back in without someone's approval.</param>
/// <param name="Allowed">Whether it may sign in on this device at all (not disabled, the device not kept out).</param>
/// <param name="PasswordMark">Changes whenever its password does (never the password, nor its stored hash).</param>
public record TrustedAccount(string Name, bool Admin, bool Allowed, string PasswordMark);

/// <summary>The server's side of accounts and devices, for signing trusted devices back in.</summary>
public interface ITrustedAccounts
{
    /// <summary>The account, for <paramref name="deviceId"/>; null when it's gone.</summary>
    TrustedAccount? Find(Guid userId, string deviceId);

    /// <summary>Signs the device in as the user and returns its access token.</summary>
    Task<string> SignIn(Guid userId, SsoDevice device);

    /// <summary>Ends the user's sign-ins on the device.</summary>
    Task SignOut(Guid userId, string deviceId);

    /// <summary>The server's admins.</summary>
    IReadOnlyList<Guid> Admins();
}

/// <summary>A device someone signed in on, which can prove it's the same one again.</summary>
public record TrustedDevice(Guid UserId, string UserName, string DeviceId, string DeviceName, string App, string PublicKey, long AddedAt)
{
    /// <summary>Gets a value indicating whether an admin lets it sign itself back in without being asked.</summary>
    public bool Auto { get; init; }

    /// <summary>Gets the account's <see cref="TrustedAccount.PasswordMark"/> when it was last trusted.</summary>
    public string PasswordMark { get; init; } = string.Empty;

    /// <summary>Gets when it began asking to come back (ms), while it is.</summary>
    public long? AskedAt { get; init; }

    /// <summary>Gets when it last asked (ms).</summary>
    public long? SeenAt { get; init; }

    /// <summary>Gets when an admin approved its return (ms), until it has come back.</summary>
    public long? ApprovedAt { get; init; }

    /// <summary>Gets when it last came back (ms).</summary>
    public long? ReturnedAt { get; init; }

    /// <summary>Gets a value indicating whether it last came back by itself.</summary>
    public bool ReturnedAlone { get; init; }

    /// <summary>Gets how many times it has come back.</summary>
    public int Returns { get; init; }
}

/// <summary>A trusted device as an admin sees it (its key isn't theirs to need).</summary>
public record TrustedDeviceView(Guid UserId, string UserName, string DeviceId, string DeviceName, string App, long AddedAt, bool Auto, bool CanAuto, long? AskedAt, bool Approved, long? ReturnedAt, bool ReturnedAlone, int Returns);

/// <summary>Where a device's return is.</summary>
public enum ReturnState
{
    /// <summary>Not a trusted device, or its proof didn't hold (never said which): sign in as usual.</summary>
    NotTrusted,

    /// <summary>The proof used a nonce that lapsed or was used: ask for another.</summary>
    Again,

    /// <summary>Proven; waiting for an admin.</summary>
    Waiting,

    /// <summary>Signed in: the token is in the result.</summary>
    Done,
}

/// <summary>The answer to a device asking to come back.</summary>
public record ReturnResult(ReturnState State, string? AccessToken = null);

/// <summary>Refused, and why.</summary>
public class TrustedException(Said said) : SaidException(said);

/// <summary>
/// Devices that can prove who they are after losing their sign-in, so nobody has to type a
/// password or read out a code. While signed in, a device leaves the public half of a key made and
/// kept in its own secure hardware, one per account. Its sign-in gone, it signs a nonce from here
/// with the other half; then an admin approves it, or, where an admin turned that on for the
/// device, it's signed in at once. An admin's own account always waits for approval, and so does any
/// account whose password has changed since the device was last trusted.
/// </summary>
public sealed class TrustedDevices : IDisposable
{
    /// <summary>What a device signs is prefixed with this, so its signature is good for nothing else.</summary>
    public const string Purpose = "raven-return-v1";

    /// <summary>How long a nonce is good for.</summary>
    public static readonly TimeSpan NonceLife = TimeSpan.FromMinutes(1);

    /// <summary>How long an approval waits for the device to be switched on.</summary>
    public static readonly TimeSpan ApprovalLife = TimeSpan.FromHours(24);

    /// <summary>How long an ask shows after the device last made it (it may be switched off).</summary>
    public static readonly TimeSpan AskLife = TimeSpan.FromDays(7);

    private const string Kind = "trusted-device";
    private const int MaxPerUser = 50;
    private const int MaxKeyLength = 400;
    private static readonly TimeSpan SeenEvery = TimeSpan.FromMinutes(1);

    private readonly CompanionDb _db;
    private readonly ITrustedAccounts _accounts;
    private readonly TimeProvider _time;
    private readonly object _lock = new();
    private readonly SemaphoreSlim _returning = new(1, 1);

    // Nonces are made with this and checked by it, so asking for them keeps nothing here; only ones
    // used with a good signature are remembered, until they'd have lapsed.
    private readonly byte[] _nonceKey = RandomNumberGenerator.GetBytes(32);
    private readonly ConcurrentDictionary<string, long> _used = new();

    /// <summary>Initializes a new instance of the <see cref="TrustedDevices"/> class.</summary>
    public TrustedDevices(CompanionDb db, ITrustedAccounts accounts, TimeProvider time)
    {
        _db = db;
        _accounts = accounts;
        _time = time;
    }

    /// <summary>A device began waiting for an admin, or signed itself back in: these admins are told to look.</summary>
    public event Action<IReadOnlyList<Guid>>? News;

    private long Now => _time.GetUtcNow().ToUnixTimeMilliseconds();

    /// <summary>What a device signs to come back.</summary>
    public static byte[] Message(Guid userId, string deviceId, string nonce) =>
        Encoding.UTF8.GetBytes(string.Join('\n', Purpose, userId.ToString("N"), deviceId, nonce));

    /// <summary>Trusts the signed-in <paramref name="userId"/>'s device by its public key (P-256, SubjectPublicKeyInfo, base64).</summary>
    public void Trust(Guid userId, string deviceId, string deviceName, string app, string publicKey)
    {
        if (string.IsNullOrWhiteSpace(deviceId) || deviceId.Length > 200)
        {
            throw new TrustedException(Said.It("device_device_id_required", "A device id is required."));
        }

        if (!GoodKey(publicKey))
        {
            throw new TrustedException(Said.It("trusted_bad_key", "The device's key cannot be read."));
        }

        var account = _accounts.Find(userId, deviceId) ?? throw new TrustedException(Said.It("sso_account_gone", "That account no longer exists."));
        lock (_lock)
        {
            var known = Load(userId, deviceId);

            // Another key is another device as far as anyone can tell: it starts again, needing approval.
            var device = known is not null && known.PublicKey == publicKey
                ? known with { UserName = account.Name, DeviceName = Clip(deviceName), App = Clip(app), AskedAt = null, SeenAt = null, ApprovedAt = null }
                : new TrustedDevice(userId, account.Name, deviceId, Clip(deviceName), Clip(app), publicKey, Now) { PasswordMark = account.PasswordMark };
            if (device == known)
            {
                return;
            }

            Save(device);
            var mine = All().Where(d => d.UserId == userId).ToList();
            foreach (var old in mine.Where(d => !d.Auto && d.DeviceId != deviceId).OrderBy(d => d.AddedAt).Take(mine.Count - MaxPerUser))
            {
                Delete(old);
            }
        }
    }

    /// <summary>A nonce for a device to sign. Anyone may ask, and nothing in it says whether the device is known.</summary>
    public string Nonce(Guid userId, string deviceId)
    {
        var body = Now.ToString(System.Globalization.CultureInfo.InvariantCulture) + "." + Convert.ToHexString(RandomNumberGenerator.GetBytes(16));
        return body + "." + Seal(userId, deviceId, body);
    }

    /// <summary>A device asks to come back, proving itself with <paramref name="signature"/> (ECDSA, SHA-256, DER, base64) over <see cref="Message"/>.</summary>
    public async Task<ReturnResult> Return(Guid userId, string deviceId, string nonce, string signature, string appVersion)
    {
        if (!Fresh(userId, deviceId, nonce) || _used.ContainsKey(nonce))
        {
            return new(ReturnState.Again);
        }

        TrustedDevice? device;
        lock (_lock)
        {
            device = Load(userId, deviceId);
        }

        if (device is null || !Verifies(device.PublicKey, Message(userId, deviceId, nonce), signature))
        {
            return new(ReturnState.NotTrusted);
        }

        PruneUsed();
        if (!_used.TryAdd(nonce, Now))
        {
            return new(ReturnState.Again);
        }

        await _returning.WaitAsync().ConfigureAwait(false);
        try
        {
            var account = _accounts.Find(userId, deviceId);
            bool alone;
            lock (_lock)
            {
                // As it stands now: it may have been removed while this waited.
                device = Load(userId, deviceId);
                if (device is null || account is null || !account.Allowed)
                {
                    return new(ReturnState.NotTrusted);
                }

                var approved = device.ApprovedAt is { } at && Now - at < (long)ApprovalLife.TotalMilliseconds;
                alone = device.Auto && !account.Admin && SamePassword(device, account);
                if (!approved && !alone)
                {
                    var first = !Asking(device);
                    if (first || Now - device.SeenAt >= (long)SeenEvery.TotalMilliseconds)
                    {
                        Save(device with { AskedAt = first ? Now : device.AskedAt, SeenAt = Now, ApprovedAt = null });
                    }

                    if (first)
                    {
                        Tell();
                    }

                    return new(ReturnState.Waiting);
                }

                alone = !approved;
            }

            var token = await _accounts.SignIn(userId, new SsoDevice(deviceId, device.DeviceName, device.App, Clip(appVersion))).ConfigureAwait(false);
            var removed = false;
            lock (_lock)
            {
                if (Load(userId, deviceId) is { } current)
                {
                    Save(current with
                    {
                        AskedAt = null,
                        SeenAt = null,
                        ApprovedAt = null,
                        PasswordMark = account.PasswordMark,
                        ReturnedAt = Now,
                        ReturnedAlone = alone,
                        Returns = current.Returns + 1,
                    });
                }
                else
                {
                    removed = true;
                }
            }

            if (removed)
            {
                // Removed by an admin in that very moment: their answer stands.
                await _accounts.SignOut(userId, deviceId).ConfigureAwait(false);
                return new(ReturnState.NotTrusted);
            }

            if (alone)
            {
                Tell();
            }

            return new(ReturnState.Done, token);
        }
        finally
        {
            _returning.Release();
        }
    }

    /// <summary>Every trusted device, those waiting for an answer first, then by person and name.</summary>
    public IReadOnlyList<TrustedDeviceView> View()
    {
        List<TrustedDevice> all;
        lock (_lock)
        {
            all = All();
        }

        return all
            .Select(d => (Device: d, Account: _accounts.Find(d.UserId, d.DeviceId)))
            .Where(x => x.Account is not null)
            .Select(x => new TrustedDeviceView(
                x.Device.UserId,
                x.Account!.Name,
                x.Device.DeviceId,
                x.Device.DeviceName,
                x.Device.App,
                x.Device.AddedAt,
                x.Device.Auto && !x.Account.Admin,
                !x.Account.Admin,
                Asking(x.Device) ? x.Device.AskedAt : null,
                x.Device.ApprovedAt is { } at && Now - at < (long)ApprovalLife.TotalMilliseconds,
                x.Device.ReturnedAt,
                x.Device.ReturnedAlone,
                x.Device.Returns))
            .OrderByDescending(v => v.AskedAt is not null && !v.Approved)
            .ThenBy(v => v.UserName, StringComparer.OrdinalIgnoreCase)
            .ThenBy(v => v.DeviceName, StringComparer.OrdinalIgnoreCase)
            .ToList();
    }

    /// <summary>An admin lets a device sign itself back in, or no longer; false when it isn't trusted.</summary>
    public bool SetAuto(Guid userId, string deviceId, bool on)
    {
        var account = _accounts.Find(userId, deviceId);
        if (on && account is { Admin: true })
        {
            throw new TrustedException(Said.It("trusted_admin_asks", "An administrator's device always needs approval."));
        }

        lock (_lock)
        {
            if (account is null || Load(userId, deviceId) is not { } device)
            {
                return false;
            }

            Save(device with { Auto = on, PasswordMark = on ? account.PasswordMark : device.PasswordMark });
            return true;
        }
    }

    /// <summary>An admin approves a device that's asking; false when it isn't.</summary>
    public bool Approve(Guid userId, string deviceId)
    {
        lock (_lock)
        {
            if (Load(userId, deviceId) is not { } device || !Asking(device))
            {
                return false;
            }

            Save(device with { ApprovedAt = Now });
            return true;
        }
    }

    /// <summary>Stops trusting a device; with <paramref name="signOut"/> its sign-in ends too. False when it wasn't trusted.</summary>
    public async Task<bool> Remove(Guid userId, string deviceId, bool signOut)
    {
        lock (_lock)
        {
            if (Load(userId, deviceId) is not { } device)
            {
                return false;
            }

            Delete(device);
        }

        if (signOut)
        {
            await _accounts.SignOut(userId, deviceId).ConfigureAwait(false);
        }

        return true;
    }

    /// <inheritdoc />
    public void Dispose() => _returning.Dispose();

    private static bool SamePassword(TrustedDevice device, TrustedAccount account) =>
        CryptographicOperations.FixedTimeEquals(Encoding.UTF8.GetBytes(device.PasswordMark), Encoding.UTF8.GetBytes(account.PasswordMark));

    private static bool GoodKey(string? publicKey)
    {
        if (string.IsNullOrEmpty(publicKey) || publicKey.Length > MaxKeyLength)
        {
            return false;
        }

        try
        {
            using var key = Read(publicKey);
            return key.KeySize == 256;
        }
        catch (Exception e) when (e is FormatException or CryptographicException)
        {
            return false;
        }
    }

    private static bool Verifies(string publicKey, byte[] message, string signature)
    {
        try
        {
            using var key = Read(publicKey);
            return key.VerifyData(message, Convert.FromBase64String(signature), HashAlgorithmName.SHA256, DSASignatureFormat.Rfc3279DerSequence);
        }
        catch (Exception e) when (e is FormatException or CryptographicException)
        {
            return false;
        }
    }

    private static ECDsa Read(string publicKey)
    {
        var key = ECDsa.Create();
        try
        {
            key.ImportSubjectPublicKeyInfo(Convert.FromBase64String(publicKey), out _);
            return key;
        }
        catch
        {
            key.Dispose();
            throw;
        }
    }

    private static string Clip(string? text) => text is null ? string.Empty : text.Length > 200 ? text[..200] : text;

    private static string Key(Guid userId, string deviceId) => userId.ToString("N") + "|" + deviceId;

    private bool Asking(TrustedDevice d) => d.AskedAt is not null && Now - d.SeenAt < (long)AskLife.TotalMilliseconds;

    private string Seal(Guid userId, string deviceId, string body) =>
        Convert.ToHexString(HMACSHA256.HashData(_nonceKey, Message(userId, deviceId, body)));

    private bool Fresh(Guid userId, string deviceId, string nonce)
    {
        var cut = nonce.LastIndexOf('.');
        if (cut <= 0 || !CryptographicOperations.FixedTimeEquals(Encoding.UTF8.GetBytes(nonce[(cut + 1)..]), Encoding.UTF8.GetBytes(Seal(userId, deviceId, nonce[..cut]))))
        {
            return false;
        }

        return long.TryParse(nonce[..nonce.IndexOf('.', StringComparison.Ordinal)], out var at) && Now - at < (long)NonceLife.TotalMilliseconds;
    }

    private void PruneUsed()
    {
        foreach (var (nonce, at) in _used)
        {
            if (Now - at > (long)NonceLife.TotalMilliseconds)
            {
                _used.TryRemove(nonce, out _);
            }
        }
    }

    private void Tell() => News?.Invoke(_accounts.Admins());

    /// <summary>Everyone with a trusted device, or one waiting to be.</summary>
    public IReadOnlyCollection<Guid> People() => All().Select(d => d.UserId).ToHashSet();

    /// <summary>Lets go of every device of a person (their account is deleted, and its sign-ins with it).</summary>
    public void Forget(Guid userId)
    {
        lock (_lock)
        {
            foreach (var d in All().Where(d => d.UserId == userId))
            {
                Delete(d);
            }
        }
    }

    private TrustedDevice? Load(Guid userId, string deviceId) =>
        _db.Record(Kind, "all", Key(userId, deviceId)) is { } json ? DbDiaryStorage.Read<TrustedDevice>(json) : null;

    private List<TrustedDevice> All() => _db.Records(Kind, "all").Select(r => DbDiaryStorage.Read<TrustedDevice>(r.Value)).OfType<TrustedDevice>().ToList();

    private void Save(TrustedDevice d) => _db.PutRecord(Kind, "all", Key(d.UserId, d.DeviceId), JsonSerializer.Serialize(d), d.AddedAt);

    private void Delete(TrustedDevice d) => _db.DeleteRecord(Kind, "all", Key(d.UserId, d.DeviceId));
}
