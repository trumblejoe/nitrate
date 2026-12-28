using System.Security.Cryptography;

namespace Nitrate.Companion.Handover;

/// <summary>A device waiting for a sign-in, as the same person's other devices see it.</summary>
/// <param name="DeviceId">Where to send it.</param>
/// <param name="DeviceName">Its name.</param>
/// <param name="PublicKey">What to lock it with (RSA, SubjectPublicKeyInfo, base64).</param>
public record HandoverAsk(string DeviceId, string DeviceName, string PublicKey);

/// <summary>Refused, and why.</summary>
public class HandoverException(Said said) : SaidException(said);

/// <summary>
/// Passes a sign-in to another service from someone's phone to their TV. The phone locks it with a key
/// only the TV can open, and checks that key against the code on the TV's screen, so nothing here can
/// read it or put another key in its place unnoticed. Kept in memory only, for minutes, and handed over once.
/// </summary>
public sealed class SignInHandover(TimeProvider time)
{
    /// <summary>How long a device waits, and how long what it was sent waits for it.</summary>
    public static readonly TimeSpan Life = TimeSpan.FromMinutes(10);

    private const int MaxDevices = 500;
    private const int MaxPerUser = 10;
    private const int MaxKeyLength = 1_000;
    private const int MaxSealedLength = 8_000;
    private readonly object _lock = new();
    private readonly Dictionary<(Guid User, string Device), Waiting> _waiting = new();

    /// <summary><paramref name="userId"/>'s device waits for a sign-in, locked with <paramref name="publicKey"/>; asking again starts over.</summary>
    public void Ask(Guid userId, string deviceId, string deviceName, string publicKey)
    {
        if (!GoodKey(publicKey))
        {
            throw new HandoverException(Said.It("trusted_bad_key", "The device's key cannot be read."));
        }

        lock (_lock)
        {
            Prune();
            _waiting.Remove((userId, deviceId));
            if (_waiting.Count >= MaxDevices || _waiting.Keys.Count(k => k.User == userId) >= MaxPerUser)
            {
                throw new HandoverException(Said.It("handover_too_many", "Too many devices are waiting for a sign-in. Try again in a few minutes."));
            }

            _waiting[(userId, deviceId)] = new(deviceName.Length > 200 ? deviceName[..200] : deviceName, publicKey, time.GetUtcNow(), null);
        }
    }

    /// <summary>The devices of <paramref name="userId"/> still waiting.</summary>
    public IReadOnlyList<HandoverAsk> Asking(Guid userId)
    {
        lock (_lock)
        {
            Prune();
            return _waiting.Where(w => w.Key.User == userId && w.Value.Sealed is null).Select(w => new HandoverAsk(w.Key.Device, w.Value.DeviceName, w.Value.PublicKey)).ToList();
        }
    }

    /// <summary>Leaves the locked sign-in for one of <paramref name="userId"/>'s own devices; false when it isn't waiting for one.</summary>
    public bool Give(Guid userId, string deviceId, string sealedText)
    {
        if (string.IsNullOrEmpty(sealedText) || sealedText.Length > MaxSealedLength)
        {
            throw new HandoverException(Said.It("handover_unreadable", "The sign-in cannot be sent."));
        }

        lock (_lock)
        {
            Prune();
            if (!_waiting.TryGetValue((userId, deviceId), out var waiting) || waiting.Sealed is not null)
            {
                return false;
            }

            _waiting[(userId, deviceId)] = waiting with { Sealed = sealedText };
            return true;
        }
    }

    /// <summary>What was left for the device, which is then gone from here; null while there's nothing.</summary>
    public string? Take(Guid userId, string deviceId)
    {
        lock (_lock)
        {
            Prune();
            if (_waiting.GetValueOrDefault((userId, deviceId))?.Sealed is not { } text)
            {
                return null;
            }

            _waiting.Remove((userId, deviceId));
            return text;
        }
    }

    /// <summary>The device no longer waits.</summary>
    public void Stop(Guid userId, string deviceId)
    {
        lock (_lock)
        {
            _waiting.Remove((userId, deviceId));
        }
    }

    private static bool GoodKey(string publicKey)
    {
        if (publicKey.Length is 0 or > MaxKeyLength)
        {
            return false;
        }

        try
        {
            using var key = RSA.Create();
            key.ImportSubjectPublicKeyInfo(Convert.FromBase64String(publicKey), out _);
            return key.KeySize >= 2048;
        }
        catch (Exception e) when (e is FormatException or CryptographicException)
        {
            return false;
        }
    }

    private void Prune()
    {
        var now = time.GetUtcNow();
        foreach (var gone in _waiting.Where(w => now - w.Value.Since >= Life).Select(w => w.Key).ToList())
        {
            _waiting.Remove(gone);
        }
    }

    private sealed record Waiting(string DeviceName, string PublicKey, DateTimeOffset Since, string? Sealed);
}
