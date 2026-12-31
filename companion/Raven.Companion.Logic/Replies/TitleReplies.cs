using System.Globalization;
using System.Text.Json;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Raven.Companion.Storage;

namespace Raven.Companion.Replies;

/// <summary>A title's own quick replies for its chat: its leads' names, its emojis and the kinds of title it is (<see cref="ReplyRules"/>).</summary>
public sealed record TitleRepliesView(IReadOnlyList<string> Names, IReadOnlyList<string> Emojis, IReadOnlyList<string> Kinds);

/// <summary>
/// Every title's own quick replies, worked out from what Jellyfin's database says of it (no file is
/// opened) when it's added or changed, and kept: playback only reads them. Films and shows have
/// names, kinds and emojis; an episode only its emojis, joined with its show's when asked for.
/// </summary>
public sealed class TitleReplies
{
    /// <summary>The database kind, a row per title.</summary>
    public const string Kind = "title-replies";

    /// <summary>Where the last look over the library is noted: "rules version|when it began".</summary>
    private const string Looked = "looked";

    private const int AtATime = 200;

    private static readonly BaseItemKind[] Kinds = [BaseItemKind.Movie, BaseItemKind.Series, BaseItemKind.Episode];

    private readonly CompanionDb _db;
    private readonly ILibraryManager _library;
    private readonly TimeProvider _time;
    private readonly Lock _lock = new();
    private HashSet<Guid> _due = [];

    /// <summary>Initializes a new instance of the <see cref="TitleReplies"/> class.</summary>
    public TitleReplies(CompanionDb db, ILibraryManager library, TimeProvider time)
    {
        _db = db;
        _library = library;
        _time = time;
    }

    /// <summary>What's kept for a title; null when there's nothing yet (it's made soon after, never while someone waits for it).</summary>
    public TitleRepliesView? Of(BaseItem item)
    {
        var own = Kept(item.Id);
        if (own is null)
        {
            Due(item);
        }

        if (item is not Episode episode)
        {
            return own;
        }

        var show = episode.SeriesId == Guid.Empty ? null : Kept(episode.SeriesId);
        return own is null ? show : show is null ? own : show with { Emojis = own.Emojis.Concat(show.Emojis).Distinct().Take(ReplyRules.MaxEmojis).ToList() };
    }

    /// <summary>Has a title worked out at the next <see cref="MakeDue"/>.</summary>
    public void Due(BaseItem item)
    {
        if (item is Movie or Series or Episode)
        {
            lock (_lock)
            {
                _due.Add(item.Id);
            }
        }
    }

    /// <summary>Works out the titles waiting for it; how many.</summary>
    public int MakeDue(CancellationToken cancellationToken)
    {
        HashSet<Guid> due;
        lock (_lock)
        {
            (due, _due) = (_due, []);
        }

        return Make(due, cancellationToken);
    }

    /// <summary>
    /// Looks over the library: every title the first time and after the rules changed, else those saved
    /// since the last look (the Companion may not have been running). How many were worked out.
    /// </summary>
    public int Look(CancellationToken cancellationToken)
    {
        var began = _time.GetUtcNow().UtcDateTime;
        var query = new InternalItemsQuery { IncludeItemTypes = Kinds, Recursive = true, IsVirtualItem = false };
        if (_db.Pair(Kind, Looked)?.Split('|') is [var version, var when]
            && version == ReplyRules.Version.ToString(CultureInfo.InvariantCulture)
            && DateTime.TryParse(when, CultureInfo.InvariantCulture, DateTimeStyles.RoundtripKind, out var last))
        {
            query.MinDateLastSaved = last;
        }

        var made = Make(_library.GetItemIds(query), cancellationToken);
        // Last, so a stop part-way has it all looked at again.
        _db.PutPair(Kind, Looked, string.Create(CultureInfo.InvariantCulture, $"{ReplyRules.Version}|{began:O}"));
        return made;
    }

    /// <summary>Forgets a title that's gone.</summary>
    public void Forget(Guid id) => _db.DeleteRecord(Kind, string.Empty, Key(id));

    private static string Key(Guid id) => id.ToString("N");

    private int Make(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken)
    {
        var made = 0;
        foreach (var some in ids.Chunk(AtATime))
        {
            cancellationToken.ThrowIfCancellationRequested();
            var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
            var rows = some.Select(id => _library.GetItemById(id)).OfType<BaseItem>().Where(i => i is Movie or Series or Episode)
                .Select(i => (Kind, string.Empty, Key(i.Id), JsonSerializer.Serialize(Make(i)), now)).ToList();
            _db.WriteRecords(rows, []);
            made += rows.Count;
        }

        return made;
    }

    private TitleRepliesView Make(BaseItem item)
    {
        var words = new TitleWords(item.Overview, item.Tags ?? [], item.Genres ?? []);
        return item is Episode
            ? new TitleRepliesView([], ReplyRules.Emojis(words, episode: true), [])
            : new TitleRepliesView(
                ReplyRules.Names((_library.GetPeople(item) ?? []).Select(p => new Credited(p.Name, p.Type.ToString(), p.Role))),
                ReplyRules.Emojis(words, episode: false),
                ReplyRules.Kinds(words));
    }

    private TitleRepliesView? Kept(Guid id)
    {
        try
        {
            return _db.Record(Kind, string.Empty, Key(id)) is { } json ? JsonSerializer.Deserialize<TitleRepliesView>(json) : null;
        }
        catch (JsonException)
        {
            return null;
        }
    }
}

/// <summary>When <see cref="TitleReplies"/> works: over the library soon after the start, then what's added or changed once the library has been quiet a minute.</summary>
public sealed class TitleRepliesKeeping(TitleReplies replies, ILibraryManager library, TimeProvider time, ILogger<TitleRepliesKeeping> log) : BackgroundService
{
    private static readonly TimeSpan Quiet = TimeSpan.FromMinutes(1);
    private long _changedAt;

    /// <inheritdoc />
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        library.ItemAdded += Changed;
        library.ItemUpdated += Changed;
        library.ItemRemoved += Removed;
        try
        {
            await Task.Delay(TimeSpan.FromMinutes(2), time, stoppingToken).ConfigureAwait(false);
            Work(replies.Look, stoppingToken);
            while (true)
            {
                await Task.Delay(TimeSpan.FromSeconds(30), time, stoppingToken).ConfigureAwait(false);
                if (time.GetElapsedTime(Interlocked.Read(ref _changedAt)) >= Quiet)
                {
                    Work(replies.MakeDue, stoppingToken);
                }
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping (or swapped out): the next logic looks at what changed since the last look.
        }
        finally
        {
            library.ItemAdded -= Changed;
            library.ItemUpdated -= Changed;
            library.ItemRemoved -= Removed;
        }
    }

    private void Work(Func<CancellationToken, int> work, CancellationToken cancellationToken)
    {
        try
        {
            if (work(cancellationToken) is > 0 and var made)
            {
                log.LogInformation("Raven Companion: quick replies worked out for {Count} titles", made);
            }
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            log.LogWarning(e, "Raven Companion: couldn't work out titles' quick replies");
        }
    }

    private void Changed(object? sender, ItemChangeEventArgs e)
    {
        Interlocked.Exchange(ref _changedAt, time.GetTimestamp());
        replies.Due(e.Item);
    }

    private void Removed(object? sender, ItemChangeEventArgs e)
    {
        if (e.Item is Movie or Series or Episode)
        {
            replies.Forget(e.Item.Id);
        }
    }
}
