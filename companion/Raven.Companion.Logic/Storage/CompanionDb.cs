using System.Text.Json;
using Microsoft.Data.Sqlite;
using Microsoft.Extensions.Logging;

namespace Raven.Companion.Storage;

/// <summary>
/// The plugin's own database (companion.db in the server's data folder, through the server's own
/// SQLite): what the nightly tasks found per title (intros, credit scenes, files' timing), the intro
/// task's sound fingerprints and the files they couldn't read. One row per title, written when
/// that title is done, instead of a whole JSON file rewritten each time, and one file instead of
/// thousands of small ones. Results from before it are moved in once ([ImportResults], [ImportPrints]).
/// Copied daily (<see cref="DatabaseCopies"/>); one that can't be read at all is replaced by its newest copy as it's opened.
/// </summary>
public sealed class CompanionDb : IDisposable
{
    private static readonly JsonSerializerOptions Json = new() { WriteIndented = false };

    /// <summary>
    /// What brings the database from each version of its layout to the next (SQLite's user_version; 0: before
    /// it was counted). Add a step at the end for a change of layout; never change one that was released.
    /// The logic before must still be able to run on what a step leaves: a swap that fails goes back to it.
    /// </summary>
    private static readonly string[] Layout =
    [
        """
        CREATE TABLE IF NOT EXISTS results(kind TEXT NOT NULL, item TEXT NOT NULL, json TEXT NOT NULL, PRIMARY KEY(kind, item));
        CREATE TABLE IF NOT EXISTS prints(item TEXT NOT NULL, whole INTEGER NOT NULL, version TEXT NOT NULL, data BLOB NOT NULL, PRIMARY KEY(item, whole));
        CREATE TABLE IF NOT EXISTS failures(task TEXT NOT NULL, key TEXT NOT NULL, json TEXT NOT NULL, PRIMARY KEY(task, key));
        CREATE TABLE IF NOT EXISTS pairs(kind TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(kind, key));
        CREATE TABLE IF NOT EXISTS records(kind TEXT NOT NULL, owner TEXT NOT NULL, key TEXT NOT NULL, json TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(kind, owner, key));
        CREATE INDEX IF NOT EXISTS records_at ON records(kind, owner, at);
        """,
    ];

    private readonly object _lock = new();
    private SqliteConnection _db;

    /// <summary>Initializes a new instance of the <see cref="CompanionDb"/> class at [path] (":memory:" for tests).</summary>
    public CompanionDb(string path, ILogger<CompanionDb>? log = null)
        : this(path, log, Layout)
    {
    }

    /// <summary>Initializes a new instance of the <see cref="CompanionDb"/> class whose layout is made by [layout]'s steps.</summary>
    public CompanionDb(string path, ILogger<CompanionDb>? log, IReadOnlyList<string> layout)
    {
        if (path != ":memory:")
        {
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            Copies = new DatabaseCopies(path);
        }

        _db = new SqliteConnection("Data Source=" + path);
        try
        {
            Prepare(layout, log);
        }
        catch (SqliteException e) when (Copies is not null && DatabaseCopies.IsDamage(e))
        {
            // Let go of the file altogether (a pooled connection would keep it open).
            SqliteConnection.ClearPool(_db);
            _db.Dispose();
            var copy = Copies.Restore(DateTimeOffset.UtcNow);
            log?.LogError(e, "Raven Companion: its database was damaged and is kept beside it; carrying on from {Copy}", copy ?? "an empty one, as there was no copy");
            _db = new SqliteConnection("Data Source=" + path);
            Prepare(layout, log);
        }
        catch
        {
            _db.Dispose();
            throw;
        }
    }

    /// <summary>Gets its copies; null for one in memory.</summary>
    public DatabaseCopies? Copies { get; }

    /// <summary>Gets the version of its layout.</summary>
    public long Version
    {
        get
        {
            lock (_lock)
            {
                using var cmd = _db.CreateCommand();
                cmd.CommandText = "PRAGMA user_version";
                return (long)cmd.ExecuteScalar()!;
            }
        }
    }

    /// <summary>Every result of one kind ("intros", "credits", "timing").</summary>
    public Dictionary<Guid, T> Results<T>(string kind)
    {
        var all = new Dictionary<Guid, T>();
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT item, json FROM results WHERE kind = $k";
            cmd.Parameters.AddWithValue("$k", kind);
            using var reader = cmd.ExecuteReader();
            while (reader.Read())
            {
                if (Guid.TryParseExact(reader.GetString(0), "N", out var id) && Read<T>(reader.GetString(1)) is { } value)
                {
                    all[id] = value;
                }
            }
        }

        return all;
    }

    /// <summary>Keeps one title's result.</summary>
    public void PutResult<T>(string kind, Guid item, T value)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "INSERT OR REPLACE INTO results(kind, item, json) VALUES ($k, $i, $j)";
            cmd.Parameters.AddWithValue("$k", kind);
            cmd.Parameters.AddWithValue("$i", item.ToString("N"));
            cmd.Parameters.AddWithValue("$j", JsonSerializer.Serialize(value, Json));
            cmd.ExecuteNonQuery();
        }
    }

    /// <summary>One title's result of one kind, if kept (for kinds too large to hold all in memory).</summary>
    public T? Result<T>(string kind, Guid item)
        where T : class
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT json FROM results WHERE kind = $k AND item = $i";
            cmd.Parameters.AddWithValue("$k", kind);
            cmd.Parameters.AddWithValue("$i", item.ToString("N"));
            return cmd.ExecuteScalar() is string json ? Read<T>(json) : null;
        }
    }

    /// <summary>Forgets results of one kind for [items].</summary>
    public void DeleteResults(string kind, IEnumerable<Guid> items) => DeleteKeys("results", "kind", kind, "item", items.Select(i => i.ToString("N")));

    /// <summary>Moves a JSON file of results (item → result) in, once, and deletes the file.</summary>
    public void ImportResults<T>(string kind, string? jsonPath)
    {
        if (jsonPath is null || !File.Exists(jsonPath))
        {
            return;
        }

        try
        {
            var old = JsonSerializer.Deserialize<Dictionary<Guid, T>>(File.ReadAllText(jsonPath), Json) ?? new();
            lock (_lock)
            {
                using var tx = _db.BeginTransaction();
                foreach (var (item, value) in old)
                {
                    using var cmd = _db.CreateCommand();
                    cmd.Transaction = tx;
                    cmd.CommandText = "INSERT OR IGNORE INTO results(kind, item, json) VALUES ($k, $i, $j)";
                    cmd.Parameters.AddWithValue("$k", kind);
                    cmd.Parameters.AddWithValue("$i", item.ToString("N"));
                    cmd.Parameters.AddWithValue("$j", JsonSerializer.Serialize(value, Json));
                    cmd.ExecuteNonQuery();
                }

                tx.Commit();
            }
        }
        catch (JsonException)
        {
            // Unreadable: its titles are simply read again.
        }

        File.Delete(jsonPath);
    }

    /// <summary>A sound fingerprint taken of [version] of [item]'s file ([whole]: all its sound), if kept.</summary>
    public uint[]? Print(Guid item, bool whole, string version)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT data FROM prints WHERE item = $i AND whole = $w AND version = $v";
            cmd.Parameters.AddWithValue("$i", item.ToString("N"));
            cmd.Parameters.AddWithValue("$w", whole ? 1 : 0);
            cmd.Parameters.AddWithValue("$v", version);
            return cmd.ExecuteScalar() is byte[] bytes ? FromBytes(bytes) : null;
        }
    }

    /// <summary>Keeps a fingerprint (replacing an older version's).</summary>
    public void PutPrint(Guid item, bool whole, string version, uint[] print)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "INSERT OR REPLACE INTO prints(item, whole, version, data) VALUES ($i, $w, $v, $d)";
            cmd.Parameters.AddWithValue("$i", item.ToString("N"));
            cmd.Parameters.AddWithValue("$w", whole ? 1 : 0);
            cmd.Parameters.AddWithValue("$v", version);
            cmd.Parameters.AddWithValue("$d", ToBytes(print));
            cmd.ExecuteNonQuery();
        }
    }

    /// <summary>The titles with a fingerprint of the given sort.</summary>
    public List<Guid> PrintItems(bool whole)
    {
        var ids = new List<Guid>();
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT item FROM prints WHERE whole = $w";
            cmd.Parameters.AddWithValue("$w", whole ? 1 : 0);
            using var reader = cmd.ExecuteReader();
            while (reader.Read())
            {
                if (Guid.TryParseExact(reader.GetString(0), "N", out var id))
                {
                    ids.Add(id);
                }
            }
        }

        return ids;
    }

    /// <summary>Forgets fingerprints of the given sort for [items].</summary>
    public void DeletePrints(bool whole, IEnumerable<Guid> items) => DeleteKeys("prints", "whole", whole ? 1 : 0, "item", items.Select(i => i.ToString("N")));

    /// <summary>
    /// Moves a folder of fingerprint files in (each "&lt;id&gt;.bin" or "&lt;id&gt;.whole.bin": the
    /// version string, a count, then the numbers), once, and deletes them.
    /// </summary>
    public void ImportPrints(string? folder)
    {
        if (folder is null || !Directory.Exists(folder))
        {
            return;
        }

        foreach (var file in Directory.EnumerateFiles(folder, "*.bin").ToList())
        {
            var name = Path.GetFileName(file);
            if (name.Length >= 32 && Guid.TryParseExact(name[..32], "N", out var id))
            {
                try
                {
                    using (var reader = new BinaryReader(File.OpenRead(file)))
                    {
                        var version = reader.ReadString();
                        var print = new uint[reader.ReadInt32()];
                        for (var i = 0; i < print.Length; i++)
                        {
                            print[i] = reader.ReadUInt32();
                        }

                        PutPrint(id, name.EndsWith(".whole.bin", StringComparison.Ordinal), version, print);
                    }
                }
                catch (Exception e) when (e is IOException or EndOfStreamException)
                {
                    // A damaged one is simply taken again.
                }
            }

            File.Delete(file);
        }

        try
        {
            Directory.Delete(folder, false);
        }
        catch (IOException)
        {
            // Something else left in it: leave the folder.
        }
    }

    /// <summary>One task's unreadable files (key → failure as JSON).</summary>
    public Dictionary<string, T> Failures<T>(string task)
    {
        var all = new Dictionary<string, T>();
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT key, json FROM failures WHERE task = $t";
            cmd.Parameters.AddWithValue("$t", task);
            using var reader = cmd.ExecuteReader();
            while (reader.Read())
            {
                if (Read<T>(reader.GetString(1)) is { } value)
                {
                    all[reader.GetString(0)] = value;
                }
            }
        }

        return all;
    }

    /// <summary>Keeps one failure.</summary>
    public void PutFailure<T>(string task, string key, T value)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "INSERT OR REPLACE INTO failures(task, key, json) VALUES ($t, $k, $j)";
            cmd.Parameters.AddWithValue("$t", task);
            cmd.Parameters.AddWithValue("$k", key);
            cmd.Parameters.AddWithValue("$j", JsonSerializer.Serialize(value, Json));
            cmd.ExecuteNonQuery();
        }
    }

    /// <summary>Forgets failures of one task.</summary>
    public void DeleteFailures(string task, IEnumerable<string> keys) => DeleteKeys("failures", "task", task, "key", keys);

    /// <summary>Every key and value of one kind (e.g. "smart-collections": rule → collection).</summary>
    public Dictionary<string, string> Pairs(string kind)
    {
        var all = new Dictionary<string, string>();
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT key, value FROM pairs WHERE kind = $k";
            cmd.Parameters.AddWithValue("$k", kind);
            using var reader = cmd.ExecuteReader();
            while (reader.Read())
            {
                all[reader.GetString(0)] = reader.GetString(1);
            }
        }

        return all;
    }

    /// <summary>One value, or null.</summary>
    public string? Pair(string kind, string key)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT value FROM pairs WHERE kind = $k AND key = $key";
            cmd.Parameters.AddWithValue("$k", kind);
            cmd.Parameters.AddWithValue("$key", key);
            return cmd.ExecuteScalar() as string;
        }
    }

    /// <summary>Keeps one value.</summary>
    public void PutPair(string kind, string key, string value)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "INSERT OR REPLACE INTO pairs(kind, key, value) VALUES ($k, $key, $v)";
            cmd.Parameters.AddWithValue("$k", kind);
            cmd.Parameters.AddWithValue("$key", key);
            cmd.Parameters.AddWithValue("$v", value);
            cmd.ExecuteNonQuery();
        }
    }

    /// <summary>Forgets one value.</summary>
    public void DeletePair(string kind, string key) => DeleteKeys("pairs", "kind", kind, "key", new[] { key });

    /// <summary>One owner's records of a kind (key → JSON), oldest first; every owner's when [owner] is null ("owner|key" → JSON).</summary>
    public List<KeyValuePair<string, string>> Records(string kind, string? owner) => owner is null
        ? Rows("SELECT owner || '|' || key, json FROM records WHERE kind = $k ORDER BY at", ("$k", kind))
        : Rows("SELECT key, json FROM records WHERE kind = $k AND owner = $o ORDER BY at", ("$k", kind), ("$o", owner));

    /// <summary>One record, or null.</summary>
    public string? Record(string kind, string owner, string key) =>
        Rows("SELECT key, json FROM records WHERE kind = $k AND owner = $o AND key = $key", ("$k", kind), ("$o", owner), ("$key", key)).Select(r => r.Value).FirstOrDefault();

    /// <summary>Keeps one record (one row written).</summary>
    public void PutRecord(string kind, string owner, string key, string json, long at) =>
        Execute("INSERT OR REPLACE INTO records(kind, owner, key, json, at) VALUES ($k, $o, $key, $j, $at)", ("$k", kind), ("$o", owner), ("$key", key), ("$j", json), ("$at", at));

    /// <summary>Keeps and forgets several records at once: all of it, or (when it fails) none.</summary>
    public void WriteRecords(IReadOnlyCollection<(string Kind, string Owner, string Key, string Json, long At)> puts, IReadOnlyCollection<(string Kind, string Owner, string Key)> deletes)
    {
        if (puts.Count + deletes.Count == 0)
        {
            return;
        }

        lock (_lock)
        {
            using var tx = _db.BeginTransaction();
            using var cmd = _db.CreateCommand();
            cmd.Transaction = tx;
            var kind = cmd.Parameters.Add("$k", SqliteType.Text);
            var owner = cmd.Parameters.Add("$o", SqliteType.Text);
            var key = cmd.Parameters.Add("$key", SqliteType.Text);
            cmd.CommandText = "DELETE FROM records WHERE kind = $k AND owner = $o AND key = $key";
            foreach (var d in deletes)
            {
                (kind.Value, owner.Value, key.Value) = (d.Kind, d.Owner, d.Key);
                cmd.ExecuteNonQuery();
            }

            var json = cmd.Parameters.Add("$j", SqliteType.Text);
            var at = cmd.Parameters.Add("$at", SqliteType.Integer);
            cmd.CommandText = "INSERT OR REPLACE INTO records(kind, owner, key, json, at) VALUES ($k, $o, $key, $j, $at)";
            foreach (var p in puts)
            {
                (kind.Value, owner.Value, key.Value, json.Value, at.Value) = (p.Kind, p.Owner, p.Key, p.Json, p.At);
                cmd.ExecuteNonQuery();
            }

            tx.Commit();
        }
    }

    /// <summary>Keeps a record that can't be read (kind "damaged") before another takes its place.</summary>
    public void SetAside(string kind, string owner, string key, string json, long at) => PutRecord("damaged", kind + "|" + owner, key, json, at);

    /// <summary>Forgets one record.</summary>
    public void DeleteRecord(string kind, string owner, string key) =>
        Execute("DELETE FROM records WHERE kind = $k AND owner = $o AND key = $key", ("$k", kind), ("$o", owner), ("$key", key));

    /// <summary>Keeps only one owner's [keep] newest records of a kind.</summary>
    public void KeepNewest(string kind, string owner, int keep) =>
        Execute(
            "DELETE FROM records WHERE kind = $k AND owner = $o AND key NOT IN (SELECT key FROM records WHERE kind = $k AND owner = $o ORDER BY at DESC LIMIT $n)",
            ("$k", kind), ("$o", owner), ("$n", keep));

    /// <summary>Forgets every record of a kind written before [beforeAt] (any owner).</summary>
    public void DeleteOlder(string kind, long beforeAt) =>
        Execute("DELETE FROM records WHERE kind = $k AND at < $at", ("$k", kind), ("$at", beforeAt));

    /// <summary>One owner's records of a kind written in [from, to) (key → JSON), oldest first.</summary>
    public List<KeyValuePair<string, string>> RecordsBetween(string kind, string owner, long from, long to) =>
        Rows("SELECT key, json FROM records WHERE kind = $k AND owner = $o AND at >= $f AND at < $t ORDER BY at", ("$k", kind), ("$o", owner), ("$f", from), ("$t", to));

    /// <summary>Every owner's records of a kind written in [from, to) (owner → JSON), oldest first.</summary>
    public List<KeyValuePair<string, string>> EveryonesRecordsBetween(string kind, long from, long to) =>
        Rows("SELECT owner, json FROM records WHERE kind = $k AND at >= $f AND at < $t ORDER BY at", ("$k", kind), ("$f", from), ("$t", to));

    /// <summary>When the oldest record of a kind was written, null with none.</summary>
    public long? FirstRecordAt(string kind)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = "SELECT MIN(at) FROM records WHERE kind = $k";
            cmd.Parameters.AddWithValue("$k", kind);
            return cmd.ExecuteScalar() is long at ? at : null;
        }
    }

    /// <summary>Runs SQL with named parameters (for stores with tables of their own).</summary>
    public void Execute(string sql, params (string Name, object? Value)[] parameters)
    {
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = sql;
            foreach (var (name, value) in parameters)
            {
                cmd.Parameters.AddWithValue(name, value ?? DBNull.Value);
            }

            cmd.ExecuteNonQuery();
        }
    }

    /// <summary>The rows a query gives: its first column (as text) and its second (as text).</summary>
    public List<KeyValuePair<string, string>> Rows(string sql, params (string Name, object? Value)[] parameters)
    {
        var rows = new List<KeyValuePair<string, string>>();
        lock (_lock)
        {
            using var cmd = _db.CreateCommand();
            cmd.CommandText = sql;
            foreach (var (name, value) in parameters)
            {
                cmd.Parameters.AddWithValue(name, value ?? DBNull.Value);
            }

            using var reader = cmd.ExecuteReader();
            while (reader.Read())
            {
                rows.Add(new(Convert.ToString(reader.GetValue(0), System.Globalization.CultureInfo.InvariantCulture) ?? string.Empty, reader.GetString(1)));
            }
        }

        return rows;
    }

    /// <inheritdoc />
    public void Dispose() => _db.Dispose();

    private void DeleteKeys(string table, string groupColumn, object group, string keyColumn, IEnumerable<string> keys)
    {
        var list = keys.ToList();
        if (list.Count == 0)
        {
            return;
        }

        lock (_lock)
        {
            using var tx = _db.BeginTransaction();
            using var cmd = _db.CreateCommand();
            cmd.Transaction = tx;
            cmd.CommandText = $"DELETE FROM {table} WHERE {groupColumn} = $g AND {keyColumn} = $k";
            cmd.Parameters.AddWithValue("$g", group);
            var key = cmd.Parameters.Add("$k", SqliteType.Text);
            foreach (var k in list)
            {
                key.Value = k;
                cmd.ExecuteNonQuery();
            }

            tx.Commit();
        }
    }

    private static T? Read<T>(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<T>(json, Json);
        }
        catch (JsonException)
        {
            return default;
        }
    }

    private static byte[] ToBytes(uint[] print)
    {
        var bytes = new byte[print.Length * 4];
        Buffer.BlockCopy(print, 0, bytes, 0, bytes.Length);
        return bytes;
    }

    private static uint[] FromBytes(byte[] bytes)
    {
        var print = new uint[bytes.Length / 4];
        Buffer.BlockCopy(bytes, 0, print, 0, print.Length * 4);
        return print;
    }

    /// <summary>Opens it and brings its layout up to date, a step at a time, each whole or not at all.</summary>
    private void Prepare(IReadOnlyList<string> layout, ILogger? log)
    {
        _db.Open();
        Exec("PRAGMA journal_mode=WAL");
        var version = Version;
        if (version > 0 && version < layout.Count)
        {
            try
            {
                Copies?.Make(DateTimeOffset.UtcNow);
            }
            catch (SqliteException e) when (DatabaseCopies.IsDamage(e))
            {
                // Damaged in part: what's still there is worth more than going back to an older copy.
                log?.LogError(e, "Raven Companion: part of its database is damaged, so it wasn't copied before its layout changed");
            }
        }

        // One made by a newer logic (gone back from since) is used as it is.
        for (var next = version; next < layout.Count; next++)
        {
            using var tx = _db.BeginTransaction();
            using var cmd = _db.CreateCommand();
            cmd.Transaction = tx;
            cmd.CommandText = layout[(int)next] + "\n;PRAGMA user_version = " + (next + 1).ToString(System.Globalization.CultureInfo.InvariantCulture) + ";";
            cmd.ExecuteNonQuery();
            tx.Commit();
        }
    }

    private void Exec(string sql)
    {
        using var cmd = _db.CreateCommand();
        cmd.CommandText = sql;
        cmd.ExecuteNonQuery();
    }
}
