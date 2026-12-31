using System.Globalization;
using Microsoft.Data.Sqlite;
using Raven.Companion.Storage;

namespace Raven.Companion.Offsite;

/// <summary>
/// A database waiting beside the plugin's own (<c>companion.db.restore</c>) to take its place as the server
/// next starts: never while it's in use, a swap of the logic included. The one it replaces is kept beside it
/// for <see cref="KeepReplaced"/>.
/// </summary>
public static class PendingRestore
{
    /// <summary>How long the replaced database is kept.</summary>
    public static readonly TimeSpan KeepReplaced = TimeSpan.FromDays(30);

    private const string Replaced = ".before-restore-";

    /// <summary>Where one waits for the database at [path].</summary>
    public static string For(string path) => path + ".restore";

    /// <summary>Puts [from] there to wait.</summary>
    public static void Stage(string from, string path, DateTimeOffset now)
    {
        File.SetLastWriteTimeUtc(from, now.UtcDateTime);
        File.Move(from, For(path), overwrite: true);
    }

    /// <summary>Puts the waiting one in the database's place, if it was there before the server started. Only with no connection open.</summary>
    public static bool Apply(string path, DateTimeOffset serverStarted)
    {
        var waiting = For(path);
        if (!File.Exists(waiting) || File.GetLastWriteTimeUtc(waiting) >= serverStarted.UtcDateTime)
        {
            return false;
        }

        if (!DatabaseCopies.IsWhole(waiting))
        {
            File.Delete(waiting);
            return false;
        }

        var aside = path + Replaced + serverStarted.UtcDateTime.ToString("yyyyMMdd-HHmmss", CultureInfo.InvariantCulture);
        foreach (var end in new[] { "-wal", "-shm", string.Empty })
        {
            if (File.Exists(path + end))
            {
                File.Move(path + end, aside + end, overwrite: true);
            }
        }

        File.Move(waiting, path);
        return true;
    }

    /// <summary>Lets go of databases replaced long ago.</summary>
    public static void Tidy(string path, DateTimeOffset now)
    {
        foreach (var file in Directory.EnumerateFiles(Path.GetDirectoryName(path)!, Path.GetFileName(path) + Replaced + "*").ToList())
        {
            var stamp = Path.GetFileName(file)[(Path.GetFileName(path).Length + Replaced.Length)..].Split('-');
            if (DateTimeOffset.TryParseExact(string.Join('-', stamp.Take(2)), "yyyyMMdd-HHmmss", CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var at) && now - at > KeepReplaced)
            {
                File.Delete(file);
            }
        }
    }

    /// <summary>The version of the layout of the database at [path].</summary>
    public static long Version(string path)
    {
        using var db = Open(path);
        using var ask = db.CreateCommand();
        ask.CommandText = "PRAGMA user_version";
        return (long)ask.ExecuteScalar()!;
    }

    /// <summary>
    /// Writes people's ids here in place of those they had where the database is from, everywhere in it:
    /// an id is random, so its letters mean nothing else.
    /// </summary>
    public static void Rename(string path, IReadOnlyDictionary<Guid, Guid> people)
    {
        if (people.Count == 0)
        {
            return;
        }

        using var db = Open(path);
        using var all = db.BeginTransaction();
        foreach (var (table, column) in TextColumns(db))
        {
            foreach (var (was, now) in people)
            {
                foreach (var form in new[] { "N", "D" })
                {
                    using var change = db.CreateCommand();
                    change.Transaction = all;
                    change.CommandText = $"UPDATE \"{table}\" SET \"{column}\" = replace(\"{column}\", $was, $now) WHERE typeof(\"{column}\") = 'text' AND instr(\"{column}\", $was) > 0";
                    change.Parameters.AddWithValue("$was", was.ToString(form));
                    change.Parameters.AddWithValue("$now", now.ToString(form));
                    change.ExecuteNonQuery();
                }
            }
        }

        all.Commit();
    }

    private static List<(string Table, string Column)> TextColumns(SqliteConnection db)
    {
        using var ask = db.CreateCommand();
        ask.CommandText = "SELECT t.name, c.name FROM sqlite_master t JOIN pragma_table_info(t.name) c WHERE t.type = 'table' AND t.name NOT LIKE 'sqlite_%'";
        using var reader = ask.ExecuteReader();
        var all = new List<(string, string)>();
        while (reader.Read())
        {
            all.Add((reader.GetString(0), reader.GetString(1)));
        }

        return all;
    }

    private static SqliteConnection Open(string path)
    {
        var db = new SqliteConnection(new SqliteConnectionStringBuilder { DataSource = path, Mode = SqliteOpenMode.ReadWrite, Pooling = false }.ToString());
        db.Open();
        return db;
    }
}
