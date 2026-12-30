using System.Text.Json;

namespace Raven.Companion.Scripts;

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
