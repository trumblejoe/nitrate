using System.Text.Json;
using System.Text.RegularExpressions;
using MediaBrowser.Controller.Library;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Raven.Companion.Storage;

namespace Raven.Companion.Titles;

/// <summary>Something that keeps things by a title's id.</summary>
public interface IFollowsTitles
{
    /// <summary>The title goes by <paramref name="to"/> now: everything kept under <paramref name="from"/> goes with it (joined with what's there already). Asked again, it does nothing.</summary>
    void MoveTitle(Guid from, Guid to);
}

/// <summary>
/// Keeps what Raven holds about a title when its file is replaced under another name: groups' titles and
/// marks, playlists' records, diaries, places on channels, chats, viewing statistics, saved moments. Remembers what each title it holds
/// something about is (<see cref="TitleIdentity"/>) while it's in the library; once its id is gone from there
/// and the same title is there under another, everything moves over. One that isn't back stays as it is, for later.
/// </summary>
public partial class TitleFollower
{
    /// <summary>The database kind of what each title is.</summary>
    public const string Kind = "title-identity";

    /// <summary>The database kind of where titles went: old id, new id. A device away meanwhile may still send the old one.</summary>
    private const string MovedKind = "title-moved";

    /// <summary>Where titles are mentioned.</summary>
    private static readonly string[] Mentioned = ["group", "group-watched", "group-resume", "group-nights", "group-invite", "plrecord", "diary", "chplace", "thread", "note"];

    private readonly CompanionDb _db;
    private readonly ITitleLibrary _library;
    private readonly IReadOnlyList<IFollowsTitles> _followers;
    private readonly Func<IEnumerable<Guid>> _more;
    private readonly ILogger _log;
    private readonly HashSet<Guid> _seen = new();

    /// <summary>Ids that are no title's and never were: people's, groups' and messages', most of them, not asked about again.</summary>
    private readonly HashSet<Guid> _others = new();

    /// <summary>Initializes a new instance of the <see cref="TitleFollower"/> class ([more]: titles mentioned outside the database).</summary>
    public TitleFollower(CompanionDb db, ITitleLibrary library, IReadOnlyList<IFollowsTitles> followers, Func<IEnumerable<Guid>> more, ILogger log)
    {
        _db = db;
        _library = library;
        _followers = followers;
        _more = more;
        _log = log;
    }

    /// <summary>
    /// Notes what the titles mentioned are, and moves what's kept of those that went by another id since;
    /// how many moved. Only the newly mentioned with [onlyNew], where the library hasn't changed.
    /// </summary>
    public int Look(bool onlyNew = false, CancellationToken cancellationToken = default)
    {
        var known = _db.Pairs(Kind);
        var went = _db.Pairs(MovedKind);
        var moved = 0;
        foreach (var id in Ids())
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (_others.Contains(id) || (!_seen.Add(id) && onlyNew))
            {
                continue;
            }

            var key = id.ToString("N");
            if (_library.Of(id) is { } now)
            {
                var json = JsonSerializer.Serialize(now);
                if (!known.TryGetValue(key, out var before) || before != json)
                {
                    _db.PutPair(Kind, key, json);
                }

                // Back under its first name.
                if (went.ContainsKey(key))
                {
                    _db.DeletePair(MovedKind, key);
                }
            }
            else if (went.TryGetValue(key, out var where) && Guid.ParseExact(where, "N") is var gone && _library.Has(gone) && !_library.Has(id))
            {
                Move(id, gone);
                _seen.Remove(id);
            }
            else if (!known.TryGetValue(key, out var json))
            {
                _others.Add(id);
            }
            else if (!_library.Has(id) && Read(json) is { } was && Replacement(id, was) is { } to)
            {
                Move(id, to);
                _seen.Remove(id);
                foreach (var earlier in went.Where(w => w.Value == key).Select(w => w.Key).Append(key))
                {
                    _db.PutPair(MovedKind, earlier, to.ToString("N"));
                }

                // Last, so a stop part-way is carried on with at the next look.
                _db.PutPair(Kind, to.ToString("N"), JsonSerializer.Serialize(_library.Of(to) ?? was));
                _db.DeletePair(Kind, key);
                _log.LogInformation("Raven Companion: a title's file was replaced; what is kept of it moved from {From} to {To}", id, to);
                moved++;
            }
        }

        return moved;
    }

    /// <summary>The ids in a text.</summary>
    internal static IEnumerable<Guid> Ids(string text) => AnId().Matches(text).Select(m => Guid.Parse(m.ValueSpan));

    private void Move(Guid from, Guid to)
    {
        foreach (var f in _followers)
        {
            f.MoveTitle(from, to);
        }
    }

    private static TitleIdentity? Read(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<TitleIdentity>(json);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private Guid? Replacement(Guid id, TitleIdentity was) =>
        _library.Like(was).Where(t => t.Id != id && was.Is(t.Identity)).Select(t => (Guid?)t.Id).FirstOrDefault();

    private HashSet<Guid> Ids()
    {
        var ids = _more().ToHashSet();
        foreach (var kind in Mentioned)
        {
            foreach (var (key, json) in _db.Records(kind, null))
            {
                ids.UnionWith(Ids(key + " " + json));
            }
        }

        ids.Remove(Guid.Empty);
        return ids;
    }

    [GeneratedRegex("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}|(?<![0-9a-f])[0-9a-f]{32}(?![0-9a-f])")]
    private static partial Regex AnId();
}

/// <summary>
/// When <see cref="TitleFollower"/> looks: a minute after the library went quiet (a scan takes a file's old
/// and new names one after the other), soon after the start, and every ten minutes for newly mentioned titles.
/// </summary>
public class TitleFollowing : BackgroundService
{
    private static readonly TimeSpan Quiet = TimeSpan.FromMinutes(1);
    private static readonly TimeSpan AtMost = TimeSpan.FromMinutes(15);
    private readonly TitleFollower _follower;
    private readonly ILibraryManager _library;
    private readonly TimeProvider _time;
    private readonly ILogger<TitleFollowing> _log;
    private readonly object _lock = new();
    private DateTimeOffset? _first;
    private DateTimeOffset _last;

    /// <summary>Initializes a new instance of the <see cref="TitleFollowing"/> class.</summary>
    public TitleFollowing(TitleFollower follower, ILibraryManager library, TimeProvider time, ILogger<TitleFollowing> log)
    {
        _follower = follower;
        _library = library;
        _time = time;
        _log = log;
    }

    /// <inheritdoc />
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        _library.ItemAdded += Changed;
        _library.ItemUpdated += Changed;
        _library.ItemRemoved += Changed;
        try
        {
            await Task.Delay(TimeSpan.FromMinutes(2), _time, stoppingToken).ConfigureAwait(false);
            // Files may have been replaced while the Companion wasn't running.
            Look(false, stoppingToken);
            var looked = _time.GetUtcNow();
            while (true)
            {
                await Task.Delay(TimeSpan.FromSeconds(30), _time, stoppingToken).ConfigureAwait(false);
                var now = _time.GetUtcNow();
                var changed = Due(now);
                if (changed || now - looked >= TimeSpan.FromMinutes(10))
                {
                    Look(!changed, stoppingToken);
                    looked = _time.GetUtcNow();
                }
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping (or swapped out): the next logic carries on.
        }
        finally
        {
            _library.ItemAdded -= Changed;
            _library.ItemUpdated -= Changed;
            _library.ItemRemoved -= Changed;
        }
    }

    private void Look(bool onlyNew, CancellationToken cancellationToken)
    {
        try
        {
            _follower.Look(onlyNew, cancellationToken);
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogWarning(e, "Raven Companion: couldn't look for replaced files");
        }
    }

    private bool Due(DateTimeOffset now)
    {
        lock (_lock)
        {
            if (_first is not { } first || (now - _last < Quiet && now - first < AtMost))
            {
                return false;
            }

            _first = null;
            return true;
        }
    }

    private void Changed(object? sender, ItemChangeEventArgs e)
    {
        lock (_lock)
        {
            _last = _time.GetUtcNow();
            _first ??= _last;
        }
    }
}
