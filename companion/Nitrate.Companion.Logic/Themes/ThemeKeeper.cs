using System.Diagnostics;
using System.Globalization;
using Jellyfin.Data.Enums;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Themes;

/// <summary>A theme song kept for a title.</summary>
/// <param name="Version">What it was made from (<see cref="ThemeSource.Version"/>).</param>
/// <param name="Bytes">How large the kept song is.</param>
/// <param name="At">When it was made.</param>
/// <param name="PlayFromMs">Where the show's own music starts in it, after a service's logo (0: at once).</param>
public record KeptTheme(string Version, long Bytes, DateTimeOffset At, long PlayFromMs = 0);

/// <summary>Where a title's theme song comes from: its own theme file, or its show's opening.</summary>
/// <param name="Path">The file it's read from.</param>
/// <param name="Version">Tells one source from another (a replaced file, another opening).</param>
/// <param name="StartMs">Where the song starts in the file.</param>
/// <param name="LengthMs">How long it is; null when the server doesn't know.</param>
/// <param name="PlayFromMs">Where in the song the apps start and start again: after the logos an opening begins with (<see cref="Intro.LogoMs"/>). Not part of the version: a logo learned later only changes this number, and the song is not made again.</param>
public record ThemeSource(string Path, string Version, long StartMs, long? LengthMs, long PlayFromMs = 0);

/// <summary>A title that has a theme song, for choosing which are kept.</summary>
/// <param name="Id">The film or show.</param>
/// <param name="AskedAt">When an app last opened it (0: not known to have been).</param>
/// <param name="Kept">Whether its song is kept already.</param>
/// <param name="Show">Whether it's a show.</param>
/// <param name="Bytes">What its song takes, or is expected to.</param>
public record ThemeWanted(Guid Id, long AskedAt, bool Kept, bool Show, long Bytes);

/// <summary>
/// Theme songs kept in the Companion's data folder, so a details page's music never wakes a media
/// disk: each title's own theme file, else its show's opening (found by the nightly intro search),
/// at most <see cref="MaxMs"/> long in stereo AAC (about 1 MB). Made at night and as a title is added;
/// at most <see cref="MaxBytes"/> altogether, the titles opened most recently first.
/// </summary>
public class ThemeKeeper
{
    /// <summary>The longest a kept song is; the apps play it round and round.</summary>
    public const long MaxMs = 90_000;

    /// <summary>The space all kept songs may take.</summary>
    public const long MaxBytes = 3L * 1024 * 1024 * 1024;

    /// <summary>What a song is expected to take before it's made (90 s at 96 kbps, and the container).</summary>
    public const long ExpectedBytes = 1_150_000;

    private const string Kind = "themes";
    private const string AskedKind = "themeasked";
    private static readonly TimeSpan MakeLimit = TimeSpan.FromMinutes(5);
    private readonly Nitrate.Companion.Storage.CompanionDb _db;
    private readonly ILibraryManager _library;
    private readonly IntroStore _intros;
    private readonly IMediaEncoder _encoder;
    private readonly TimeProvider _time;
    private readonly ILogger<ThemeKeeper> _log;
    private readonly string _folder;
    private readonly ReadFailures _failures;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, KeptTheme> _kept;
    private readonly HashSet<Guid> _over = new();

    /// <summary>Initializes a new instance of the <see cref="ThemeKeeper"/> class.</summary>
    public ThemeKeeper(Nitrate.Companion.Storage.CompanionDb db, ILibraryManager library, IntroStore intros, IMediaEncoder encoder, IApplicationPaths paths, TimeProvider time, ILogger<ThemeKeeper> log)
    {
        _db = db;
        _library = library;
        _intros = intros;
        _encoder = encoder;
        _time = time;
        _log = log;
        _folder = Path.Combine(paths.DataPath, "nitrate-companion", "themes");
        _failures = new ReadFailures(db, Kind, time);
        _kept = db.Results<KeptTheme>(Kind);
    }

    /// <summary>What an app is told about a title's theme song.</summary>
    public enum State
    {
        /// <summary>The title has none.</summary>
        None,

        /// <summary>Kept: <see cref="SongPath"/> has it.</summary>
        Kept,

        /// <summary>It has a theme file, which is copied the next night: nothing plays until then, so no disk is woken.</summary>
        Pending,

        /// <summary>It has a theme file the Companion can't keep (unreadable for it, or no room): the app plays the file itself.</summary>
        Original,
    }

    /// <summary>The title whose song [item] plays: a season's or episode's show, else itself.</summary>
    public static Guid OwnerOf(BaseItem item) => item switch
    {
        Episode e => e.SeriesId,
        Season s => s.SeriesId,
        _ => item.Id,
    };

    /// <summary>What there is for [owner] (<see cref="OwnerOf"/>), from the database and the kept songs alone; notes that it was asked for.</summary>
    public State Ask(Guid owner)
    {
        Asked(owner);
        if (SongPath(owner) != null)
        {
            return State.Kept;
        }

        if (_library.GetItemById(owner) is not { } item || FileOf(item) is not { } source)
        {
            return State.None;
        }

        lock (_lock)
        {
            return _over.Contains(owner) || !_failures.MayRead(owner, source.Version) ? State.Original : State.Pending;
        }
    }

    /// <summary>The kept song's file for [owner]; null when none is kept.</summary>
    public string? SongPath(Guid owner)
    {
        lock (_lock)
        {
            return _kept.ContainsKey(owner) && File.Exists(PathOf(owner)) ? PathOf(owner) : null;
        }
    }

    /// <summary>Where [owner]'s kept song is to be played from.</summary>
    public long PlayFromMs(Guid owner) => Kept(owner)?.PlayFromMs ?? 0;

    /// <summary>
    /// Which episode's opening stands for a show: in the first season (specials aside) where any was
    /// found, the one of middling length, so one found too short or too long isn't it.
    /// </summary>
    public static (Guid Id, Intro Intro)? PickOpening(IEnumerable<(Guid Id, int Season, int Number, Intro? Intro)> episodes)
    {
        var season = episodes.Where(e => e.Season > 0 && e.Intro != null).GroupBy(e => e.Season).MinBy(g => g.Key);
        if (season == null)
        {
            return null;
        }

        var byLength = season.OrderBy(e => e.Intro!.EndMs - e.Intro.StartMs).ThenBy(e => e.Number).ToList();
        var middle = byLength[(byLength.Count - 1) / 2];
        return (middle.Id, middle.Intro!);
    }

    /// <summary>
    /// The titles whose songs fit in [maxBytes]: those opened most recently first, then those kept
    /// already, then shows before films. No rating is asked: what people open is what's kept.
    /// </summary>
    public static HashSet<Guid> Fitting(IEnumerable<ThemeWanted> wanted, long maxBytes)
    {
        var fitting = new HashSet<Guid>();
        long total = 0;
        foreach (var w in wanted.OrderByDescending(w => w.AskedAt).ThenByDescending(w => w.Kept).ThenByDescending(w => w.Show).ThenBy(w => w.Id))
        {
            total += w.Bytes;
            if (total > maxBytes)
            {
                break;
            }

            fitting.Add(w.Id);
        }

        return fitting;
    }

    /// <summary>
    /// The night's work: songs made for titles without one (or whose source changed), and those of
    /// titles gone, or beyond the space, let go. Only a title with something to make has its disk read.
    /// </summary>
    public async Task NightAsync(CancellationToken cancellationToken)
    {
        var titles = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false });
        var episodes = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Episode }, Recursive = true, IsVirtualItem = false })
            .OfType<Episode>().ToLookup(e => e.SeriesId);
        _failures.KeepOnly(titles.Select(t => t.Id).ToHashSet());
        var asked = _db.Pairs(AskedKind);
        var sources = new Dictionary<Guid, ThemeSource>();
        var wanted = new List<ThemeWanted>();
        foreach (var title in titles)
        {
            cancellationToken.ThrowIfCancellationRequested();
            if ((FileOf(title) ?? (title is Series ? OpeningOf(episodes[title.Id]) : null)) is not { } source)
            {
                continue;
            }

            sources[title.Id] = source;
            var kept = Kept(title.Id);
            var at = asked.TryGetValue(Key(title.Id), out var a) && long.TryParse(a, NumberStyles.Integer, CultureInfo.InvariantCulture, out var ms) ? ms : 0;
            wanted.Add(new ThemeWanted(title.Id, at, kept != null, title is Series, kept?.Bytes ?? ExpectedBytes));
        }

        var fitting = Fitting(wanted, MaxBytes);
        List<Guid> gone;
        lock (_lock)
        {
            _over.Clear();
            _over.UnionWith(sources.Keys.Where(id => !fitting.Contains(id)));
            gone = _kept.Keys.Where(id => !fitting.Contains(id)).ToList();
        }

        gone.ForEach(Forget);
        foreach (var id in fitting)
        {
            KeepPlayFrom(id, sources[id]);
        }

        var made = 0;
        foreach (var id in fitting.Where(id => Needs(id, sources[id])))
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (await MakeAsync(id, sources[id], cancellationToken).ConfigureAwait(false))
            {
                made++;
            }
        }

        long bytes;
        int count;
        lock (_lock)
        {
            bytes = _kept.Values.Sum(k => k.Bytes);
            count = _kept.Count;
        }

        _log.LogInformation("Theme songs: {Made} made, {Gone} let go, {Count} kept ({Megabytes} MB)", made, gone.Count, count, bytes / (1024 * 1024));
    }

    /// <summary>Copies a newly added title's own theme file ([item], or its show) in the background, while its disk is awake; openings wait for the night that finds them.</summary>
    public void KeepSoon(Guid item)
    {
        if (_library.GetItemById(item) is not { } added || _library.GetItemById(OwnerOf(added)) is not { } owner || FileOf(owner) is not { } source || !Needs(owner.Id, source))
        {
            return;
        }

        lock (_lock)
        {
            if (_kept.Values.Sum(k => k.Bytes) + ExpectedBytes > MaxBytes)
            {
                return;
            }
        }

        _ = Task.Run(() => MakeAsync(owner.Id, source, CancellationToken.None));
    }

    /// <summary>ffmpeg's arguments for making [source]'s song at [made]: stereo AAC at an even, quiet loudness, its end faded so it starts again gently.</summary>
    public static IReadOnlyList<string> Arguments(ThemeSource source, string made)
    {
        static string Seconds(long ms) => (ms / 1000.0).ToString("0.###", CultureInfo.InvariantCulture);
        var length = Math.Min(source.LengthMs ?? MaxMs, MaxMs);
        var filter = "loudnorm=I=-18:TP=-2:LRA=11,afade=t=in:d=0.3";
        if (source.LengthMs != null && length > 4000)
        {
            filter += ",afade=t=out:st=" + Seconds(length - 2000) + ":d=2";
        }

        return new[]
        {
            "-hide_banner", "-nostdin", "-loglevel", "error", "-y",
            "-ss", Seconds(source.StartMs), "-t", Seconds(length), "-i", source.Path,
            "-map", "0:a:0", "-vn", "-sn", "-dn", "-map_metadata", "-1", "-map_chapters", "-1",
            "-af", filter, "-ac", "2", "-ar", "48000", "-c:a", "aac", "-b:a", "96k",
            "-movflags", "+faststart", "-f", "mp4", made,
        };
    }

    /// <summary>Notes where a song made already is played from, when a logo in it was learned since.</summary>
    public void KeepPlayFrom(Guid id, ThemeSource source)
    {
        lock (_lock)
        {
            if (_kept.TryGetValue(id, out var kept) && kept.Version == source.Version && kept.PlayFromMs != source.PlayFromMs)
            {
                _kept[id] = kept with { PlayFromMs = source.PlayFromMs };
                _db.PutResult(Kind, id, _kept[id]);
            }
        }
    }

    private static string Key(Guid id) => id.ToString("N", CultureInfo.InvariantCulture);

    private string PathOf(Guid owner) => Path.Combine(_folder, Key(owner) + ".m4a");

    private KeptTheme? Kept(Guid id)
    {
        lock (_lock)
        {
            return _kept.GetValueOrDefault(id);
        }
    }

    private bool Needs(Guid id, ThemeSource source) => (Kept(id)?.Version != source.Version || SongPath(id) == null) && _failures.MayRead(id, source.Version);

    /// <summary>[title]'s own theme file as the library lists it, its disk not asked.</summary>
    private static ThemeSource? FileOf(BaseItem title) =>
        title is (Movie or Series) && title.GetThemeSongs().FirstOrDefault(s => !string.IsNullOrEmpty(s.Path)) is { } song
            ? new ThemeSource(song.Path, "file|" + song.Path + "|" + song.DateModified.Ticks.ToString(CultureInfo.InvariantCulture), 0, song.RunTimeTicks is > 0 and { } t ? t / TimeSpan.TicksPerMillisecond : null)
            : null;

    /// <summary>The opening among [episodes] (one show's) its song is cut from, and where past its logos it is played from.</summary>
    public ThemeSource? OpeningOf(IEnumerable<Episode> episodes)
    {
        var byId = episodes.Where(e => !string.IsNullOrEmpty(e.Path)).ToDictionary(e => e.Id);
        ThemeSource Source(Episode e, Intro i) => new(e.Path, string.Create(CultureInfo.InvariantCulture, $"opening|{e.Id:N}|{i.StartMs}-{i.EndMs}"), i.StartMs, i.EndMs - i.StartMs, i.LogoMs);
        // The one kept stays for as long as its episode and opening do, though new episodes would pick another.
        if (byId.Values.FirstOrDefault() is { } any && Kept(any.SeriesId) is { } kept)
        {
            foreach (var e in byId.Values)
            {
                if (_intros.Get(e.Id)?.Effective().Intro is { } i && Source(e, i) is { } same && same.Version == kept.Version)
                {
                    return same;
                }
            }
        }

        return PickOpening(byId.Values.Select(e => (e.Id, e.ParentIndexNumber ?? 0, e.IndexNumber ?? 0, _intros.Get(e.Id)?.Effective().Intro))) is { } picked
            ? Source(byId[picked.Id], picked.Intro)
            : null;
    }

    private async Task<bool> MakeAsync(Guid id, ThemeSource source, CancellationToken cancellationToken)
    {
        var temp = PathOf(id) + ".tmp";
        try
        {
            Directory.CreateDirectory(_folder);
            using var limit = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            await FileReading.Gate.RunAsync(
                () =>
                {
                    limit.CancelAfter(MakeLimit);
                    return RunAsync(Arguments(source, temp), limit.Token);
                },
                cancellationToken).ConfigureAwait(false);
            var bytes = new FileInfo(temp).Length;
            lock (_lock)
            {
                File.Move(temp, PathOf(id), overwrite: true);
                _kept[id] = new KeptTheme(source.Version, bytes, _time.GetUtcNow(), source.PlayFromMs);
                _db.PutResult(Kind, id, _kept[id]);
            }

            _failures.Succeeded(id);
            return true;
        }
        catch (Exception) when (cancellationToken.IsCancellationRequested)
        {
            throw;
        }
        catch (Exception e) when (e is not OutOfMemoryException)
        {
            _failures.Failed(id, source.Version, why: ReadFailedException.Of(e));
            _log.LogWarning("Theme songs: could not make one from {Path}: {Message}", source.Path, e.Message);
            return false;
        }
        finally
        {
            try
            {
                File.Delete(temp);
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                // Written over next time.
            }
        }
    }

    private async Task RunAsync(IEnumerable<string> arguments, CancellationToken cancellationToken)
    {
        var info = new ProcessStartInfo(_encoder.EncoderPath) { RedirectStandardError = true, UseShellExecute = false, CreateNoWindow = true };
        foreach (var arg in arguments)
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
        var log = await process.StandardError.ReadToEndAsync(cancellationToken).ConfigureAwait(false);
        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        if (process.ExitCode != 0)
        {
            throw new ReadFailedException(FfmpegErrors.Said(new[] { log }, process.ExitCode, "audio"));
        }
    }

    private void Forget(Guid id)
    {
        lock (_lock)
        {
            _kept.Remove(id);
            _db.DeleteResults(Kind, new[] { id });
            try
            {
                File.Delete(PathOf(id));
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                _log.LogWarning("Theme songs: could not remove {Path}: {Message}", PathOf(id), e.Message);
            }
        }
    }

    /// <summary>Notes the day [owner] was opened (written at most once a day each).</summary>
    private void Asked(Guid owner)
    {
        var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
        if (!long.TryParse(_db.Pair(AskedKind, Key(owner)), NumberStyles.Integer, CultureInfo.InvariantCulture, out var last) || now - last > TimeSpan.FromDays(1).TotalMilliseconds)
        {
            _db.PutPair(AskedKind, Key(owner), now.ToString(CultureInfo.InvariantCulture));
        }
    }
}
