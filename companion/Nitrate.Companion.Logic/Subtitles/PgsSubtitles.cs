using System.Diagnostics;
using System.Globalization;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.IO;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Subtitles;

/// <summary>
/// Blu-ray picture subtitles (PGS) inside a video, for players that draw them over a picture the
/// server converts or repackages. Jellyfin hands them out only once it has read the whole file, which
/// takes minutes for a large film; here a track is read from where the film is playing and passed on
/// as it's read (<see cref="StreamAsync"/>), so nobody waits. At night the tracks people are likely to
/// choose are copied out for the newest titles (<see cref="NightAsync"/>), so playing them needs no
/// second reading of the film at all.
/// </summary>
public sealed class PgsSubtitles : IDisposable
{
    /// <summary>The PGS codec, as Jellyfin and ffprobe name it.</summary>
    public static readonly IReadOnlySet<string> Codecs = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "pgssub", "hdmv_pgs_subtitle", "pgs", "sup" };

    /// <summary>At most this much disk space for the night's copies; the newest titles come first.</summary>
    public const long MaxKeptBytes = 20L * 1024 * 1024 * 1024;

    /// <summary>At most this many titles are copied from in one night.</summary>
    public const int MaxTitlesPerNight = 100;

    /// <summary>Reading starts this far before the position asked for, so a subtitle already on screen there is found too.</summary>
    public const long LeadMs = 30_000;

    /// <summary>How often something is sent while there are no subtitles.</summary>
    private static readonly TimeSpan Quiet = TimeSpan.FromSeconds(15);

    private readonly IMediaSourceManager _sources;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IMediaEncoder _encoder;
    private readonly IPathManager? _paths;
    private readonly ReadFailures _failures;
    private readonly ILogger<PgsSubtitles> _log;
    private readonly string _folder;
    private readonly CancellationTokenSource _stopping = new();

    /// <summary>Initializes a new instance of the <see cref="PgsSubtitles"/> class.</summary>
    public PgsSubtitles(IMediaSourceManager sources, ILibraryManager library, IUserManager users, IMediaEncoder encoder, IApplicationPaths paths, Nitrate.Companion.Storage.CompanionDb db, ILogger<PgsSubtitles> log, IPathManager? serverPaths = null)
    {
        _sources = sources;
        _library = library;
        _users = users;
        _encoder = encoder;
        _paths = serverPaths;
        _failures = new ReadFailures(db, "pgs");
        _log = log;
        _folder = Path.Combine(paths.DataPath, "nitrate-companion", "pgs-subtitles");
    }

    /// <summary>Whether [item]'s stream [index] is a PGS track inside its file, and the file is there.</summary>
    public bool Has(BaseItem item, int index) =>
        !string.IsNullOrEmpty(item.Path) && File.Exists(item.Path) && Embedded(item).Any(s => s.Index == index);

    /// <summary>The whole track when there's a copy of it: the night's, or one the server made; null when there's none.</summary>
    public string? Kept(BaseItem item, int index)
    {
        var ours = PathOf(item, index);
        if (File.Exists(ours))
        {
            return ours;
        }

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

    /// <summary>
    /// The tracks of [tracks] worth a copy: in a language someone here reads subtitles in
    /// ([languages], three letters), or with no language given.
    /// </summary>
    public static IReadOnlyList<int> Wanted(IEnumerable<(int Index, string? Language)> tracks, IReadOnlySet<string> languages) =>
        tracks.Where(t => string.IsNullOrWhiteSpace(t.Language) || t.Language.Equals("und", StringComparison.OrdinalIgnoreCase) || languages.Contains(TrackFixes.TrackFixer.Language3(t.Language) ?? string.Empty))
            .Select(t => t.Index).ToList();

    /// <summary>
    /// The night's part: copies the wanted tracks out of films and episodes, newest first, each file
    /// read once, up to <see cref="MaxTitlesPerNight"/> and <see cref="MaxKeptBytes"/>; copies of
    /// titles gone, changed or past the limit are deleted.
    /// </summary>
    public async Task NightAsync(CancellationToken cancellationToken)
    {
        var languages = _users.GetUsers().Select(u => TrackFixes.TrackFixer.Language3(u.SubtitleLanguagePreference)).OfType<string>()
            .Where(l => l.Length > 0).ToHashSet(StringComparer.OrdinalIgnoreCase);
        // Nobody has said: English, as the apps start with.
        if (languages.Count == 0)
        {
            languages.Add("eng");
        }

        var items = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { Jellyfin.Data.Enums.BaseItemKind.Movie, Jellyfin.Data.Enums.BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
        });
        _failures.KeepOnly(items.Select(i => i.Id).ToHashSet());
        Directory.CreateDirectory(_folder);
        var run = new TaskRun("Picture subtitles", _log, TimeSpan.FromMinutes(5)) { Looked = items.Count };
        var keep = new HashSet<string>(StringComparer.Ordinal);
        long bytes = 0;
        var titles = 0;
        foreach (var item in items.OrderByDescending(i => i.DateCreated))
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (bytes >= MaxKeptBytes)
            {
                break;
            }

            if (string.IsNullOrEmpty(item.Path) || !File.Exists(item.Path))
            {
                // A drive that isn't there tonight: its titles' copies stay.
                keep.UnionWith(Directory.EnumerateFiles(_folder, item.Id.ToString("N", CultureInfo.InvariantCulture) + "-*.sup"));
                continue;
            }

            var wanted = Wanted(Embedded(item).Select(s => (s.Index, (string?)s.Language)), languages);
            if (wanted.Count == 0)
            {
                continue;
            }

            // A copy the server made itself does as well; only the ones there are none of are read.
            var missing = wanted.Where(i => Kept(item, i) == null).ToList();
            var version = Version(item);
            if (missing.Count > 0 && _failures.MayRead(item.Id, version))
            {
                if (titles >= MaxTitlesPerNight)
                {
                    run.Later++;
                }
                else
                {
                    titles++;
                    await CopyAsync(run, item, missing, version, cancellationToken).ConfigureAwait(false);
                }
            }
            else if (missing.Count == 0)
            {
                run.AlreadyDone++;
            }

            foreach (var path in wanted.Select(i => PathOf(item, i)).Where(File.Exists))
            {
                keep.Add(path);
                bytes += new FileInfo(path).Length;
            }
        }

        foreach (var old in Directory.EnumerateFiles(_folder).Where(p => !keep.Contains(p)).ToList())
        {
            File.Delete(old);
        }

        run.Finish();
    }

    private async Task CopyAsync(TaskRun run, BaseItem item, IReadOnlyList<int> indexes, string version, CancellationToken cancellationToken)
    {
        using var title = run.Title(item.Name, item.Path, cancellationToken);
        var token = title.Token;
        try
        {
            await FileReading.Gate.RunAsync(() => CopyOutAsync(item, indexes, token), token).ConfigureAwait(false);
            _failures.Succeeded(item.Id);
            run.Read++;
        }
        catch (OperationCanceledException) when (title.TimedOut)
        {
            _failures.Failed(item.Id, version, why: title.TimedOutWhy);
            run.Failed++;
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            // Waits a day, a week, then a month before another try (or until the file changes).
            _failures.Failed(item.Id, version);
            run.Failed++;
            _log.LogWarning("Picture subtitles: couldn't copy them from {Name}: {Message}", item.Name, e.Message);
        }
    }

    private async Task CopyOutAsync(BaseItem item, IReadOnlyList<int> indexes, CancellationToken cancellationToken)
    {
        var outputs = indexes.Select(i => (Index: i, Path: PathOf(item, i), Temp: PathOf(item, i) + ".tmp")).ToList();
        var arguments = new List<string> { "-hide_banner", "-nostdin", "-loglevel", "error", "-y", "-i", item.Path };
        foreach (var o in outputs)
        {
            arguments.AddRange(new[] { "-map", "0:" + o.Index.ToString(CultureInfo.InvariantCulture), "-c", "copy", "-f", "sup", o.Temp });
        }

        try
        {
            using var process = Start(_encoder.EncoderPath, arguments, output: false);
            try
            {
                var errors = await process.StandardError.ReadToEndAsync(cancellationToken).ConfigureAwait(false);
                await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
                if (process.ExitCode != 0)
                {
                    throw new ReadFailedException(FfmpegErrors.Said(new[] { errors }, process.ExitCode, "subtitles"));
                }
            }
            finally
            {
                Stop(process);
            }

            foreach (var o in outputs)
            {
                File.Move(o.Temp, o.Path, overwrite: true);
            }
        }
        finally
        {
            foreach (var o in outputs)
            {
                File.Delete(o.Temp);
            }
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

    private static string Version(BaseItem item)
    {
        var file = new FileInfo(item.Path);
        return string.Create(CultureInfo.InvariantCulture, $"{file.Length:x}-{file.LastWriteTimeUtc.Ticks:x}");
    }

    private string PathOf(BaseItem item, int index) =>
        Path.Combine(_folder, string.Create(CultureInfo.InvariantCulture, $"{item.Id:N}-{index}-{Version(item)}.sup"));
}
