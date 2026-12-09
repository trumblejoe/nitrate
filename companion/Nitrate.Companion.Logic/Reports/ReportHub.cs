using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Reports;

/// <summary>A kept problem report as the admins' list shows it (no text).</summary>
/// <param name="Number">The short number the device gave it ("7KQ2"), quoted by its sender.</param>
/// <param name="UserName">Who sent it.</param>
/// <param name="DeviceName">From which device.</param>
/// <param name="App">The app and its version.</param>
/// <param name="At">When it came, ms since 1970.</param>
/// <param name="Crash">Sent because the app closed on its own.</param>
/// <param name="Note">What the person wrote.</param>
/// <param name="Read">An admin has opened it.</param>
public record ReportSummary(string Number, string UserName, string DeviceName, string App, long At, bool Crash, string Note, bool Read);

/// <summary>One kept report whole: what the device sent, and the server's own log lines from those minutes.</summary>
public record FiledReport(ReportSummary Summary, string Text, string ServerLines);

/// <summary>A report as an app sends it.</summary>
public record ReportPost(string Number, string DeviceId, string DeviceName, string App, bool Crash, long? CrashAt, string? Note, string Text);

/// <summary>The number a report is kept under.</summary>
public record ReportNumber(string Number);

/// <summary>A report was refused.</summary>
public class ReportException(Said said) : SaidException(said);

/// <summary>
/// Problem reports: any signed-in person's device sends one from a single button (after a crash,
/// or from Settings); admins read them. Each keeps what the device sent, its sender and device, and
/// the server's own log lines from the minutes around it (<see cref="ServerLogWindow"/>), so the
/// two sides of a failure are in one place. Kept 30 days, at most <see cref="MaxReports"/>.
/// </summary>
public class ReportHub
{
    /// <summary>Largest report kept (the apps trim theirs to fit).</summary>
    public const int MaxTextChars = 2_000_000;

    /// <summary>Most reports kept; the oldest go first.</summary>
    public const int MaxReports = 100;

    /// <summary>How long reports are kept.</summary>
    public static readonly TimeSpan KeepFor = TimeSpan.FromDays(30);

    private const string Kind = "problem-report";
    private const string Owner = "all";
    private readonly CompanionDb _db;
    private readonly TimeProvider _time;
    private readonly Func<DateTimeOffset, DateTimeOffset, string?, string, string> _serverLines;

    /// <summary>Initializes a new instance of the <see cref="ReportHub"/> class ([serverLines]: the server's log between two times, for a client address and user name).</summary>
    public ReportHub(CompanionDb db, TimeProvider time, Func<DateTimeOffset, DateTimeOffset, string?, string, string> serverLines)
    {
        _db = db;
        _time = time;
        _serverLines = serverLines;
    }

    private sealed record Stored(ReportSummary Summary, string Text, string ServerLines, Guid UserId, string DeviceId);

    /// <summary>Keeps [post] from [userName]'s device (at [clientAddress]); the number it's kept under.</summary>
    public string Keep(Guid userId, string userName, string? clientAddress, ReportPost post)
    {
        if (string.IsNullOrWhiteSpace(post.Text))
        {
            throw new ReportException(Said.It("report_report_empty", "The report is empty."));
        }

        if (post.Text.Length > MaxTextChars)
        {
            throw new ReportException(Said.It("report_too_large", $"The report is larger than {MaxTextChars} characters.", MaxTextChars));
        }

        var now = _time.GetUtcNow();
        var number = Clean(post.Number, 12);
        if (number.Length == 0 || _db.Record(Kind, Owner, number) != null)
        {
            number = NewNumber();
        }

        // The minutes around it: from a little before the crash (or the report) to now, at most half an hour after.
        var around = post.CrashAt is { } crashAt && crashAt > 0 ? DateTimeOffset.FromUnixTimeMilliseconds(crashAt) : now;
        var from = around - TimeSpan.FromMinutes(5);
        var to = around + TimeSpan.FromMinutes(30) < now ? around + TimeSpan.FromMinutes(30) : now;
        string lines;
        try
        {
            lines = _serverLines(from, to, clientAddress, userName);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            lines = "The server's log could not be read: " + e.Message;
        }

        var summary = new ReportSummary(number, userName, Clean(post.DeviceName, 120), Clean(post.App, 120), now.ToUnixTimeMilliseconds(), post.Crash, Clean(post.Note ?? string.Empty, 2_000), false);
        var stored = new Stored(summary, post.Text, lines, userId, Clean(post.DeviceId, 200));
        _db.PutRecord(Kind, Owner, number, JsonSerializer.Serialize(stored), summary.At);
        _db.DeleteOlder(Kind, (now - KeepFor).ToUnixTimeMilliseconds());
        _db.KeepNewest(Kind, Owner, MaxReports);
        return number;
    }

    /// <summary>Every kept report, newest first.</summary>
    public IReadOnlyList<ReportSummary> All() =>
        _db.Records(Kind, Owner).Select(r => Read(r.Value)?.Summary).OfType<ReportSummary>().OrderByDescending(s => s.At).ToList();

    /// <summary>One report whole, marked read; null when it isn't kept.</summary>
    public FiledReport? Open(string number)
    {
        if (_db.Record(Kind, Owner, number) is not { } json || Read(json) is not { } stored)
        {
            return null;
        }

        if (!stored.Summary.Read)
        {
            stored = stored with { Summary = stored.Summary with { Read = true } };
            _db.PutRecord(Kind, Owner, number, JsonSerializer.Serialize(stored), stored.Summary.At);
        }

        return new FiledReport(stored.Summary, stored.Text, stored.ServerLines);
    }

    /// <summary>Forgets one report; false when it isn't kept.</summary>
    public bool Forget(string number)
    {
        if (_db.Record(Kind, Owner, number) == null)
        {
            return false;
        }

        _db.DeleteRecord(Kind, Owner, number);
        return true;
    }

    private static Stored? Read(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<Stored>(json);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private static string Clean(string? text, int max)
    {
        var t = (text ?? string.Empty).Trim();
        return t.Length > max ? t[..max] : t;
    }

    private string NewNumber()
    {
        const string readable = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
        while (true)
        {
            var n = string.Concat(Enumerable.Range(0, 4).Select(_ => readable[Random.Shared.Next(readable.Length)]));
            if (_db.Record(Kind, Owner, n) == null)
            {
                return n;
            }
        }
    }
}

/// <summary>
/// The server's own log lines from some minutes, for a report: warnings and errors, and anything
/// that names the reporting device's address or its user (its connections, sign-ins, playback),
/// each entry whole with the lines that follow it (stack traces), at most <see cref="MaxLines"/>.
/// </summary>
public static class ServerLogWindow
{
    /// <summary>Most lines added to a report.</summary>
    public const int MaxLines = 400;

    /// <summary>Longest line kept (ffmpeg's progress lines run to thousands of characters).</summary>
    public const int MaxLineChars = 1_000;

    private static readonly Regex Stamp = new(@"^\[(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} [+-]\d\d:\d\d)\] \[(\w{3})\]", RegexOptions.Compiled);

    /// <summary>The log files in [folder] written to since [from], read as they are (Jellyfin keeps writing them).</summary>
    public static string Read(string folder, DateTimeOffset from, DateTimeOffset to, string? address, string userName)
    {
        if (!Directory.Exists(folder))
        {
            return string.Empty;
        }

        var files = new DirectoryInfo(folder).GetFiles("*.log")
            .Where(f => f.LastWriteTimeUtc >= from.UtcDateTime.AddMinutes(-1) && !f.Name.StartsWith("upload_", StringComparison.OrdinalIgnoreCase))
            .OrderBy(f => f.LastWriteTimeUtc)
            .TakeLast(3);
        var lines = files.SelectMany(f =>
        {
            using var stream = new FileStream(f.FullName, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var reader = new StreamReader(stream, Encoding.UTF8);
            var all = new List<string>();
            while (reader.ReadLine() is { } line)
            {
                all.Add(line);
            }

            return all;
        });
        return Pick(lines, from, to, address, userName);
    }

    /// <summary>The kept lines of [lines] between [from] and [to].</summary>
    public static string Pick(IEnumerable<string> lines, DateTimeOffset from, DateTimeOffset to, string? address, string userName)
    {
        var kept = new List<string>();
        var keeping = false;
        foreach (var line in lines)
        {
            var stamp = Stamp.Match(line);
            if (stamp.Success)
            {
                keeping = false;
                if (!DateTimeOffset.TryParseExact(stamp.Groups[1].Value, "yyyy-MM-dd HH:mm:ss.fff zzz", CultureInfo.InvariantCulture, DateTimeStyles.None, out var at) || at < from || at > to)
                {
                    continue;
                }

                var level = stamp.Groups[2].Value;
                keeping = level is "WRN" or "ERR" or "FTL"
                    || (!string.IsNullOrEmpty(address) && line.Contains(address, StringComparison.Ordinal))
                    || (userName.Length > 0 && line.Contains('"' + userName + '"', StringComparison.OrdinalIgnoreCase))
                    || line.Contains("Playback", StringComparison.Ordinal);
            }

            if (keeping)
            {
                kept.Add(line.Length > MaxLineChars ? line[..MaxLineChars] + " …" : line);
                if (kept.Count >= MaxLines)
                {
                    kept.Add($"… (stopped at {MaxLines} lines)");
                    break;
                }
            }
        }

        return string.Join('\n', kept);
    }
}
