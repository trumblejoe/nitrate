using System.Text.Json;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Collections;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.SmartCollections;

/// <summary>
/// Which Jellyfin collection each rule keeps, in the plugin's database (the collections
/// themselves are Jellyfin's, the rules are the plugin's settings). The older
/// smart-collections.json is moved in once.
/// </summary>
public class SmartCollectionStore
{
    private const string Kind = "smart-collections";
    private const string RatingKind = "smart-collection-ratings";
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly object _lock = new();
    private readonly Dictionary<string, Guid> _collections;
    private readonly Dictionary<string, string> _ratings;

    /// <summary>Initializes a new instance of the <see cref="SmartCollectionStore"/> class ([db] null: in memory; [legacyJson]: the older file, moved in once).</summary>
    public SmartCollectionStore(Nitrate.Companion.Storage.CompanionDb? db, string? legacyJson = null)
    {
        _db = db;
        if (db != null && legacyJson != null && File.Exists(legacyJson))
        {
            try
            {
                foreach (var (rule, id) in JsonSerializer.Deserialize<Dictionary<string, Guid>>(File.ReadAllText(legacyJson)) ?? new())
                {
                    if (db.Pair(Kind, rule) == null)
                    {
                        db.PutPair(Kind, rule, id.ToString("N"));
                    }
                }
            }
            catch (JsonException)
            {
                // Unreadable: the collections are found again by name.
            }

            File.Delete(legacyJson);
        }

        _collections = (db?.Pairs(Kind) ?? new())
            .Where(kv => Guid.TryParse(kv.Value, out _))
            .ToDictionary(kv => kv.Key, kv => Guid.Parse(kv.Value));
        _ratings = db?.Pairs(RatingKind) ?? new();
    }

    /// <summary>The collection kept for [ruleId], if any.</summary>
    public Guid? Get(string ruleId)
    {
        lock (_lock)
        {
            return _collections.TryGetValue(ruleId, out var id) ? id : null;
        }
    }

    /// <summary>Remembers [collectionId] for [ruleId].</summary>
    public void Set(string ruleId, Guid collectionId)
    {
        lock (_lock)
        {
            _collections[ruleId] = collectionId;
            _db?.PutPair(Kind, ruleId, collectionId.ToString("N"));
        }
    }

    /// <summary>The parental rating last written to [ruleId]'s collection.</summary>
    public string? Rating(string ruleId)
    {
        lock (_lock)
        {
            return _ratings.GetValueOrDefault(ruleId);
        }
    }

    /// <summary>Remembers [rating] as written to [ruleId]'s collection.</summary>
    public void SetRating(string ruleId, string? rating)
    {
        lock (_lock)
        {
            if (rating is null || _ratings.GetValueOrDefault(ruleId) == rating)
            {
                return;
            }

            _ratings[ruleId] = rating;
            _db?.PutPair(RatingKind, ruleId, rating);
        }
    }

    /// <summary>Forgets [ruleId] (the rule was removed).</summary>
    public void Remove(string ruleId)
    {
        lock (_lock)
        {
            if (_collections.Remove(ruleId))
            {
                _db?.DeletePair(Kind, ruleId);
            }

            if (_ratings.Remove(ruleId))
            {
                _db?.DeletePair(RatingKind, ruleId);
            }
        }
    }

    /// <summary>Every rule id with a collection.</summary>
    public IReadOnlyList<string> Rules()
    {
        lock (_lock)
        {
            return _collections.Keys.ToList();
        }
    }
}

/// <summary>
/// "Update smart collections" (nightly, and ten minutes after the library stops changing): keeps a
/// real Jellyfin collection for each franchise (<see cref="Nitrate.Companion.Franchises.FranchiseKeeper"/>) and per rule (the plugin's settings), adding titles that now match and
/// removing ones that no longer do. A collection deleted by hand is made again; a rule removed
/// leaves its collection as it is (an ordinary collection from then on). The channels made from
/// the library follow (<see cref="Nitrate.Companion.Channels.ChannelKeeper"/>).
/// </summary>
public class SmartCollectionJob : IScheduledTask
{
    private static readonly SemaphoreSlim Running = new(1, 1);
    private readonly SmartCollectionStore _store;
    private readonly ILibraryManager _library;
    private readonly ICollectionManager _collections;
    private readonly IMediaSourceManager _sources;
    private readonly Nitrate.Companion.Franchises.FranchiseKeeper _franchises;
    private readonly Nitrate.Companion.Franchises.ICollectionShelf _shelf;
    private readonly Nitrate.Companion.Channels.ChannelKeeper _channels;
    private readonly Nitrate.Companion.WatchOrders.WatchOrderKeeper _orders;
    private readonly ILogger<SmartCollectionJob> _log;

    /// <summary>Initializes a new instance of the <see cref="SmartCollectionJob"/> class.</summary>
    public SmartCollectionJob(SmartCollectionStore store, ILibraryManager library, ICollectionManager collections, IMediaSourceManager sources, Nitrate.Companion.Franchises.FranchiseKeeper franchises, Nitrate.Companion.Franchises.ICollectionShelf shelf, Nitrate.Companion.Channels.ChannelKeeper channels, Nitrate.Companion.WatchOrders.WatchOrderKeeper orders, ILogger<SmartCollectionJob> log)
    {
        _channels = channels;
        _orders = orders;
        _store = store;
        _library = library;
        _collections = collections;
        _sources = sources;
        _shelf = shelf;
        _franchises = franchises;
        _log = log;
    }

    /// <inheritdoc />
    public string Name => "Update smart collections";

    /// <inheritdoc />
    public string Key => TaskKey;

    /// <summary>The task's key, the same in the shell's task (which the server runs).</summary>
    public const string TaskKey = "NitrateUpdateSmartCollections";

    /// <inheritdoc />
    public string Description => "Keeps the Nitrate Companion's collections up to date: one for each franchise, when that's on, and those made from rules. Then the playlists in watch orders, and the channels made from them.";

    /// <inheritdoc />
    public string Category => "Nitrate Companion";

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => new[]
    {
        new TaskTriggerInfo { Type = TaskTriggerInfoType.DailyTrigger, TimeOfDayTicks = TimeSpan.FromHours(5).Ticks },
    };

    /// <inheritdoc />
    public async Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        await Running.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            await UpdateRulesAsync(progress, cancellationToken).ConfigureAwait(false);
            if (_franchises.Due)
            {
                await _franchises.RunAsync(progress, cancellationToken).ConfigureAwait(false);
            }

            if (_orders.Due)
            {
                try
                {
                    await _orders.RunAsync(cancellationToken).ConfigureAwait(false);
                }
                catch (Exception e) when (e is not OperationCanceledException)
                {
                    _log.LogWarning(e, "The watch orders couldn't be updated.");
                }
            }

            // From the collections and playlists as they now are.
            _channels.Run(cancellationToken);

            progress.Report(100);
        }
        finally
        {
            Running.Release();
        }
    }

    private async Task UpdateRulesAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        var rules = (Plugin.Instance?.Configuration.SmartCollections ?? Array.Empty<SmartRule>()).Where(r => r.Enabled && !string.IsNullOrWhiteSpace(r.Name)).ToList();
        foreach (var gone in _store.Rules().Where(id => rules.All(r => r.Id != id)))
        {
            _store.Remove(gone);
        }

        if (rules.Count == 0)
        {
            return;
        }

        var streams = rules.Any(r => r.NeedsStreams);
        var items = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
            IsVirtualItem = false,
        });
        var facts = items.Select(i => Facts(i, streams)).ToList();
        var now = DateTimeOffset.UtcNow;
        var done = 0;
        foreach (var rule in rules)
        {
            cancellationToken.ThrowIfCancellationRequested();
            progress.Report(100.0 * done++ / rules.Count);
            try
            {
                await UpdateAsync(rule, rule.Select(facts, now)).ConfigureAwait(false);
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning("Smart collection {Name}: {Message}", rule.Name, e.Message);
            }
        }
    }

    private async Task UpdateAsync(SmartRule rule, IReadOnlyList<Guid> wanted)
    {
        var existing = _store.Get(rule.Id) is { } id ? _library.GetItemById(id) as Folder : null;
        if (existing is null)
        {
            if (wanted.Count == 0)
            {
                return;
            }

            var made = await _collections.CreateCollectionAsync(new CollectionCreationOptions
            {
                Name = rule.Name,
                ItemIdList = wanted.Select(g => g.ToString("N", System.Globalization.CultureInfo.InvariantCulture)).ToArray(),
            }).ConfigureAwait(false);
            _store.Set(rule.Id, made.Id);
            _store.SetRating(rule.Id, await Nitrate.Companion.Franchises.CollectionRating.KeepAsync(_shelf, made.Id, null, false, null, Array.Empty<Guid>(), wanted).ConfigureAwait(false));
            return;
        }

        var current = existing.GetLinkedChildren().Select(c => c.Id).ToHashSet();
        var add = wanted.Where(w => !current.Contains(w)).ToList();
        var remove = current.Where(c => !wanted.Contains(c)).ToList();
        var rating = existing.OfficialRating;
        var locked = existing.LockedFields.Contains(MetadataField.OfficialRating);
        if (add.Count > 0)
        {
            await _collections.AddToCollectionAsync(existing.Id, add).ConfigureAwait(false);
        }

        if (remove.Count > 0)
        {
            await _collections.RemoveFromCollectionAsync(existing.Id, remove).ConfigureAwait(false);
        }

        _store.SetRating(rule.Id, await Nitrate.Companion.Franchises.CollectionRating.KeepAsync(_shelf, existing.Id, rating, locked, _store.Rating(rule.Id), current, wanted, addedTo: remove.Count > 0).ConfigureAwait(false));
        if (existing.Name != rule.Name)
        {
            existing.Name = rule.Name;
            await existing.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, CancellationToken.None).ConfigureAwait(false);
        }
    }

    private ItemFacts Facts(BaseItem item, bool streams)
    {
        var library = _library.GetCollectionFolders(item).FirstOrDefault()?.Id;
        int width = 0, height = 0;
        var hdr = false;
        if (streams)
        {
            // A show: its newest episode's file stands for it.
            var source = item is MediaBrowser.Controller.Entities.TV.Series
                ? _library.GetItemList(new InternalItemsQuery { AncestorIds = new[] { item.Id }, IncludeItemTypes = new[] { BaseItemKind.Episode }, Recursive = true, Limit = 1, OrderBy = new[] { (ItemSortBy.DateCreated, Jellyfin.Database.Implementations.Enums.SortOrder.Descending) } }).FirstOrDefault()
                : item;
            var video = source is null ? null : _sources.GetMediaStreams(source.Id).FirstOrDefault(s => s.Type == MediaStreamType.Video);
            width = video?.Width ?? 0;
            height = video?.Height ?? 0;
            hdr = video is not null && video.VideoRangeType is not (VideoRangeType.Unknown or VideoRangeType.SDR);
        }

        return new ItemFacts(
            item.Id,
            item is MediaBrowser.Controller.Entities.TV.Series ? "Series" : "Movie",
            library,
            item.Genres,
            item.Tags,
            item.Studios,
            item.OfficialRating,
            item.ProductionYear,
            item.CommunityRating,
            item.RunTimeTicks is { } t ? (int)(t / TimeSpan.TicksPerMinute) : null,
            new DateTimeOffset(item.DateCreated, TimeSpan.Zero),
            width,
            height,
            hdr);
    }
}

/// <summary>Runs the update ten minutes after the library stops changing (titles added or removed).</summary>
public sealed class SmartCollectionWatcher : IHostedService, IDisposable
{
    private static readonly TimeSpan Quiet = TimeSpan.FromMinutes(10);
    private readonly ILibraryManager _library;
    private readonly ITaskManager _tasks;
    private readonly Nitrate.Companion.Franchises.FranchiseStore _franchises;
    private readonly Nitrate.Companion.Channels.ChannelKeeper _channels;
    private readonly Nitrate.Companion.WatchOrders.WatchOrderKeeper _orders;
    private Timer? _timer;

    /// <summary>Initializes a new instance of the <see cref="SmartCollectionWatcher"/> class.</summary>
    public SmartCollectionWatcher(ILibraryManager library, ITaskManager tasks, Nitrate.Companion.Franchises.FranchiseStore franchises, Nitrate.Companion.Channels.ChannelKeeper channels, Nitrate.Companion.WatchOrders.WatchOrderKeeper orders)
    {
        _channels = channels;
        _orders = orders;
        _franchises = franchises;
        _library = library;
        _tasks = tasks;
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded += Changed;
        _library.ItemRemoved += Changed;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded -= Changed;
        _library.ItemRemoved -= Changed;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public void Dispose() => _timer?.Dispose();

    /// <summary>
    /// Runs the "Update smart collections" task now (unless it's running), found by its key: the
    /// server knows it as the shell's task, so asking by the logic's own type found nothing and
    /// the run after library changes never happened.
    /// </summary>
    public static void RunNow(ITaskManager tasks)
    {
        var worker = tasks.ScheduledTasks.FirstOrDefault(t => t.ScheduledTask.Key == SmartCollectionJob.TaskKey);
        if (worker is not null && worker.State == MediaBrowser.Model.Tasks.TaskState.Idle)
        {
            tasks.Execute(worker, new MediaBrowser.Model.Tasks.TaskOptions());
        }
    }

    private void Changed(object? sender, ItemChangeEventArgs e)
    {
        if (e.Item is not (MediaBrowser.Controller.Entities.Movies.Movie or MediaBrowser.Controller.Entities.TV.Series or MediaBrowser.Controller.Entities.TV.Episode))
        {
            return;
        }

        if ((Plugin.Instance?.Configuration.SmartCollections?.Length ?? 0) == 0 && !_franchises.Settings.On && !_channels.On && !_orders.Working)
        {
            return;
        }

        // Each change pushes the run back: it happens once things are quiet.
        _timer ??= new Timer(_ => RunNow(_tasks));
        _timer.Change(Quiet, Timeout.InfiniteTimeSpan);
    }
}
