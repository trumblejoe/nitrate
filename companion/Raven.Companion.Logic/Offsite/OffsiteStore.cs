using System.Text.Json;

namespace Raven.Companion.Offsite;

/// <summary>What's needed to make backups, and how the last went.</summary>
/// <param name="Repository">owner/name.</param>
/// <param name="Token">Its token.</param>
/// <param name="Key">What the passphrase comes to.</param>
/// <param name="Since">When it was set up, ms.</param>
/// <param name="Waits">There were backups already as it was set up: the first is made a week later, or when asked, so one of them can be restored first.</param>
/// <param name="Last">The last backup made.</param>
/// <param name="FailedAt">When the last try failed, since that; ms.</param>
/// <param name="Problem">Why.</param>
public record OffsiteSetup(string Repository, string Token, SealKey Key, long Since, bool Waits = false, OffsiteFile? Last = null, long? FailedAt = null, Said? Problem = null);

/// <summary>
/// Keeps the setup in a file of its own beside the database, readable by the server's account only: never
/// in the database, whose copies and backups would carry the token along. Only the token and the
/// passphrase's key are kept, never the passphrase.
/// </summary>
public class OffsiteStore(string folder)
{
    private readonly string _path = Path.Combine(folder, "offsite.json");
    private readonly object _lock = new();

    /// <summary>The setup; null when there's none (or it can't be read).</summary>
    public OffsiteSetup? Read()
    {
        lock (_lock)
        {
            try
            {
                return File.Exists(_path) ? JsonSerializer.Deserialize<OffsiteSetup>(File.ReadAllText(_path)) : null;
            }
            catch (JsonException)
            {
                return null;
            }
        }
    }

    /// <summary>Keeps [setup]; null forgets it, token and key included.</summary>
    public void Write(OffsiteSetup? setup)
    {
        lock (_lock)
        {
            if (setup is null)
            {
                File.Delete(_path);
                return;
            }

            Directory.CreateDirectory(folder);
            var making = _path + ".tmp";
            File.Delete(making);
            var options = new FileStreamOptions { Mode = FileMode.CreateNew, Access = FileAccess.Write };
            if (!OperatingSystem.IsWindows())
            {
                options.UnixCreateMode = UnixFileMode.UserRead | UnixFileMode.UserWrite;
            }

            using (var file = new FileStream(making, options))
            {
                JsonSerializer.Serialize(file, setup);
            }

            File.Move(making, _path, overwrite: true);
        }
    }

    /// <summary>Changes the setup, if it's still the one for [since] (not set up anew meanwhile).</summary>
    public void Change(long since, Func<OffsiteSetup, OffsiteSetup> change)
    {
        lock (_lock)
        {
            if (Read() is { } now && now.Since == since)
            {
                Write(change(now));
            }
        }
    }
}
