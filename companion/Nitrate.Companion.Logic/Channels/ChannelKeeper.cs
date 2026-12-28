using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Franchises;

namespace Nitrate.Companion.Channels;

/// <summary>
/// The library's franchises as channels need them: the Companion's own franchise collections, or, when
/// those aren't kept, the film series each film's metadata names. Lists (a studio's films) are none.
/// </summary>
public class ChannelFranchises
{
    private static readonly TimeSpan Keep = TimeSpan.FromHours(6);
    private readonly FranchiseStore _store;
    private readonly ICollectionShelf _shelf;
    private readonly TimeProvider _time;
    private readonly object _lock = new();
    private IReadOnlyList<AutoFranchise> _all = Array.Empty<AutoFranchise>();
    private Dictionary<Guid, ChannelRun> _byFilm = new();
    private DateTimeOffset? _read;

    /// <summary>Initializes a new instance of the <see cref="ChannelFranchises"/> class.</summary>
    public ChannelFranchises(FranchiseStore store, ICollectionShelf shelf, TimeProvider time)
    {
        _store = store;
        _shelf = shelf;
        _time = time;
    }

    /// <summary>Every franchise with more than one film here.</summary>
    public IReadOnlyList<AutoFranchise> All(bool fresh = false)
    {
        lock (_lock)
        {
            Read(fresh);
            return _all;
        }
    }

    /// <summary>The franchise <paramref name="film"/> is in, if any.</summary>
    public ChannelRun? Of(Guid film)
    {
        lock (_lock)
        {
            Read(false);
            return _byFilm.GetValueOrDefault(film);
        }
    }

    private void Read(bool fresh)
    {
        var now = _time.GetUtcNow();
        if (!fresh && _read is { } at && now - at < Keep)
        {
            return;
        }

        var kept = _store.All().Values.Select(k => k.Plan).OfType<FranchisePlan>().Where(p => p.Kind != "list").ToList();
        var plans = kept.Count > 0 ? kept : FranchisePlanner.Plan(null, _shelf.Library(), new FranchiseSettings());
        var all = new List<AutoFranchise>();
        var byFilm = new Dictionary<Guid, ChannelRun>();
        foreach (var plan in plans)
        {
            // One copy of each film; its other copies are in the franchise too.
            var films = plan.Titles.Where(t => t.Type == "movie" && t.Items.Count > 0).ToList();
            if (films.Count < 2)
            {
                continue;
            }

            var order = films.Select(t => t.Items[0]).ToList();
            all.Add(new AutoFranchise(plan.Key, plan.Name, order));
            var run = new ChannelRun(order[0], plan.Name, ChannelRun.Franchise, order);
            foreach (var item in films.SelectMany(t => t.Items))
            {
                byFilm.TryAdd(item, run);
            }
        }

        _all = all;
        _byFilm = byFilm;
        _read = now;
    }
}

/// <summary>
/// Makes the automatic channels (<see cref="AutoChannels"/>) and brings every channel's schedule up to
/// what its lists hold now: with the smart collections' task (nightly, and after the library changes),
/// and soon after the server starts when they've not been made for a day.
/// </summary>
public sealed class ChannelKeeper : IHostedService, IDisposable
{
    private static readonly TimeSpan AfterStart = TimeSpan.FromMinutes(2);
    private static readonly TimeSpan Stale = TimeSpan.FromHours(26);

    /// <summary>A show's episodes read to know how long it runs: enough to tell there's plenty, without reading every one in the library.</summary>
    private const int EpisodesTimed = 60;
    private readonly ChannelHub _hub;
    private readonly AutoChannelStore _store;
    private readonly ChannelFranchises _franchises;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly TimeProvider _time;
    private readonly ILogger<ChannelKeeper> _log;
    private readonly object _running = new();
    private Timer? _timer;

    /// <summary>Initializes a new instance of the <see cref="ChannelKeeper"/> class.</summary>
    public ChannelKeeper(ChannelHub hub, AutoChannelStore store, ChannelFranchises franchises, ILibraryManager library, IUserManager users, TimeProvider time, ILogger<ChannelKeeper> log)
    {
        _hub = hub;
        _store = store;
        _franchises = franchises;
        _library = library;
        _users = users;
        _time = time;
        _log = log;
    }

    /// <summary>Gets a value indicating whether they're made at all.</summary>
    public bool On => _store.Settings.On;

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        if (On && (_store.Settings.Built is not { } at || _time.GetUtcNow() - at > Stale))
        {
            _timer = new Timer(_ => Run(CancellationToken.None), null, AfterStart, Timeout.InfiniteTimeSpan);
        }

        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _timer?.Change(Timeout.InfiniteTimeSpan, Timeout.InfiniteTimeSpan);
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public void Dispose() => _timer?.Dispose();

    /// <summary>Turns them on (making them at once) or off (removing them; those made by hand stay).</summary>
    public void Turn(bool on)
    {
        _store.Turn(on);
        Run(CancellationToken.None);
    }

    /// <summary>Makes them again from what's there now, and every channel's schedule with them. Never throws, but for a stop.</summary>
    public void Run(CancellationToken cancellationToken)
    {
        lock (_running)
        {
            try
            {
                var franchises = _franchises.All(fresh: true);
                _hub.KeepAutomatic(On ? AutoChannels.Plan(Read(franchises, cancellationToken), _hub.AutomaticKeys()) : Array.Empty<AutoPlan>());
                _hub.Refresh(cancellationToken);
                _store.Made(_time.GetUtcNow());
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning(e, "Channels could not be brought up to date");
            }
        }
    }

    private AutoLibrary Read(IReadOnlyList<AutoFranchise> franchises, CancellationToken cancellationToken)
    {
        var titles = new Dictionary<Guid, AutoTitle>();
        foreach (var t in _library.GetItemList(Titles(new InternalItemsQuery())))
        {
            cancellationToken.ThrowIfCancellationRequested();
            titles[t.Id] = Facts(t);
        }

        var listed = new HashSet<Guid>();
        var own = new List<(Playlist List, HashSet<Guid> Titles)>();
        foreach (var list in _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.BoxSet, BaseItemKind.Playlist }, Recursive = true, CollapseBoxSetItems = false }).OfType<Folder>())
        {
            cancellationToken.ThrowIfCancellationRequested();
            var ids = list.GetLinkedChildren().Select(TitleOf).OfType<Guid>().Where(titles.ContainsKey).ToHashSet();
            if (list is Playlist { OpenAccess: false } p)
            {
                own.Add((p, ids));
            }
            else
            {
                listed.UnionWith(ids);
            }
        }

        var people = new List<AutoPerson>();
        foreach (var user in _users.GetUsers().Where(u => !u.HasPermission(PermissionKind.IsDisabled)))
        {
            cancellationToken.ThrowIfCancellationRequested();
            // Their own playlists and those shared with them by name; never another person's.
            var mine = own.Where(l => l.List.OwnerUserId == user.Id || l.List.Shares.Any(s => s.UserId == user.Id)).SelectMany(l => l.Titles).ToHashSet();
            var visible = _library.GetItemIds(Titles(new InternalItemsQuery(user))).ToHashSet();
            var started = _library.GetItemList(new InternalItemsQuery(user) { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Episode }, Recursive = true, IsPlayed = true, IsVirtualItem = false })
                .Select(i => i is Episode e ? e.SeriesId : i.Id).ToHashSet();
            people.Add(new AutoPerson(user.Id, mine, visible, started));
        }

        return new AutoLibrary(titles, listed, franchises, people);
    }

    /// <summary>The film or show an entry of a list stands for (music and the rest: none).</summary>
    private static Guid? TitleOf(BaseItem entry) => entry switch
    {
        Movie or Series => entry.Id,
        Season s => s.SeriesId,
        Episode e => e.SeriesId,
        _ => null,
    };

    private static InternalItemsQuery Titles(InternalItemsQuery query)
    {
        query.IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series };
        query.Recursive = true;
        query.IsVirtualItem = false;
        query.CollapseBoxSetItems = false;
        return query;
    }

    private AutoTitle Facts(BaseItem t)
    {
        var ticks = t is Series
            ? _library.GetItemList(new InternalItemsQuery { AncestorIds = new[] { t.Id }, IncludeItemTypes = new[] { BaseItemKind.Episode }, Recursive = true, IsVirtualItem = false, Limit = EpisodesTimed }).Sum(e => e.RunTimeTicks ?? 0)
            : t.RunTimeTicks ?? 0;
        return new AutoTitle(t.Id, t is Series, t.Name, t.ProductionYear, t.Genres ?? Array.Empty<string>(), t.InheritedParentalRatingValue, ticks / TimeSpan.TicksPerMillisecond);
    }
}
