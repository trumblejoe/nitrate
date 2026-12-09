using System.Globalization;
using System.Text.RegularExpressions;

namespace Nitrate.Companion.Scanning;

/// <summary>
/// Why ffmpeg couldn't read a file, from what it wrote to stderr: the plain reason first ("no sound
/// track ffmpeg can read", "the file is not on disk"…) and ffmpeg's own words after it, so a log
/// line or a report says what went wrong rather than only ffmpeg's last line ("Error opening output
/// files: Invalid argument" said nothing about the file having no sound).
/// </summary>
/// <summary>A file ffmpeg couldn't read, and why (for the apps, <see cref="Said"/>).</summary>
public class ReadFailedException(Said said) : InvalidOperationException(said.English)
{
    /// <summary>Gets why.</summary>
    public Said Said { get; } = said;

    /// <summary>Why an exception from a read failed, for the apps: its own reason, else "could not be read".</summary>
    public static Said Of(Exception e) => (e as ReadFailedException)?.Said ?? Nitrate.Companion.Said.It("read_failed", "could not be read: " + e.Message);
}

public static partial class FfmpegErrors
{
    /// <summary>
    /// The reason for a failed read of [what] ("sound" or "picture") from [stderr] (any log level;
    /// <c>showinfo</c> lines are ignored) and ffmpeg's [exitCode].
    /// </summary>
    public static string Reason(IEnumerable<string> stderr, int exitCode, string what) => Said(stderr, exitCode, what).English;

    /// <summary>The same as <see cref="Reason"/>, coded for the apps (<paramref name="what"/>: picture, audio or subtitles).</summary>
    public static Said Said(IEnumerable<string> stderr, int exitCode, string what)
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
        var plain = PlainSaid(lines, what);
        if (detail == null)
        {
            return plain ?? Nitrate.Companion.Said.It("read_ffmpeg_stopped", "ffmpeg stopped (exit code " + exitCode.ToString(CultureInfo.InvariantCulture) + ")", exitCode);
        }

        // ffmpeg's own line stays in the English (logs); the apps say what it means.
        return plain == null
            ? Nitrate.Companion.Said.It("read_ffmpeg", "ffmpeg: " + detail, detail)
            : plain with { English = plain.English + " (ffmpeg: " + detail + ")" };
    }

    /// <summary>The plain reason for [lines], if they show a known one.</summary>
    public static string? Plain(IReadOnlyList<string> lines, string what) => PlainSaid(lines, what)?.English;

    private static Said? PlainSaid(IReadOnlyList<string> lines, string what)
    {
        bool Any(params string[] parts) => lines.Any(l => parts.Any(p => l.Contains(p, StringComparison.OrdinalIgnoreCase)));
        if (Any("does not contain any stream", "matches no streams", "Stream map", "no streams"))
        {
            return what switch
            {
                "picture" => Nitrate.Companion.Said.It("read_no_track_picture", "no picture track ffmpeg can read"),
                "audio" => Nitrate.Companion.Said.It("read_no_track_audio", "no audio track ffmpeg can read"),
                _ => Nitrate.Companion.Said.It("read_no_track_subtitles", "no subtitle track ffmpeg can read"),
            };
        }

        if (Any("No such file or directory"))
        {
            return Nitrate.Companion.Said.It("read_not_on_disk", "the file is not on disk");
        }

        if (Any("Permission denied"))
        {
            return Nitrate.Companion.Said.It("read_not_allowed", "the server is not allowed to read the file");
        }

        if (Any("Input/output error"))
        {
            return Nitrate.Companion.Said.It("read_disk_failed", "the disk or network share failed while reading");
        }

        if (Any("Invalid data found when processing input", "moov atom not found", "EBML header parsing failed", "End of file", "Truncating packet"))
        {
            return Nitrate.Companion.Said.It("read_damaged", "the file is damaged or incomplete");
        }

        if (Any("Decoder (codec", "Unknown decoder", "decoder not found", "Function not implemented"))
        {
            return what switch
            {
                "picture" => Nitrate.Companion.Said.It("read_cannot_decode_picture", "the server's ffmpeg cannot decode its picture"),
                "audio" => Nitrate.Companion.Said.It("read_cannot_decode_audio", "the server's ffmpeg cannot decode its audio"),
                _ => Nitrate.Companion.Said.It("read_cannot_decode_subtitles", "the server's ffmpeg cannot decode its subtitles"),
            };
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
