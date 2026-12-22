using System.Collections.Concurrent;
using System.Diagnostics;
using System.Globalization;
using System.Text.Json;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.TrackFixes;

/// <summary>
/// What the picture says for smart subtitle styling, read once per file version and kept in the
/// Companion's database (kind <c>picturelines</c>; nothing written to the library): where each sign
/// line's sign is (its place, slant, colours and any slow pan; stage 2), and when writing sits low in
/// the picture where subtitles go (stage 3). Read when someone plays a title in the smart look (asked
/// through the Lines call, one title at a time, before the nightly tasks), and once for each new title
/// as it is added, the night (after "Index spoken lines") taking what was missed.
/// </summary>
public class PictureLines
{
    /// <summary>The record kind.</summary>
    public const string Kind = "picturelines";

    /// <summary>At most this many sign lines a track are looked at (an episode usually has 10 to 50).</summary>
    public const int MaxSigns = 80;

    /// <summary>Sign lines shorter than this are left at the top (too brief to look at).</summary>
    public const long MinSignMs = 700;

    /// <summary>Reading new titles as they are added stops after this long; the rest waits for the night.</summary>
    public static readonly TimeSpan Budget = TimeSpan.FromMinutes(90);

    private const string Owner = "server";
    private static readonly JsonSerializerOptions Json = new();

    private readonly Nitrate.Companion.Storage.CompanionDb _db;
    private readonly ILibraryManager _library;
    private readonly IMediaSourceManager _sources;
    private readonly Nitrate.Companion.Lines.LineIndexJob _subtitles;
    private readonly IMediaEncoder? _encoder;
    private readonly TimeProvider _time;
    private readonly ILogger<PictureLines> _log;
    private readonly ConcurrentDictionary<string, byte> _asked = new();
    private readonly SemaphoreSlim _one = new(1, 1);

    /// <summary>Asked before a file is read, so it is read once for every task that goes through the whole of it (<see cref="Nitrate.Companion.Scanning.TogetherReader"/> sets it).</summary>
    public Func<BaseItem, Nitrate.Companion.Scanning.TogetherFor, CancellationToken, Task>? Together { get; set; }

    /// <summary>Initializes a new instance of the <see cref="PictureLines"/> class.</summary>
    public PictureLines(Nitrate.Companion.Storage.CompanionDb db, ILibraryManager library, IMediaSourceManager sources, Nitrate.Companion.Lines.LineIndexJob subtitles, TimeProvider time, ILogger<PictureLines> log, IMediaEncoder? encoder = null)
    {
        _db = db;
        _library = library;
        _sources = sources;
        _subtitles = subtitles;
        _time = time;
        _log = log;
        _encoder = encoder;
    }

    /// <summary>One title's low writing, kept per file version.</summary>
    /// <param name="Version">The file version read.</param>
    /// <param name="Spans">The stretches with writing low in the picture (ms).</param>
    public record LowRecord(string Version, IReadOnlyList<long[]> Spans);

    /// <summary>One track's sign placements, kept per file version.</summary>
    /// <param name="Version">The file version read.</param>
    /// <param name="Signs">Each placed sign line.</param>
    public record SignsRecord(string Version, IReadOnlyList<SignPlaceOut> Signs);

    /// <summary>One title's scene cuts, kept per file version.</summary>
    /// <param name="Version">The file version read.</param>
    /// <param name="Cuts">Each cut's time (ms).</param>
    public record CutsRecord(string Version, IReadOnlyList<long> Cuts);

    /// <summary>The reading's own version: a reading made before it changed (signs without their finish) is made again.</summary>
    public const string Reading = "r4";

    /// <summary>A title's version as read: when it changed and its streams (another file, or tracks added, reads it again), and how it was read.</summary>
    public static string VersionOf(BaseItem item, IEnumerable<MediaStream> streams) =>
        string.Join(';', new[] { Reading, item.DateModified.Ticks.ToString(CultureInfo.InvariantCulture) }.Concat(streams.Select(s => $"{s.Index}:{s.Codec}:{s.Path}")));

    /// <summary>Whether [stream] is a plain text track smart styling draws (not ASS/SSA, kept as made).</summary>
    public static bool IsPlainText(MediaStream stream) =>
        stream.Type == MediaStreamType.Subtitle && stream.IsTextSubtitleStream && (stream.Codec ?? string.Empty).ToLowerInvariant() is not ("ass" or "ssa");

    /// <summary>
    /// What is kept for [itemId]'s track [index] at the file's current version: the sign placements,
    /// the low writing and the scene cuts, each null when not read yet.
    /// </summary>
    public (IReadOnlyList<SignPlaceOut>? Signs, IReadOnlyList<(long StartMs, long EndMs)>? Low, IReadOnlyList<long>? Cuts) Kept(Guid itemId, int index)
    {
        if (_library.GetItemById(itemId) is not { } item)
        {
            return (null, null, null);
        }

        var version = VersionOf(item, _sources.GetMediaStreams(itemId));
        var low = Read<LowRecord>(LowKey(itemId)) is { } l && l.Version == version ? l.Spans.Select(s => (s[0], s[1])).ToList() : null;
        var signs = Read<SignsRecord>(SignsKey(itemId, index)) is { } s && s.Version == version ? s.Signs : null;
        var cuts = Read<CutsRecord>(CutsKey(itemId)) is { } c && c.Version == version ? c.Cuts : null;
        return (signs, low, cuts);
    }

    /// <summary>
    /// When writing sits low in [itemId]'s picture where subtitles go (subtitles burned into the video,
    /// among other things), as kept for this file version, else read now (the keyframes only; a minute
    /// or so) and kept; null when the picture can't be read.
    /// </summary>
    public async Task<IReadOnlyList<(long StartMs, long EndMs)>?> LowWritingAsync(Guid itemId, bool priority, CancellationToken cancellationToken)
    {
        if (_library.GetItemById(itemId) is not Video item || string.IsNullOrEmpty(item.Path) || !File.Exists(item.Path))
        {
            return null;
        }

        var version = VersionOf(item, _sources.GetMediaStreams(itemId));
        if (Read<LowRecord>(LowKey(itemId)) is { } kept && kept.Version == version)
        {
            return kept.Spans.Select(s => (s[0], s[1])).ToList();
        }

        if (_encoder == null)
        {
            return null;
        }

        var runtimeMs = (item.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var keyframes = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => LowBandAsync(item.Path, cancellationToken), cancellationToken, priority).ConfigureAwait(false);
        var spans = LowText.Spans(keyframes, runtimeMs);
        cancellationToken.ThrowIfCancellationRequested();
        Put(LowKey(itemId), new LowRecord(version, spans.Select(s => new[] { s.StartMs, s.EndMs }).ToList()));
        return spans;
    }

    /// <summary>
    /// Asks for [itemId]'s track [index] to be read (someone is watching it in the smart look): once,
    /// in the background, one title at a time, before the nightly tasks. Nothing when it's kept or
    /// already asked for.
    /// </summary>
    public void Ask(Guid itemId, int index)
    {
        if (_encoder == null || !_asked.TryAdd(SignsKey(itemId, index), 0))
        {
            return;
        }

        _ = Task.Run(async () =>
        {
            try
            {
                await _one.WaitAsync().ConfigureAwait(false);
                try
                {
                    using var limit = new CancellationTokenSource(TimeSpan.FromMinutes(20));
                    await ReadAsync(itemId, index, priority: true, limit.Token).ConfigureAwait(false);
                }
                finally
                {
                    _one.Release();
                }
            }
            catch (Exception e) when (e is not OutOfMemoryException)
            {
                _log.LogWarning("Smart subtitles: couldn't read the picture of {Item}: {Message}", itemId, e.Message);
            }
            finally
            {
                _asked.TryRemove(SignsKey(itemId, index), out _);
            }
        });
    }

    /// <summary>
    /// Reads what isn't kept for this file version: [itemId]'s low writing, track [index]'s signs, then
    /// the scene cuts (the slowest: every frame decoded; kept last so the signs show sooner).
    /// </summary>
    public async Task ReadAsync(Guid itemId, int index, bool priority, CancellationToken cancellationToken)
    {
        if (_encoder == null || _library.GetItemById(itemId) is not Video item || string.IsNullOrEmpty(item.Path) || !File.Exists(item.Path))
        {
            return;
        }

        var streams = _sources.GetMediaStreams(itemId).ToList();
        var version = VersionOf(item, streams);
        var video = streams.FirstOrDefault(s => s.Type == MediaStreamType.Video);
        var aspect = video is { Width: > 0, Height: > 0 } ? (double)video.Width.Value / video.Height.Value : 16.0 / 9.0;
        var runtimeMs = (item.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;

        if (Read<LowRecord>(LowKey(itemId)) is not { } low || low.Version != version)
        {
            var keyframes = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => LowBandAsync(item.Path, cancellationToken), cancellationToken, priority).ConfigureAwait(false);
            var spans = LowText.Spans(keyframes, runtimeMs);
            cancellationToken.ThrowIfCancellationRequested();
            Put(LowKey(itemId), new LowRecord(version, spans.Select(s => new[] { s.StartMs, s.EndMs }).ToList()));
            _log.LogInformation("Smart subtitles: {Name} has writing low in the picture {Count} times", item.Name, spans.Count);
        }

        var stream = streams.FirstOrDefault(s => s.Index == index);
        if (stream != null && IsPlainText(stream) && (Read<SignsRecord>(SignsKey(itemId, index)) is not { } kept || kept.Version != version))
        {
            await ReadSignsAsync(item, stream, version, aspect, priority, cancellationToken).ConfigureAwait(false);
        }

        if (Read<CutsRecord>(CutsKey(itemId)) is not { } cuts || cuts.Version != version)
        {
            var found = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => CutsAsync(item.Path, cancellationToken), cancellationToken, priority).ConfigureAwait(false);
            cancellationToken.ThrowIfCancellationRequested();
            Put(CutsKey(itemId), new CutsRecord(version, found));
            _log.LogInformation("Smart subtitles: {Name} has {Count} scene cuts", item.Name, found.Count);
        }
    }

    private async Task ReadSignsAsync(Video item, MediaStream stream, string version, double aspect, bool priority, CancellationToken cancellationToken)
    {
        var itemId = item.Id;
        var index = stream.Index;
        var video = _sources.GetMediaStreams(itemId).FirstOrDefault(s => s.Type == MediaStreamType.Video);
        var (sourceWidth, sourceHeight) = (video?.Width ?? 1920, video?.Height ?? 1080);

        var (text, extension) = await _subtitles.ReadSubtitleTextAsync(item, stream, cancellationToken, priority).ConfigureAwait(false);
        var lines = SignLines(TrackPicking.Read(text, extension).Cues);
        var placed = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
            async () =>
            {
                var output = new List<SignPlaceOut>();
                foreach (var line in lines)
                {
                    var frames = new List<byte[]?>();
                    var all = new List<IReadOnlyList<TextBox>>();
                    foreach (var share in SignPlacing.Moments)
                    {
                        var at = line.StartMs + (long)((line.EndMs - line.StartMs) * share);
                        var rgb = await FrameAsync(item.Path, at, cancellationToken).ConfigureAwait(false);
                        frames.Add(rgb);
                        all.Add(rgb == null ? Array.Empty<TextBox>() : PictureText.FindAll(rgb, null, PictureText.Width, PictureText.Height, aspect));
                    }

                    // The strongest writing at each moment; with several pieces on screen, the one that
                    // appeared with the line (not there just before it began).
                    IReadOnlyList<TextBox?> found = all.Select(a => a.FirstOrDefault()).ToList();
                    if (all.Any(a => a.Count > 1))
                    {
                        var before = await FrameAsync(item.Path, Math.Max(0, line.StartMs - SignPlacing.BeforeMs), cancellationToken).ConfigureAwait(false);
                        var there = before == null ? Array.Empty<TextBox>() : PictureText.FindAll(before, null, PictureText.Width, PictureText.Height, aspect);
                        if (SignPlacing.Appeared(there, all) is { } picks && picks.Count(p => p != null) >= 2)
                        {
                            found = picks;
                        }
                    }

                    var seen = found.Where(f => f != null).Select(f => f!).ToList();
                    var lengthsAgree = seen.Count < 2 || seen.Max(f => f.Length) <= seen.Min(f => f.Length) * SignPlacing.LengthsDisagree;
                    SignPlaceOut? placed = null;
                    if (lengthsAgree && SignPlacing.Place(line.StartMs, line.EndMs, found) is { } place)
                    {
                        placed = place;
                    }
                    else if (seen.Count >= 2)
                    {
                        // Writing there but moving in a way three moments can't follow, or partly hidden
                        // for a while (its length changing): looked at more often.
                        var moments = SignPlacing.TrackMoments(line.StartMs, line.EndMs);
                        var candidates = new List<IReadOnlyList<TextBox>>();
                        foreach (var share in moments)
                        {
                            var rgb = await FrameAsync(item.Path, line.StartMs + (long)((line.EndMs - line.StartMs) * share), cancellationToken).ConfigureAwait(false);
                            candidates.Add(rgb == null ? Array.Empty<TextBox>() : PictureText.FindAll(rgb, null, PictureText.Width, PictureText.Height, aspect));
                        }

                        placed = SignPlacing.Track(line.StartMs, line.EndMs, moments, candidates)
                            ?? (lengthsAgree ? null : SignPlacing.Place(line.StartMs, line.EndMs, found));
                    }

                    if (placed == null)
                    {
                        // Not placed for sure: only which side the clearest writing was on, for the line's plain place.
                        if (seen.OrderByDescending(b => b.Score).FirstOrDefault() is { } near)
                        {
                            output.Add(new SignPlaceOut(line.StartMs, line.EndMs, Math.Round(near.X, 4), Math.Round(near.Y, 4), Math.Round(near.Length, 4), Math.Round(near.Thick, 4), 0, SignPlacing.Hex(near.Ink), SignPlacing.Hex(near.Back), Near: true));
                        }

                        continue;
                    }

                    // The lettering's style and curve, from a close, level crop at its clearest moment.
                    var clearest = found.Select((f, i) => (Box: f, At: SignPlacing.Moments[i], Frame: frames[i])).Where(f => f.Box != null).OrderByDescending(f => f.Box!.Score).First();

                    // Writing in a box or bubble (a message, a caption card): the translation goes beside it, in a like box.
                    if (placed.Path == null && placed.X2 == null && clearest.Frame != null && PictureText.Bubble(clearest.Frame, PictureText.Width, PictureText.Height, clearest.Box!) is { } bubble)
                    {
                        placed = placed with { BubbleTop = bubble.Top, BubbleBottom = bubble.Bottom };
                    }

                    var clearestAt = line.StartMs + (long)((line.EndMs - line.StartMs) * clearest.At);
                    var crop = await RunAsync(PictureFace.CropArguments(item.Path, clearestAt, clearest.Box!, sourceWidth, sourceHeight, out var cropWidth), null, cancellationToken).ConfigureAwait(false);
                    if (crop.Length == cropWidth * PictureFace.Height && PictureFace.Read(crop, cropWidth, PictureFace.Height) is { } face)
                    {
                        placed = placed with { Face = PictureFace.Style(face), Sag = placed.Path == null ? PictureFace.Sag(face, placed.Thick) : 0 };
                    }

                    output.Add(placed);
                }

                return output;
            },
            cancellationToken,
            priority).ConfigureAwait(false);
        cancellationToken.ThrowIfCancellationRequested();
        Put(SignsKey(itemId, index), new SignsRecord(version, placed));
        _log.LogInformation(
            "Smart subtitles: placed {Placed} of {Signs} sign lines on {Name}'s pictures ({Bubbles} beside a box or bubble, {Near} only by side)",
            placed.Count(p => !p.Near), lines.Count, item.Name, placed.Count(p => p.BubbleTop != null), placed.Count(p => p.Near));
    }

    /// <summary>
    /// The lines of a plain text track worth looking for a sign under: placed at the top, or reading
    /// like a sign (short, in capitals), long enough to look at; at most <see cref="MaxSigns"/>.
    /// </summary>
    public static IReadOnlyList<RawCue> SignLines(IReadOnlyList<RawCue> cues) =>
        TrackPicking.Signs(cues)
            .Where(p => p.Why is "placed at the top" or "reads like a sign")
            .Select(p => p.Cue)
            .Where(c => c.EndMs - c.StartMs >= MinSignMs)
            .Take(MaxSigns)
            .ToList();

    /// <summary>The record kind naming the titles added and not read yet (kept, so none is missed by a restart).</summary>
    public const string DueKind = "picturesdue";

    /// <summary>Notes that [itemId] was just added: it is read once, soon (<see cref="ReadNewAsync"/>) or, missed then, overnight.</summary>
    public void Arrived(Guid itemId) => _db.PutRecord(DueKind, Owner, LowKey(itemId), "{}", _time.GetUtcNow().ToUnixTimeMilliseconds());

    /// <summary>Whether [itemId] was added and hasn't been read in full yet.</summary>
    public bool IsNew(Guid itemId) => _db.Record(DueKind, Owner, LowKey(itemId)) != null;

    /// <summary>Whether the whole of [item]'s picture is to be read: it is new, has a plain text track to style, and its low writing or cuts aren't kept.</summary>
    public bool WholeDue(BaseItem item)
    {
        if (_encoder == null || !IsNew(item.Id))
        {
            return false;
        }

        var streams = _sources.GetMediaStreams(item.Id).ToList();
        var version = VersionOf(item, streams);
        return Nitrate.Companion.Lines.LineIndexJob.Pick(streams).Any(IsPlainText)
            && (Read<LowRecord>(LowKey(item.Id))?.Version != version || Read<CutsRecord>(CutsKey(item.Id))?.Version != version);
    }

    /// <summary>Keeps [item]'s low writing (from its [keyframes]) and scene [cuts] (seconds), read with the rest of its file; its signs are looked at on their own.</summary>
    public void KeepWhole(BaseItem item, IReadOnlyList<(long AtMs, bool Writing)> keyframes, IEnumerable<double> cuts)
    {
        var version = VersionOf(item, _sources.GetMediaStreams(item.Id));
        var spans = LowText.Spans(keyframes, (item.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond);
        Put(LowKey(item.Id), new LowRecord(version, spans.Select(s => new[] { s.StartMs, s.EndMs }).ToList()));
        Put(CutsKey(item.Id), new CutsRecord(version, SceneCuts.Tidy(cuts.Select(t => (long)Math.Round(t * 1000)))));
    }

    /// <summary>Reads [ids], just added (<see cref="Nitrate.Companion.Tracks.NewTitleWork"/>), within <see cref="Budget"/>.</summary>
    public Task ReadNewAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken) => ReadDueAsync(ids, ids, cancellationToken);

    /// <summary>
    /// Overnight (after "Index spoken lines"): what was added and not read as it came (a restart, a
    /// large import), oldest first, until done: the task is stopped while anyone is watching (<see cref="Nitrate.Companion.Scanning.QuietTask"/>). Titles in the library from before
    /// are read when first played (<see cref="Ask"/>), never ahead: each costs decoding its whole picture.
    /// </summary>
    public Task NightAsync(CancellationToken cancellationToken) => ReadDueAsync(
        _db.Records(DueKind, Owner).Select(r => Guid.TryParse(r.Key, out var id) ? id : Guid.Empty).Where(id => id != Guid.Empty).ToList(),
        null,
        cancellationToken);

    private async Task ReadDueAsync(IReadOnlyCollection<Guid> ids, IReadOnlyCollection<Guid>? only, CancellationToken cancellationToken)
    {
        if (_encoder == null || ids.Count == 0)
        {
            return;
        }

        var run = new Nitrate.Companion.Scanning.TaskRun(Nitrate.Companion.Tracks.NewTitleWork.RunName("Smart subtitles", only), _log, TimeSpan.FromMinutes(10)) { Looked = ids.Count };
        // A new batch is held to its time, so the next new title's intros and credits never wait long.
        var until = only == null ? DateTimeOffset.MaxValue : _time.GetUtcNow() + Budget;
        foreach (var id in ids)
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (_library.GetItemById(id) is not { } item)
            {
                Done(id);
                continue;
            }

            var streams = _sources.GetMediaStreams(id).ToList();
            if (streams.Count == 0)
            {
                // Jellyfin hasn't looked inside it yet.
                run.Later++;
                continue;
            }

            // Each household language's plain text track; a title without one has nothing to style.
            var version = VersionOf(item, streams);
            var due = Nitrate.Companion.Lines.LineIndexJob.Pick(streams).Where(IsPlainText)
                .Where(t => Read<SignsRecord>(SignsKey(id, t.Index))?.Version != version || Read<CutsRecord>(CutsKey(id))?.Version != version)
                .ToList();
            if (due.Count == 0)
            {
                run.AlreadyDone++;
                Done(id);
                continue;
            }

            if (_time.GetUtcNow() > until || !File.Exists(item.Path))
            {
                run.Later++;
                continue;
            }

            if (Together != null)
            {
                await Together(item, Nitrate.Companion.Scanning.TogetherFor.Whole, cancellationToken).ConfigureAwait(false);
            }

            using var title = run.Title(item.Name, item.Path, cancellationToken);
            try
            {
                foreach (var t in due)
                {
                    await ReadAsync(id, t.Index, priority: false, title.Token).ConfigureAwait(false);
                }

                run.Read++;
            }
            catch (Exception) when (cancellationToken.IsCancellationRequested)
            {
                throw;
            }
            catch (Exception e)
            {
                // Not tried again night after night: only when it's played.
                run.Failed++;
                run.Note("couldn't read the picture of " + item.Name + ": " + (title.TimedOut ? title.TimedOutWhy.English : e.Message), warning: true);
            }

            Done(id);
        }

        run.Finish();
    }

    private void Done(Guid itemId) => _db.DeleteRecord(DueKind, Owner, LowKey(itemId));

    /** ffmpeg's arguments for one frame of [path] at [atMs], <see cref="PictureText.Width"/>×<see cref="PictureText.Height"/> RGB on its output. */
    public static IReadOnlyList<string> FrameArguments(string path, long atMs) => new[]
    {
        "-v", "error", "-ss", (atMs / 1000.0).ToString("0.###", CultureInfo.InvariantCulture), "-i", path,
        "-frames:v", "1", "-vf", $"scale={PictureText.Width}:{PictureText.Height}:flags=area,format=rgb24", "-f", "rawvideo", "-",
    };

    /**
     * ffmpeg's arguments for the bottom band of every keyframe of [path] (only keyframes decoded, no
     * deblocking), <see cref="LowText.Width"/>×<see cref="LowText.Height"/> grey on its output, each
     * frame's time logged by <c>showinfo</c>.
     */
    public static IReadOnlyList<string> LowBandArguments(string path)
    {
        return new[]
        {
            "-hide_banner", "-nostdin", "-nostats", "-loglevel", "info", "-skip_frame", "nokey", "-skip_loop_filter", "all",
            "-i", path, "-an", "-sn", "-dn", "-map", "0:v:0", "-fps_mode", "passthrough", "-vf", LowBandFilter("showinfo"), "-f", "rawvideo", "-",
        };
    }

    /// <summary>The filters that take a frame's bottom band, its time logged by [showinfo] (a name of its own where several log).</summary>
    public static string LowBandFilter(string showinfo) =>
        FormattableString.Invariant($"crop=iw:trunc(ih*{LowText.BandBottom - LowText.BandTop:0.###}/2)*2:0:trunc(ih*{LowText.BandTop:0.###}/2)*2,{showinfo},scale={LowText.Width}:{LowText.Height}:flags=area,format=gray");

    private static string LowKey(Guid itemId) => itemId.ToString("N", CultureInfo.InvariantCulture);

    private static string CutsKey(Guid itemId) => "cuts:" + itemId.ToString("N", CultureInfo.InvariantCulture);

    /// <summary>The title's scene cuts: one ffmpeg run over every frame (scaled small), each cut's time.</summary>
    private async Task<IReadOnlyList<long>> CutsAsync(string path, CancellationToken cancellationToken)
    {
        var times = new List<double>();
        await RunAsync(
            SceneCuts.Arguments(path),
            line =>
            {
                if (Nitrate.Companion.Credits.CreditScanJob.ShowInfoTime(line) is { } t)
                {
                    lock (times)
                    {
                        times.Add(t);
                    }
                }
            },
            cancellationToken).ConfigureAwait(false);
        lock (times)
        {
            return SceneCuts.Tidy(times.Select(t => (long)Math.Round(t * 1000)));
        }
    }

    private static string SignsKey(Guid itemId, int index) => $"{itemId:N}:{index}";

    private T? Read<T>(string key)
        where T : class
    {
        try
        {
            return _db.Record(Kind, Owner, key) is { } json ? JsonSerializer.Deserialize<T>(json, Json) : null;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private void Put<T>(string key, T value) => _db.PutRecord(Kind, Owner, key, JsonSerializer.Serialize(value, Json), _time.GetUtcNow().ToUnixTimeMilliseconds());

    /// <summary>One frame at [atMs], <see cref="PictureText.Width"/>×<see cref="PictureText.Height"/> RGB; null when it couldn't be read.</summary>
    private async Task<byte[]?> FrameAsync(string path, long atMs, CancellationToken cancellationToken)
    {
        var size = PictureText.Width * PictureText.Height * 3;
        var bytes = await RunAsync(FrameArguments(path, atMs), null, cancellationToken).ConfigureAwait(false);
        return bytes.Length == size ? bytes : null;
    }

    /// <summary>The keyframes' bottom bands through the title, one ffmpeg run (keyframes only, nothing else decoded), each with its time.</summary>
    private async Task<IReadOnlyList<(long AtMs, bool Writing)>> LowBandAsync(string path, CancellationToken cancellationToken)
    {
        var times = new List<double>();
        var writing = new List<bool>();
        await RunAsync(
            LowBandArguments(path),
            line =>
            {
                if (Nitrate.Companion.Credits.CreditScanJob.ShowInfoTime(line) is { } t)
                {
                    lock (times)
                    {
                        times.Add(t);
                    }
                }
            },
            cancellationToken,
            LowText.Width * LowText.Height,
            luma => writing.Add(LowText.HasWriting(luma))).ConfigureAwait(false);
        lock (times)
        {
            return writing.Take(times.Count).Select((w, i) => ((long)Math.Round(times[i] * 1000), w)).ToList();
        }
    }

    /// <summary>
    /// Runs the server's ffmpeg with [arguments]: its output whole, or with [frameSize] each frame of
    /// that many bytes handed to [frame] as it arrives (one held at a time); each log line to [errorLine].
    /// </summary>
    private async Task<byte[]> RunAsync(IEnumerable<string> arguments, Action<string>? errorLine, CancellationToken cancellationToken, int frameSize = 0, Action<byte[]>? frame = null)
    {
        var info = new ProcessStartInfo(_encoder!.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in arguments)
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info) ?? throw new InvalidOperationException("ffmpeg did not start");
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
        var errors = Task.Run(
            async () =>
            {
                while (await process.StandardError.ReadLineAsync(cancellationToken).ConfigureAwait(false) is { } line)
                {
                    errorLine?.Invoke(line);
                }
            },
            CancellationToken.None);
        using var memory = new MemoryStream();
        if (frame != null && frameSize > 0)
        {
            var buffer = new byte[frameSize];
            while (true)
            {
                var got = 0;
                while (got < frameSize)
                {
                    var n = await process.StandardOutput.BaseStream.ReadAsync(buffer.AsMemory(got, frameSize - got), cancellationToken).ConfigureAwait(false);
                    if (n == 0)
                    {
                        break;
                    }

                    got += n;
                }

                if (got < frameSize)
                {
                    break;
                }

                frame(buffer);
            }
        }
        else
        {
            await process.StandardOutput.BaseStream.CopyToAsync(memory, cancellationToken).ConfigureAwait(false);
        }

        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        return memory.ToArray();
    }
}
