using System.Text.Json;

namespace Nitrate.Companion.Scripts;

/// <summary>Where shared scripts are kept between server restarts.</summary>
public interface IScriptStorage
{
    /// <summary>Every saved script.</summary>
    IEnumerable<StoredScript> LoadAll();

    /// <summary>Saves one script (whole).</summary>
    void Save(StoredScript script);

    /// <summary>Forgets one script.</summary>
    void Delete(Guid id);

    /// <summary>Adds a change to the script's full history.</summary>
    void AppendLog(Guid id, StoredEdit edit);

    /// <summary>Changes from <paramref name="fromVersion"/> on, oldest first, at most <paramref name="limit"/>.</summary>
    IReadOnlyList<StoredEdit> ReadLog(Guid id, long fromVersion, int limit);

    /// <summary>Forgets a script's history (its checkpoints too).</summary>
    void DeleteLog(Guid id);

    /// <summary>Keeps the script as it was at a version (written again for the same version, it replaces it).</summary>
    void SaveCheckpoint(Guid id, ScriptCheckpoint checkpoint);

    /// <summary>The latest checkpoint at or before <paramref name="version"/>, or null.</summary>
    ScriptCheckpoint? ReadCheckpoint(Guid id, long version);
}

/// <summary>One JSON file per script, in the plugin's data folder.</summary>
public class FileScriptStorage : IScriptStorage
{
    private static readonly JsonSerializerOptions Json = new() { WriteIndented = false };
    private readonly string _dir;

    /// <summary>Initializes a new instance of the <see cref="FileScriptStorage"/> class.</summary>
    public FileScriptStorage(string dir)
    {
        _dir = dir;
        Directory.CreateDirectory(dir);
    }

    /// <inheritdoc />
    public IEnumerable<StoredScript> LoadAll()
    {
        foreach (var file in Directory.EnumerateFiles(_dir, "*.json"))
        {
            StoredScript? script = null;
            try
            {
                script = JsonSerializer.Deserialize<StoredScript>(File.ReadAllText(file), Json);
            }
            catch (JsonException)
            {
                // A damaged file is left alone (and skipped) rather than lost.
            }

            if (script is not null)
            {
                yield return script;
            }
        }
    }

    /// <inheritdoc />
    public void Save(StoredScript script)
    {
        var path = PathOf(script.Id);
        var temp = path + ".tmp";
        File.WriteAllText(temp, JsonSerializer.Serialize(script, Json));
        File.Move(temp, path, overwrite: true);
    }

    /// <inheritdoc />
    public void Delete(Guid id) => File.Delete(PathOf(id));

    /// <inheritdoc />
    public void AppendLog(Guid id, StoredEdit edit) =>
        File.AppendAllText(LogOf(id), JsonSerializer.Serialize(edit, Json) + "\n");

    /// <inheritdoc />
    public IReadOnlyList<StoredEdit> ReadLog(Guid id, long fromVersion, int limit)
    {
        var path = LogOf(id);
        if (!File.Exists(path))
        {
            return Array.Empty<StoredEdit>();
        }

        var result = new List<StoredEdit>();
        foreach (var line in File.ReadLines(path))
        {
            if (line.Length == 0)
            {
                continue;
            }

            StoredEdit? edit;
            try
            {
                edit = JsonSerializer.Deserialize<StoredEdit>(line, Json);
            }
            catch (JsonException)
            {
                // A line cut short (the server stopped mid-write) is skipped.
                continue;
            }

            if (edit is not null && edit.Version >= fromVersion)
            {
                result.Add(edit);
                if (result.Count >= limit)
                {
                    break;
                }
            }
        }

        return result;
    }

    /// <inheritdoc />
    public void DeleteLog(Guid id)
    {
        File.Delete(LogOf(id));
        File.Delete(CheckpointsOf(id));
    }

    /// <inheritdoc />
    public void SaveCheckpoint(Guid id, ScriptCheckpoint checkpoint) =>
        File.AppendAllText(CheckpointsOf(id), JsonSerializer.Serialize(checkpoint, Json) + "\n");

    /// <inheritdoc />
    public ScriptCheckpoint? ReadCheckpoint(Guid id, long version)
    {
        var path = CheckpointsOf(id);
        if (!File.Exists(path))
        {
            return null;
        }

        ScriptCheckpoint? best = null;
        foreach (var line in File.ReadLines(path))
        {
            try
            {
                if (line.Length > 0 && JsonSerializer.Deserialize<ScriptCheckpoint>(line, Json) is { } c && c.Version <= version && c.Version > (best?.Version ?? -1))
                {
                    best = c;
                }
            }
            catch (JsonException)
            {
                // A line cut short is skipped.
            }
        }

        return best;
    }

    private string CheckpointsOf(Guid id) => Path.Combine(_dir, id.ToString("N") + ".checkpoints");

    private string PathOf(Guid id) => Path.Combine(_dir, id.ToString("N") + ".json");

    private string LogOf(Guid id) => Path.Combine(_dir, id.ToString("N") + ".log");
}

/// <summary>Keeps scripts in memory only (tests).</summary>
public class MemoryScriptStorage : IScriptStorage
{
    /// <summary>Gets what's been saved, by id, as JSON (so tests see what a file would hold).</summary>
    public Dictionary<Guid, string> Saved { get; } = new();

    /// <inheritdoc />
    public IEnumerable<StoredScript> LoadAll() => Saved.Values.Select(s => JsonSerializer.Deserialize<StoredScript>(s)!).ToList();

    /// <inheritdoc />
    public void Save(StoredScript script) => Saved[script.Id] = JsonSerializer.Serialize(script);

    /// <inheritdoc />
    public void Delete(Guid id) => Saved.Remove(id);

    /// <summary>Gets each script's full history, as JSON lines.</summary>
    public Dictionary<Guid, List<string>> Logs { get; } = new();

    /// <inheritdoc />
    public void AppendLog(Guid id, StoredEdit edit)
    {
        if (!Logs.TryGetValue(id, out var log))
        {
            Logs[id] = log = new List<string>();
        }

        log.Add(JsonSerializer.Serialize(edit));
    }

    /// <inheritdoc />
    public IReadOnlyList<StoredEdit> ReadLog(Guid id, long fromVersion, int limit) =>
        (Logs.TryGetValue(id, out var log) ? log : new List<string>())
            .Select(l => JsonSerializer.Deserialize<StoredEdit>(l)!).Where(e => e.Version >= fromVersion).Take(limit).ToList();

    /// <inheritdoc />
    public void DeleteLog(Guid id)
    {
        Logs.Remove(id);
        Checkpoints.Remove(id);
    }

    /// <summary>Gets each script's checkpoints, by version, as JSON.</summary>
    public Dictionary<Guid, SortedDictionary<long, string>> Checkpoints { get; } = new();

    /// <inheritdoc />
    public void SaveCheckpoint(Guid id, ScriptCheckpoint checkpoint)
    {
        if (!Checkpoints.TryGetValue(id, out var all))
        {
            Checkpoints[id] = all = new SortedDictionary<long, string>();
        }

        all[checkpoint.Version] = JsonSerializer.Serialize(checkpoint);
    }

    /// <inheritdoc />
    public ScriptCheckpoint? ReadCheckpoint(Guid id, long version) =>
        Checkpoints.TryGetValue(id, out var all) && all.Where(kv => kv.Key <= version).Select(kv => kv.Value).LastOrDefault() is { } json
            ? JsonSerializer.Deserialize<ScriptCheckpoint>(json)
            : null;
}
