using System.Collections.Concurrent;
using System.Diagnostics;
using System.Globalization;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Subtitles;

/// <summary>
/// DVD (VobSub) and DVB picture subtitles for players that draw them themselves while the server
/// converts the picture: Jellyfin can only burn them in (it can't hand them out as a file), which
/// costs a full re-encode and can't be turned off mid-play. The track (inside the file, or an
/// external .idx/.sub) is copied out once with ffmpeg, read into a <see cref="PicturePack"/> and kept
/// on disk per file version; the first ask starts the copy and is told to come back.
/// </summary>
public sealed class PictureSubtitles
{
    /// <summary>The codecs this handles, as Jellyfin and ffprobe name them.</summary>
    public static readonly IReadOnlySet<string> Codecs = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
    {
        "dvdsub", "dvd_subtitle", "vobsub", "dvbsub", "dvb_subtitle",
    };

    private readonly IMediaSourceManager _sources;
    private readonly IMediaEncoder _encoder;
    private readonly ILogger<PictureSubtitles> _log;
    private readonly string _folder;
    private readonly ConcurrentDictionary<string, Task> _running = new();
    private readonly ConcurrentDictionary<string, string> _failed = new();

    /// <summary>Initializes a new instance of the <see cref="PictureSubtitles"/> class.</summary>
    public PictureSubtitles(IMediaSourceManager sources, IMediaEncoder encoder, IApplicationPaths paths, ILogger<PictureSubtitles> log)
    {
        _sources = sources;
        _encoder = encoder;
        _log = log;
        _folder = Path.Combine(paths.DataPath, "nitrate-companion", "picture-subtitles");
    }

    /// <summary>Where a track stands.</summary>
    public enum State
    {
        /// <summary>Copied out: <see cref="Answer.File"/> holds the pack.</summary>
        Ready,

        /// <summary>Being copied out; ask again shortly.</summary>
        Working,

        /// <summary>No such picture subtitle track.</summary>
        NotFound,

        /// <summary>ffmpeg couldn't copy it (<see cref="Answer.Why"/>).</summary>
        Failed,
    }

    /// <summary>The answer for one track.</summary>
    public record Answer(State State, string? File = null, string? Why = null);

    /// <summary>[item]'s picture subtitle track [index] (Jellyfin's stream index), starting the copy when it isn't kept yet.</summary>
    public Answer Get(BaseItem item, int index)
    {
        var stream = _sources.GetMediaStreams(item.Id).FirstOrDefault(s => s.Type == MediaStreamType.Subtitle && s.Index == index);
        if (stream == null || !Codecs.Contains(stream.Codec ?? string.Empty))
        {
            return new Answer(State.NotFound);
        }

        var input = stream.IsExternal ? stream.Path : item.Path;
        if (string.IsNullOrEmpty(input) || !System.IO.File.Exists(input))
        {
            return new Answer(State.NotFound);
        }

        var file = new FileInfo(input);
        var key = string.Create(CultureInfo.InvariantCulture, $"{item.Id:N}-{index}-{file.Length:x}-{file.LastWriteTimeUtc.Ticks:x}");
        var path = Path.Combine(_folder, key + ".nsub");
        if (System.IO.File.Exists(path))
        {
            return new Answer(State.Ready, path);
        }

        if (_failed.TryGetValue(key, out var why))
        {
            return new Answer(State.Failed, Why: why);
        }

        var started = false;
        var task = _running.GetOrAdd(key, _ =>
        {
            started = true;
            return Task.CompletedTask;
        });
        if (started)
        {
            _running[key] = Task.Run(async () =>
            {
                try
                {
                    // An app is waiting on it: ahead of the nightly tasks' next file.
                    await FileReading.Gate.RunAsync(() => CopyOutAsync(input, stream.IsExternal ? 0 : index, stream.IsExternal, path), priority: true).ConfigureAwait(false);
                }
                catch (Exception ex)
                {
                    _failed[key] = ex.Message;
                    _log.LogWarning("Picture subtitles: couldn't copy track {Index} of {Path}: {Why}", index, input, ex.Message);
                }
                finally
                {
                    _running.TryRemove(key, out _);
                }
            });
        }

        return new Answer(State.Working);
    }

    private async Task CopyOutAsync(string input, int index, bool external, string path)
    {
        Directory.CreateDirectory(_folder);
        var temp = path + ".mkv.tmp";
        var info = new ProcessStartInfo(_encoder.EncoderPath)
        {
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[]
        {
            "-hide_banner", "-nostdin", "-loglevel", "error", "-y",
            "-i", input,
            "-map", external ? "0:s:0" : "0:" + index.ToString(CultureInfo.InvariantCulture),
            "-c", "copy", "-f", "matroska", temp,
        })
        {
            info.ArgumentList.Add(arg);
        }

        try
        {
            using var cancel = new CancellationTokenSource(TimeSpan.FromMinutes(10));
            using var process = Process.Start(info) ?? throw new InvalidOperationException("ffmpeg didn't start");
            await using var registration = cancel.Token.Register(() =>
            {
                try
                {
                    process.Kill(true);
                }
                catch (InvalidOperationException)
                {
                }
            });
            var log = await process.StandardError.ReadToEndAsync(cancel.Token).ConfigureAwait(false);
            await process.WaitForExitAsync(cancel.Token).ConfigureAwait(false);
            if (process.ExitCode != 0)
            {
                throw new Nitrate.Companion.Scanning.ReadFailedException(Nitrate.Companion.Scanning.FfmpegErrors.Said(new[] { log }, process.ExitCode, "subtitles"));
            }

            PicturePack pack;
            await using (var mkv = System.IO.File.OpenRead(temp))
            {
                pack = PicturePack.FromMatroska(new BufferedStream(mkv));
            }

            var partial = path + ".tmp";
            await System.IO.File.WriteAllBytesAsync(partial, pack.ToBytes()).ConfigureAwait(false);
            System.IO.File.Move(partial, path, overwrite: true);
            _log.LogInformation("Picture subtitles: copied {Count} subtitles from track {Index} of {Path}", pack.Packets.Count, index, input);
        }
        finally
        {
            System.IO.File.Delete(temp);
        }
    }
}
