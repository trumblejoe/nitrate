using System.Diagnostics;
using System.Globalization;
using System.Text.RegularExpressions;

namespace Nitrate.Companion.Clips;

/// <summary>
/// The clip pipeline's ears: the cues a subtitle track for the deaf and hard of hearing writes in
/// brackets ("[man is shot]", "(screaming)", "[moaning]") say what a clip may hold that its frames don't
/// show. A clip with one of these in its time is left out, whatever its frames look like. A weapon only
/// fired ("[gunshots]", "[arrow whooshes]") doesn't keep a clip out; someone hit by it does.
/// </summary>
public static partial class SdhCues
{
    /// <summary>Whether a subtitle text has a bracketed cue of violence or sex.</summary>
    public static bool KeepsOut(string subtitles) => Cue().IsMatch(subtitles);

    /// <summary>The first cue that keeps a clip out ("[man is shot]"), for the admin's overview; null when none does.</summary>
    public static string? FirstCue(string subtitles) => Cue().Match(subtitles) is { Success: true } m ? m.Value : null;

    /// <summary>ffmpeg's arguments for a text subtitle stream's cues between two times, written as SRT.</summary>
    /// <param name="path">The file holding it: the video (an embedded stream) or the subtitle file (external).</param>
    /// <param name="stream">Its index in <paramref name="path"/> (0 for an external file).</param>
    /// <param name="external">Whether it's a file of its own (read whole, then cut).</param>
    /// <param name="startMs">From.</param>
    /// <param name="endMs">To.</param>
    public static IReadOnlyList<string> Arguments(string path, int stream, bool external, long startMs, long endMs)
    {
        var from = Seconds(startMs);
        var length = Seconds(endMs - startMs);
        var args = new List<string> { "-hide_banner", "-nostdin" };
        args.AddRange(external ? new[] { "-i", path, "-ss", from } : new[] { "-ss", from, "-i", path });
        args.AddRange(new[] { "-t", length, "-map", "0:" + stream.ToString(CultureInfo.InvariantCulture), "-f", "srt", "-" });
        return args;
    }

    /// <summary>The text of a stream's cues in that time (null when it couldn't be read).</summary>
    public static async Task<string?> ReadAsync(string ffmpeg, IReadOnlyList<string> args, CancellationToken token)
    {
        var info = new ProcessStartInfo(ffmpeg) { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false, CreateNoWindow = true };
        foreach (var a in args)
        {
            info.ArgumentList.Add(a);
        }

        using var process = Process.Start(info);
        if (process == null)
        {
            return null;
        }

        await using var registration = token.Register(() =>
        {
            try
            {
                process.Kill(true);
            }
            catch (InvalidOperationException)
            {
            }
        });
        var errors = process.StandardError.ReadToEndAsync(CancellationToken.None);
        var text = await process.StandardOutput.ReadToEndAsync(token).ConfigureAwait(false);
        await process.WaitForExitAsync(token).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        return process.ExitCode == 0 ? text : null;
    }

    private static string Seconds(long ms) => (Math.Max(0, ms) / 1000.0).ToString("0.###", CultureInfo.InvariantCulture);

    // A cue in brackets or parentheses naming violence against someone, or sex. A weapon only fired
    // ("[gunshots]", "[arrow whooshes]") is no harm: someone being shot or hit by it is.
    [GeneratedRegex(@"[\[(][^\])\n]*\b((is|gets|got|been|being) shot|shot (dead|in the)|(arrow|bullet|blade|knife)s? (hits|strikes|pierces|thuds into|sinks into)|stab(s|bing|bed)?|slash(es|ed|ing)|impal(es|ed|ing)|scream(s|ing)?|shriek(s|ing)?|punch(es|ing)?|in pain|moan(s|ing)?|pant(s|ing) (heavily|sexually)|sexual|orgasm|blood|gore)\b[^\])\n]*[\])]", RegexOptions.IgnoreCase)]
    private static partial Regex Cue();
}
