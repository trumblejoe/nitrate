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

    /// <summary>Someone chose "Not this clip": an opening isn't made again from the same episode; a moment is made from another part.</summary>
    public const string Refused = "refused";
}

/// <summary>A show's opening clip, or why it has none.</summary>
/// <param name="Status">An <see cref="OpeningStatus"/>.</param>
/// <param name="Id">The clip's id when ready (32 hex digits, new each time one is made): its file and address.</param>
/// <param name="Bytes">Its size on disk.</param>
/// <param name="Episode">The episode it was cut from.</param>
/// <param name="Version">That episode's file and opening when made (<see cref="OpeningRules.VersionOf"/>): made again when they change.</param>
/// <param name="At">When it was made or last looked at.</param>
/// <param name="Problem">Why it couldn't be made (for the log and the dashboard), when it failed.</param>
/// <param name="Asked">When an app last asked for it (to the hour): asked shows are made first, and kept first past the cap.</param>
/// <param name="Calm">Every frame is calm enough for a child's profile (<see cref="Clips.FrameVerdict.Calm"/>).</param>
/// <param name="StartMs">Where in <paramref name="Episode"/> it starts.</param>
/// <param name="Refused">A moment's starts someone chose "Not this clip" for (no moment is made near them again).</param>
/// <param name="Owner">For a show's later moment (kept by its episode): the show.</param>
public sealed record OpeningClip(string Status, string? Id, long Bytes, Guid? Episode, string Version, DateTimeOffset At, string? Problem = null, DateTimeOffset? Asked = null, bool Calm = false, long StartMs = 0, IReadOnlyList<long>? Refused = null, Guid? Owner = null);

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

    /// <summary>Notes that an app asked for [show]'s clip (written at most hourly); a show not looked at yet is waiting.</summary>
    public void Asked(Guid show, DateTimeOffset now)
    {
        lock (_lock)
        {
            var clip = _clips.GetValueOrDefault(show);
            if (clip?.Asked is { } at && now - at < TimeSpan.FromHours(1))
            {
                return;
            }

            Keep(show, (clip ?? new OpeningClip(OpeningStatus.Waiting, null, 0, null, string.Empty, now)) with { Asked = now });
        }
    }

    /// <summary>Keeps [clip] for [show] (keeping when it was asked for), removing the file of the clip it replaces.</summary>
    public void Put(Guid show, OpeningClip clip)
    {
        lock (_lock)
        {
            var old = _clips.GetValueOrDefault(show);
            if (old?.Id is { } oldId && oldId != clip.Id)
            {
                DeleteFile(oldId);
            }

            Keep(show, clip with { Asked = clip.Asked ?? old?.Asked });
        }
    }

    /// <summary>
    /// Someone chose "Not this clip" for clip [id] of [show]: its file goes, and the record says so
    /// (an opening keeps its version, so it isn't made again from the same episode; a moment keeps
    /// where it started, so the next one comes from elsewhere). False when [id] isn't [show]'s clip.
    /// </summary>
    public bool Refuse(Guid show, string id, DateTimeOffset now)
    {
        lock (_lock)
        {
            if (_clips.GetValueOrDefault(show) is not { Id: { } held } old || held != id)
            {
                return false;
            }

            DeleteFile(id);
            var refused = (old.Refused ?? Array.Empty<long>()).Append(old.StartMs).Distinct().ToList();
            Keep(show, old with { Status = OpeningStatus.Refused, Id = null, Bytes = 0, At = now, Refused = refused });
            return true;
        }
    }

    /// <summary>
    /// Brings back what "Not this clip" took (the admin's Restore): the refusals are forgotten, and a
    /// refused clip is made again overnight. False when nothing was refused.
    /// </summary>
    public bool Restore(Guid show)
    {
        lock (_lock)
        {
            if (_clips.GetValueOrDefault(show) is not { } old || (old.Status != OpeningStatus.Refused && (old.Refused?.Count ?? 0) == 0))
            {
                return false;
            }

            Keep(show, old.Status == OpeningStatus.Refused
                ? old with { Status = OpeningStatus.Waiting, Version = string.Empty, Refused = null, At = DateTimeOffset.UtcNow }
                : old with { Refused = null });
            return true;
        }
    }

    /// <summary>Forgets [show]'s clip (its file too), keeping when it was asked for: it's made again when there's room.</summary>
    public void Drop(Guid show)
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

            Keep(show, new OpeningClip(OpeningStatus.Waiting, null, 0, null, string.Empty, DateTimeOffset.UtcNow, Asked: old.Asked, Refused: old.Refused));
        }
    }

    /// <summary>Forgets [key]'s record and its clip altogether (a later moment no longer wanted).</summary>
    public void Remove(Guid key)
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
    /// Whether there's room under [maxBytes] for [show]'s clip, giving it the room of titles asked for
    /// longer ago (or never) when it was asked for since; past the cap with nothing to give, false.
    /// </summary>
    public bool MakeRoom(Guid show, long maxBytes)
    {
        while (Bytes >= maxBytes)
        {
            var mine = Get(show)?.Asked ?? DateTimeOffset.MinValue;
            var giving = All
                .Where(c => c.Key != show && c.Value.Status == OpeningStatus.Ready && (c.Value.Asked ?? DateTimeOffset.MinValue) < mine)
                .OrderBy(c => c.Value.Asked ?? DateTimeOffset.MinValue)
                .Select(c => (Guid?)c.Key)
                .FirstOrDefault();
            if (giving is not { } g)
            {
                return false;
            }

            Drop(g);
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
