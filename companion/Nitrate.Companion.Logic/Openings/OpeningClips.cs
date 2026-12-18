using System.Globalization;
using System.Text.Json;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Openings;

/// <summary>
/// The admin's settings for opening clips (dashboard page, through the logic's own settings).
/// </summary>
/// <param name="On">Whether clips are made at all (on unless turned off).</param>
/// <param name="MaxMegabytes">The most the clips may take on disk together.</param>
public record OpeningSettings(bool On = true, int MaxMegabytes = 2048)
{
    /// <summary>The cap in bytes.</summary>
    public long MaxBytes => Math.Max(0, MaxMegabytes) * 1024L * 1024L;
}

/// <summary>Where a show's opening clip stands.</summary>
public static class OpeningStatus
{
    /// <summary>Made, and kept (<see cref="OpeningClip.Id"/>).</summary>
    public const string Ready = "ready";

    /// <summary>Not made yet: tonight's work.</summary>
    public const string Waiting = "waiting";

    /// <summary>None of its first season's first episodes has an opening marked (Skip Intro).</summary>
    public const string None = "none";

    /// <summary>Its files couldn't be made into a clip (<see cref="OpeningClip.Problem"/>); tried again a week later.</summary>
    public const string Failed = "failed";

    /// <summary>What it would be cut from shows violence or nudity (the clip pipeline's filter): none is made from it.</summary>
    public const string KeptOut = "keptout";

    /// <summary>An administrator removed it: nothing is made in its place until Restore.</summary>
    public const string Removed = "removed";
}

/// <summary>A show's opening clip, or why it has none.</summary>
/// <param name="Status">An <see cref="OpeningStatus"/>.</param>
/// <param name="Id">The clip's id when ready (32 hex digits, new each time one is made): its file and address.</param>
/// <param name="Bytes">Its size on disk.</param>
/// <param name="Episode">The episode it was cut from.</param>
/// <param name="Version">That episode's file and opening when made (<see cref="OpeningRules.VersionOf"/>): made again when they change.</param>
/// <param name="At">When it was made or last looked at.</param>
/// <param name="Problem">Why it couldn't be made (for the log and the dashboard), when it failed.</param>
/// <param name="Dropped">When it was given up for a title ranked clearly higher (<see cref="Clips.TitleRankRules"/>): not made again for a while unless its title moves up.</param>
/// <param name="Calm">Every frame is calm enough for a child's profile (<see cref="Clips.FrameVerdict.Calm"/>).</param>
/// <param name="StartMs">Where in <paramref name="Episode"/> it starts.</param>
/// <param name="Owner">For a show's later moment (kept by its episode): the show.</param>
/// <param name="DroppedTier">Its title's tier when it was given up (<see cref="Clips.TitleTiers"/>).</param>
/// <param name="Framed">Its frames were read for where the people are (<see cref="Clips.ClipFraming"/>), whether or not any were found.</param>
/// <param name="FocusX">Where the people are across the picture (0 left, 1 right), when found: the apps frame it there and drift towards it.</param>
/// <param name="FocusY">Where the people are down the picture (0 top, 1 bottom), when found.</param>
public sealed record OpeningClip(string Status, string? Id, long Bytes, Guid? Episode, string Version, DateTimeOffset At, string? Problem = null, DateTimeOffset? Dropped = null, bool Calm = false, long StartMs = 0, Guid? Owner = null, int? DroppedTier = null, bool Framed = false, double? FocusX = null, double? FocusY = null);

/// <summary>An episode's opening that a clip may be cut from.</summary>
/// <param name="Episode">The episode.</param>
/// <param name="Path">Its file.</param>
/// <param name="StartMs">Where the opening starts.</param>
/// <param name="EndMs">Where it ends.</param>
/// <param name="FileVersion">The file's version (path and change time).</param>
public sealed record OpeningSource(Guid Episode, string Path, long StartMs, long EndMs, string FileVersion);

/// <summary>A video stream's facts that decide how a clip is made from it.</summary>
/// <param name="Height">Its height.</param>
/// <param name="FrameRate">Frames a second.</param>
/// <param name="Transfer">Its colour transfer (<c>smpte2084</c>, <c>arib-std-b67</c>: HDR).</param>
/// <param name="DvProfile">Its Dolby Vision profile, when it has one.</param>
public sealed record SourcePicture(int? Height, double? FrameRate, string? Transfer, int? DvProfile);

/// <summary>
/// The rules for opening clips, apart from the server so they can be tested: which
/// episodes are looked at, which opening is taken, and how ffmpeg makes the clip (short, silent 720p
/// H.264 that every device plays in hardware). When work runs is <see cref="Overnight.OvernightWork"/>'s.
/// </summary>
public static class OpeningRules
{
    /// <summary>Episodes of the first season looked at for a marked opening, in order.</summary>
    public const int EpisodesTried = 3;

    /// <summary>The shortest intro taken as an opening (shorter marks are a cold open's title card or a mistake).</summary>
    public static readonly TimeSpan Shortest = TimeSpan.FromSeconds(20);

    /// <summary>The longest (longer marks take in the episode's first scene too).</summary>
    public static readonly TimeSpan Longest = TimeSpan.FromMinutes(4);

    /// <summary>The most of an opening a clip holds (it loops).</summary>
    public static readonly TimeSpan ClipLength = TimeSpan.FromSeconds(60);

    /// <summary>A clip that failed is tried again after this long (or sooner when its episode changes).</summary>
    public static readonly TimeSpan RetryAfter = TimeSpan.FromDays(7);

    /// <summary>
    /// The first season's episodes to look at, in order: the lowest numbered season that's there
    /// (specials, season 0, only when there's no other), its first <see cref="EpisodesTried"/>.
    /// </summary>
    public static IReadOnlyList<T> EpisodesToTry<T>(IEnumerable<T> episodes, Func<T, int?> season, Func<T, int?> number)
    {
        var all = episodes.ToList();
        var first = all.Select(season).Where(s => s is > 0).Min() ?? (all.Any(e => season(e) == 0) ? 0 : null);
        if (first is null)
        {
            return Array.Empty<T>();
        }

        return all.Where(e => season(e) == first).OrderBy(e => number(e) ?? int.MaxValue).Take(EpisodesTried).ToList();
    }

    /// <summary>An episode's opening among its intro marks (start, end in ms): the first of an opening's length.</summary>
    public static (long StartMs, long EndMs)? Opening(IEnumerable<(long StartMs, long EndMs)> intros) =>
        intros.Where(i => i.EndMs - i.StartMs >= (long)Shortest.TotalMilliseconds && i.EndMs - i.StartMs <= (long)Longest.TotalMilliseconds)
            .OrderBy(i => i.StartMs)
            .Select(i => ((long, long)?)i)
            .FirstOrDefault();

    /// <summary>The version a clip is made from: the episode's file and the opening's place in it.</summary>
    public static string VersionOf(OpeningSource source) =>
        source.FileVersion + "|" + source.StartMs.ToString(CultureInfo.InvariantCulture) + "-" + source.EndMs.ToString(CultureInfo.InvariantCulture);

    /// <summary>Why a picture can't be made into a clip, when it can't (Dolby Vision profile 5 has no HDR10 base to tone-map).</summary>
    public static string? Unusable(SourcePicture picture) =>
        picture.DvProfile == 5 ? "Dolby Vision profile 5 can't be tone-mapped" : null; // English on purpose: shown on the admin's dashboard and in the log

    /// <summary>Whether the picture is HDR (PQ or HLG) and is tone-mapped to SDR for the clip.</summary>
    public static bool IsHdr(SourcePicture picture) =>
        picture.Transfer?.ToLowerInvariant() is "smpte2084" or "arib-std-b67";

    /// <summary>ffmpeg's arguments for a clip of <paramref name="source"/> written to <paramref name="output"/>.</summary>
    public static IReadOnlyList<string> Arguments(OpeningSource source, SourcePicture picture, string output)
    {
        var length = Math.Min(source.EndMs - source.StartMs, (long)ClipLength.TotalMilliseconds);
        // Square pixels, then at most 720 lines; above 30 frames a second, half the rate.
        var filters = new List<string> { "scale=trunc(iw*sar/2)*2:ih", "setsar=1", "scale=w=-2:h='min(720,ih)'" };
        if (picture.FrameRate is double rate && rate > 30.5)
        {
            filters.Add("fps=" + (rate / 2).ToString("0.###", CultureInfo.InvariantCulture));
        }

        var hdr = IsHdr(picture);
        if (hdr)
        {
            filters.Add("zscale=t=linear:npl=100,format=gbrpf32le,zscale=p=bt709,tonemap=tonemap=hable:desat=0,zscale=t=bt709:m=bt709:r=tv");
        }

        filters.Add("format=yuv420p");
        var args = new List<string>
        {
            "-hide_banner", "-nostdin", "-y",
            "-ss", Seconds(source.StartMs), "-i", source.Path, "-t", Seconds(length),
            "-map", "0:v:0", "-an", "-sn", "-dn", "-map_metadata", "-1", "-map_chapters", "-1",
            "-vf", string.Join(",", filters),
            "-c:v", "libx264", "-preset", "medium", "-crf", "26", "-maxrate", "1500k", "-bufsize", "3000k",
            "-profile:v", "main", "-g", "60", "-threads", "2",
        };
        if (hdr)
        {
            args.AddRange(new[] { "-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709" });
        }

        args.AddRange(new[] { "-movflags", "+faststart", "-f", "mp4", output });
        return args;
    }

    private static string Seconds(long ms) => (ms / 1000.0).ToString("0.###", CultureInfo.InvariantCulture);
}

/// <summary>
/// Opening clips: one <see cref="OpeningClip"/> per show in the Companion's database (kind
/// <c>openings</c>), the clips in a folder of the server's data (<c>openings/</c>) named by their id.
/// Moments are kept the same way, by a store of their own (kind <c>moments</c>, folder <c>moments/</c>).
/// </summary>
public class OpeningStore
{
    private const string SettingsKind = "settings";

    private readonly string _kind;
    private readonly string _settingsKey;

    private readonly CompanionDb? _db;
    private readonly string _folder;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, OpeningClip> _clips;

    /// <summary>Initializes a new instance of the <see cref="OpeningStore"/> class ([db] null: in memory only; [kind]: "openings" or "moments", its records' and settings' name).</summary>
    public OpeningStore(CompanionDb? db, string folder, string kind = "openings", OpeningSettings? defaults = null)
    {
        _defaults = defaults ?? new OpeningSettings();
        _memory = _defaults;
        _kind = kind;
        _settingsKey = kind;
        _db = db;
        _folder = folder;
        _clips = db?.Results<OpeningClip>(_kind) ?? new();
        RemoveStrays();
    }

    /// <summary>The folder the clips are written to.</summary>
    public string Folder => _folder;

    /// <summary>Gets the admin's settings.</summary>
    public OpeningSettings Settings =>
        _db?.Pair(SettingsKind, _settingsKey) is { } json ? JsonSerializer.Deserialize<OpeningSettings>(json) ?? _defaults : _memory;

    private readonly OpeningSettings _defaults;
    private OpeningSettings _memory;

    /// <summary>Keeps the admin's settings (the cap at least 0).</summary>
    public void Save(OpeningSettings settings)
    {
        settings = settings with { MaxMegabytes = Math.Max(0, settings.MaxMegabytes) };
        _memory = settings;
        _db?.PutPair(SettingsKind, _settingsKey, JsonSerializer.Serialize(settings));
    }

    /// <summary>What the kept clips take on disk together.</summary>
    public long Bytes
    {
        get
        {
            lock (_lock)
            {
                return _clips.Values.Where(c => c.Status == OpeningStatus.Ready).Sum(c => c.Bytes);
            }
        }
    }

    /// <summary>Every show's record.</summary>
    public IReadOnlyDictionary<Guid, OpeningClip> All
    {
        get
        {
            lock (_lock)
            {
                return new Dictionary<Guid, OpeningClip>(_clips);
            }
        }
    }

    /// <summary>[show]'s record, if it has one.</summary>
    public OpeningClip? Get(Guid show)
    {
        lock (_lock)
        {
            return _clips.TryGetValue(show, out var c) ? c : null;
        }
    }

    /// <summary>Keeps [clip] for [show], removing the file of the clip it replaces.</summary>
    public void Put(Guid show, OpeningClip clip)
    {
        lock (_lock)
        {
            var old = _clips.GetValueOrDefault(show);
            if (old?.Id is { } oldId && oldId != clip.Id)
            {
                DeleteFile(oldId);
            }

            Keep(show, clip);
        }
    }

    /// <summary>
    /// An administrator removed clip [id] of [key]: its file goes, and nothing is made in its place
    /// (not overnight, not by Make now) until Restore. False when [id] isn't [key]'s clip.
    /// </summary>
    public bool RemoveClip(Guid key, string id, DateTimeOffset now)
    {
        lock (_lock)
        {
            if (_clips.GetValueOrDefault(key) is not { Id: { } held } old || held != id)
            {
                return false;
            }

            DeleteFile(id);
            Keep(key, old with { Status = OpeningStatus.Removed, Id = null, Bytes = 0, At = now });
            return true;
        }
    }

    /// <summary>Restore: a removed clip of [key] is made again overnight (or by Make now). False when it wasn't removed.</summary>
    public bool Restore(Guid key)
    {
        lock (_lock)
        {
            if (_clips.GetValueOrDefault(key) is not { Status: OpeningStatus.Removed } old)
            {
                return false;
            }

            Keep(key, old with { Status = OpeningStatus.Waiting, Version = string.Empty, At = DateTimeOffset.UtcNow });
            return true;
        }
    }

    /// <summary>
    /// Forgets [show]'s clip (its file too): it's made again when there's room. Given up for room
    /// ([forRoomTier]: its title's tier then), it's marked so, and waits (<see cref="Clips.TitleRankRules.StillDropped"/>).
    /// </summary>
    public void Drop(Guid show, int? forRoomTier = null)
    {
        lock (_lock)
        {
            if (_clips.GetValueOrDefault(show) is not { } old)
            {
                return;
            }

            if (old.Id is { } id)
            {
                DeleteFile(id);
            }

            var now = DateTimeOffset.UtcNow;
            Keep(show, new OpeningClip(OpeningStatus.Waiting, null, 0, null, string.Empty, now, Owner: old.Owner, Dropped: forRoomTier is null ? null : now, DroppedTier: forRoomTier));
        }
    }

    /// <summary>Forgets [key]'s record and its clip altogether (a later moment no longer wanted).</summary>
    public void Forget(Guid key)
    {
        lock (_lock)
        {
            if (!_clips.Remove(key, out var old))
            {
                return;
            }

            if (old.Id is { } id)
            {
                DeleteFile(id);
            }

            _db?.DeleteResults(_kind, new List<Guid> { key });
        }
    }

    /// <summary>The record holding clip [id], and its key, when one does.</summary>
    public (Guid Key, OpeningClip Clip)? Holding(string id)
    {
        lock (_lock)
        {
            foreach (var (key, clip) in _clips)
            {
                if (clip.Id == id)
                {
                    return (key, clip);
                }
            }

            return null;
        }
    }

    /// <summary>Forgets the shows no longer in the library, with their clips.</summary>
    public void KeepOnly(ISet<Guid> present)
    {
        lock (_lock)
        {
            var gone = _clips.Keys.Where(k => !present.Contains(k)).ToList();
            foreach (var show in gone)
            {
                if (_clips[show].Id is { } id)
                {
                    DeleteFile(id);
                }

                _clips.Remove(show);
            }

            _db?.DeleteResults(_kind, gone);
        }
    }

    /// <summary>
    /// Whether there's room under [maxBytes] for [key]'s clip (its title ranked [mine]), giving it the
    /// room of the lowest-ranked ready clips whose titles it ranks clearly above ([rankOf]: a record's
    /// title's rank); past the cap with nothing to give, false.
    /// </summary>
    public bool MakeRoom(Guid key, long maxBytes, Clips.TitleRank mine, Func<Guid, OpeningClip, Clips.TitleRank> rankOf)
    {
        while (Bytes >= maxBytes)
        {
            var giving = All
                .Where(c => c.Key != key && c.Value.Status == OpeningStatus.Ready)
                .Select(c => (c.Key, Rank: rankOf(c.Key, c.Value)))
                .Where(c => Clips.TitleRankRules.ClearlyAbove(mine, c.Rank))
                .OrderByDescending(c => c.Rank.Tier)
                .ThenBy(c => c.Rank.Score)
                .ThenBy(c => c.Rank.Added)
                .Select(c => ((Guid Key, int Tier)?)(c.Key, c.Rank.Tier))
                .FirstOrDefault();
            if (giving is not { } g)
            {
                return false;
            }

            Drop(g.Key, g.Tier);
        }

        return true;
    }

    /// <summary>The path of clip [id], when a show still holds it and it's on disk.</summary>
    public string? FileOf(string id)
    {
        if (id.Length != 32 || !id.All(Uri.IsHexDigit))
        {
            return null;
        }

        lock (_lock)
        {
            var path = PathOf(id);
            return _clips.Values.Any(c => c.Id == id) && File.Exists(path) ? path : null;
        }
    }

    /// <summary>Where clip [id] is (or is written).</summary>
    public string PathOf(string id) => Path.Combine(_folder, id + ".mp4");

    private void Keep(Guid show, OpeningClip clip)
    {
        _clips[show] = clip;
        _db?.PutResult(_kind, show, clip);
    }

    private void DeleteFile(string id)
    {
        try
        {
            File.Delete(PathOf(id));
        }
        catch (IOException)
        {
        }
        catch (UnauthorizedAccessException)
        {
        }
    }

    // Clips no record holds (one cut short, a record lost) are removed at start.
    private void RemoveStrays()
    {
        if (!Directory.Exists(_folder))
        {
            return;
        }

        var held = _clips.Values.Select(c => c.Id).OfType<string>().ToHashSet();
        foreach (var file in Directory.EnumerateFiles(_folder))
        {
            var name = Path.GetFileNameWithoutExtension(file);
            if (!held.Contains(name) || !file.EndsWith(".mp4", StringComparison.Ordinal))
            {
                try
                {
                    File.Delete(file);
                }
                catch (IOException)
                {
                }
                catch (UnauthorizedAccessException)
                {
                }
            }
        }
    }
}
