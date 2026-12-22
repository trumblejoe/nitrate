using System.Diagnostics;
using System.Runtime.InteropServices;

namespace Nitrate.Companion.Mix;

/// <summary>
/// Decodes a title's first audio track whole through the server's ffmpeg (48 kHz float, its own
/// channels, no picture) into a <see cref="MixMeter"/>, measuring as it arrives: only the 100 ms
/// blocks' numbers are kept, never the sound.
/// </summary>
public static class MixReader
{
    /// <summary>ffmpeg's arguments for [path]'s first audio track as [channels] channels (its own count: nothing mixed down).</summary>
    public static IReadOnlyList<string> Arguments(string path, int channels) =>
        new[] { "-hide_banner", "-nostdin", "-nostats", "-loglevel", "error", "-i", path }.Concat(Output(channels)).ToList();

    /// <summary>The part of ffmpeg's arguments that puts the first audio track on its standard output.</summary>
    public static IReadOnlyList<string> Output(int channels) => new[]
    {
        "-map", "0:a:0", "-vn", "-sn", "-dn",
        "-ac", channels.ToString(System.Globalization.CultureInfo.InvariantCulture),
        "-ar", MixMeter.Rate.ToString(System.Globalization.CultureInfo.InvariantCulture),
        "-c:a", "pcm_f32le", "-f", "f32le", "-",
    };

    /// <summary>Measures [path] ([channels] channels, 1 to 8) with the ffmpeg at [ffmpeg]; null when it couldn't be decoded.</summary>
    public static async Task<MixMeter?> ReadAsync(string ffmpeg, string path, int channels, CancellationToken cancellationToken)
    {
        channels = Math.Clamp(channels, 1, 8);
        var info = new ProcessStartInfo(ffmpeg)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in Arguments(path, channels))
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
        var meter = new MixMeter(channels);
        await MeasureAsync(process.StandardOutput.BaseStream, meter, cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        return process.ExitCode == 0 && meter.Blocks.Count > 0 ? meter : null;
    }

    /// <summary>Measures the decoded sound arriving on [stream] into [meter] until it ends.</summary>
    public static async Task MeasureAsync(Stream stream, MixMeter meter, CancellationToken cancellationToken)
    {
        var frameBytes = meter.Channels * 4;
        var buffer = new byte[frameBytes * 4_800];
        var held = 0;
        while (true)
        {
            var n = await stream.ReadAsync(buffer.AsMemory(held), cancellationToken).ConfigureAwait(false);
            if (n == 0)
            {
                break;
            }

            held += n;
            var whole = held / frameBytes * frameBytes;
            meter.Add(MemoryMarshal.Cast<byte, float>(buffer.AsSpan(0, whole)));
            Buffer.BlockCopy(buffer, whole, buffer, 0, held - whole);
            held -= whole;
        }
    }
}
