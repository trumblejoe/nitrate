using System.Diagnostics;
using System.Globalization;

namespace Nitrate.Companion.Bars;

/// <summary>
/// Measures the black bars inside a title's video: <see cref="Points"/> keyframes spread through it,
/// each decoded alone by the server's ffmpeg as a <see cref="Width"/>×<see cref="Height"/> grey frame
/// (a few seconds a title), handed to a <see cref="BarFinder"/>. Only the rows' brightness is kept.
/// </summary>
public static class BarReader
{
    /// <summary>The frames' width.</summary>
    public const int Width = 64;

    /// <summary>The frames' height: enough rows to place a bar's edge within about half a percent.</summary>
    public const int Height = 180;

    /// <summary>Keyframes looked at in a title.</summary>
    public const int Points = 12;

    /// <summary>
    /// ffmpeg's arguments for the keyframe at or before [atMs] of [path]: only keyframes decoded,
    /// no accurate seeking (the keyframe itself, not the frame after it), one frame, scaled by area
    /// averaging to grey.
    /// </summary>
    public static IReadOnlyList<string> Arguments(string path, long atMs) => new[]
    {
        "-hide_banner", "-nostdin", "-nostats", "-loglevel", "error",
        "-skip_frame", "nokey", "-skip_loop_filter", "all",
        "-noaccurate_seek", "-ss", (atMs / 1000.0).ToString("0.###", CultureInfo.InvariantCulture),
        "-i", path, "-an", "-sn", "-dn", "-frames:v", "1",
        "-vf", $"scale={Width}:{Height}:flags=area,format=gray", "-f", "rawvideo", "-pix_fmt", "gray", "-",
    };

    /// <summary>Measures [path] ([runtimeMs] long) with the ffmpeg at [ffmpeg]; a point that fails to decode is left out.</summary>
    public static async Task<BarFinder> ReadAsync(string ffmpeg, string path, long runtimeMs, CancellationToken cancellationToken)
    {
        var finder = new BarFinder(Height);
        foreach (var at in BarFinder.Points(runtimeMs, Points))
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (await FrameAsync(ffmpeg, path, at, cancellationToken).ConfigureAwait(false) is { } frame)
            {
                finder.Add(BarFinder.Brightest(frame, Width, Height));
            }
        }

        // Stopped during the last frame: too few to go by.
        cancellationToken.ThrowIfCancellationRequested();
        return finder;
    }

    private static async Task<byte[]?> FrameAsync(string ffmpeg, string path, long atMs, CancellationToken cancellationToken)
    {
        var info = new ProcessStartInfo(ffmpeg)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in Arguments(path, atMs))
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
        var frame = new byte[Width * Height];
        var read = 0;
        var stream = process.StandardOutput.BaseStream;
        while (read < frame.Length)
        {
            var n = await stream.ReadAsync(frame.AsMemory(read), cancellationToken).ConfigureAwait(false);
            if (n == 0)
            {
                break;
            }

            read += n;
        }

        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        return read == frame.Length && process.ExitCode == 0 ? frame : null;
    }
}
