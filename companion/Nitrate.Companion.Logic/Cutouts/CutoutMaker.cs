using System.Diagnostics;
using System.Text.RegularExpressions;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Hosting;

namespace Nitrate.Companion.Cutouts;

/// <summary>One cutout made for a show or film.</summary>
/// <param name="Id">Its name on disk and in its address (32 hex digits, new each time it's made).</param>
/// <param name="Kind">"backdrop" (from the title's own backdrops) or "frame" (from a frame of an episode, or of the film).</param>
/// <param name="From">The item it came from: the title itself for a backdrop, the episode (or film) for a frame.</param>
/// <param name="Width">Pixels across.</param>
/// <param name="Height">Pixels down.</param>
/// <param name="File">Its file name (the id and the format: .webp, or .png where the server's ffmpeg has no WebP).</param>
/// <param name="Score">How good a cutout it made (<see cref="MaskReading.Score"/>).</param>
/// <param name="Scene">A frame's own picture behind it, blurred and darkened (JPEG file name), for the players' depth still; null for a backdrop.</param>
/// <param name="Place">Where the cutout stands in <paramref name="Scene"/>.</param>
/// <param name="AtMs">For a frame: where in its episode (or the film) it was taken; 0 when not known.</param>
/// <param name="Source">The picture it was cut from (<see cref="CutoutMaker.SourceOf"/>): a removed cutout's isn't cut again.</param>
public sealed record Cutout(string Id, string Kind, Guid From, int Width, int Height, string File, double Score, string? Scene = null, ScenePlace? Place = null, long AtMs = 0, string? Source = null);

/// <summary>Where a cutout stands in its scene, as fractions of the scene's width and height.</summary>
public sealed record ScenePlace(double Left, double Top, double Width, double Height);

/// <summary>A show's or film's cutouts, and which version of its pictures they were made from.</summary>
/// <param name="Version">Its backdrops and the episodes read (made again when they change).</param>
/// <param name="Cutouts">The cutouts, best first.</param>
/// <param name="Made">When.</param>
/// <param name="Problem">Why none could be made (the engine or model missing), tried again a day later; null when made.</param>
/// <param name="Asked">When someone last asked for them (to the hour, <see cref="CutoutStore.AskedEvery"/>): past the store's cap, those asked for longest ago go first.</param>
/// <param name="Said">What the last making said (how many were made and why pictures were left out), for the admin's overview.</param>
/// <param name="Removed">The pictures an administrator removed a cutout of (<see cref="CutoutMaker.SourceOf"/>): none is cut from them until Restore.</param>
public sealed record CutoutSet(string Version, IReadOnlyList<Cutout> Cutouts, DateTimeOffset Made, string? Problem = null, DateTimeOffset? Asked = null, string? Said = null, IReadOnlyList<string>? Removed = null);

/// <summary>
/// Makes title themes' cutouts (feature <c>cutouts</c>): a show's or film's characters cut out of its
/// own backdrops and of frames of its episodes (or the film), by the shell's segmentation model
/// (<see cref="ICutting"/>). An app asking for a title puts it on the list for the overnight work
/// (<see cref="Overnight.OvernightWork"/>, which decides when work runs): the titles asked for most
/// recently go first, one at a time, its frames read under the file-reading gate, stopping between
/// pictures when anyone plays (the title goes back on the list). Kept until its pictures change.
/// Frames are listed only to people who have reached them (<see cref="Clips.TitleClipRules.Reached"/>,
/// the same rule as later moments), and a picture an administrator removed a cutout of isn't cut
/// again until Restore.
/// </summary>
public sealed class CutoutMaker : Overnight.IOvernightJob
{
    /// <summary>Backdrops read at most.</summary>
    public const int Backdrops = 4;

    /// <summary>Episodes (spread through the show) a frame is taken from at most.</summary>
    public const int Episodes = 6;

    /// <summary>Where in an episode (or film) frames are taken, as shares of its running time.</summary>
    public static readonly double[] FrameAt = { 0.36, 0.64 };

    /// <summary>Cutouts kept per title at most.</summary>
    public const int Kept = 8;

    /// <summary>The tallest a cutout is kept.</summary>
    public const int MaxHeight = 1000;

    /// <summary>Pictures are read at most this size (either side) before cutting.</summary>
    public const int WorkingSize = 1600;

    /// <summary>A title whose cutouts couldn't be made is tried again after this long.</summary>
    public static readonly TimeSpan RetryAfter = TimeSpan.FromDays(1);

    // Titles asked for that need making, with when they were asked (made most recent first).
    private readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, DateTimeOffset> _wanted = new();

    private readonly CutoutStore _store;
    private readonly ILibraryManager _library;
    private readonly IUserDataManager _userData;
    private readonly IMediaEncoder _encoder;
    private readonly ILogger<CutoutMaker> _log;
    private readonly ICutting? _cutting;
    private readonly Nitrate.Companion.Clips.FrameLooker? _looker;
    private readonly Nitrate.Companion.Clips.TitleSwitches? _switches;

    /// <summary>Initializes a new instance of the <see cref="CutoutMaker"/> class.</summary>
    public CutoutMaker(CutoutStore store, ILibraryManager library, IUserDataManager userData, IMediaEncoder encoder, ILogger<CutoutMaker> log, ICutting? cutting = null, Nitrate.Companion.Clips.FrameLooker? looker = null, Nitrate.Companion.Clips.TitleSwitches? switches = null)
    {
        _switches = switches;
        _looker = looker;
        _store = store;
        _library = library;
        _userData = userData;
        _encoder = encoder;
        _log = log;
        _cutting = cutting;
    }

    /// <summary>Whose cutouts an item's are: an episode's or season's show, else the item itself (films and shows only).</summary>
    public BaseItem? OwnerOf(BaseItem item) => item switch
    {
        Episode e => e.Series,
        Season s => s.Series,
        Series or Movie => item,
        _ => null,
    };

    /// <summary>
    /// <paramref name="owner"/>'s cutouts <paramref name="user"/> may see (frames only from what they've
    /// watched), and whether they're on the list for the overnight work (missing or out of date).
    /// </summary>
    public (IReadOnlyList<Cutout> Cutouts, bool Making) For(BaseItem owner, User user)
    {
        if (!_store.On || _switches?.IsOff(owner.Id) == true)
        {
            return (Array.Empty<Cutout>(), false);
        }

        _store.Asked(owner.Id);
        var set = _store.Get(owner.Id);
        var making = _cutting != null && Needs(owner, set);
        if (making)
        {
            _wanted[owner.Id] = DateTimeOffset.UtcNow;
        }

        var shown = (set?.Cutouts ?? Array.Empty<Cutout>()).Where(c => Reached(user, c)).ToList();
        return (shown, making);
    }

    /// <summary>Whether [user] may see cutout [c]: a backdrop always, a frame once they've reached it in its episode (or the film).</summary>
    public bool Reached(User user, Cutout c)
    {
        if (c.Kind != "frame")
        {
            return true;
        }

        if (_library.GetItemById(c.From) is not { } from)
        {
            return false;
        }

        var data = _userData.GetUserData(user, from);
        return Nitrate.Companion.Clips.TitleClipRules.Reached(data?.Played == true, (data?.PlaybackPositionTicks ?? 0) / TimeSpan.TicksPerMillisecond, c.AtMs);
    }

    /// <summary>The picture a cutout was cut from: "backdrop:" and the backdrop's file, or "frame:" and the episode's (or film's) id; older cutouts by what they hold.</summary>
    public static string SourceOf(Cutout c) => c.Source ?? (c.Kind == "frame" ? FrameSource(c.From) : "cutout:" + c.Id);

    private static string BackdropSource(string path) => "backdrop:" + path;

    private static string FrameSource(Guid from) => "frame:" + from.ToString("N");

    /// <summary>The file of cutout <paramref name="id"/>, if it's still kept.</summary>
    public string? FileOf(string id) => _store.FileOf(id);

    /// <summary>The path of cutout [id]'s scene, if it has one.</summary>
    public string? SceneOf(string id) => _store.SceneOf(id);

    /// <summary>Whether <paramref name="owner"/>'s cutouts need making: never made, made from other pictures, or failed a day ago.</summary>
    public bool Needs(BaseItem owner, CutoutSet? set) =>
        set == null
        || (set.Problem != null && DateTimeOffset.UtcNow - set.Made >= RetryAfter)
        || (set.Problem == null && set.Version != VersionOf(owner));

    /// <inheritdoc />
    public async Task<bool> StepAsync(Overnight.OvernightNight night, CancellationToken cancellationToken)
    {
        if (_cutting == null || _wanted.IsEmpty || !_store.On)
        {
            return false;
        }

        var (id, asked) = _wanted.OrderByDescending(w => w.Value).First();
        _wanted.TryRemove(id, out _);
        if (_library.GetItemById(id) is not { } owner || !Needs(owner, _store.Get(id)) || _switches?.IsOff(id) == true)
        {
            return true;
        }

        try
        {
            if (!await MakeAsync(owner, night, cancellationToken).ConfigureAwait(false))
            {
                // Someone started playing: back on the list for later tonight.
                _wanted.TryAdd(id, asked);
            }
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogWarning("Cutouts: couldn't make {Name}'s: {Message}", owner.Name, e.Message);
        }

        return true;
    }

    /// <summary>Makes [title]'s cutouts again now, whatever they were (the admin's Make now); false when stopped because someone played.</summary>
    public async Task<bool> MakeNowAsync(Guid title, Overnight.OvernightNight night, CancellationToken cancellationToken)
    {
        if (_cutting == null || !_store.On || _switches?.IsOff(title) == true || _library.GetItemById(title) is not { } item || OwnerOf(item) is not { } owner)
        {
            return true;
        }

        _wanted.TryRemove(owner.Id, out _);
        try
        {
            return await MakeAsync(owner, night, cancellationToken).ConfigureAwait(false);
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogWarning("Cutouts: couldn't make {Name}'s: {Message}", owner.Name, e.Message);
            return true;
        }
    }

    /// <summary>What <paramref name="owner"/>'s cutouts are made from: its backdrops (and their dates) and the episodes read.</summary>
    public string VersionOf(BaseItem owner)
    {
        var backdrops = BackdropsOf(owner).Select(b => b.Path + "@" + b.DateModified.Ticks);
        var frames = FrameSources(owner).Select(f => f.Id.ToString("N") + "@" + f.DateModified.Ticks);
        return Way + string.Join("|", backdrops.Concat(frames));
    }

    /// <summary>How cutouts are made: raised when that changes, so every title's are made again (2: frames keep their scene, and every picture passes the filter).</summary>
    public const string Way = "2:";

    // False when stopped because someone started playing (nothing kept).
    private async Task<bool> MakeAsync(BaseItem owner, Overnight.OvernightNight night, CancellationToken cancellationToken)
    {
        var cutting = _cutting!;
        var version = VersionOf(owner);
        var problem = await cutting.PrepareAsync(cancellationToken).ConfigureAwait(false);
        // Every picture is looked at first (violence, nudity): without the engine, nothing is cut.
        problem ??= _looker == null ? "the picture-reading engine isn't in this version of the plugin" : await _looker.PrepareAsync(cancellationToken).ConfigureAwait(false); // English on purpose: the server's log and the admin's task log only
        if (problem != null)
        {
            _log.LogWarning("Cutouts: {Problem}", problem);
            _store.Put(owner.Id, new CutoutSet(version, _store.Get(owner.Id)?.Cutouts ?? Array.Empty<Cutout>(), DateTimeOffset.UtcNow, problem));
            return true;
        }

        var clock = Stopwatch.StartNew();
        var made = new List<Cutout>();
        var notes = new List<string>();
        var removed = (_store.Get(owner.Id)?.Removed ?? Array.Empty<string>()).ToHashSet();
        foreach (var backdrop in BackdropsOf(owner).Where(b => !removed.Contains(BackdropSource(b.Path))))
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (night.Playing())
            {
                made.ForEach(_store.DeleteFiles);
                return false;
            }

            if (await CutAsync(cutting, new[] { "-i", backdrop.Path }, "backdrop", owner.Id, notes, cancellationToken).ConfigureAwait(false) is { } c)
            {
                made.Add(c with { Source = BackdropSource(backdrop.Path) });
            }
        }

        foreach (var source in FrameSources(owner).Where(f => !removed.Contains(FrameSource(f.Id))))
        {
            var runtimeMs = (source.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
            Cutout? best = null;
            foreach (var at in FrameAt)
            {
                cancellationToken.ThrowIfCancellationRequested();
                if (night.Playing())
                {
                    made.Concat(best is null ? [] : new[] { best }).ToList().ForEach(_store.DeleteFiles);
                    return false;
                }

                var seconds = (runtimeMs * at / 1000.0).ToString("0.###", System.Globalization.CultureInfo.InvariantCulture);
                using (await Nitrate.Companion.Scanning.FileReading.Gate.EnterAsync(cancellationToken).ConfigureAwait(false))
                {
                    var c = (await CutAsync(cutting, new[] { "-ss", seconds, "-i", source.Path }, "frame", source.Id, notes, cancellationToken).ConfigureAwait(false))
                        is { } cut ? cut with { AtMs = (long)(runtimeMs * at), Source = FrameSource(source.Id) } : null;
                    if (c != null && (best == null || c.Score > best.Score))
                    {
                        if (best != null)
                        {
                            _store.DeleteFiles(best);
                        }

                        best = c;
                    }
                    else if (c != null)
                    {
                        _store.DeleteFiles(c);
                    }
                }
            }

            if (best != null)
            {
                made.Add(best);
            }
        }

        var kept = made.OrderByDescending(c => c.Score).Take(Kept).ToList();
        foreach (var dropped in made.Except(kept))
        {
            _store.DeleteFiles(dropped);
        }

        var forgotten = _store.Replace(owner.Id, new CutoutSet(version, kept, DateTimeOffset.UtcNow, Said: SaidOf(kept.Count, notes), Removed: removed.Count > 0 ? removed.ToList() : null));
        if (forgotten > 0)
        {
            notes.Add(forgotten + " title" + (forgotten == 1 ? string.Empty : "s") + " not asked for lately removed to stay under " + (CutoutStore.MaxBytes / (1024 * 1024)) + " MB");
        }

        var said = owner.Name + ": " + kept.Count + " cutout" + (kept.Count == 1 ? string.Empty : "s") + " in " + Math.Round(clock.Elapsed.TotalSeconds) + " s" + (notes.Count > 0 ? " (" + string.Join(", ", notes.Distinct()) + ")" : string.Empty);
        _log.LogInformation("Cutouts: {Said}", said);
        Nitrate.Companion.Scanning.TaskLog.Write("Title cutouts", said);
        return true;
    }

    /// <summary>What a making said, for the admin's overview: how many were made and why pictures were left out ("3 made; kept out by the filter: blood 0.52").</summary>
    public static string SaidOf(int made, IEnumerable<string> notes)
    {
        var why = notes.GroupBy(n => n).Select(g => g.Count() == 1 ? g.Key : g.Key + " (" + g.Count() + ")").ToList();
        return made + " made" + (why.Count > 0 ? "; " + string.Join(", ", why) : string.Empty); // English on purpose: the overnight work's own words for the admin, like the task log
    }

    /// <summary>One picture (ffmpeg's input arguments) cut out, written and described; null when it makes no cutout.</summary>
    private async Task<Cutout?> CutAsync(ICutting cutting, string[] input, string kind, Guid from, List<string> notes, CancellationToken cancellationToken)
    {
        if (_looker != null && await _looker.LookAsync(input, false, cancellationToken).ConfigureAwait(false) is { KeptOut: true } verdict)
        {
            notes.Add("kept out by the filter: " + Nitrate.Companion.Clips.FrameLooker.WhyOf(verdict, 0).Split(" at ")[0]);
            return null;
        }

        var size = cutting.Size;
        // Square pixels first (a DVD's frames), then the model's square, and the picture to cut from.
        const string Square = "scale=trunc(iw*sar/2)*2:ih,setsar=1";
        var model = await DecodeAsync(input, Square + ",scale=" + size + ":" + size + ":flags=bicubic", "rgb24", cancellationToken).ConfigureAwait(false);
        if (model is not { } m || m.Width != size || m.Height != size)
        {
            notes.Add("unreadable picture");
            return null;
        }

        var mask = await cutting.MaskAsync(m.Data, cancellationToken).ConfigureAwait(false);
        var reading = CutoutShape.Read(mask, size, size);
        if (!reading.Keep)
        {
            notes.Add(reading.Why ?? "no figure");
            return null;
        }

        var fit = Square + ",scale=w=" + WorkingSize + ":h=" + WorkingSize + ":force_original_aspect_ratio=decrease:flags=bicubic";
        if (await DecodeAsync(input, fit, "rgb24", cancellationToken).ConfigureAwait(false) is not { } picture)
        {
            notes.Add("unreadable picture");
            return null;
        }

        var (rgba, w, h, left, top) = CutoutShape.Cut(picture.Data, picture.Width, picture.Height, mask, size, reading.Box);
        var outW = w;
        var outH = h;
        if (h > MaxHeight)
        {
            outH = MaxHeight;
            outW = Math.Max(2, (int)Math.Round(w * (MaxHeight / (double)h) / 2) * 2);
        }

        var id = Guid.NewGuid().ToString("N");
        var file = await _store.WriteAsync(id, rgba, w, h, outW, outH, _encoder.EncoderPath, cancellationToken).ConfigureAwait(false);
        if (file == null)
        {
            return null;
        }

        if (kind != "frame")
        {
            return new Cutout(id, kind, from, outW, outH, file, reading.Score);
        }

        // A frame keeps its scene too, blurred and darkened here once, so the players draw no blur of their own.
        var scene = await _store.WriteSceneAsync(id, picture.Data, picture.Width, picture.Height, _encoder.EncoderPath, cancellationToken).ConfigureAwait(false);
        var place = new ScenePlace(left / (double)picture.Width, top / (double)picture.Height, w / (double)picture.Width, h / (double)picture.Height);
        return new Cutout(id, kind, from, outW, outH, file, reading.Score, scene, scene == null ? null : place);
    }

    /// <summary>Decodes the first frame of <paramref name="input"/> through <paramref name="filter"/>; its pixels and size.</summary>
    private Task<(byte[] Data, int Width, int Height)?> DecodeAsync(string[] input, string filter, string pixels, CancellationToken cancellationToken) =>
        Nitrate.Companion.Clips.FrameReader.DecodeAsync(_encoder.EncoderPath, input, filter, pixels, cancellationToken);

    /// <summary>The size of the picture ffmpeg wrote, from its log's output stream ("Video: rawvideo …, 1600x900").</summary>
    public static (int Width, int Height)? OutputSize(string log) => Nitrate.Companion.Clips.FrameReader.OutputSize(log);

    private static IEnumerable<ItemImageInfo> BackdropsOf(BaseItem owner) => owner.ImageInfos
        .Where(i => i.Type == ImageType.Backdrop && i.IsLocalFile && !string.IsNullOrEmpty(i.Path) && File.Exists(i.Path))
        .Take(Backdrops);

    /// <summary>What frames are taken from: a film itself, or episodes spread through a show (not specials).</summary>
    private IReadOnlyList<BaseItem> FrameSources(BaseItem owner)
    {
        if (owner is Movie)
        {
            return string.IsNullOrEmpty(owner.Path) || (owner.RunTimeTicks ?? 0) <= 0 ? Array.Empty<BaseItem>() : new[] { owner };
        }

        var episodes = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
            AncestorIds = new[] { owner.Id },
        }).OfType<Episode>()
            .Where(e => !string.IsNullOrEmpty(e.Path) && (e.RunTimeTicks ?? 0) > 0 && (e.ParentIndexNumber ?? 1) > 0)
            .OrderBy(e => e.ParentIndexNumber ?? 0).ThenBy(e => e.IndexNumber ?? 0)
            .ToList();
        return CutoutShape.Spread(episodes.Count, Episodes).Select(i => (BaseItem)episodes[i]).ToList();
    }

}
