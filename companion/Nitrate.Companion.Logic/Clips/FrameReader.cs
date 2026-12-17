using System.Diagnostics;
using System.Text.RegularExpressions;

namespace Nitrate.Companion.Clips;

/// <summary>One frame of a file read by the server's ffmpeg as raw pixels (cutouts, and the clip pipeline's looks).</summary>
public static partial class FrameReader
{
    /// <summary>Decodes the first frame of <paramref name="input"/> through <paramref name="filter"/>; its pixels and size.</summary>
    public static async Task<(byte[] Data, int Width, int Height)?> DecodeAsync(string ffmpeg, string[] input, string filter, string pixels, CancellationToken cancellationToken)
    {
        var info = new ProcessStartInfo(ffmpeg)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[] { "-hide_banner", "-nostdin" }.Concat(input).Concat(new[] { "-frames:v", "1", "-an", "-sn", "-vf", filter, "-pix_fmt", pixels, "-f", "rawvideo", "-" }))
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info);
        if (process == null)
        {
            return null;
        }

        await using var registration = cancellationToken.Register(() =>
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
        using var data = new MemoryStream();
        await process.StandardOutput.BaseStream.CopyToAsync(data, cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        var log = await errors.ConfigureAwait(false);
        if (process.ExitCode != 0 || OutputSize(log) is not { } size)
        {
            return null;
        }

        var bytes = data.ToArray();
        var channels = pixels == "rgb24" ? 3 : 4;
        return bytes.Length == size.Width * size.Height * channels ? (bytes, size.Width, size.Height) : null;
    }

    /// <summary>The size of the picture ffmpeg wrote, from its log's output stream ("Video: rawvideo …, 1600x900").</summary>
    public static (int Width, int Height)? OutputSize(string log)
    {
        var output = log.LastIndexOf("Output #0", StringComparison.Ordinal);
        if (output < 0)
        {
            return null;
        }

        var match = SizePattern().Match(log, output);
        return match.Success ? (int.Parse(match.Groups[1].Value, System.Globalization.CultureInfo.InvariantCulture), int.Parse(match.Groups[2].Value, System.Globalization.CultureInfo.InvariantCulture)) : null;
    }

    [GeneratedRegex(@"Video: [^\n]*?, (\d{2,5})x(\d{2,5})")]
    private static partial Regex SizePattern();
}
