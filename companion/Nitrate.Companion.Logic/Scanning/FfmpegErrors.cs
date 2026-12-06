using System.Globalization;
using System.Text.RegularExpressions;

namespace Nitrate.Companion.Scanning;

/// <summary>
/// Why ffmpeg couldn't read a file, from what it wrote to stderr: the plain reason first ("no sound
/// track ffmpeg can read", "the file is not on disk"…) and ffmpeg's own words after it, so a log
/// line or a report says what went wrong rather than only ffmpeg's last line ("Error opening output
/// files: Invalid argument" said nothing about the file having no sound).
/// </summary>
public static partial class FfmpegErrors
{
    /// <summary>
    /// The reason for a failed read of [what] ("sound" or "picture") from [stderr] (any log level;
    /// <c>showinfo</c> lines are ignored) and ffmpeg's [exitCode].
    /// </summary>
    public static string Reason(IEnumerable<string> stderr, int exitCode, string what)
    {
        var lines = stderr
            .SelectMany(l => l.Split('\n'))
            .Select(l => Prefix().Replace(l.Trim(), string.Empty).Trim())
            .Where(l => l.Length > 0 && !l.Contains("Parsed_showinfo", StringComparison.Ordinal))
            .ToList();
        var errors = lines.Where(IsError).Distinct().ToList();
        // ffmpeg's first specific complaint (the "Error opening …" summary repeats it vaguely).
        var detail = errors.FirstOrDefault(l => !l.StartsWith("Error opening", StringComparison.OrdinalIgnoreCase) && !l.StartsWith("Conversion failed", StringComparison.OrdinalIgnoreCase))
            ?? errors.FirstOrDefault()
            ?? lines.LastOrDefault();
        var plain = Plain(lines, what);
        if (detail == null)
        {
            return plain ?? "ffmpeg stopped (exit code " + exitCode.ToString(CultureInfo.InvariantCulture) + ")";
        }

        return plain == null ? "ffmpeg: " + detail : plain + " (ffmpeg: " + detail + ")";
    }

    /// <summary>The plain reason for [lines], if they show a known one.</summary>
    public static string? Plain(IReadOnlyList<string> lines, string what)
    {
        bool Any(params string[] parts) => lines.Any(l => parts.Any(p => l.Contains(p, StringComparison.OrdinalIgnoreCase)));
        if (Any("does not contain any stream", "matches no streams", "Stream map", "no streams"))
        {
            return "no " + what + " track ffmpeg can read";
        }

        if (Any("No such file or directory"))
        {
            return "the file is not on disk";
        }

        if (Any("Permission denied"))
        {
            return "the server is not allowed to read the file";
        }

        if (Any("Input/output error"))
        {
            return "the disk or network share failed while reading";
        }

        if (Any("Invalid data found when processing input", "moov atom not found", "EBML header parsing failed", "End of file", "Truncating packet"))
        {
            return "the file is damaged or incomplete";
        }

        if (Any("Decoder (codec", "Unknown decoder", "decoder not found", "Function not implemented"))
        {
            return "the server's ffmpeg cannot decode its " + what;
        }

        return null;
    }

    private static bool IsError(string line) =>
        line.Contains("error", StringComparison.OrdinalIgnoreCase) ||
        line.Contains("No such file", StringComparison.OrdinalIgnoreCase) ||
        line.Contains("does not contain", StringComparison.OrdinalIgnoreCase) ||
        line.Contains("Invalid", StringComparison.OrdinalIgnoreCase) ||
        line.Contains("denied", StringComparison.OrdinalIgnoreCase) ||
        line.Contains("not found", StringComparison.OrdinalIgnoreCase) ||
        line.Contains("failed", StringComparison.OrdinalIgnoreCase);

    // "[in#0 @ 0x55d0c0a8] " and the like in front of ffmpeg's lines.
    [GeneratedRegex(@"^(\[[^\]]*@ ?0x[0-9a-fA-F]+\]\s*)+")]
    private static partial Regex Prefix();
}
