using System.Text.Json;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Franchises;

/// <summary>A collection the Companion keeps for a franchise, and what it did to it.</summary>
/// <param name="Collection">Jellyfin's collection; null while there are too few titles for one.</param>
/// <param name="Made">Whether the Companion made it (one that was there before only has titles added).</param>
/// <param name="Name">The name last written: another one now is a person's, and stays.</param>
/// <param name="Overview">The description last written.</param>
/// <param name="Put">The titles put in it.</param>
/// <param name="KeptOut">Titles a person took out: never put back.</param>
/// <param name="Deleted">A person deleted the collection: not made again until this is turned off and on.</param>
/// <param name="Plan">The franchise, for the apps' page (its missing titles, film series and orders).</param>
/// <param name="Rating">The parental rating last written: another one now is a person's, and stays.</param>
public sealed record KeptFranchise(
    Guid? Collection,
    bool Made,
    string Name,
    string? Overview,
    IReadOnlyList<Guid> Put,
    IReadOnlyList<Guid> KeptOut,
    bool Deleted,
    FranchisePlan? Plan,
    string? Rating = null);

/// <summary>A collection as it is in Jellyfin.</summary>
/// <param name="Id">Its id.</param>
/// <param name="Name">Its name.</param>
/// <param name="Overview">Its description.</param>
/// <param name="Titles">What's in it now.</param>
/// <param name="Key">The franchise the Companion made it for (its own mark on it).</param>
/// <param name="Tmdb">Its TMDB collection.</param>
/// <param name="Automatic">Whether a tool made it from its titles' metadata (it has a TMDB or TheTVDB number, or a name their metadata gives).</param>
/// <param name="InUse">Whether a watch group watches it or somebody has it as a favourite.</param>
/// <param name="Pictured">Whether it has a poster.</param>
/// <param name="Rating">Its parental rating.</param>
/// <param name="RatingLocked">Whether its rating is locked against Jellyfin's own refreshes.</param>
public sealed record ShelfCollection(Guid Id, string Name, string? Overview, IReadOnlySet<Guid> Titles, string? Key = null, string? Tmdb = null, bool Automatic = false, bool InUse = false, bool Pictured = true, string? Rating = null, bool RatingLocked = false);

/// <summary>Jellyfin's collections and titles (<see cref="JellyfinShelf"/>; a test has its own).</summary>
public interface ICollectionShelf
{
    /// <summary>The language names are wanted in.</summary>
    string? Language { get; }

    /// <summary>The library's films and shows.</summary>
    IReadOnlyList<LibraryTitle> Library();

    /// <summary>Every collection, except those smart rules keep.</summary>
    IReadOnlyList<ShelfCollection> Collections();

    /// <summary>Makes a collection for [plan] holding [titles].</summary>
    Task<Guid> CreateAsync(FranchisePlan plan, IReadOnlyList<Guid> titles);

    /// <summary>Puts [add] in and takes [remove] out.</summary>
    Task ChangeAsync(Guid collection, IReadOnlyList<Guid> add, IReadOnlyList<Guid> remove);

    /// <summary>Writes its name and description.</summary>
    Task DescribeAsync(Guid collection, string name, string? overview);

    /// <summary>The parental ratings of those of [titles] that have one.</summary>
    IReadOnlyList<TitleRating> Ratings(IEnumerable<Guid> titles);

    /// <summary>Gives it [rating] and locks that, so Jellyfin's refreshes leave it.</summary>
    Task RateAsync(Guid collection, string rating);

    /// <summary>Has the server find or make the pictures it lacks.</summary>
    Task PictureAsync(Guid collection);

    /// <summary>Deletes a collection (never its titles).</summary>
    void Delete(Guid collection);
}

/// <summary>What the Companion keeps about franchise collections, and the admin's settings for them, in its database.</summary>
public class FranchiseStore
{
    private const string Kind = "franchises";
    private readonly CompanionDb? _db;
    private readonly object _lock = new();
    private readonly Dictionary<string, KeptFranchise> _kept;
    private FranchiseSettings _settings;

    /// <summary>Initializes a new instance of the <see cref="FranchiseStore"/> class ([db] null: in memory).</summary>
    public FranchiseStore(CompanionDb? db)
    {
        _db = db;
        _kept = (db?.Pairs(Kind) ?? new()).Select(p => (p.Key, Value: Read<KeptFranchise>(p.Value))).Where(p => p.Value is not null).ToDictionary(p => p.Key, p => p.Value!);
        _settings = (db?.Pair("settings", Kind) is { } json ? Read<FranchiseSettings>(json) : null) ?? new FranchiseSettings();
    }

    /// <summary>Gets or sets the admin's settings (at least two titles to a collection).</summary>
    public FranchiseSettings Settings
    {
        get
        {
            lock (_lock)
            {
                return _settings;
            }
        }

        set
        {
            lock (_lock)
            {
                _settings = value with { Least = Math.Clamp(value.Least, 2, 50) };
                _db?.PutPair("settings", Kind, JsonSerializer.Serialize(_settings));
            }
        }
    }

    /// <summary>Everything kept, by the franchise's key.</summary>
    public IReadOnlyDictionary<string, KeptFranchise> All()
    {
        lock (_lock)
        {
            return new Dictionary<string, KeptFranchise>(_kept);
        }
    }

    /// <summary>What's kept for the Jellyfin collection [id], if it's one of these.</summary>
    public KeptFranchise? Of(Guid id)
    {
        lock (_lock)
        {
            return _kept.Values.FirstOrDefault(k => k.Collection == id);
        }
    }

    /// <summary>Keeps [value] for [key] (written only when something changed).</summary>
    public void Put(string key, KeptFranchise value)
    {
        lock (_lock)
        {
            var json = JsonSerializer.Serialize(value);
            if (_kept.TryGetValue(key, out var was) && JsonSerializer.Serialize(was) == json)
            {
                return;
            }

            _kept[key] = value;
            _db?.PutPair(Kind, key, json);
        }
    }

    /// <summary>Forgets [key].</summary>
    public void Remove(string key)
    {
        lock (_lock)
        {
            if (_kept.Remove(key))
            {
                _db?.DeletePair(Kind, key);
            }
        }
    }

    private static T? Read<T>(string json)
        where T : class
    {
        try
        {
            return JsonSerializer.Deserialize<T>(json);
        }
        catch (JsonException)
        {
            return null;
        }
    }
}

/// <summary>
/// Keeps an ordinary Jellyfin collection for each franchise the library has enough of
/// (<see cref="FranchisePlanner"/>). People's changes win: a title taken out stays out, one put in
/// stays in, a new name stays, and a deleted collection isn't made again. A collection that was there
/// already for the same thing is used rather than doubled, and only has titles added.
/// </summary>
public class FranchiseKeeper
{
    private readonly FranchiseStore _store;
    private readonly IFranchiseSource _source;
    private readonly ICollectionShelf _shelf;
    private readonly ILogger<FranchiseKeeper> _log;

    /// <summary>Initializes a new instance of the <see cref="FranchiseKeeper"/> class.</summary>
    public FranchiseKeeper(FranchiseStore store, IFranchiseSource source, ICollectionShelf shelf, ILogger<FranchiseKeeper> log)
    {
        _store = store;
        _source = source;
        _shelf = shelf;
        _log = log;
    }

    /// <summary>Gets a value indicating whether there's anything to do: they're on, or were.</summary>
    public bool Due => _store.Settings.On || _store.All().Count > 0;

    /// <summary>Brings the collections up to date.</summary>
    public async Task RunAsync(IProgress<double>? progress, CancellationToken cancellationToken)
    {
        var settings = _store.Settings;
        if (!settings.On)
        {
            TurnOff(settings.DeleteWhenOff);
            return;
        }

        var feed = _source.Read(_shelf.Language);
        var kept = _store.All();
        if (feed is null && kept.Keys.Any(k => k.StartsWith("co-", StringComparison.Ordinal)))
        {
            // Off, updating or not downloaded: what was made from it stays as it is meanwhile.
            _log.LogInformation("Franchise collections: the Nitrate Metadata DB can't be read now, so they're left as they are");
            return;
        }

        var plans = FranchisePlanner.Plan(feed, _shelf.Library(), settings);
        var there = _shelf.Collections().ToDictionary(c => c.Id);
        MoveKeys(plans);
        kept = _store.All();

        // Nearly all gone at once is a lost folder, not somebody deleting them one by one.
        var had = kept.Values.Where(k => k.Collection is not null).ToList();
        var lost = had.Count(k => !there.ContainsKey(k.Collection!.Value));
        var folderLost = lost > 3 && lost * 2 > had.Count;

        var used = had.Select(k => k.Collection!.Value).ToHashSet();
        var done = 0;
        foreach (var plan in plans)
        {
            cancellationToken.ThrowIfCancellationRequested();
            progress?.Report(100.0 * done++ / plans.Count);
            try
            {
                await UpdateAsync(plan, kept.GetValueOrDefault(plan.Key), there, used, settings, folderLost).ConfigureAwait(false);
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning("Franchise collection {Name}: {Message}", plan.Name, e.Message);
            }
        }

        var planned = plans.Select(p => p.Key).ToHashSet();
        foreach (var (key, gone) in kept.Where(k => !planned.Contains(k.Key) && k.Value.Collection is not null))
        {
            Retire(key, gone, there);
        }

        if (settings.Replace)
        {
            Replace();
        }
    }

    /// <summary>What was kept under a TMDB or TheTVDB number goes on under the database's own entry once it has one.</summary>
    private void MoveKeys(IReadOnlyList<FranchisePlan> plans)
    {
        var kept = _store.All();
        foreach (var plan in plans.Where(p => p.Tmdb is not null && p.Key.StartsWith("co-", StringComparison.Ordinal) && !kept.ContainsKey(p.Key)))
        {
            if (kept.TryGetValue("tmdb:" + plan.Tmdb, out var was))
            {
                _store.Put(plan.Key, was);
                _store.Remove("tmdb:" + plan.Tmdb);
            }
        }
    }

    private async Task UpdateAsync(FranchisePlan plan, KeptFranchise? was, Dictionary<Guid, ShelfCollection> there, HashSet<Guid> used, FranchiseSettings settings, bool folderLost)
    {
        var now = was?.Collection is { } id ? there.GetValueOrDefault(id) : null;
        if (was?.Deleted == true)
        {
            _store.Put(plan.Key, was with { Plan = plan });
            return;
        }

        if (was?.Collection is not null && now is null && !folderLost)
        {
            _log.LogInformation("Franchise collection {Name} was deleted, so it isn't made again", was.Name);
            _store.Put(plan.Key, was with { Collection = null, Deleted = true, Put = Array.Empty<Guid>(), Plan = plan });
            return;
        }

        var wanted = plan.Items().Distinct().ToList();
        if (now is not null && was is { Made: false } && settings.Replace && now is { Automatic: true, InUse: false })
        {
            // Another tool's, used until now: one of our own takes its place (and Replace deletes it).
            now = null;
        }

        var made = was?.Made ?? false;
        var put = was?.Put ?? Array.Empty<Guid>();
        if (now is null)
        {
            put = Array.Empty<Guid>();
            now = Existing(plan, wanted, there.Values.Where(c => !used.Contains(c.Id)), settings);
            made = now is null || now.Key == plan.Key;
            if (now is { Key: not null })
            {
                // Ours from before (turned off and on again): what the franchise has in it was put there by us.
                put = wanted.Where(now.Titles.Contains).ToList();
            }
        }

        var keptOut = was?.KeptOut ?? Array.Empty<Guid>();
        if (now is null)
        {
            var titles = wanted.Except(keptOut).ToList();
            if (titles.Count == 0)
            {
                return;
            }

            var made1 = await _shelf.CreateAsync(plan, titles).ConfigureAwait(false);
            used.Add(made1);
            var first = CollectionRating.Middle(_shelf.Ratings(titles));
            if (first is not null)
            {
                await _shelf.RateAsync(made1, first).ConfigureAwait(false);
            }

            _store.Put(plan.Key, new KeptFranchise(made1, true, plan.Name, plan.Overview, titles, keptOut, false, plan, first));
            return;
        }

        used.Add(now.Id);
        // Put in by us, still a title of the library's franchise, and no longer in it: a person took it out.
        keptOut = keptOut.Union(put.Where(p => !now.Titles.Contains(p) && wanted.Contains(p))).Except(now.Titles).ToList();
        var add = wanted.Where(w => !now.Titles.Contains(w) && !keptOut.Contains(w)).ToList();
        var remove = put.Where(p => now.Titles.Contains(p) && !wanted.Contains(p)).ToList();
        if (add.Count > 0 || remove.Count > 0)
        {
            await _shelf.ChangeAsync(now.Id, add, remove).ConfigureAwait(false);
        }

        var rating = await RateAsync(now, was?.Rating, add, remove).ConfigureAwait(false);
        var name = was?.Name ?? plan.Name;
        var overview = was is null ? plan.Overview : was.Overview;
        if (made)
        {
            // Only what still reads as we wrote it is ours to change.
            var newName = now.Name == name ? plan.Name : now.Name;
            var newOverview = (now.Overview ?? string.Empty) == (overview ?? string.Empty) ? plan.Overview : now.Overview;
            if (newName != now.Name || (newOverview ?? string.Empty) != (now.Overview ?? string.Empty))
            {
                await _shelf.DescribeAsync(now.Id, newName, newOverview).ConfigureAwait(false);
            }

            name = plan.Name;
            overview = plan.Overview;
            if (!now.Pictured)
            {
                // Its titles had no posters yet when it was made.
                await _shelf.PictureAsync(now.Id).ConfigureAwait(false);
            }
        }

        _store.Put(plan.Key, new KeptFranchise(now.Id, made, name, overview, put.Where(p => now.Titles.Contains(p)).Except(remove).Union(add).ToList(), keptOut, false, plan, rating));
    }

    /// <summary>
    /// Gives [now] its titles' middle rating, unless a person chose the one it has; theirs is put back when
    /// [add] or [remove] had Jellyfin work it out again. Returns the rating last written by us ([was] before).
    /// </summary>
    private async Task<string?> RateAsync(ShelfCollection now, string? was, IReadOnlyList<Guid> add, IReadOnlyList<Guid> remove)
    {
        var ours = was is not null && CollectionRating.Same(now.Rating, was);
        if (!ours && (now.RatingLocked && was is null || !CollectionRating.IsJellyfins(now.Rating, _shelf.Ratings(now.Titles))))
        {
            if (add.Count + remove.Count > 0 && now.Rating is not null)
            {
                await _shelf.RateAsync(now.Id, now.Rating).ConfigureAwait(false);
            }

            return was;
        }

        if (CollectionRating.Middle(_shelf.Ratings(now.Titles.Except(remove).Union(add))) is not { } rating)
        {
            return was;
        }

        if (add.Count + remove.Count > 0 || !now.RatingLocked || !CollectionRating.Same(now.Rating, rating))
        {
            await _shelf.RateAsync(now.Id, rating).ConfigureAwait(false);
        }

        return rating;
    }

    /// <summary>A collection already there for [plan]: ours by its mark, else the same TMDB collection, else the same name with a title in common.</summary>
    private static ShelfCollection? Existing(FranchisePlan plan, IReadOnlyList<Guid> wanted, IEnumerable<ShelfCollection> free, FranchiseSettings settings)
    {
        static string Plain(string name) => name.EndsWith(" Collection", StringComparison.OrdinalIgnoreCase) ? name[..^11].Trim() : name.Trim();
        var all = free.OrderBy(c => c.Id).ToList();
        // When other tools' are being replaced, only a person's own is used.
        var others = all.Where(c => c.Key is null && c.Titles.Overlaps(wanted) && !(settings.Replace && c is { Automatic: true, InUse: false })).ToList();
        return all.FirstOrDefault(c => c.Key == plan.Key)
            ?? others.FirstOrDefault(c => plan.Tmdb is not null && c.Tmdb == plan.Tmdb)
            ?? others.FirstOrDefault(c => string.Equals(Plain(c.Name), Plain(plan.Name), StringComparison.OrdinalIgnoreCase));
    }

    /// <summary>The library no longer has enough of it: ours is deleted unless a person has put something in it or uses it.</summary>
    private void Retire(string key, KeptFranchise gone, Dictionary<Guid, ShelfCollection> there)
    {
        if (gone.Made && there.GetValueOrDefault(gone.Collection!.Value) is { InUse: false } now && now.Titles.IsSubsetOf(gone.Put))
        {
            _shelf.Delete(now.Id);
        }

        // What people took out is remembered for when it's made again.
        if (gone.KeptOut.Count > 0)
        {
            _store.Put(key, gone with { Collection = null, Put = Array.Empty<Guid>(), Plan = null });
        }
        else
        {
            _store.Remove(key);
        }
    }

    /// <summary>Deletes other tools' automatic collections that one of ours holds whole.</summary>
    private void Replace()
    {
        var all = _shelf.Collections();
        var ours = _store.All().Values.Where(k => k is { Made: true, Collection: not null }).Select(k => k.Collection!.Value).ToHashSet();
        var used = _store.All().Values.Select(k => k.Collection).OfType<Guid>().ToHashSet();
        var holding = all.Where(c => ours.Contains(c.Id)).ToList();
        foreach (var other in all.Where(c => c is { Automatic: true, InUse: false, Key: null, Titles.Count: > 0 } && !used.Contains(c.Id)))
        {
            if (holding.FirstOrDefault(h => other.Titles.IsSubsetOf(h.Titles)) is { } holder)
            {
                _log.LogInformation("Collection {Other} deleted: {Name} has everything in it", other.Name, holder.Name);
                _shelf.Delete(other.Id);
            }
        }
    }

    private void TurnOff(bool delete)
    {
        var kept = _store.All();
        var there = delete && kept.Count > 0 ? _shelf.Collections().ToDictionary(c => c.Id) : new Dictionary<Guid, ShelfCollection>();
        foreach (var (key, was) in kept)
        {
            // One a person has put something in, or uses, stays as an ordinary collection.
            if (was is { Made: true, Collection: { } id } && there.GetValueOrDefault(id) is { InUse: false } now && now.Titles.IsSubsetOf(was.Put))
            {
                _shelf.Delete(id);
            }

            _store.Remove(key);
        }
    }
}
