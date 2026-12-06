using System.Globalization;
using System.Text.Json;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Providers;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.IO;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.TrackFixes;

/// <summary>One track's tags before and after a fix.</summary>
/// <param name="Index">The server's stream index.</param>
/// <param name="DefaultBefore">Default tag before.</param>
/// <param name="ForcedBefore">Forced tag before.</param>
/// <param name="DefaultAfter">Default tag after.</param>
/// <param name="ForcedAfter">Forced tag after.</param>
public record TagChangeOut(int Index, bool DefaultBefore, bool ForcedBefore, bool DefaultAfter, bool ForcedAfter);

/// <summary>A change an admin made to a file or beside it, kept so it can be undone.</summary>
/// <param name="Id">The change.</param>
/// <param name="At">When (Unix ms).</param>
/// <param name="User">The admin's name.</param>
/// <param name="ItemId">The title (dashless id).</param>
/// <param name="Kind">"tags", "signs" or "foreign".</param>
/// <param name="Path">The video file.</param>
/// <param name="Changes">For tags: each track's before and after.</param>
/// <param name="MadeFile">For a made track: the subtitle file written beside the video.</param>
/// <param name="Lines">For a made track: how many lines it holds.</param>
/// <param name="Evidence">For a made track: why its lines were chosen, with counts.</param>
/// <param name="FileLength">The video file's length after the change (an undo checks the file is unchanged since).</param>
/// <param name="FileWritten">The video file's last write after the change (Unix ms).</param>
/// <param name="Undone">Undone since.</param>
public record TrackFixOut(
    string Id,
    long At,
    string User,
    string ItemId,
    string Kind,
    string Path,
    IReadOnlyList<TagChangeOut> Changes,
    string? MadeFile = null,
    int Lines = 0,
    IReadOnlyDictionary<string, int>? Evidence = null,
    long FileLength = 0,
    long FileWritten = 0,
    bool Undone = false);

/// <summary>Why a fix could not be made: shown to the admin as it is.</summary>
public class TrackFixException : Exception
{
    /// <summary>Initializes a new instance of the <see cref="TrackFixException"/> class.</summary>
    public TrackFixException(string message)
        : base(message)
    {
    }

    /// <summary>Initializes a new instance of the <see cref="TrackFixException"/> class.</summary>
    public TrackFixException()
    {
    }

    /// <summary>Initializes a new instance of the <see cref="TrackFixException"/> class.</summary>
    public TrackFixException(string message, Exception innerException)
        : base(message, innerException)
    {
    }
}

/// <summary>
/// The admin tools that change files (feature <c>trackfixes</c>): fixing a Matroska file's default
/// and forced tags in place (<see cref="MkvTags"/>), and making a signs and songs track or a
/// foreign-language lines track from a full one, written as a new subtitle file beside the video
/// whose name tells Jellyfin it's forced. Every change is kept (companion.db, records kind
/// <c>trackfixes</c>) with what it replaced, so it can be undone; the title is rescanned after each.
/// </summary>
public class TrackFixer
{
    /// <summary>At most this many lines are checked against the picture per track made.</summary>
    public const int MaxPictureChecks = 200;

    private const string Kind = "trackfixes";
    private const string Owner = "server";
    private static readonly JsonSerializerOptions Json = new();

    private readonly Nitrate.Companion.Storage.CompanionDb _db;
    private readonly ILibraryManager _library;
    private readonly IMediaSourceManager _sources;
    private readonly Nitrate.Companion.Lines.LineIndexJob _subtitles;
    private readonly IProviderManager? _providers;
    private readonly IFileSystem? _fileSystem;
    private readonly IMediaEncoder? _encoder;
    private readonly TimeProvider _time;
    private readonly ILogger<TrackFixer> _log;

    /// <summary>Initializes a new instance of the <see cref="TrackFixer"/> class.</summary>
    public TrackFixer(
        Nitrate.Companion.Storage.CompanionDb db,
        ILibraryManager library,
        IMediaSourceManager sources,
        Nitrate.Companion.Lines.LineIndexJob subtitles,
        TimeProvider time,
        ILogger<TrackFixer> log,
        IProviderManager? providers = null,
        IFileSystem? fileSystem = null,
        IMediaEncoder? encoder = null)
    {
        _db = db;
        _library = library;
        _sources = sources;
        _subtitles = subtitles;
        _time = time;
        _log = log;
        _providers = providers;
        _fileSystem = fileSystem;
        _encoder = encoder;
    }

    /// <summary>Every change kept, newest first.</summary>
    public IReadOnlyList<TrackFixOut> All() =>
        _db.Records(Kind, Owner).Select(r => JsonSerializer.Deserialize<TrackFixOut>(r.Value, Json)!).OrderByDescending(f => f.At).ToList();

    /// <summary>
    /// Sets the default and forced tags of [itemId]'s tracks ([changes]: stream index, new default
    /// and forced, null to leave) in its Matroska file, in place.
    /// </summary>
    public async Task<TrackFixOut> FixTagsAsync(string user, Guid itemId, IReadOnlyList<(int Index, bool? Default, bool? Forced)> changes, CancellationToken cancellationToken)
    {
        var (item, path) = VideoOf(itemId);
        if (!path.EndsWith(".mkv", StringComparison.OrdinalIgnoreCase))
        {
            throw new TrackFixException("Only MKV files can be changed in place.");
        }

        if (changes.Count == 0)
        {
            throw new TrackFixException("No changes were asked for.");
        }

        var streams = _sources.GetMediaStreams(itemId).Where(s => !s.IsExternal).ToList();
        var mkv = Guard(() => MkvTags.Read(path));
        foreach (var change in changes)
        {
            var stream = streams.FirstOrDefault(s => s.Index == change.Index) ?? throw new TrackFixException($"The title has no track {change.Index} inside its file.");
            if (change.Index >= mkv.Count || !SameTrack(stream, mkv[change.Index]))
            {
                throw new TrackFixException("The file's tracks do not match what the server lists. Scan the library, then try again.");
            }
        }

        IReadOnlyList<MkvTrack> before = Array.Empty<MkvTrack>();
        await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
            () =>
            {
                before = Guard(() => MkvTags.Apply(path, changes.Select(c => new MkvTagChange(c.Index, c.Default, c.Forced)).ToList()));
                return Task.CompletedTask;
            },
            cancellationToken,
            priority: true).ConfigureAwait(false);

        var info = new FileInfo(path);
        var fix = new TrackFixOut(
            Guid.NewGuid().ToString("N"),
            _time.GetUtcNow().ToUnixTimeMilliseconds(),
            user,
            itemId.ToString("N", CultureInfo.InvariantCulture),
            "tags",
            path,
            changes.Select(c =>
            {
                var b = before[c.Index];
                return new TagChangeOut(c.Index, b.Default, b.Forced, c.Default ?? b.Default, c.Forced ?? b.Forced);
            }).ToList(),
            FileLength: info.Length,
            FileWritten: new DateTimeOffset(info.LastWriteTimeUtc).ToUnixTimeMilliseconds());
        Keep(fix);
        Rescan(item);
        _log.LogInformation("Track fixes: {User} changed the tags of {Path}", user, path);
        return fix;
    }

    /// <summary>
    /// Makes a [kind] track ("signs" or "foreign") from [itemId]'s full subtitle track [sourceIndex]
    /// and writes it beside the video; throws when no lines could be identified.
    /// </summary>
    public async Task<TrackFixOut> MakeTrackAsync(string user, Guid itemId, string kind, int sourceIndex, CancellationToken cancellationToken)
    {
        if (kind is not ("signs" or "foreign"))
        {
            throw new TrackFixException("Unknown kind of track.");
        }

        var (item, path) = VideoOf(itemId);
        var streams = _sources.GetMediaStreams(itemId).ToList();
        var source = streams.FirstOrDefault(s => s.Index == sourceIndex && s.Type == MediaStreamType.Subtitle)
            ?? throw new TrackFixException("The title has no such subtitle track.");
        if (!source.IsTextSubtitleStream)
        {
            throw new TrackFixException("Tracks can only be made from text subtitles, not picture-based ones.");
        }

        var (text, extension) = await _subtitles.ReadSubtitleTextAsync(item, source, cancellationToken, priority: true).ConfigureAwait(false);
        var full = TrackPicking.Read(text, extension);
        IReadOnlyList<PickedCue> picked;
        if (kind == "signs")
        {
            var candidates = TrackPicking.Signs(full.Cues);
            var checks = 0;
            var kept = new List<PickedCue>();
            foreach (var p in candidates)
            {
                if (!p.NeedsPicture)
                {
                    kept.Add(p);
                }
                else if (checks++ < MaxPictureChecks && await WritingOnScreenAsync(path, (p.Cue.StartMs + p.Cue.EndMs) / 2, cancellationToken).ConfigureAwait(false))
                {
                    kept.Add(p with { Why = p.Why + ", with writing on screen" });
                }
            }

            picked = kept;
        }
        else
        {
            var language = source.Language;
            var sameLanguage = streams.Where(s => s.Type == MediaStreamType.Subtitle && s.Index != sourceIndex && s.IsTextSubtitleStream && Language3(s.Language) == Language3(language)).ToList();
            IReadOnlyList<RawCue>? hearingImpaired = null;
            var hi = sameLanguage.FirstOrDefault(s => s.IsHearingImpaired || (s.Title ?? string.Empty).Contains("SDH", StringComparison.OrdinalIgnoreCase));
            if (hi != null)
            {
                var (t, e) = await _subtitles.ReadSubtitleTextAsync(item, hi, cancellationToken, priority: true).ConfigureAwait(false);
                hearingImpaired = TrackPicking.Read(t, e).Cues;
            }

            var forced = new List<IReadOnlyList<RawCue>>();
            foreach (var f in sameLanguage.Where(s => s.IsForced))
            {
                var (t, e) = await _subtitles.ReadSubtitleTextAsync(item, f, cancellationToken, priority: true).ConfigureAwait(false);
                forced.Add(TrackPicking.Read(t, e).Cues);
            }

            picked = TrackPicking.Foreign(full.Cues, hearingImpaired, forced, EnglishName(source.Language));
        }

        if (picked.Count == 0)
        {
            throw new TrackFixException(kind == "signs"
                ? "No signs or songs could be identified in this subtitle track."
                : "No foreign-language lines could be identified from this title's subtitles. Identifying them by listening to the audio will come in a later update.");
        }

        var label = kind == "signs" ? "Signs and songs" : "Foreign lines";
        var language3 = string.IsNullOrWhiteSpace(source.Language) ? "und" : source.Language.ToLowerInvariant();
        var ext = full.IsAss ? "ass" : "srt";
        var made = System.IO.Path.Combine(System.IO.Path.GetDirectoryName(path)!, $"{System.IO.Path.GetFileNameWithoutExtension(path)}.{language3}.{label}.forced.{ext}");
        if (File.Exists(made))
        {
            throw new TrackFixException("A track made earlier is already beside this video. Undo it first to make it again.");
        }

        try
        {
            await using var file = new FileStream(made, FileMode.CreateNew, FileAccess.Write);
            await using var writer = new StreamWriter(file, new System.Text.UTF8Encoding(false));
            await writer.WriteAsync(TrackPicking.Write(full, picked.Select(p => p.Cue))).ConfigureAwait(false);
        }
        catch (UnauthorizedAccessException)
        {
            throw new TrackFixException("Jellyfin does not have permission to write to this title's folder.");
        }

        var evidence = picked.GroupBy(p => p.Why).ToDictionary(g => g.Key, g => g.Count());
        var fix = new TrackFixOut(
            Guid.NewGuid().ToString("N"),
            _time.GetUtcNow().ToUnixTimeMilliseconds(),
            user,
            itemId.ToString("N", CultureInfo.InvariantCulture),
            kind,
            path,
            Array.Empty<TagChangeOut>(),
            MadeFile: made,
            Lines: picked.Count,
            Evidence: evidence);
        Keep(fix);
        Rescan(item);
        _log.LogInformation("Track fixes: {User} made {Made} ({Lines} lines)", user, made, picked.Count);
        return fix;
    }

    /// <summary>Undoes change [id]: puts the tags back (only if the file is unchanged since), or removes the made track.</summary>
    public async Task<TrackFixOut> UndoAsync(string user, string id, CancellationToken cancellationToken)
    {
        var fix = All().FirstOrDefault(f => f.Id == id) ?? throw new TrackFixException("No such change.");
        if (fix.Undone)
        {
            throw new TrackFixException("This change has already been undone.");
        }

        if (fix.Kind == "tags")
        {
            if (!File.Exists(fix.Path))
            {
                throw new TrackFixException("The file is no longer there.");
            }

            var info = new FileInfo(fix.Path);
            if (info.Length != fix.FileLength || new DateTimeOffset(info.LastWriteTimeUtc).ToUnixTimeMilliseconds() != fix.FileWritten)
            {
                throw new TrackFixException("The file has changed since, so the earlier tags cannot be put back safely.");
            }

            await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(
                () =>
                {
                    Guard(() => MkvTags.Apply(fix.Path, fix.Changes.Select(c => new MkvTagChange(c.Index, c.DefaultBefore, c.ForcedBefore)).ToList()));
                    return Task.CompletedTask;
                },
                cancellationToken,
                priority: true).ConfigureAwait(false);
        }
        else if (fix.MadeFile != null && File.Exists(fix.MadeFile))
        {
            try
            {
                File.Delete(fix.MadeFile);
            }
            catch (UnauthorizedAccessException)
            {
                throw new TrackFixException("Jellyfin does not have permission to remove the track.");
            }
        }

        var undone = fix with { Undone = true };
        Keep(undone);
        if (Guid.TryParse(fix.ItemId, out var itemId) && _library.GetItemById(itemId) is { } item)
        {
            Rescan(item);
        }

        _log.LogInformation("Track fixes: {User} undid change {Id}", user, id);
        return undone;
    }

    private (BaseItem Item, string Path) VideoOf(Guid itemId)
    {
        var item = _library.GetItemById(itemId) ?? throw new TrackFixException("No such title.");
        if (item is not Video || string.IsNullOrEmpty(item.Path) || !File.Exists(item.Path))
        {
            throw new TrackFixException("The title's file could not be found on the server.");
        }

        return (item, item.Path);
    }

    /// <summary>Whether a server stream and a Matroska track are the same track (type, and language where both say).</summary>
    public static bool SameTrack(MediaStream stream, MkvTrack track)
    {
        var type = stream.Type switch
        {
            MediaStreamType.Video => 1,
            MediaStreamType.Audio => 2,
            MediaStreamType.Subtitle => 17,
            _ => -1,
        };
        if (type != track.Type)
        {
            return false;
        }

        var a = Language3(stream.Language);
        var b = Language3(track.Language);
        return a == null || b == null || a == b;
    }

    private static readonly Dictionary<string, string> Bibliographic = new(StringComparer.OrdinalIgnoreCase)
    {
        ["fre"] = "fra", ["ger"] = "deu", ["chi"] = "zho", ["dut"] = "nld", ["cze"] = "ces", ["gre"] = "ell", ["rum"] = "ron", ["may"] = "msa", ["per"] = "fas", ["ice"] = "isl", ["slo"] = "slk", ["wel"] = "cym",
    };

    /// <summary>A language code as ISO 639-2/T ("ja", "ja-JP", "jpn" → "jpn"); null for none or undetermined.</summary>
    public static string? Language3(string? code)
    {
        var c = code?.Trim().ToLowerInvariant().Split('-', '_')[0];
        if (string.IsNullOrEmpty(c) || c == "und")
        {
            return null;
        }

        if (c.Length == 2)
        {
            try
            {
                c = CultureInfo.GetCultureInfo(c).ThreeLetterISOLanguageName;
            }
            catch (CultureNotFoundException)
            {
                return c;
            }
        }

        return Bibliographic.TryGetValue(c, out var t) ? t : c;
    }

    /// <summary>A language's English name from its code ("eng" → "English"), for reading "[in English]" marks; English when unknown.</summary>
    public static string EnglishName(string? code)
    {
        var c = Language3(code);
        var culture = c == null ? null : CultureInfo.GetCultures(CultureTypes.NeutralCultures).FirstOrDefault(x => x.ThreeLetterISOLanguageName == c);
        return culture?.EnglishName ?? "English";
    }

    private static T Guard<T>(Func<T> run)
    {
        try
        {
            return run();
        }
        catch (MkvTagException e)
        {
            throw new TrackFixException(e.Message);
        }
        catch (UnauthorizedAccessException)
        {
            throw new TrackFixException("Jellyfin does not have permission to change this file.");
        }
        catch (IOException e)
        {
            throw new TrackFixException("The file could not be changed: " + e.Message);
        }
    }

    private void Keep(TrackFixOut fix) => _db.PutRecord(Kind, Owner, fix.Id, JsonSerializer.Serialize(fix, Json), fix.At);

    private void Rescan(BaseItem item)
    {
        if (_providers == null || _fileSystem == null)
        {
            return;
        }

        try
        {
            _providers.QueueRefresh(
                item.Id,
                new MetadataRefreshOptions(new DirectoryService(_fileSystem)) { MetadataRefreshMode = MetadataRefreshMode.Default, ImageRefreshMode = MetadataRefreshMode.None, ReplaceAllMetadata = false, ReplaceAllImages = false },
                RefreshPriority.High);
        }
        catch (Exception e) when (e is InvalidOperationException or ArgumentException)
        {
            _log.LogWarning("Track fixes: could not queue a rescan of {Name}: {Message}", item.Name, e.Message);
        }
    }

    private async Task<bool> WritingOnScreenAsync(string path, long atMs, CancellationToken cancellationToken)
    {
        if (_encoder == null)
        {
            return false;
        }

        var luma = await Nitrate.Companion.Scanning.FileReading.Gate.RunAsync(() => FrameAsync(path, atMs, cancellationToken), cancellationToken, priority: true).ConfigureAwait(false);
        return luma != null && FrameText.HasWriting(luma, FrameText.Width, FrameText.Height);
    }

    private async Task<byte[]?> FrameAsync(string path, long atMs, CancellationToken cancellationToken)
    {
        var info = new System.Diagnostics.ProcessStartInfo(_encoder!.EncoderPath)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in new[]
        {
            "-v", "error", "-ss", (atMs / 1000.0).ToString("0.###", CultureInfo.InvariantCulture), "-i", path,
            "-frames:v", "1", "-vf", $"scale={FrameText.Width}:{FrameText.Height},format=gray", "-f", "rawvideo", "-",
        })
        {
            info.ArgumentList.Add(arg);
        }

        using var process = System.Diagnostics.Process.Start(info) ?? throw new InvalidOperationException("ffmpeg did not start");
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
        using var memory = new MemoryStream();
        var errors = process.StandardError.ReadToEndAsync(cancellationToken);
        await process.StandardOutput.BaseStream.CopyToAsync(memory, cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        return memory.Length == FrameText.Width * FrameText.Height ? memory.ToArray() : null;
    }
}

/// <summary>Whether a small grey frame shows writing: the credits reader's marks and sharp edges, as text has.</summary>
public static class FrameText
{
    /// <summary>Frames are read at this width.</summary>
    public const int Width = 320;

    /// <summary>Frames are read at this height.</summary>
    public const int Height = 180;

    /// <summary>At least this share of the frame in bright marks.</summary>
    public const double MinMarks = 0.002;

    /// <summary>At least this share of mark edges crisp, as text is (glow and fire are soft).</summary>
    public const double MinSharp = 0.35;

    /// <summary>Whether [luma] (one byte per pixel) shows writing.</summary>
    public static bool HasWriting(byte[] luma, int width, int height)
    {
        var features = new Nitrate.Companion.Credits.CreditFeatureReader(width, height).Next(luma);
        return features.Marks >= MinMarks && features.Sharp >= MinSharp && features.Lines >= 1;
    }
}
