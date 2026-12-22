using System.Diagnostics;
using System.Globalization;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.IO;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Subtitles;

/// <summary>
/// Blu-ray picture subtitles (PGS) inside a video, for players that draw them over a picture the
/// server converts or repackages. Jellyfin hands them out only once it has read the whole file, which
/// takes minutes for a large film; here a track is read from where the film is playing and passed on
/// as it's read (<see cref="StreamAsync"/>), so nobody waits. A copy Jellyfin
/// has already made is used as it is (<see cref="Kept"/>); none are made here.
/// </summary>
public sealed class PgsSubtitles : IDisposable
{
    /// <summary>The PGS codec, as Jellyfin and ffprobe name it.</summary>
    public static readonly IReadOnlySet<string> Codecs = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "pgssub", "hdmv_pgs_subtitle", "pgs", "sup" };

    /// <summary>Reading starts this far before the position asked for, so a subtitle already on screen there is found too.</summary>
    public const long LeadMs = 30_000;

    /// <summary>How often something is sent while there are no subtitles.</summary>
    private static readonly TimeSpan Quiet = TimeSpan.FromSeconds(15);

    private readonly IMediaSourceManager _sources;
    private readonly IMediaEncoder _encoder;
    private readonly IPathManager? _paths;
    private readonly CancellationTokenSource _stopping = new();

    /// <summary>Initializes a new instance of the <see cref="PgsSubtitles"/> class.</summary>
    public PgsSubtitles(IMediaSourceManager sources, IMediaEncoder encoder, IPathManager? serverPaths = null)
    {
        _sources = sources;
        _encoder = encoder;
        _paths = serverPaths;
    }

    /// <summary>Whether [item]'s stream [index] is a PGS track inside its file, and the file is there.</summary>
    public bool Has(BaseItem item, int index) =>
        !string.IsNullOrEmpty(item.Path) && File.Exists(item.Path) && Embedded(item).Any(s => s.Index == index);

    /// <summary>The whole track when the server has already made a copy of it; null when it hasn't.</summary>
    public string? Kept(BaseItem item, int index)
    {
        if (_paths == null)
        {
            return null;
        }

        try
        {
            return Lines.LineIndexJob.CachedCopy(
                i => new[] { ".sup", "sup" }.Select(e => _paths.GetSubtitlePath(item.Id.ToString("N", CultureInfo.InvariantCulture), i, e)).OfType<string>().Where(p => p.Length > 0),
                index,
                item.DateModified);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or ArgumentException or NotSupportedException)
        {
            return null;
        }
    }

    /// <summary>ffmpeg's arguments for reading track [index] of [path] from [startMs] on, times as in the film.</summary>
    /// <remarks>
    /// The first minute is read as fast as the disk allows and the rest at three times playing speed:
    /// always ahead of the player, without taking the disk from the film itself.
    /// </remarks>
    public static IReadOnlyList<string> StreamArguments(string path, int index, long startMs) => new[]
    {
        "-hide_banner", "-nostdin", "-loglevel", "error",
        "-readrate", "3", "-readrate_initial_burst", "60",
        "-ss", (Math.Max(0, startMs - LeadMs) / 1000.0).ToString("0.###", CultureInfo.InvariantCulture),
        "-copyts", "-i", path,
        "-map", "0:" + index.ToString(CultureInfo.InvariantCulture), "-c", "copy", "-flush_packets", "1", "-f", "sup", "-",
    };

    /// <summary>
    /// Sends [item]'s track [index] from [startMs] to [output] as it's read, until the end of the film
    /// or until the player leaves ([cancellationToken]), which stops the reading.
    /// </summary>
    public async Task StreamAsync(BaseItem item, int index, long startMs, Stream output, CancellationToken cancellationToken)
    {
        using var either = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken, _stopping.Token);
        await StreamAsync(_encoder.EncoderPath, item.Path, index, startMs, output, either.Token).ConfigureAwait(false);
    }

    /// <summary>
    /// Cuts off what's being sent, as this logic makes way for a newer one: the apps ask again from
    /// where they are, rather than the swap waiting for a film to end.
    /// </summary>
    public void StopSending() => _stopping.Cancel();

    /// <inheritdoc />
    public void Dispose() => _stopping.Dispose();

    /// <summary>The same for the file at [path], read with the ffmpeg at [encoder].</summary>
    public static async Task StreamAsync(string encoder, string path, int index, long startMs, Stream output, CancellationToken cancellationToken)
    {
        using var process = Start(encoder, StreamArguments(path, index, startMs), output: true);
        try
        {
            var errors = process.StandardError.ReadToEndAsync(CancellationToken.None);
            var source = process.StandardOutput.BaseStream;
            var segments = new PgsSegments();
            var buffer = new byte[64 * 1024];
            // Something at once, so the player knows it's being read.
            await SendAsync(PgsSegments.Heartbeat).ConfigureAwait(false);
            var reading = source.ReadAsync(buffer, cancellationToken).AsTask();
            while (true)
            {
                if (await Task.WhenAny(reading, Task.Delay(Quiet, cancellationToken)).ConfigureAwait(false) != reading)
                {
                    cancellationToken.ThrowIfCancellationRequested();
                    await SendAsync(PgsSegments.Heartbeat).ConfigureAwait(false);
                    continue;
                }

                var count = await reading.ConfigureAwait(false);
                if (count == 0)
                {
                    break;
                }

                var whole = segments.Add(buffer.AsSpan(0, count));
                if (whole.Length > 0)
                {
                    await SendAsync(whole).ConfigureAwait(false);
                }

                reading = source.ReadAsync(buffer, cancellationToken).AsTask();
            }

            await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
            if (process.ExitCode != 0)
            {
                throw new ReadFailedException(FfmpegErrors.Said(new[] { await errors.ConfigureAwait(false) }, process.ExitCode, "subtitles"));
            }
        }
        finally
        {
            Stop(process);
        }

        async Task SendAsync(ReadOnlyMemory<byte> bytes)
        {
            await output.WriteAsync(bytes, cancellationToken).ConfigureAwait(false);
            await output.FlushAsync(cancellationToken).ConfigureAwait(false);
        }
    }

    private static Process Start(string encoder, IReadOnlyList<string> arguments, bool output)
    {
        var info = new ProcessStartInfo(encoder)
        {
            RedirectStandardOutput = output,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var a in arguments)
        {
            info.ArgumentList.Add(a);
        }

        return Process.Start(info) ?? throw new InvalidOperationException("ffmpeg didn't start");
    }

    private static void Stop(Process process)
    {
        try
        {
            if (!process.HasExited)
            {
                process.Kill(true);
            }
        }
        catch (InvalidOperationException)
        {
            // Ended by itself in between.
        }
    }

    private IEnumerable<MediaStream> Embedded(BaseItem item) =>
        _sources.GetMediaStreams(item.Id).Where(s => s.Type == MediaStreamType.Subtitle && !s.IsExternal && Codecs.Contains(s.Codec ?? string.Empty));
}
