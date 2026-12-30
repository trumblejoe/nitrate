using System.Globalization;
using System.Text.Json;
using Raven.Companion.Storage;

namespace Raven.Companion.Channels;

/// <summary>
/// The channels in the plugin's database, a row for each; one that can't be read costs only itself, and
/// stays as it is. Until December 2026 each was a file, which is moved in and kept for <see cref="KeepFiles"/>,
/// so the logic before finds its channels when a swap goes back to it; what that changes is newer than the
/// row, and is taken in again.
/// </summary>
public class DbChannelStorage : IChannelStorage
{
    /// <summary>How long the files are kept after they were moved in.</summary>
    public static readonly TimeSpan KeepFiles = TimeSpan.FromDays(7);

    private const string Kind = "channel";
    private const string Owner = "all";
    private const string StateKind = "state";
    private const string MovedKey = "channels.moved";
    private readonly CompanionDb _db;
    private readonly string _dir;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="DbChannelStorage"/> class ([dir]: where the files were).</summary>
    public DbChannelStorage(CompanionDb db, string dir, TimeProvider time)
    {
        _db = db;
        _dir = dir;
        _time = time;
    }

    private long Now => _time.GetUtcNow().ToUnixTimeMilliseconds();

    /// <inheritdoc />
    public IEnumerable<StoredChannel> LoadAll()
    {
        var rows = _db.Records(Kind, Owner);
        var channels = rows.Select(r => Read(r.Value)).OfType<StoredChannel>().ToDictionary(c => c.Id);
        if (Directory.Exists(_dir))
        {
            TakeIn(channels, rows.ToDictionary(r => r.Key, r => r.Value));
        }

        return channels.Values.ToList();
    }

    /// <inheritdoc />
    public void Save(StoredChannel channel) => _db.PutRecord(Kind, Owner, channel.Id.ToString("N"), JsonSerializer.Serialize(channel), Now);

    /// <inheritdoc />
    public void Delete(Guid id)
    {
        // The file first: with only that left, the channel would be back at the next start.
        if (Directory.Exists(_dir))
        {
            File.Delete(Path.Combine(_dir, id.ToString("N") + ".json"));
        }

        _db.DeleteRecord(Kind, Owner, id.ToString("N"));
    }

    private void TakeIn(Dictionary<Guid, StoredChannel> channels, Dictionary<string, string> rows)
    {
        var written = _db.Rows("SELECT key, CAST(at AS TEXT) FROM records WHERE kind = $k", ("$k", Kind)).ToDictionary(r => r.Key, r => long.Parse(r.Value, CultureInfo.InvariantCulture));
        var taken = new List<StoredChannel>();
        var done = new List<string>();
        foreach (var file in Directory.EnumerateFiles(_dir, "*.json"))
        {
            StoredChannel? channel;
            try
            {
                channel = Read(File.ReadAllText(file));
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                continue;
            }

            if (channel is null)
            {
                // Left alone rather than lost.
                continue;
            }

            done.Add(file);
            var changed = new DateTimeOffset(File.GetLastWriteTimeUtc(file)).ToUnixTimeMilliseconds();
            if (!channels.ContainsKey(channel.Id) || changed > written.GetValueOrDefault(channel.Id.ToString("N")))
            {
                taken.Add(channel);
            }
        }

        if (taken.Count > 0)
        {
            // An automatic channel the logic before made anew takes the place of the one here.
            var anew = taken.Select(c => c.Automatic).OfType<string>().ToHashSet();
            var ids = taken.Select(c => c.Id).ToHashSet();
            var replaced = channels.Values.Where(c => c.Automatic is { } key && anew.Contains(key) && !ids.Contains(c.Id)).Select(c => c.Id).ToList();
            foreach (var c in taken)
            {
                var key = c.Id.ToString("N");
                if (!channels.ContainsKey(c.Id) && rows.TryGetValue(key, out var damaged))
                {
                    _db.SetAside(Kind, Owner, key, damaged, Now);
                }

                channels[c.Id] = c;
            }

            _db.WriteRecords(taken.Select(c => (Kind, Owner, c.Id.ToString("N"), JsonSerializer.Serialize(c), Now)).ToList(), replaced.Select(id => (Kind, Owner, id.ToString("N"))).ToList());
            foreach (var id in replaced)
            {
                channels.Remove(id);
                var file = Path.Combine(_dir, id.ToString("N") + ".json");
                File.Delete(file);
                done.Remove(file);
            }

            _db.PutPair(StateKind, MovedKey, Now.ToString(CultureInfo.InvariantCulture));
        }
        else if (long.TryParse(_db.Pair(StateKind, MovedKey), out var moved) && Now - moved >= (long)KeepFiles.TotalMilliseconds)
        {
            done.ForEach(File.Delete);
            if (!Directory.EnumerateFileSystemEntries(_dir).Any())
            {
                Directory.Delete(_dir);
            }
        }
    }

    private static StoredChannel? Read(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<StoredChannel>(json) is { } c && c.Id != Guid.Empty ? c : null;
        }
        catch (JsonException)
        {
            return null;
        }
    }
}
