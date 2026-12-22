using System.Diagnostics;
using System.Globalization;
using System.Runtime.InteropServices;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.IO;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.IO;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Credits;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Mix;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Scanning;

/// <summary>What a task is about to read a title for, as it asks <see cref="TogetherReader"/>.</summary>
public enum TogetherFor
{
    /// <summary>Something that goes through the whole file.</summary>
    Whole,

    /// <summary>An episode's sound whole, for recaps (its fingerprint is wanted even of an older episode).</summary>
    WholeSound,

    /// <summary>An episode's opening only: worth a whole read just for a title that is new.</summary>
    Opening,
}

/// <summary>
/// Reads a file once for everything that goes through the whole of it: the subtitle tracks (kept
/// where Jellyfin keeps its own extracted copies, so it never reads the file for them either), the
/// picture subtitles' packets, the sound's mix, an episode's sound for intros and recaps, and a new
/// title's low writing and scene cuts. One ffmpeg run with an output for each; what it finds is kept
/// as each task keeps it, so the task then finds its part done. With only one part to do the task
/// reads it itself, and so it does when a read together failed (one bad track fails them all).
/// </summary>
public sealed class TogetherReader
{
    /// <summary>How long a batch of new titles has its pictures read with the rest: decoding every frame is the slow part, and intros and credits wait for it.</summary>
    public static readonly TimeSpan PictureBudget = PictureLines.Budget;

    /// <summary>Keyframes closer together than this (a file of nothing but keyframes) are read once for low writing.</summary>
    public const double KeyframesApart = 0.4;

    private readonly ILibraryManager _library;
    private readonly IMediaSourceManager _sources;
    private readonly IMediaEncoder _encoder;
    private readonly IPathManager _paths;
    private readonly IFileSystem _files;
    private readonly LineIndexJob _lines;
    private readonly IntroScanJob _intros;
    private readonly CreditScanJob _credits;
    private readonly PictureLines _pictures;
    private readonly ReadFailures _failures;
    private readonly ILogger<TogetherReader> _log;
    private readonly string _folder;

    /// <summary>Initializes a new instance of the <see cref="TogetherReader"/> class, which the tasks ask from then on.</summary>
    public TogetherReader(
        ILibraryManager library,
        IMediaSourceManager sources,
        IMediaEncoder encoder,
        IPathManager paths,
        IFileSystem files,
        IApplicationPaths folders,
        LineIndexJob lines,
        IntroScanJob intros,
        CreditScanJob credits,
        PictureLines pictures,
        Nitrate.Companion.Storage.CompanionDb db,
        ILogger<TogetherReader> log)
    {
        (_library, _sources, _encoder, _paths, _files) = (library, sources, encoder, paths, files);
        (_lines, _intros, _credits, _pictures, _log) = (lines, intros, credits, pictures, log);
        _failures = new ReadFailures(db, "together");
        _folder = Path.Combine(folders.CachePath, "nitrate-companion", "together");
        lines.Together = ReadAsync;
        intros.Together = ReadAsync;
        credits.Together = ReadAsync;
        pictures.Together = ReadAsync;
    }

    /// <summary>What one read of a file is to find.</summary>
    /// <param name="Text">The tracks to keep a copy of: ffmpeg's stream index, the codec to write, ffmpeg's format and the file it becomes.</param>
    /// <param name="Packets">The picture tracks whose packets to list: ffmpeg's stream index and Jellyfin's.</param>
    /// <param name="MixChannels">The first sound track's channels, to measure its mix; 0: not wanted.</param>
    /// <param name="Sound">Whether to take the sound's fingerprints.</param>
    /// <param name="Pictures">Whether to look for low writing and scene cuts.</param>
    public sealed record Wanted(
        IReadOnlyList<(int Stream, string Codec, string Format, string Path)> Text,
        IReadOnlyList<(int Stream, int Index)> Packets,
        int MixChannels,
        bool Sound,
        bool Pictures)
    {
        /// <summary>How many reads of the whole file these would take one by one.</summary>
        public int Reads => (Text.Count > 0 ? 1 : 0) + (Packets.Count > 0 ? 1 : 0) + (MixChannels > 0 ? 1 : 0) + (Sound ? 1 : 0) + (Pictures ? 2 : 0);
    }

    /// <summary>Reads [ids], just added, each file once (<see cref="Nitrate.Companion.Tracks.NewTitleWork"/>), before the tasks take what's left.</summary>
    public async Task ReadNewAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken)
    {
        var items = Nitrate.Companion.Tracks.NewTitleWork.Items(_library, ids);
        var run = new TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Whole files", ids), _log, TimeSpan.FromMinutes(10)) { Looked = items.Count };
        var clock = Stopwatch.StartNew();
        foreach (var item in items)
        {
            cancellationToken.ThrowIfCancellationRequested();
            switch (await ReadAsync(item, TogetherFor.Whole, clock.Elapsed < PictureBudget, cancellationToken).ConfigureAwait(false))
            {
                case true:
                    run.Read++;
                    break;
                case false:
                    run.Failed++;
                    break;
                default:
                    run.AlreadyDone++;
                    break;
            }
        }

        run.Finish();
    }

    private async Task ReadAsync(BaseItem item, TogetherFor why, CancellationToken cancellationToken)
    {
        // Only the tasks' own reading: what someone asked for reads just that.
        if (TaskRun.Current is { } run && await ReadAsync(item, why, true, cancellationToken).ConfigureAwait(false) == true)
        {
            run.Count("read in one go");
        }
    }

    /// <summary>Reads [item] once for all it needs: true when read, false when that failed, null when there's nothing to gain.</summary>
    private async Task<bool?> ReadAsync(BaseItem item, TogetherFor why, bool pictures, CancellationToken cancellationToken)
    {
        var version = IntroScanJob.VersionOf(item);
        if (item is not Video { VideoType: VideoType.VideoFile } || string.IsNullOrEmpty(item.Path)
            || (why == TogetherFor.Opening && !_pictures.IsNew(item.Id))
            || !_failures.MayRead(item.Id, version)
            || Plan(item, why, pictures) is not { Reads: >= 2 } wanted
            || !File.Exists(item.Path))
        {
            return null;
        }

        // Longer than one part may take: every frame is decoded along with the rest.
        using var title = TaskRun.Current?.Title(item.Name, item.Path, cancellationToken, TaskRun.LimitFor(TaskRun.SizeOf(item.Path)) * (wanted.Pictures ? 3 : 1));
        var token = title?.Token ?? cancellationToken;
        var folder = Path.Combine(_folder, Guid.NewGuid().ToString("N"));
        try
        {
            Directory.CreateDirectory(folder);
            var before = Meta(item.Path);
            var found = await FileReading.Gate.RunAsync(() => RunAsync(item.Path, wanted, folder, token), token).ConfigureAwait(false);
            token.ThrowIfCancellationRequested();
            if (Meta(item.Path) != before)
            {
                throw new InvalidOperationException("the file changed while it was read");
            }

            await KeepAsync(item, wanted, found, before, folder, cancellationToken).ConfigureAwait(false);
            _failures.Succeeded(item.Id);
            return true;
        }
        catch (Exception) when (cancellationToken.IsCancellationRequested)
        {
            throw;
        }
        catch (Exception e)
        {
            // Each task then reads its own part, and says for itself what can't be read.
            _failures.Failed(item.Id, version, why: title?.TimedOut == true ? title.TimedOutWhy : ReadFailedException.Of(e));
            TaskRun.Current?.Note("couldn't read " + item.Name + " in one go, so its parts are read one by one: " + (title?.TimedOut == true ? title.TimedOutWhy.English : e.Message), warning: true);
            return false;
        }
        finally
        {
            try
            {
                Directory.Delete(folder, recursive: true);
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                // Cleared from the cache folder in time.
            }
        }
    }

    private Wanted? Plan(BaseItem item, TogetherFor why, bool pictures)
    {
        var streams = _sources.GetMediaStreams(item.Id).ToList();
        if (streams.Count == 0)
        {
            return null;
        }

        var (text, packets) = _lines.WholeDue(item);
        var audio = streams.FirstOrDefault(s => s.Type == MediaStreamType.Audio && !s.IsExternal);
        var isNew = _pictures.IsNew(item.Id);
        return new Wanted(
            text ? Copies(item, streams) : Array.Empty<(int, string, string, string)>(),
            packets
                ? streams.Where(s => s.Type == MediaStreamType.Subtitle && !s.IsExternal && LineIndexJob.PictureCodecs.Contains(s.Codec ?? string.Empty))
                    .Select(s => (EncodingHelper.FindIndex(streams, s), s.Index)).ToList()
                : Array.Empty<(int, int)>(),
            audio != null && _credits.MixDue(item) ? Math.Clamp(audio.Channels ?? 2, 1, 8) : 0,
            audio != null && (isNew || why == TogetherFor.WholeSound) && item is Episode e && _intros.WholeSoundDue(e),
            pictures && streams.Any(s => s.Type == MediaStreamType.Video) && _pictures.WholeDue(item));
    }

    /// <summary>
    /// The copies Jellyfin would make of [item]'s subtitle tracks the first time any is asked for
    /// (its SubtitleEncoder: every track it can extract, at once), those it has already left out.
    /// </summary>
    private List<(int Stream, string Codec, string Format, string Path)> Copies(BaseItem item, IReadOnlyList<MediaStream> streams)
    {
        var copies = new List<(int, string, string, string)>();
        var meta = Meta(item.Path);
        foreach (var s in streams.Where(s => s is { Type: MediaStreamType.Subtitle, IsExternal: false, IsExtractableSubtitleStream: true, SupportsExternalStream: true }))
        {
            var (extension, codec, format) = CopyOf(s.Codec);
            if (_paths.GetSubtitlePath(item.Id.ToString("N", CultureInfo.InvariantCulture), s.Index, "." + extension) is { Length: > 0 } path
                && !(File.Exists(path) && new FileInfo(path).Length > 0 && File.Exists(path + ".meta") && File.ReadAllText(path + ".meta") == meta))
            {
                copies.Add((EncodingHelper.FindIndex(streams, s), codec, format, path));
            }
        }

        return copies;
    }

    /// <summary>How Jellyfin keeps its copy of a subtitle track of [codec]: the file's extension, the codec written and ffmpeg's format.</summary>
    public static (string Extension, string Codec, string Format) CopyOf(string? codec) => (codec ?? string.Empty).ToLowerInvariant() switch
    {
        "ass" => ("ass", "copy", "ass"),
        "ssa" => ("ssa", "copy", "ass"),
        "pgssub" => ("sup", "copy", "sup"),
        "srt" or "subrip" => ("srt", "copy", "srt"),
        var c when MediaStream.IsVobSubFormat(c) => ("mks", "copy", "matroska"),
        _ => ("srt", "srt", "srt"),
    };

    /// <summary>What Jellyfin writes beside a copy (<c>.meta</c>) to tell which revision of [path] it was made from.</summary>
    private string Meta(string path)
    {
        var info = _files.GetFileInfo(path);
        return string.Create(CultureInfo.InvariantCulture, $"{info.Length}:{info.LastWriteTimeUtc.Ticks}");
    }

    /// <summary>ffmpeg's arguments: [path] read once, an output in [folder] for each part of [wanted] (the mix's sound on its standard output).</summary>
    public static IReadOnlyList<string> Arguments(string path, Wanted wanted, string folder)
    {
        var args = new List<string> { "-hide_banner", "-nostdin", "-nostats", "-y", "-loglevel", wanted.Pictures ? "info" : "error" };
        if (wanted.Pictures)
        {
            args.AddRange(new[] { "-skip_loop_filter", "all" });
        }

        args.AddRange(new[] { "-i", path });
        if (wanted.Pictures)
        {
            // Both from the same decoded frames: the keyframes' lower band, and each cut's time. The first
            // frame goes out with the cuts: ffmpeg 7 fails a run with an output that never gets a frame.
            var keyframes = FormattableString.Invariant($"select='key*(isnan(prev_selected_t)+gte(t-prev_selected_t\\,{KeyframesApart}))'");
            args.AddRange(new[] { "-filter_complex", "[0:v:0]split[a][b];[a]" + keyframes + "," + PictureLines.LowBandFilter("showinfo@low") + "[low];[b]" + SceneCuts.Filter("showinfo@cuts", first: true) + "[cuts]" });
        }

        for (var i = 0; i < wanted.Text.Count; i++)
        {
            var (stream, codec, format, _) = wanted.Text[i];
            args.AddRange(new[] { "-map", "0:" + stream.ToString(CultureInfo.InvariantCulture), "-an", "-vn", "-c:s", codec, "-f", format, TextFile(folder, i) });
        }

        if (wanted.Packets.Count > 0)
        {
            args.AddRange(wanted.Packets.SelectMany(p => new[] { "-map", "0:" + p.Stream.ToString(CultureInfo.InvariantCulture) }));
            args.AddRange(new[] { "-c:s", "copy", "-f", "framecrc", Path.Combine(folder, "packets") });
        }

        if (wanted.Sound)
        {
            // No track named, as when it's read alone, so ffmpeg takes the same one and the fingerprints compare.
            args.AddRange(new[] { "-vn", "-sn", "-dn", "-ac", "1", "-ar", AudioPrint.SampleRate.ToString(CultureInfo.InvariantCulture), "-f", "s16le", Path.Combine(folder, "sound") });
        }

        if (wanted.Pictures)
        {
            args.AddRange(new[] { "-map", "[low]", "-fps_mode", "passthrough", "-f", "rawvideo", Path.Combine(folder, "low") });
            args.AddRange(new[] { "-map", "[cuts]", "-fps_mode", "passthrough", "-f", "null", "-" });
        }

        if (wanted.MixChannels > 0)
        {
            args.AddRange(MixReader.Output(wanted.MixChannels));
        }

        return args;
    }

    private static string TextFile(string folder, int i) => Path.Combine(folder, "text" + i.ToString(CultureInfo.InvariantCulture));

    private async Task<(MixMeter? Mix, List<double> Low, List<double> Cuts)> RunAsync(string path, Wanted wanted, string folder, CancellationToken cancellationToken)
    {
        var info = new ProcessStartInfo(_encoder.EncoderPath) { RedirectStandardOutput = true, RedirectStandardError = true, UseShellExecute = false, CreateNoWindow = true };
        foreach (var arg in Arguments(path, wanted, folder))
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info) ?? throw new InvalidOperationException("ffmpeg didn't start");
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
        var (low, cuts, said) = (new List<double>(), new List<double>(), new Queue<string>());
        var errors = Task.Run(
            async () =>
            {
                while (await process.StandardError.ReadLineAsync(CancellationToken.None).ConfigureAwait(false) is { } line)
                {
                    if (line.Contains("showinfo@", StringComparison.Ordinal))
                    {
                        if (CreditScanJob.ShowInfoTime(line) is { } t)
                        {
                            (line.Contains("showinfo@low", StringComparison.Ordinal) ? low : cuts).Add(t);
                        }

                        continue;
                    }

                    said.Enqueue(line);
                    if (said.Count > 200)
                    {
                        said.Dequeue();
                    }
                }
            },
            CancellationToken.None);
        var meter = wanted.MixChannels > 0 ? new MixMeter(wanted.MixChannels) : null;
        if (meter != null)
        {
            await MixReader.MeasureAsync(process.StandardOutput.BaseStream, meter, cancellationToken).ConfigureAwait(false);
        }

        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        cancellationToken.ThrowIfCancellationRequested();
        return process.ExitCode == 0
            ? (meter, low, cuts.Skip(1).ToList())
            : throw new ReadFailedException(FfmpegErrors.Said(said, process.ExitCode, "picture"));
    }

    /// <summary>Keeps what one read found, each part as its own task would have.</summary>
    private async Task KeepAsync(BaseItem item, Wanted wanted, (MixMeter? Mix, List<double> Low, List<double> Cuts) found, string meta, string folder, CancellationToken cancellationToken)
    {
        if (wanted.Sound && item is Episode episode)
        {
            var bytes = await File.ReadAllBytesAsync(Path.Combine(folder, "sound"), cancellationToken).ConfigureAwait(false);
            _intros.KeepWholeSound(episode, MemoryMarshal.Cast<byte, short>(bytes.AsSpan(0, bytes.Length & ~1)));
        }

        if (wanted.Pictures)
        {
            _pictures.KeepWhole(item, LowFrames(Path.Combine(folder, "low"), found.Low), found.Cuts);
        }

        for (var i = 0; i < wanted.Text.Count; i++)
        {
            await KeepCopyAsync(TextFile(folder, i), wanted.Text[i].Path, meta, cancellationToken).ConfigureAwait(false);
        }

        IReadOnlyDictionary<int, List<LineIndexJob.SubtitlePacket>>? packets = null;
        if (wanted.Packets.Count > 0)
        {
            packets = PacketList(File.ReadLines(Path.Combine(folder, "packets")), wanted.Packets.Select(p => p.Index).ToList());
        }

        // Before the mix, which goes by the lines spoken. Either says for itself what it couldn't read.
        await _lines.KeepWholeAsync(item, packets, cancellationToken).ConfigureAwait(false);
        if (found.Mix is { Blocks.Count: > 0 } mix)
        {
            TaskRun.Current?.Note(CreditScanJob.Label(item) + ": " + CreditScanJob.MixSaid(_credits.KeepMix(item, mix)));
        }
    }

    private async Task KeepCopyAsync(string made, string path, string meta, CancellationToken cancellationToken)
    {
        try
        {
            if (!File.Exists(made) || new FileInfo(made).Length == 0)
            {
                // An empty track: Jellyfin keeps no copy of one either.
                return;
            }

            if (path.EndsWith("ass", StringComparison.OrdinalIgnoreCase))
            {
                // As Jellyfin's own copies have it.
                var text = await File.ReadAllTextAsync(made, cancellationToken).ConfigureAwait(false);
                await File.WriteAllTextAsync(made, text.Replace(",Arial,", ",Arial Unicode MS,", StringComparison.Ordinal), cancellationToken).ConfigureAwait(false);
            }

            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            File.Move(made, path, overwrite: true);
            await File.WriteAllTextAsync(path + ".meta", meta, cancellationToken).ConfigureAwait(false);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            // Jellyfin has it open, say: it makes its own when asked.
            _log.LogInformation("Whole files: couldn't keep the subtitle copy {Path}: {Message}", path, e.Message);
        }
    }

    private static List<(long AtMs, bool Writing)> LowFrames(string path, IReadOnlyList<double> times)
    {
        var frames = new List<(long, bool)>();
        var luma = new byte[LowText.Width * LowText.Height];
        using var file = File.OpenRead(path);
        while (frames.Count < times.Count && file.ReadAtLeast(luma, luma.Length, throwOnEndOfStream: false) == luma.Length)
        {
            frames.Add(((long)Math.Round(times[frames.Count] * 1000), LowText.HasWriting(luma)));
        }

        return frames;
    }

    /// <summary>
    /// The packets of an ffmpeg <c>framecrc</c> list ([lines]: "stream, dts, pts, duration, size, crc",
    /// in each stream's <c>#tb</c> units) by Jellyfin's stream index ([indexes], in the list's order).
    /// </summary>
    public static IReadOnlyDictionary<int, List<LineIndexJob.SubtitlePacket>> PacketList(IEnumerable<string> lines, IReadOnlyList<int> indexes)
    {
        var units = new Dictionary<int, double>();
        var packets = indexes.ToDictionary(i => i, _ => new List<LineIndexJob.SubtitlePacket>());
        foreach (var line in lines)
        {
            if (line.StartsWith("#tb ", StringComparison.Ordinal))
            {
                var parts = line[4..].Split(new[] { ':', '/' }, StringSplitOptions.TrimEntries);
                units[int.Parse(parts[0], CultureInfo.InvariantCulture)] = 1000.0 * long.Parse(parts[1], CultureInfo.InvariantCulture) / long.Parse(parts[2], CultureInfo.InvariantCulture);
                continue;
            }

            var p = line.Split(',', StringSplitOptions.TrimEntries);
            if (line.StartsWith('#') || p.Length < 5
                || !int.TryParse(p[0], NumberStyles.Integer, CultureInfo.InvariantCulture, out var stream) || stream >= indexes.Count
                || !long.TryParse(p[2], NumberStyles.Integer, CultureInfo.InvariantCulture, out var pts)
                || !long.TryParse(p[3], NumberStyles.Integer, CultureInfo.InvariantCulture, out var duration)
                || !int.TryParse(p[4], NumberStyles.Integer, CultureInfo.InvariantCulture, out var size))
            {
                continue;
            }

            var unit = units.GetValueOrDefault(stream, 1);
            packets[indexes[stream]].Add(new(indexes[stream], (long)(pts * unit), duration > 0 ? (long)(duration * unit) : null, size));
        }

        return packets;
    }
}
