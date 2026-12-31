using System.Globalization;
using Microsoft.Data.Sqlite;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Raven.Companion.Storage;

/// <summary>
/// Copies of the plugin's database, in "backups" beside it: the newest <see cref="Kept"/>, made once a
/// day (<see cref="DatabaseCopier"/>) and before its layout changes. Each holds everything but the sound
/// fingerprints (by far the largest part, and taken again from the files when missing). A copy counts
/// only once it's whole and checked, so a damaged database never pushes a good copy out.
/// </summary>
public sealed class DatabaseCopies
{
    /// <summary>How many are kept.</summary>
    public const int Kept = 5;

    /// <summary>What isn't copied: large, and made again by the nightly tasks.</summary>
    private const string LeftOut = "prints";

    private const string Stamp = "yyyyMMdd-HHmmssfff";
    private readonly string _path;
    private readonly string _folder;

    /// <summary>Initializes a new instance of the <see cref="DatabaseCopies"/> class for the database at [path].</summary>
    public DatabaseCopies(string path)
    {
        _path = path;
        _folder = Path.Combine(Path.GetDirectoryName(path)!, "backups");
    }

    /// <summary>The copies, newest first.</summary>
    public IReadOnlyList<string> All() => Directory.Exists(_folder)
        ? Directory.EnumerateFiles(_folder, "companion-*.db").OrderByDescending(f => f, StringComparer.Ordinal).ToList()
        : Array.Empty<string>();

    /// <summary>When the newest was made, null with none.</summary>
    public DateTimeOffset? NewestAt() => All().Select(AtOf).FirstOrDefault(at => at is not null);

    /// <summary>
    /// Makes a copy as the database is at this moment, through a connection of its own: the plugin
    /// goes on reading and writing meanwhile. Throws when the database can't be read through, leaving
    /// the earlier copies as they were.
    /// </summary>
    public string Make(DateTimeOffset now, CancellationToken cancellationToken = default)
    {
        Directory.CreateDirectory(_folder);
        var path = Path.Combine(_folder, "companion-" + now.UtcDateTime.ToString(Stamp, CultureInfo.InvariantCulture) + ".db");
        var making = path + ".tmp";

        // What a stop part-way through an earlier one left.
        foreach (var left in Directory.EnumerateFiles(_folder, "*.tmp*").ToList())
        {
            File.Delete(left);
        }

        try
        {
            Fill(making, cancellationToken);
            if (!IsWhole(making))
            {
                throw new IOException("The copy of the database couldn't be read back"); // English on purpose: only the log reads it
            }

            File.Move(making, path, overwrite: true);
        }
        catch
        {
            File.Delete(making);
            throw;
        }

        foreach (var old in All().Skip(Kept))
        {
            File.Delete(old);
        }

        return path;
    }

    /// <summary>
    /// Puts the newest whole copy in the damaged database's place, which is kept beside it (".damaged-…")
    /// for a look. Gives back the copy used; null when there was none (the database then starts empty).
    /// Only with no connection open.
    /// </summary>
    public string? Restore(DateTimeOffset now)
    {
        var aside = _path + ".damaged-" + now.UtcDateTime.ToString(Stamp, CultureInfo.InvariantCulture);
        foreach (var end in new[] { string.Empty, "-wal", "-shm" })
        {
            if (File.Exists(_path + end))
            {
                File.Move(_path + end, aside + end);
            }
        }

        if (All().FirstOrDefault(IsWhole) is not { } copy)
        {
            return null;
        }

        File.Copy(copy, _path);
        return copy;
    }

    /// <summary>Whether [e] says the file itself is damaged, rather than busy, locked or out of reach.</summary>
    internal static bool IsDamage(SqliteException e) => e.SqliteErrorCode is 11 or 26; // SQLITE_CORRUPT, SQLITE_NOTADB

    private static SqliteConnection Open(string path, SqliteOpenMode mode)
    {
        // Not pooled: the file is let go of as soon as this is done with it.
        var db = new SqliteConnection(new SqliteConnectionStringBuilder { DataSource = path, Mode = mode, Pooling = false }.ToString());
        db.Open();
        return db;
    }

    private static void Run(SqliteConnection db, string sql)
    {
        using var cmd = db.CreateCommand();
        cmd.CommandText = sql;
        cmd.CommandTimeout = 0;
        cmd.ExecuteNonQuery();
    }

    private static List<string> Texts(SqliteConnection db, string sql)
    {
        using var cmd = db.CreateCommand();
        cmd.CommandText = sql;
        cmd.CommandTimeout = 0;
        using var reader = cmd.ExecuteReader();
        var all = new List<string>();
        while (reader.Read())
        {
            all.Add(reader.GetString(0));
        }

        return all;
    }

    /// <summary>Whether the database at [path] can be read through.</summary>
    internal static bool IsWhole(string path)
    {
        try
        {
            using var db = Open(path, SqliteOpenMode.ReadOnly);
            return Texts(db, "PRAGMA quick_check") is ["ok"];
        }
        catch (SqliteException)
        {
            return false;
        }
    }

    private static DateTimeOffset? AtOf(string copy) =>
        DateTimeOffset.TryParseExact(Path.GetFileNameWithoutExtension(copy)["companion-".Length..], Stamp, CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var at) ? at : null;

    private void Fill(string making, CancellationToken cancellationToken)
    {
        // An empty file is an empty database; made here, as this connection only opens files that are there.
        File.Create(making).Dispose();
        using var db = Open(_path, SqliteOpenMode.ReadWrite);
        using (var attach = db.CreateCommand())
        {
            attach.CommandText = "ATTACH DATABASE $p AS copy";
            attach.Parameters.AddWithValue("$p", making);
            attach.ExecuteNonQuery();
        }

        // One transaction, so everything read is from the same moment.
        Run(db, "BEGIN");
        var tables = Texts(db, "SELECT name FROM main.sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY rowid");
        var makes = Texts(db, "SELECT sql FROM main.sqlite_master WHERE sql IS NOT NULL AND name NOT LIKE 'sqlite_%' ORDER BY CASE type WHEN 'table' THEN 0 ELSE 1 END, rowid");
        var version = Texts(db, "SELECT CAST(user_version AS TEXT) FROM pragma_user_version").Single();
        foreach (var make in makes)
        {
            // "CREATE TABLE name(…", "CREATE UNIQUE INDEX name ON…", as SQLite keeps them: the copy's own.
            Run(db, InCopy().Replace(make, "$1 copy.", 1));
        }

        foreach (var table in tables.Where(t => t != LeftOut))
        {
            cancellationToken.ThrowIfCancellationRequested();
            var name = "\"" + table.Replace("\"", "\"\"", StringComparison.Ordinal) + "\"";
            Run(db, $"INSERT INTO copy.{name} SELECT * FROM main.{name}");
        }

        Run(db, "PRAGMA copy.user_version = " + version);
        Run(db, "COMMIT");
        Run(db, "DETACH DATABASE copy");
    }

    private static System.Text.RegularExpressions.Regex InCopy() =>
        new(@"^(CREATE\s+(?:TABLE|(?:UNIQUE\s+)?INDEX))\s+", System.Text.RegularExpressions.RegexOptions.IgnoreCase);
}

/// <summary>Copies the plugin's database once a day (<see cref="DatabaseCopies"/>), counted from the last copy, so a restart neither repeats nor skips one.</summary>
public class DatabaseCopier : BackgroundService
{
    private static readonly TimeSpan Every = TimeSpan.FromDays(1);
    private readonly DatabaseCopies _copies;
    private readonly TimeProvider _time;
    private readonly ILogger<DatabaseCopier> _log;

    /// <summary>Initializes a new instance of the <see cref="DatabaseCopier"/> class.</summary>
    public DatabaseCopier(CompanionDb db, TimeProvider time, ILogger<DatabaseCopier> log)
    {
        _copies = db.Copies ?? throw new ArgumentException("Only a database in a file can be copied", nameof(db)); // English on purpose: an internal fault
        _time = time;
        _log = log;
    }

    /// <summary>Makes today's copy if it's due; false when it isn't, or couldn't be made (said in the log, and tried again at the next look).</summary>
    public bool CopyIfDue(CancellationToken cancellationToken = default)
    {
        var now = _time.GetUtcNow();
        try
        {
            if (_copies.NewestAt() is { } last && last <= now && now - last < Every)
            {
                return false;
            }

            _copies.Make(now, cancellationToken);
            return true;
        }
        catch (Microsoft.Data.Sqlite.SqliteException e) when (DatabaseCopies.IsDamage(e))
        {
            _log.LogError(e, "Raven Companion: part of its database is damaged, so it wasn't copied; the earlier copies in \"backups\" are kept");
            return false;
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogWarning(e, "Raven Companion: its database couldn't be copied");
            return false;
        }
    }

    /// <inheritdoc />
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        try
        {
            // Not while the server is busy starting.
            await Task.Delay(TimeSpan.FromMinutes(5), _time, stoppingToken).ConfigureAwait(false);
            while (true)
            {
                CopyIfDue(stoppingToken);
                await Task.Delay(TimeSpan.FromHours(1), _time, stoppingToken).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping (or swapped out): the next logic carries on.
        }
    }
}
