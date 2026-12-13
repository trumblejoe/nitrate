using System.Collections.Concurrent;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Dto;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Hosting;

namespace Nitrate.Companion.Formats;

/// <summary>A video stream's format, as the server's database has it.</summary>
/// <param name="Codec">The codec ("hevc").</param>
/// <param name="BitDepth">Bits per sample, when known.</param>
/// <param name="RangeType">Jellyfin's video range type ("DOVIWithHDR10", "HDR10"…).</param>
/// <param name="DvProfile">The Dolby Vision profile, when there is one.</param>
public record VideoFormat(string? Codec, int? BitDepth, string? RangeType, int? DvProfile);

/// <summary>A title's formats: every video stream, and its sound codecs (a show: all its episodes').</summary>
/// <param name="Id">The film or show.</param>
/// <param name="Video">Its video streams.</param>
/// <param name="Audio">Its sound codecs.</param>
public record TitleFormats(Guid Id, IReadOnlyList<VideoFormat> Video, IReadOnlyList<string> Audio);

/// <summary>
/// The hardest file to decode in one video format, for the device check's software-decoding test: the
/// app plays a stretch of it, so "fast enough" is measured on what the library really holds. Its name
/// is left out (an episode's would be a spoiler); the app says what it is by its numbers.
/// </summary>
/// <param name="Codec">The video codec ("vc1").</param>
/// <param name="ItemId">The film, episode or video.</param>
/// <param name="Width">Picture width.</param>
/// <param name="Height">Picture height.</param>
/// <param name="FrameRate">Frames per second, when known.</param>
/// <param name="BitRate">The video stream's bits per second, when known.</param>
/// <param name="BitDepth">Bits per sample, when known.</param>
/// <param name="Interlaced">Whether the picture is interlaced.</param>
/// <param name="RunTimeMs">How long the file runs.</param>
/// <param name="Files">How many files of the format the person can see (filled in by [FormatIndex.Pick]).</param>
public record HeaviestFile(string Codec, Guid ItemId, int Width, int Height, double? FrameRate, int? BitRate, int? BitDepth, bool Interlaced, long RunTimeMs, int Files = 1);

/// <summary>
/// A file with one surround sound format, for the sound timing check: the app plays a few minutes of
/// it passed through to the receiver and watches the sound's clock. No name (an episode's would be a
/// spoiler); one the person has watched is picked first, since its sound is heard.
/// </summary>
/// <param name="Codec">The sound codec ("dts").</param>
/// <param name="ItemId">The film, episode or video.</param>
/// <param name="Profile">The codec's profile, when known ("DTS-HD MA").</param>
/// <param name="Channels">Channels, when known.</param>
/// <param name="RunTimeMs">How long the file runs.</param>
/// <param name="Watched">Whether the person has watched it.</param>
public record SoundFile(string Codec, Guid ItemId, string? Profile, int? Channels, long RunTimeMs, bool Watched);

/// <summary>
/// What each title is made of (codecs, bit depth, HDR, sound), from the server's database only, for
/// the apps' format filters: kept in memory per title once read, and forgotten for a title as soon
/// as the library says it changed, so a filter never needs every title's full stream details sent
/// to the app again. Who may see what is checked per request.
/// </summary>
public class FormatIndex : IHostedService
{
    private readonly ILibraryManager _library;
    private readonly ConcurrentDictionary<Guid, (IReadOnlyList<VideoFormat> Video, IReadOnlyList<string> Audio)> _items = new();
    private readonly ConcurrentDictionary<Guid, IReadOnlyList<HeaviestFile>> _loads = new();

    /// <summary>Initializes a new instance of the <see cref="FormatIndex"/> class.</summary>
    public FormatIndex(ILibraryManager library) => _library = library;

    /// <summary>How many titles' formats are kept.</summary>
    public int Count => _items.Count;

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded += OnChanged;
        _library.ItemUpdated += OnChanged;
        _library.ItemRemoved += OnChanged;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded -= OnChanged;
        _library.ItemUpdated -= OnChanged;
        _library.ItemRemoved -= OnChanged;
        return Task.CompletedTask;
    }

    /// <summary>Forgets what was kept for an item (it was added, changed or removed).</summary>
    public void Forget(Guid id)
    {
        _items.TryRemove(id, out _);
        _loads.TryRemove(id, out _);
    }

    /// <summary>
    /// The hardest file to decode, per codec in [codecs], among the films, episodes and videos the
    /// person can see: the most pixels a second first, then the highest bit rate. Kept per file once
    /// read, like the formats.
    /// </summary>
    public IReadOnlyList<HeaviestFile> Heaviest(User user, IReadOnlyCollection<string> codecs)
    {
        var wanted = new HashSet<string>(codecs, StringComparer.OrdinalIgnoreCase);
        var all = List(user, null, new[] { BaseItemKind.Movie, BaseItemKind.Episode, BaseItemKind.Video, BaseItemKind.MusicVideo })
            .SelectMany(item => _loads.GetOrAdd(item.Id, _ => LoadsOf(item.Id, item.GetMediaStreams(), item.RunTimeTicks)))
            .Where(f => wanted.Contains(f.Codec));
        return Pick(all);
    }

    /// <summary>
    /// A file for each sound codec in [codecs] among the films, episodes and videos the person can
    /// see ([watched] says which they've watched), picked by [PickSound].
    /// </summary>
    public IReadOnlyList<SoundFile> Sound(User user, IReadOnlyCollection<string> codecs, Func<BaseItem, bool> watched)
    {
        var wanted = new HashSet<string>(codecs, StringComparer.OrdinalIgnoreCase);
        var all = new List<(SoundFile File, bool Film)>();
        foreach (var item in List(user, null, new[] { BaseItemKind.Movie, BaseItemKind.Episode, BaseItemKind.Video }))
        {
            var (_, audio) = Of(item);
            // "aac:he-aac" asks for one profile of a codec: the item's codec list says only "aac".
            if (!audio.Any(a => wanted.Contains(a) || wanted.Any(w => w.StartsWith(a + ":", StringComparison.OrdinalIgnoreCase))))
            {
                continue;
            }

            var seen = watched(item);
            all.AddRange(SoundOf(item.Id, item.GetMediaStreams(), item.RunTimeTicks, seen)
                .Where(f => wanted.Contains(f.Codec))
                .Select(f => (f, item is MediaBrowser.Controller.Entities.Movies.Movie)));
        }

        return PickSound(all);
    }

    /// <summary>
    /// One file per sound codec: long enough to play minutes from a third of the way in, then
    /// watched first (its sound is heard), films before episodes, the richest kind of the codec
    /// (DTS-HD MA or DTS:X, Atmos), the most channels, the longest.
    /// </summary>
    public static IReadOnlyList<SoundFile> PickSound(IEnumerable<(SoundFile File, bool Film)> files) => files
        .Where(f => f.File.RunTimeMs >= MinSoundRunTimeMs)
        .GroupBy(f => f.File.Codec, StringComparer.OrdinalIgnoreCase)
        .Select(g => g
            .OrderByDescending(f => f.File.Watched)
            .ThenByDescending(f => f.Film)
            .ThenByDescending(f => Rich(f.File.Profile))
            .ThenByDescending(f => f.File.Channels ?? 0)
            .ThenByDescending(f => f.File.RunTimeMs)
            .First().File)
        .OrderBy(f => f.Codec, StringComparer.Ordinal)
        .ToList();

    /// <summary>
    /// One file's sound streams, one per codec; an HE-AAC stream also as "aac:he-aac" (the apps test
    /// HE-AAC on the library's own files: FFmpeg's free AAC encoder can't make it).
    /// </summary>
    public static IReadOnlyList<SoundFile> SoundOf(Guid itemId, IEnumerable<MediaStream> streams, long? runTimeTicks, bool watched)
    {
        var audio = streams.Where(s => s.Type == MediaStreamType.Audio && !string.IsNullOrEmpty(s.Codec)).ToList();
        var ms = (runTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var files = audio
            .GroupBy(s => s.Codec!.ToLowerInvariant())
            .Select(g => g.OrderByDescending(s => Rich(s.Profile)).ThenByDescending(s => s.Channels ?? 0).First())
            .Select(s => new SoundFile(s.Codec!.ToLowerInvariant(), itemId, s.Profile, s.Channels, ms, watched))
            .ToList();
        var heAac = audio.Where(s => s.Codec!.Equals("aac", StringComparison.OrdinalIgnoreCase) && IsHeAac(s.Profile))
            .OrderByDescending(s => s.Channels ?? 0).FirstOrDefault();
        if (heAac != null)
        {
            files.Add(new SoundFile(HeAac, itemId, heAac.Profile, heAac.Channels, ms, watched));
        }

        return files;
    }

    /// <summary>What the apps ask for to get a file with HE-AAC sound.</summary>
    public const string HeAac = "aac:he-aac";

    /// <summary>What the apps ask for to get a file with dual-layer Dolby Vision (profile 7, from UHD Blu-ray).</summary>
    public const string DolbyVision7 = "hevc:dv7";

    private static bool IsHeAac(string? profile) => profile != null &&
        (profile.Contains("HE-AAC", StringComparison.OrdinalIgnoreCase) || profile.Contains("HE AAC", StringComparison.OrdinalIgnoreCase));

    /// <summary>Files shorter than this aren't used (minutes are played from a third of the way in).</summary>
    public const long MinSoundRunTimeMs = 15 * 60_000;

    private static bool Rich(string? profile) => profile != null &&
        (profile.Contains("MA", StringComparison.Ordinal) || profile.Contains("X", StringComparison.Ordinal) || profile.Contains("Atmos", StringComparison.OrdinalIgnoreCase));

    /// <summary>The hardest file of each codec in [files], with how many files of it there are.</summary>
    public static IReadOnlyList<HeaviestFile> Pick(IEnumerable<HeaviestFile> files) => files
        .GroupBy(f => f.Codec, StringComparer.OrdinalIgnoreCase)
        .Select(g => g.OrderByDescending(Load).ThenByDescending(f => f.BitRate ?? 0).First() with { Files = g.Select(f => f.ItemId).Distinct().Count() })
        .OrderBy(f => f.Codec, StringComparer.Ordinal)
        .ToList();

    /// <summary>
    /// One file's video streams as decoding loads (only streams with a known size); a Dolby Vision
    /// profile 7 stream also as "hevc:dv7" (the apps test profile 7 on the library's own files: no
    /// free encoder makes one with real disc metadata); an H.264 stream with a 4:2:2 or 4:4:4 profile
    /// also as "h264:422", else a 10-bit one as "h264:10bit" (kinds many devices leave to the apps'
    /// software decoder, timed on their own).
    /// </summary>
    public static IReadOnlyList<HeaviestFile> LoadsOf(Guid itemId, IEnumerable<MediaStream> streams, long? runTimeTicks) => streams
        .Where(s => s.Type == MediaStreamType.Video && !string.IsNullOrEmpty(s.Codec) && s.Width > 0 && s.Height > 0)
        .SelectMany(Keys, (s, codec) => new HeaviestFile(
            codec,
            itemId,
            s.Width!.Value,
            s.Height!.Value,
            (double?)(s.RealFrameRate ?? s.AverageFrameRate),
            s.BitRate,
            s.BitDepth,
            s.IsInterlaced,
            (runTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond))
        .ToList();

    /// <summary>What the apps ask for to get H.264 files with a 4:2:2 or 4:4:4 profile.</summary>
    public const string H264Chroma = "h264:422";

    /// <summary>What the apps ask for to get 10-bit H.264 files (4:2:0).</summary>
    public const string H264TenBit = "h264:10bit";

    /// <summary>The keys one video stream is filed under: its codec, and the kind of it the apps time apart.</summary>
    public static IEnumerable<string> Keys(MediaStream s)
    {
        var codec = s.Codec!.ToLowerInvariant();
        yield return codec;
        if (s.DvProfile == 7)
        {
            yield return DolbyVision7;
        }

        if (codec == "h264")
        {
            var profile = s.Profile ?? string.Empty;
            if (profile.Contains("4:2:2", StringComparison.Ordinal) || profile.Contains("4:4:4", StringComparison.Ordinal))
            {
                yield return H264Chroma;
            }
            else if (s.BitDepth > 8)
            {
                yield return H264TenBit;
            }
        }
    }

    /// <summary>Pixels a second, rounded to tens of thousands so bit rate decides between near-equals.</summary>
    private static long Load(HeaviestFile f) => (long)(f.Width * (long)f.Height * (f.FrameRate is > 0 ? f.FrameRate.Value : 24.0) / 10_000);

    /// <summary>
    /// The formats of every film and show (and other videos) the person can see in [parentId] (a
    /// library, or everything), shows from their episodes. [types] narrows it (Movie, Series, Video…).
    /// </summary>
    public IReadOnlyList<TitleFormats> For(User user, Guid? parentId, IReadOnlyCollection<BaseItemKind> types)
    {
        var shows = types.Count == 0 || types.Contains(BaseItemKind.Series);
        var others = types.Where(t => t != BaseItemKind.Series).ToArray();
        if (types.Count == 0)
        {
            others = new[] { BaseItemKind.Movie, BaseItemKind.Video, BaseItemKind.MusicVideo };
        }

        var result = new List<TitleFormats>();
        if (others.Length > 0)
        {
            foreach (var item in List(user, parentId, others))
            {
                var (video, audio) = Of(item);
                result.Add(new TitleFormats(item.Id, video, audio));
            }
        }

        if (shows)
        {
            var bySeries = new Dictionary<Guid, (HashSet<VideoFormat> Video, HashSet<string> Audio)>();
            foreach (var item in List(user, parentId, new[] { BaseItemKind.Episode }))
            {
                if (item is not Episode e || e.SeriesId == Guid.Empty)
                {
                    continue;
                }

                var (video, audio) = Of(item);
                if (!bySeries.TryGetValue(e.SeriesId, out var all))
                {
                    all = (new HashSet<VideoFormat>(), new HashSet<string>());
                    bySeries[e.SeriesId] = all;
                }

                all.Video.UnionWith(video);
                all.Audio.UnionWith(audio);
            }

            result.AddRange(bySeries.Select(kv => new TitleFormats(kv.Key, kv.Value.Video.ToList(), kv.Value.Audio.ToList())));
        }

        return result;
    }

    /// <summary>One title's formats from its streams (kept from now on).</summary>
    public static (IReadOnlyList<VideoFormat> Video, IReadOnlyList<string> Audio) Summarize(IEnumerable<MediaStream> streams)
    {
        var list = streams.ToList();
        var video = list.Where(s => s.Type == MediaStreamType.Video)
            .Select(s => new VideoFormat(s.Codec, s.BitDepth, s.VideoRangeType.ToString(), s.DvProfile))
            .Distinct().ToList();
        var audio = list.Where(s => s.Type == MediaStreamType.Audio && !string.IsNullOrEmpty(s.Codec))
            .Select(s => s.Codec!).Distinct().ToList();
        return (video, audio);
    }

    private (IReadOnlyList<VideoFormat> Video, IReadOnlyList<string> Audio) Of(BaseItem item) =>
        _items.GetOrAdd(item.Id, _ => Summarize(item.GetMediaStreams()));

    private IReadOnlyList<BaseItem> List(User user, Guid? parentId, BaseItemKind[] kinds) => _library.GetItemList(new InternalItemsQuery(user)
    {
        IncludeItemTypes = kinds,
        Recursive = true,
        IsVirtualItem = false,
        ParentId = parentId ?? Guid.Empty,
        DtoOptions = new DtoOptions(false) { EnableImages = false },
    });

    private void OnChanged(object? sender, ItemChangeEventArgs e)
    {
        if (e.Item != null)
        {
            Forget(e.Item.Id);
        }
    }
}
