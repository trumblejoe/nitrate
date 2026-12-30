using System.Text.Json;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Configuration;
using MediaBrowser.Controller.Dto;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging;
using Raven.Companion.Storage;
using Raven.Companion.TrackFixes;

namespace Raven.Companion.Unwanted;

/// <summary>Why unwanted tracks couldn't be looked at.</summary>
public class UnwantedException : SaidException
{
    /// <summary>Initializes a new instance of the <see cref="UnwantedException"/> class.</summary>
    /// <param name="said">Why.</param>
    public UnwantedException(Said said)
        : base(said)
    {
    }
}

/// <summary>What the rules would do to one file. An episode is told by its numbers, never its name.</summary>
/// <param name="ItemId">The title.</param>
/// <param name="Name">The film's name, or the show's.</param>
/// <param name="Year">A film's year.</param>
/// <param name="Season">An episode's season.</param>
/// <param name="Episode">An episode's number.</param>
/// <param name="State">
/// "change" (tracks would be removed), "nothing", "linked" (they would be, but the file has other
/// hard links, so it waits), "unsure" or "failed" (<paramref name="Note"/> says why).
/// </param>
/// <param name="Note">Why it was left alone or couldn't be read.</param>
/// <param name="Bytes">The file's size.</param>
/// <param name="Tracks">Every audio and subtitle track and what the rules say of it.</param>
/// <param name="Written">When the file was last changed (UTC ticks): nothing is removed from one changed since.</param>
public record FilePlan(Guid ItemId, string Name, int? Year, int? Season, int? Episode, string State, Said? Note, long Bytes, IReadOnlyList<TrackVerdict> Tracks, long Written = 0)
{
    /// <summary>Gets about how much removing the tracks would free, from those whose size is known.</summary>
    public long FreedBytes => Tracks.Where(t => t.Remove).Sum(t => t.Track.Bytes ?? 0);

    /// <summary>Gets how many tracks would be removed.</summary>
    public int Removed => Tracks.Count(t => t.Remove);
}

/// <summary>How many files a dry run put in each state, and what removing the tracks would free.</summary>
/// <param name="Change">Files that would be changed.</param>
/// <param name="Nothing">Files with nothing to remove.</param>
/// <param name="Linked">Files waiting on a hard link.</param>
/// <param name="Unsure">Files left alone for want of certainty.</param>
/// <param name="Failed">Files that couldn't be read.</param>
/// <param name="Tracks">Tracks that would be removed, waiting files included.</param>
/// <param name="FreedBytes">About what that would free.</param>
/// <param name="UnknownSizes">How many of those tracks have no known size, so aren't in <paramref name="FreedBytes"/>.</param>
public record DryRunCounts(int Change = 0, int Nothing = 0, int Linked = 0, int Unsure = 0, int Failed = 0, int Tracks = 0, long FreedBytes = 0, int UnknownSizes = 0)
{
    /// <summary>These with [f] having had its tracks removed: one more with nothing to remove.</summary>
    public DryRunCounts Without(FilePlan f) => this with
    {
        Change = Change - 1,
        Nothing = Nothing + 1,
        Tracks = Tracks - f.Removed,
        FreedBytes = FreedBytes - f.FreedBytes,
        UnknownSizes = UnknownSizes - f.Tracks.Count(t => t.Remove && t.Track.Bytes == null),
    };

    /// <summary>These with one more file.</summary>
    public DryRunCounts With(FilePlan f)
    {
        var c = this with
        {
            Tracks = Tracks + f.Removed,
            FreedBytes = FreedBytes + f.FreedBytes,
            UnknownSizes = UnknownSizes + f.Tracks.Count(t => t.Remove && t.Track.Bytes == null),
        };
        return f.State switch
        {
            "change" => c with { Change = Change + 1 },
            "linked" => c with { Linked = Linked + 1 },
            "unsure" => c with { Unsure = Unsure + 1 },
            "failed" => c with { Failed = Failed + 1 },
            _ => c with { Nothing = Nothing + 1 },
        };
    }
}

/// <summary>What the two scheduled tasks may do.</summary>
/// <param name="Allowed">Media files may be changed. Off until an admin turns it on: nothing is ever removed without it.</param>
/// <param name="Libraries">The libraries checked; none until chosen.</param>
/// <param name="Newest">Only this many of each one's titles, the latest added; null for all of them.</param>
/// <param name="NewTitles">Also removed from newly added titles as they arrive (<see cref="TrackRemover.RemoveNewAsync"/>), while <paramref name="Allowed"/>. Off until an admin turns it on.</param>
public record TrackTasks(bool Allowed, IReadOnlyList<Guid> Libraries, int? Newest, bool NewTitles = false)
{
    /// <summary>Before anyone has chosen.</summary>
    public static readonly TrackTasks Unset = new(false, [], 25);
}

/// <summary>A check (a dry run), going or finished.</summary>
/// <param name="Running">Still going.</param>
/// <param name="Stopped">Ended before every file was looked at.</param>
/// <param name="Libraries">The libraries looked at.</param>
/// <param name="Newest">Only this many of each one's titles, the latest added; null for all of them.</param>
/// <param name="Rules">The rules it used.</param>
/// <param name="Always">The server's own languages, kept whatever the rules said.</param>
/// <param name="StartedAt">When it started.</param>
/// <param name="Total">Titles to look at.</param>
/// <param name="Done">Titles looked at.</param>
/// <param name="Counts">Files by state.</param>
/// <param name="Files">Every file but those with nothing to remove.</param>
public record DryRun(bool Running, bool Stopped, IReadOnlyList<Guid> Libraries, int? Newest, TrackRules Rules, IReadOnlyList<string> Always, long StartedAt, int Total, int Done, DryRunCounts Counts, IReadOnlyList<FilePlan> Files);

/// <summary>
/// Unwanted tracks (admins): the rules saying which audio and subtitle languages to keep, what they
/// would do to one title, and the check of the libraries chosen (the scheduled task <see cref="TrackCheckJob"/>). Nothing here writes to a media file: <see cref="TrackRemover"/> does, from that check. An
/// MKV's tracks are read from its own track list, not by probing the video, so a subtitle track
/// whose first line comes late is seen like any other, and kept until the file changes (<see cref="TrackLists"/>); other files' tracks are the server's.
/// </summary>
public sealed class UnwantedTracks
{
    private const string Kind = "unwantedtracks";

    /// <summary>New titles not finished with yet: still to be looked at, or waiting on a hard link, their subtitles being read and so on.</summary>
    private const string WaitingKind = "unwantedwaiting";
    private static readonly JsonSerializerOptions Json = new() { PropertyNameCaseInsensitive = true };
    private static readonly BaseItemKind[] Kinds = [BaseItemKind.Movie, BaseItemKind.Episode];
    private readonly ILibraryManager _library;
    private readonly IMediaSourceManager _sources;
    private readonly IServerConfigurationManager _config;
    private readonly OriginalLanguages _originals;
    private readonly TrackLists _lists;
    private readonly Raven.Companion.Tracks.TrackFactsStore _facts;
    private readonly TrackFixer _fixer;
    private readonly CompanionDb _db;
    private readonly TimeProvider _time;
    private readonly ILogger<UnwantedTracks> _log;
    private readonly object _lock = new();
    private bool _going;
    private DryRun? _run;

    /// <summary>Initializes a new instance of the <see cref="UnwantedTracks"/> class.</summary>
    public UnwantedTracks(ILibraryManager library, IMediaSourceManager sources, IServerConfigurationManager config, OriginalLanguages originals, TrackLists lists, Raven.Companion.Tracks.TrackFactsStore facts, TrackFixer fixer, CompanionDb db, TimeProvider time, ILogger<UnwantedTracks> log)
    {
        _library = library;
        _sources = sources;
        _config = config;
        _originals = originals;
        _lists = lists;
        _facts = facts;
        _fixer = fixer;
        _db = db;
        _time = time;
        _log = log;
        _run = _db.Pair(Kind, "run") is { } kept ? ReadRun(kept) : null;
    }

    /// <summary>A kept dry run, or null when it can't be read: another run replaces it, so it never stops the page opening.</summary>
    public static DryRun? ReadRun(string kept)
    {
        try
        {
            return JsonSerializer.Deserialize<DryRun>(kept, Json) is { Libraries: not null, Rules: not null, Files: not null } run ? run : null;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    /// <summary>The rules somebody saved; null when there are none or they can't be read whole.</summary>
    public static TrackRules? ReadRules(string? kept)
    {
        try
        {
            return kept != null && JsonSerializer.Deserialize<TrackRules>(kept, Json) is { Audio: not null, Subtitles: not null } rules ? TrackPlanner.Tidy(rules) : null;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    /// <summary>
    /// Gets the rules as last saved, or null when nobody has, or they were lost or damaged. Whatever
    /// changes files goes by these and does nothing without them, never by <see cref="Rules"/>.
    /// </summary>
    public TrackRules? Saved => ReadRules(_db.Pair(Kind, "rules"));

    /// <summary>Gets the rules to show and to try out: those saved, else only the languages always kept.</summary>
    public TrackRules Rules => Saved ?? TrackRules.Unset;

    /// <summary>Gets the server's preferred language, read from Jellyfin each time: kept in every file whatever the rules say. Empty when it isn't set.</summary>
    public IReadOnlyList<string> Always => TrackPlanner.Language(_config.Configuration.PreferredMetadataLanguage) is { } own ? [own] : [];

    /// <summary>Gets the dry run going, or the last one finished.</summary>
    public DryRun? Run
    {
        get
        {
            lock (_lock)
            {
                return _run;
            }
        }
    }

    /// <summary>Saves the rules, and gives them back as kept.</summary>
    public TrackRules Save(TrackRules rules)
    {
        var tidy = TrackPlanner.Tidy(rules);
        _db.PutPair(Kind, "rules", JsonSerializer.Serialize(tidy, Json));
        return tidy;
    }

    /// <summary>What the rules would do to each file of a film, an episode or a whole season.</summary>
    public async Task<IReadOnlyList<FilePlan>> PreviewAsync(User user, Guid itemId)
    {
        var item = _library.GetItemById(itemId);
        if (item is not (Video or Season) || !item.IsVisibleStandalone(user))
        {
            throw new UnwantedException(Said.It("unwanted_no_such_title", "This title is no longer in the library."));
        }

        var rules = Asked();
        var parts = item is Video video ? [video] : Titles(user, itemId, null).OrderBy(v => v.IndexNumber).ToList();
        var asked = new HashSet<Guid>();
        var plans = new List<FilePlan>();
        foreach (var version in parts.SelectMany(Versions).DistinctBy(v => v.Path))
        {
            plans.Add(await LookAskingAsync(rules, version, asked, CancellationToken.None).ConfigureAwait(false));
        }

        return plans;
    }

    /// <summary>Gets what the two scheduled tasks may do; as nobody has saved it, or when it can't be read: nothing.</summary>
    public TrackTasks Tasks => ReadTasks(_db.Pair(Kind, "tasks"));

    /// <summary>What the tasks may do as kept; anything that can't be read whole allows nothing.</summary>
    public static TrackTasks ReadTasks(string? kept)
    {
        try
        {
            return kept != null && JsonSerializer.Deserialize<TrackTasks>(kept, Json) is { Libraries: not null } tasks ? tasks : TrackTasks.Unset;
        }
        catch (JsonException)
        {
            return TrackTasks.Unset;
        }
    }

    /// <summary>Saves what the tasks may do, and gives it back as kept.</summary>
    public TrackTasks Save(TrackTasks tasks)
    {
        var tidy = tasks with { Libraries = (tasks.Libraries ?? []).Where(l => l != Guid.Empty).Distinct().Order().ToList(), Newest = tasks.Newest is { } n ? Math.Max(1, n) : null };
        _db.PutPair(Kind, "tasks", JsonSerializer.Serialize(tidy, Json));
        return tidy;
    }

    /// <summary>Gets a value indicating whether the last check was made with other rules or libraries than those chosen now: nothing is removed from it then.</summary>
    public bool Outdated => Run is { } run && (!run.Rules.Same(Rules) || !run.Always.SequenceEqual(Always) || !run.Libraries.SequenceEqual(Tasks.Libraries));

    /// <summary>
    /// Looks at the latest films and episodes of the libraries chosen (<see cref="Tasks"/>), one file
    /// at a time, and keeps what it found as the last check. Changes no media file.
    /// </summary>
    public async Task<DryRun> CheckAsync(IProgress<double>? progress, CancellationToken cancellationToken)
    {
        var tasks = Tasks;
        if (tasks.Libraries.Count == 0)
        {
            throw new UnwantedException(Said.It("unwanted_choose_library", "No libraries have been chosen to check."));
        }

        var rules = Asked();
        lock (_lock)
        {
            if (_going)
            {
                throw new UnwantedException(Said.It("unwanted_already_running", "A check is already in progress."));
            }

            _going = true;
            _run = new DryRun(true, false, tasks.Libraries, tasks.Newest, rules, Always, _time.GetUtcNow().ToUnixTimeMilliseconds(), 0, 0, new DryRunCounts(), []);
        }

        try
        {
            return await Task.Run(() => GoAsync(tasks, rules, progress, cancellationToken), CancellationToken.None).ConfigureAwait(false);
        }
        finally
        {
            lock (_lock)
            {
                _going = false;
            }
        }
    }

    private TrackRules Asked()
    {
        var rules = Rules;
        if (Always.Count == 0)
        {
            throw NoServerLanguage();
        }

        return rules;
    }

    private async Task<DryRun> GoAsync(TrackTasks tasks, TrackRules rules, IProgress<double>? progress, CancellationToken stop)
    {
        var files = new List<FilePlan>();
        var counts = new DryRunCounts();
        var stopped = false;
        Exception? failed = null;
        try
        {
            var waiting = tasks.NewTitles ? Waiting(tasks) : [];
            var titles = tasks.Libraries.SelectMany(l => Titles(null, l, tasks.Newest)).Concat(waiting).DistinctBy(t => t.Id).ToList();
            var waits = waiting.Select(t => t.Id).ToHashSet();
            var seen = new HashSet<string>(StringComparer.Ordinal);
            var asked = new HashSet<Guid>();
            for (var i = 0; i < titles.Count; i++)
            {
                stop.ThrowIfCancellationRequested();
                var unfinished = false;
                foreach (var version in Versions(titles[i]).Where(v => seen.Add(v.Path ?? v.Id.ToString("N"))))
                {
                    var plan = await LookAskingAsync(rules, version, asked, stop).ConfigureAwait(false);
                    unfinished |= Unfinished(plan);
                    counts = counts.With(plan);
                    if (plan.State != "nothing")
                    {
                        files.Add(plan);
                    }
                }

                if (!unfinished && waits.Contains(titles[i].Id))
                {
                    _db.DeletePair(WaitingKind, titles[i].Id.ToString("N"));
                }

                Update(r => r with { Total = titles.Count, Done = i + 1, Counts = counts });
                progress?.Report(100.0 * (i + 1) / titles.Count);
            }
        }
        catch (OperationCanceledException)
        {
            stopped = true;
        }
        catch (Exception e) when (e is not OutOfMemoryException)
        {
            stopped = true;
            failed = e;
            _log.LogWarning(e, "Unwanted tracks: the check ended early");
        }

        var sorted = files.OrderBy(f => f.Name, StringComparer.OrdinalIgnoreCase).ThenBy(f => f.Season).ThenBy(f => f.Episode).ToList();
        var ended = Update(r => r with { Running = false, Stopped = stopped, Counts = counts, Files = sorted });
        _log.LogInformation("Unwanted tracks: checked {Done} of {Total} titles; {Change} files would change, {Linked} wait on a hard link, {Unsure} unsure, {Failed} unreadable", ended.Done, ended.Total, counts.Change, counts.Linked, counts.Unsure, counts.Failed);
        try
        {
            _db.PutPair(Kind, "run", JsonSerializer.Serialize(ended, Json));
            _lists.ForgetGone();
        }
        catch (ObjectDisposedException)
        {
            // The logic was swapped or the server is stopping: the last finished run stays the kept one.
        }

        // Jellyfin says of its task that it was stopped, or failed.
        stop.ThrowIfCancellationRequested();
        return failed == null ? ended : throw new InvalidOperationException(failed.Message, failed);
    }

    /// <summary>
    /// Notes [id], just added, so that every check looks at it until it is finished with, however many
    /// titles have come since and whatever the server was stopped in the middle of.
    /// </summary>
    public void Arrived(Guid id)
    {
        if (Tasks.NewTitles)
        {
            _db.PutPair(WaitingKind, id.ToString("N"), string.Empty);
        }
    }

    /// <summary>
    /// The files of [ids], just added to a library chosen, that can have their tracks removed now.
    /// Left for the scheduled tasks: those waiting on a hard link, and those whose SDH subtitles are
    /// to go but whose plain ones haven't been read yet (a file is changed once for everything: what
    /// was removed is kept for undoing, and until that is over it isn't changed again).
    /// </summary>
    public async Task<IReadOnlyList<FilePlan>> LookNewAsync(TrackRules rules, IReadOnlyCollection<Guid> ids, CancellationToken stop)
    {
        var plans = new List<FilePlan>();
        var asked = new HashSet<Guid>();
        foreach (var version in Chosen(Tasks, ids).SelectMany(Versions).DistinctBy(v => v.Path))
        {
            stop.ThrowIfCancellationRequested();
            var plan = await LookAskingAsync(rules, version, asked, stop).ConfigureAwait(false);
            if (plan.State == "change" && !Unread(plan))
            {
                plans.Add(plan);
            }
        }

        return plans;
    }

    /// <summary>Stops following those of [ids] with nothing left to remove, and says how many still wait for the scheduled tasks.</summary>
    public int Settle(TrackRules rules, IReadOnlyCollection<Guid> ids)
    {
        var waiting = Chosen(Tasks, ids).Where(t => Versions(t).Any(v => Unfinished(Look(rules, v)))).Select(t => t.Id).ToHashSet();
        foreach (var id in ids.Where(id => !waiting.Contains(id)))
        {
            _db.DeletePair(WaitingKind, id.ToString("N"));
        }

        return waiting.Count;
    }

    /// <summary>Whether Jellyfin has read [plan]'s file again since its tracks were removed: what is read from it before then would be kept as the old file's.</summary>
    public bool TakenIn(FilePlan plan)
    {
        if (_library.GetItemById(plan.ItemId) is not Video video || !File.Exists(video.Path))
        {
            return true;
        }

        return (video.DateModified.ToUniversalTime() - File.GetLastWriteTimeUtc(video.Path)).Duration() < TimeSpan.FromSeconds(2)
            && _sources.GetMediaStreams(video.Id).Count(s => !s.IsExternal && s.Type is MediaStreamType.Audio or MediaStreamType.Subtitle) <= plan.Tracks.Count - plan.Removed;
    }

    /// <summary>Whether a later look may find something to remove from a file that has none removed now.</summary>
    public static bool Unfinished(FilePlan plan) =>
        Unread(plan) || (plan.State != "nothing" && plan.Note?.Code is not ("unwanted_not_a_plain_file" or "unwanted_only_mkv"));

    private static bool Unread(FilePlan plan) => plan.Tracks.Any(t => t.Why == "plain_unread");

    /// <summary>The new titles not finished with; those that have left the libraries chosen are forgotten.</summary>
    private List<Video> Waiting(TrackTasks tasks)
    {
        var ids = _db.Pairs(WaitingKind).Keys.Select(k => Guid.ParseExact(k, "N")).ToList();
        var titles = Chosen(tasks, ids);
        foreach (var id in ids.Except(titles.Select(t => t.Id)))
        {
            _db.DeletePair(WaitingKind, id.ToString("N"));
        }

        return titles;
    }

    private List<Video> Chosen(TrackTasks tasks, IEnumerable<Guid> ids) =>
        ids.Select(id => _library.GetItemById(id)).OfType<Video>().Where(v => _library.GetCollectionFolders(v).Any(f => tasks.Libraries.Contains(f.Id))).ToList();

    private DryRun Update(Func<DryRun, DryRun> change)
    {
        lock (_lock)
        {
            return _run = change(_run!);
        }
    }

    /// <summary>The films and episodes under [parentId], the latest added first; only the [newest] when given.</summary>
    private List<Video> Titles(User? user, Guid parentId, int? newest)
    {
        var asked = user == null ? new InternalItemsQuery() : new InternalItemsQuery(user);
        asked.IncludeItemTypes = Kinds;
        asked.Recursive = true;
        asked.IsVirtualItem = false;
        asked.ParentId = parentId;
        asked.OrderBy = [(ItemSortBy.DateCreated, SortOrder.Descending)];
        asked.Limit = newest is { } n ? Math.Max(1, n) : null;
        asked.DtoOptions = new DtoOptions(false) { EnableImages = false };
        return _library.GetItemList(asked).OfType<Video>().ToList();
    }

    /// <summary>A title's own file and its other versions.</summary>
    private List<Video> Versions(Video video) =>
        _library.GetLocalAlternateVersionIds(video).Where(id => id != video.Id).Select(id => _library.GetItemById(id)).OfType<Video>().Prepend(video).DistinctBy(v => v.Path).ToList();

    /// <summary>
    /// What [rules] say of [video]'s file, all of it read from the file itself this moment, never from
    /// a list kept earlier: what a removal goes by.
    /// </summary>
    public FilePlan LookAfresh(TrackRules rules, Video video)
    {
        if (Always.Count == 0)
        {
            throw NoServerLanguage();
        }

        return Look(rules, video, afresh: true);
    }

    /// <summary>[itemId]'s tracks are gone: the dry run no longer lists them.</summary>
    public void Removed(FilePlan plan)
    {
        lock (_lock)
        {
            if (_run is not { Running: false } run || run.Files.FirstOrDefault(f => f.ItemId == plan.ItemId && f.State == "change") is not { } listed)
            {
                return;
            }

            _run = run with { Counts = run.Counts.Without(listed), Files = run.Files.Where(f => f != listed).ToList() };
            _db.PutPair(Kind, "run", JsonSerializer.Serialize(_run, Json));
        }
    }

    private static UnwantedException NoServerLanguage() => new(Said.It("unwanted_no_server_language", "The server's preferred metadata language is not set. Set it in Jellyfin's Dashboard first."));

    /// <summary>As <see cref="Look"/>, asking the metadata providers (once a title: [asked]) when only its original language is missing.</summary>
    private async Task<FilePlan> LookAskingAsync(TrackRules rules, Video video, HashSet<Guid> asked, CancellationToken stop)
    {
        var plan = Look(rules, video);
        return plan.Note?.Code == TrackPlanner.OriginalUnknown && asked.Add(OriginalLanguages.Title(video).Id) && await _originals.AskAsync(video, stop).ConfigureAwait(false)
            ? Look(rules, video)
            : plan;
    }

    private FilePlan Look(TrackRules rules, Video video, bool afresh = false)
    {
        var episode = video as Episode;
        FilePlan Say(string state, Said? note, long bytes = 0, IReadOnlyList<TrackVerdict>? tracks = null, long written = 0) =>
            new(video.Id, episode?.SeriesName ?? video.Name ?? string.Empty, episode == null ? video.ProductionYear : null, episode?.ParentIndexNumber, episode?.IndexNumber, state, note, bytes, tracks ?? [], written);
        try
        {
            var path = video.Path;
            if (video.VideoType != VideoType.VideoFile || video.IsShortcut || string.IsNullOrEmpty(path) || path.EndsWith(".iso", StringComparison.OrdinalIgnoreCase))
            {
                return Say("unsure", Said.It("unwanted_not_a_plain_file", "Disc copies and links to other places are left alone."));
            }

            var file = new FileInfo(path);
            if (!file.Exists)
            {
                return Say("failed", Said.It("unwanted_file_missing", "The file could not be found on the server."));
            }

            var (length, written) = (file.Length, file.LastWriteTimeUtc.Ticks);
            var plan = TrackPlanner.Plan(rules, Always.Count == 0 ? [] : [.. Always, video.GetPreferredMetadataLanguage()], _originals.Of(video), WithContents(video, Tracks(video, path, afresh)));
            if (plan.Unsure == null && plan.Tracks.Any(t => t.Remove) && (!TrackLists.Reads(path) || file.LinkTarget != null))
            {
                return Say("unsure", Said.It("unwanted_only_mkv", "Tracks can only be removed from MKV files."), length, plan.Tracks.Select(v => v.Remove ? v with { Remove = false, Why = "unsure" } : v).ToList(), written);
            }

            var state = plan.Unsure != null ? "unsure"
                : !plan.Tracks.Any(t => t.Remove) ? "nothing"
                : HardLinks.Count(path) > 1 ? "linked"
                : "change";
            return Say(state, plan.Unsure, length, plan.Tracks, written);
        }
        catch (MkvTagException e)
        {
            return Say("failed", e.Said);
        }
        catch (Exception e) when (e is not OutOfMemoryException)
        {
            // Whatever one file does, it is listed with why, and the rest are still looked at.
            _log.LogWarning(e, "Unwanted tracks: could not read {Path}", video.Path);
            return Say("failed", Said.It("unwanted_file_unreadable", "The file could not be read: " + e.Message, e.Message));
        }
    }

    /// <summary>[tracks] with what was read inside the subtitles, when that is of the file as it is now (told without waking a disk).</summary>
    private IReadOnlyList<FileTrack> WithContents(Video video, IReadOnlyList<FileTrack> tracks) =>
        TrackPlanner.WithContents(tracks, _facts.Get(video.Id) is { } read && _fixer.FactsCurrent(video.Id, read) ? read : null);

    private IReadOnlyList<FileTrack> Tracks(Video video, string path, bool afresh)
    {
        var streams = _sources.GetMediaStreams(video.Id).Where(s => !s.IsExternal).ToList();
        long? Size(MediaStream? s) => s?.BitRate is > 0 and var rate && video.RunTimeTicks is > 0 and var ticks ? (long)(rate / 8.0 * ticks / TimeSpan.TicksPerSecond) : null;
        if (!TrackLists.Reads(path))
        {
            return streams.Where(s => s.Type is MediaStreamType.Audio or MediaStreamType.Subtitle)
                .Select(s => new FileTrack(s.Index, s.Type == MediaStreamType.Audio, s.Language, s.Title, s.Codec, s.IsForced, s.IsHearingImpaired, Bytes: Size(s)))
                .ToList();
        }

        // The server's reading only adds sizes, and only from a track that is plainly the same one.
        var listed = afresh ? MkvTags.Read(path) : _lists.Of(video.Id, path);
        var implied = EnglishLeftOut(listed);
        return listed.Where(t => t.Type is 2 or 17).Select(t =>
        {
            var stream = streams.FirstOrDefault(s => s.Index == t.Ordinal);
            // Matroska: a track with no language written is English.
            var track = t with { Language = t.Language ?? "eng" };
            var same = stream != null && TrackFixer.SameTrack(stream, track);
            return new FileTrack(t.Ordinal, t.Type == 2, track.Language, t.Name, (same ? stream!.Codec : null) ?? t.Codec, t.Forced, t.HearingImpaired, t.Commentary, t.Described, t.Original, same ? Size(stream) : null, Assumed: t.Language == null, Implied: t.Language == null && implied);
        }).ToList();
    }

    /// <summary>
    /// Whether an MKV's unwritten languages are English on purpose: it writes a language for some of its
    /// [tracks] (even "und", not known) and never writes English, the one the format lets a maker leave out.
    /// </summary>
    public static bool EnglishLeftOut(IReadOnlyList<MkvTrack> tracks) =>
        tracks.Any(t => !string.IsNullOrWhiteSpace(t.Language)) && !tracks.Any(t => TrackPlanner.Language(t.Language) == "eng");
}
