using System.Globalization;
using System.Text;
using System.Text.Json;
using Raven.Companion.Storage;

namespace Raven.Companion.WatchOrders;

/// <summary>
/// Watch orders made on this server, a row for each in the plugin's database, holding the text of a list file
/// like the others', so everything that works for those works for these: a copy for each user, breaks,
/// Recommended, matching by database id. One that can't be read stays as it is. Until January 2027 each was a
/// file; those (and one put in the folder by hand, or carried over from the old plugin) are moved in and kept
/// for <see cref="KeepFiles"/>, so the logic before finds its lists when a swap goes back to it. What that
/// changes is newer than the row, and is taken in again.
/// </summary>
public class OwnLists
{
    /// <summary>How long the files are kept after they were moved in.</summary>
    public static readonly TimeSpan KeepFiles = TimeSpan.FromDays(7);

    private const string Kind = "own-order";
    private const string Owner = "all";
    private const string StateKind = "state";
    private const string MovedKey = "own-orders.moved";
    private readonly CompanionDb _db;
    private readonly TimeProvider _time;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="OwnLists"/> class ([folder]: where the files were).</summary>
    public OwnLists(CompanionDb db, string folder, TimeProvider time)
    {
        _db = db;
        Folder = folder;
        _time = time;
    }

    /// <summary>Where files are moved in from.</summary>
    public string Folder { get; }

    private long Now => _time.GetUtcNow().ToUnixTimeMilliseconds();

    /// <summary>An id for a new list.</summary>
    public static string NewId() => Guid.NewGuid().ToString("D");

    /// <summary>Every list that can be read.</summary>
    public IReadOnlyList<WatchOrderList> Load()
    {
        lock (_lock)
        {
            if (Directory.Exists(Folder))
            {
                TakeIn();
            }

            return _db.Records(Kind, Owner).Select(r => Read(r.Value)?.List).OfType<WatchOrderList>().ToList();
        }
    }

    /// <summary>The list's lines (without its name and description), or null if there's no such list.</summary>
    public IReadOnlyList<string>? Lines(string id) =>
        _db.Record(Kind, Owner, Key(id)) is { } json && Read(json) is { } kept
            ? kept.Text.Split('\n').Select(l => l.TrimEnd('\r')).Where(l => l.Trim().Length > 0 && !IsHeader(l)).ToList()
            : null;

    /// <summary>Checks the list and saves it.</summary>
    /// <exception cref="InvalidDataException">A line isn't understood, or there's nothing in it.</exception>
    public WatchOrderList Save(string id, string name, string? description, IEnumerable<string> lines)
    {
        var key = Key(id);
        name = OneLine(name);
        description = OneLine(description ?? string.Empty);
        var text = new StringBuilder().Append(ListFile.IdLine).Append(' ').Append(id).Append("\nplaylist: ").Append(name).Append('\n');
        if (description.Length > 0)
        {
            text.Append("description: ").Append(description).Append('\n');
        }

        foreach (var line in lines.Select(OneLine).Where(l => l.Length > 0))
        {
            if (IsHeader(line))
            {
                throw new InvalidDataException("Only shows, episodes, movies and breaks can be in a list.");
            }

            text.Append(line).Append('\n');
        }

        var list = ListFile.Parse(text.ToString()) with { Own = true };
        if (list.Entries.Count == 0)
        {
            throw new InvalidDataException("Add at least one movie or episode.");
        }

        lock (_lock)
        {
            _db.PutRecord(Kind, Owner, key, JsonSerializer.Serialize(new Stored(text.ToString())), Now);
        }

        return list;
    }

    /// <summary>Deletes a list.</summary>
    public void Delete(string id)
    {
        lock (_lock)
        {
            // The files first: with only one of them left, the list would be back.
            foreach (var file in Files().Where(f => Key(f.List.Id) == Key(id)))
            {
                File.Delete(file.Path);
            }

            _db.DeleteRecord(Kind, Owner, Key(id));
        }
    }

    private static string Key(string id) => Guid.Parse(id).ToString("N");

    private void TakeIn()
    {
        var files = Files();
        var rows = _db.Records(Kind, Owner).ToDictionary(r => r.Key, r => r.Value);
        var written = _db.Rows("SELECT key, CAST(at AS TEXT) FROM records WHERE kind = $k", ("$k", Kind)).ToDictionary(r => r.Key, r => long.Parse(r.Value, CultureInfo.InvariantCulture));

        // Two files of one list: the one changed last.
        var taken = files.GroupBy(f => Key(f.List.Id)).Select(g => (g.Key, File: g.MaxBy(f => f.Changed)))
            .Where(f => !rows.TryGetValue(f.Key, out var row) || Read(row) is null || f.File.Changed > written[f.Key]).ToList();
        if (taken.Count > 0)
        {
            foreach (var (key, _) in taken)
            {
                if (rows.TryGetValue(key, out var row) && Read(row) is null)
                {
                    _db.SetAside(Kind, Owner, key, row, Now);
                }
            }

            // Never older than its file, which would be taken in again over what's changed here.
            _db.WriteRecords(taken.Select(f => (Kind, Owner, f.Key, JsonSerializer.Serialize(new Stored(f.File.Text)), Math.Max(Now, f.File.Changed))).ToList(), []);
            _db.PutPair(StateKind, MovedKey, Now.ToString(CultureInfo.InvariantCulture));
        }
        else if (long.TryParse(_db.Pair(StateKind, MovedKey), out var moved) && Now - moved >= (long)KeepFiles.TotalMilliseconds)
        {
            try
            {
                files.ForEach(f => File.Delete(f.Path));
                if (!Directory.EnumerateFileSystemEntries(Folder).Any())
                {
                    Directory.Delete(Folder);
                }
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                // Tried again at the next look; the lists are in the database.
            }
        }
    }

    private List<(string Path, string Text, WatchOrderList List, long Changed)> Files()
    {
        var lists = new List<(string, string, WatchOrderList, long)>();
        foreach (var file in Directory.Exists(Folder) ? Directory.GetFiles(Folder, "*.txt") : [])
        {
            try
            {
                var text = File.ReadAllText(file);
                var list = ListFile.Parse(text);
                if (list.Id.Length == 0)
                {
                    // Made with the old plugin, or put here by hand: it gets its id now, for good.
                    list = list with { Id = NewId() };
                    text = $"{ListFile.IdLine} {list.Id}\n{text}";
                    File.WriteAllText(file, text);
                }

                lists.Add((file, text, list, new DateTimeOffset(File.GetLastWriteTimeUtc(file)).ToUnixTimeMilliseconds()));
            }
            catch (Exception ex) when (ex is IOException or InvalidDataException or UnauthorizedAccessException)
            {
                // One that can't be read is left alone; its playlists stay as they are.
            }
        }

        return lists;
    }

    private static (string Text, WatchOrderList List)? Read(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<Stored>(json) is { Text: { } text } && ListFile.Parse(text) is { Id.Length: > 0 } list ? (text, list with { Own = true }) : null;
        }
        catch (Exception e) when (e is JsonException or InvalidDataException)
        {
            return null;
        }
    }

    private static bool IsHeader(string line)
    {
        line = line.TrimStart();
        return line.StartsWith('#')
            || new[] { "playlist:", "description:", "updates:", "upcoming:", "breaks:" }.Any(h => line.StartsWith(h, StringComparison.OrdinalIgnoreCase));
    }

    private static string OneLine(string s) => string.Join(' ', s.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));

    private sealed record Stored(string? Text);
}
