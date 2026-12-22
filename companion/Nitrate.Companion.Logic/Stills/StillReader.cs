using System.Diagnostics;
using System.Globalization;

namespace Nitrate.Companion.Stills;

/// <summary>
/// One sharp picture from a video, for Catch up: the keyframe at or before a moment, decoded alone by the
/// server's ffmpeg (a fraction of a second, a small stretch of the file) and handed over as a JPEG. HDR is
/// brought down to ordinary brightness with Jellyfin's own tone mapping where its ffmpeg has it.
/// </summary>
public static class StillReader
{
    /// <summary>The widest picture made.</summary>
    public const int MaxWidth = 1920;

    /// <summary>The narrowest picture made.</summary>
    public const int MinWidth = 160;

    /// <summary>A picture taking longer than this is given up on.</summary>
    public static readonly TimeSpan Limit = TimeSpan.FromSeconds(20);

    /// <summary>At most two at once, whoever asks: quick flipping never piles up on the server.</summary>
    private static readonly SemaphoreSlim Turns = new(2);

    /// <summary>ffmpeg's arguments for a JPEG [width] wide (never enlarged) of the keyframe at or before [atMs] of [path].</summary>
    public static IReadOnlyList<string> Arguments(string path, long atMs, int width, bool toneMap)
    {
        // Square pixels first (a DVD's are not), then no wider than asked.
        var filter = FormattableString.Invariant($"scale=w='min({width},iw*sar)':h=-2,setsar=1");
        filter += toneMap ? ",tonemapx=tonemap=bt2390:desat=0:peak=100:t=bt709:m=bt709:p=bt709:format=yuv420p" : ",format=yuv420p";
        return new[]
        {
            "-hide_banner", "-nostdin", "-nostats", "-loglevel", "error",
            "-skip_frame", "nokey", "-noaccurate_seek", "-ss", (Math.Max(0, atMs) / 1000.0).ToString("0.###", CultureInfo.InvariantCulture),
            "-i", path, "-an", "-sn", "-dn", "-frames:v", "1", "-vf", filter,
            "-c:v", "mjpeg", "-q:v", "4", "-f", "image2pipe", "-",
        };
    }

    /// <summary>The picture, or null when it can't be read.</summary>
    public static async Task<byte[]?> ReadAsync(string ffmpeg, string path, long atMs, int width, bool toneMap, CancellationToken cancellationToken)
    {
        using var limited = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        limited.CancelAfter(Limit);
        var token = limited.Token;
        try
        {
            await Turns.WaitAsync(token).ConfigureAwait(false);
        }
        catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
        {
            return null;
        }

        try
        {
            var info = new ProcessStartInfo(ffmpeg)
            {
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                UseShellExecute = false,
                CreateNoWindow = true,
            };
            foreach (var arg in Arguments(path, atMs, width, toneMap))
            {
                info.ArgumentList.Add(arg);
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
            using var picture = new MemoryStream();
            await process.StandardOutput.BaseStream.CopyToAsync(picture, token).ConfigureAwait(false);
            await process.WaitForExitAsync(token).ConfigureAwait(false);
            await errors.ConfigureAwait(false);
            return process.ExitCode == 0 && picture.Length > 0 ? picture.ToArray() : null;
        }
        catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
        {
            return null;
        }
        finally
        {
            Turns.Release();
        }
    }
}
