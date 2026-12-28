using Microsoft.Extensions.Logging;
using Nitrate.Companion.Playlists;

namespace Nitrate.Companion.WatchOrders;

/// <summary>What a playlist made from a watch order is, for the apps: ids and counts only, no titles.</summary>
/// <param name="PlaylistId">The playlist.</param>
/// <param name="Recommended">Whether it's the one to watch.</param>
/// <param name="Breaks">The breaks in it.</param>
/// <param name="Missing">How many of its titles aren't in the library: told to admins only, 0 where the label is off.</param>
public sealed record PlaylistGuide(Guid PlaylistId, bool Recommended, IReadOnlyList<PlacedBreak> Breaks, int Missing);

/// <summary>A watch order someone could follow.</summary>
/// <param name="Id">What it's asked for by.</param>
/// <param name="Name">Its name.</param>
/// <param name="Description">What it is and who it suits, with no spoilers.</param>
/// <param name="Titles">How many films and episodes it has.</param>
/// <param name="Here">How many of them are here for the caller.</param>
/// <param name="Recommended">Whether it's the one to watch.</param>
/// <param name="Following">Whether the caller follows it.</param>
/// <param name="PlaylistId">Their playlist of it, once made.</param>
/// <param name="Watched">How many of its titles they watched in it: also once they stopped following it, as it waits for them there; null when they never followed it.</param>
/// <param name="Cover">It comes with a cover.</param>
public sealed record OrderOut(string Id, string Name, string? Description, int Titles, int Here, bool Recommended, bool Following, Guid? PlaylistId, int? Watched = null, bool Cover = false);

/// <summary>A list against the whole library.</summary>
/// <param name="Titles">How many titles it has.</param>
/// <param name="Here">How many are here.</param>
/// <param name="NotFound">Its shows that aren't, by name.</param>
public sealed record OrderCount(int Titles, int Here, IReadOnlyList<string> NotFound);

/// <summary>
/// Keeps a playlist of each watch order for everyone who follows it, in the list's order, with its
/// description, cover and breaks, and fills watch groups' copies. Titles not in the library are left
/// out and join once they're added. A playlist is whole unless its owner has it start at their next
/// unwatched title; how far they are in it is its own record's (<see cref="PlaylistRecordBook"/>).
/// Runs with the smart collections' task; does nothing while the old plugin does this work
/// (<see cref="OldPlugin"/>), and takes its playlists over, with their ids, once it's gone.
/// Logs counts and names of shows and lists only, never of films or episodes.
/// </summary>
public class WatchOrderKeeper
{
    /// <summary>More playlists than this gone at once, and over half of them, is something wrong with the server, not people deleting them.</summary>
    private const int MostDeleted = 3;

    /// <summary>How long what someone may see of the lists is remembered: finding it reads the whole library.</summary>
    private static readonly TimeSpan Remembered = TimeSpan.FromMinutes(10);

    private readonly WatchOrderStore _store;
    private readonly OrderLists _lists;
    private readonly IOrderShelf _shelf;
    private readonly PlaylistRecordBook _records;
    private readonly OldPlugin _old;
    private readonly ILogger _log;
    private readonly SemaphoreSlim _running = new(1, 1);
    private readonly object _lock = new();
    private readonly Dictionary<Guid, (long At, Dictionary<string, List<Guid>> Items)> _theirs = new();
    private Dictionary<string, Found>? _found;

    /// <summary>Initializes a new instance of the <see cref="WatchOrderKeeper"/> class.</summary>
    public WatchOrderKeeper(WatchOrderStore store, OrderLists lists, IOrderShelf shelf, PlaylistRecordBook records, OldPlugin old, ILogger<WatchOrderKeeper> log)
    {
        _store = store;
        _lists = lists;
        _shelf = shelf;
        _records = records;
        _old = old;
        _log = log;
    }

    /// <summary>Whether watch orders are kept here: turned on, and the old plugin is gone.</summary>
    public bool Working => _store.Settings.On && !_old.Running;

    /// <summary>The plugin that used to do this is still here, so nothing is done.</summary>
    public bool OldPluginRuns => _old.Running;

    /// <summary>Whether [person]'s playlists start at their next unwatched title.</summary>
    public bool StartsAtNext(Guid person) => _store.Of(person).StartAtNext;

    /// <summary>Every list with how much of it is here.</summary>
    public IReadOnlyList<(WatchOrderList List, OrderCount Count)> Counted()
    {
        var lists = _lists.All();
        var found = Look(lists, again: false);
        return lists.Where(l => found.ContainsKey(l.Id)).Select(l => (l, found[l.Id])).Select(l => (l.l, new OrderCount(l.Item2.Entries, l.Item2.Entries - l.Item2.Missing, l.Item2.NotFound))).ToList();
    }

    /// <summary>[list]'s entries, those of them not in the library, and whether an episode's show is.</summary>
    public (IReadOnlyList<WatchOrderEntry> Entries, IReadOnlyList<WatchOrderEntry> Missing, Func<WatchOrderEntry, bool> HasShow) Missing(WatchOrderList list)
    {
        var library = _shelf.Library(null, _store.Settings.Aliases, _lists.Ids());
        var entries = library.Resolve(list).Entries;
        return (entries, entries.Where(e => library.Match(e) is null).ToList(), library.HasSeries);
    }

    /// <summary>The lists or the names changed: they're looked for again, now for the counts and in the next run for the playlists.</summary>
    public void LookAgain()
    {
        _lists.ReadAgain();
        lock (_lock)
        {
            _found = null;
            _theirs.Clear();
        }
    }

    /// <summary>The list [id] is gone: the playlists made from it are left as they are, their owners'.</summary>
    public void Release(string list)
    {
        foreach (var (id, _) in _store.Playlists().Where(p => p.Value.List == list))
        {
            _store.Forget(id);
        }

        foreach (var (person, _) in _store.Everyone().Where(p => p.Value.Lists.Contains(list)))
        {
            _store.Follow(person, f => f with { Lists = f.Lists.Where(l => l != list).ToList() });
        }
    }

    /// <summary>Whether a run would do anything: they're kept here, or the old plugin's work waits to be taken over.</summary>
    public bool Due => !_old.Running && (_store.Settings.On || (!_store.Settings.TookOver && _old.Read() is not null));

    /// <summary>Brings the lists and every playlist up to date.</summary>
    public async Task RunAsync(CancellationToken cancellationToken)
    {
        await _running.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (!Due)
            {
                return;
            }

            if (await _lists.RefreshAsync(cancellationToken).ConfigureAwait(false) is { } problem)
            {
                _log.LogWarning("The watch orders couldn't be updated ({Problem}); those already here are used.", problem);
            }

            var lists = _lists.All();
            if (lists.Count == 0)
            {
                return;
            }

            // Only with the lists here: the old plugin knew them by name.
            if (await TakeOverAsync(cancellationToken).ConfigureAwait(false))
            {
                lists = _lists.All();
            }

            if (!_store.Settings.On)
            {
                return;
            }

            Look(lists);
            ForgetDeleted();
            var people = _shelf.People().ToHashSet();
            foreach (var (person, following) in _store.Everyone().Where(f => people.Contains(f.Key) && f.Value.Lists.Count > 0))
            {
                await KeepAsync(person, following.Lists, cancellationToken).ConfigureAwait(false);
            }

            await FillCopiesAsync(null, cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _running.Release();
        }
    }

    /// <summary>
    /// [person] starts or stops following the order [id]: their playlist of it is made at once,
    /// or deleted. The order as it now is for them, or null when there's no such order for them.
    /// </summary>
    public async Task<OrderOut?> FollowAsync(Guid person, string id, bool on, CancellationToken cancellationToken)
    {
        if (!Working || Orders(person).FirstOrDefault(o => o.Id == id) is not { } order)
        {
            return null;
        }

        await _running.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            _store.Follow(person, f => f with { Lists = f.Lists.Where(l => l != id).Concat(on ? [id] : []).ToList() });
            if (on)
            {
                await KeepAsync(person, [id], cancellationToken).ConfigureAwait(false);
            }
            else
            {
                foreach (var playlist in _shelf.Playlists().Where(p => p.Owner == person && p.List == id))
                {
                    Leave(playlist.Id, playlist.Owner, playlist.List);
                    _shelf.Delete(playlist.Id);
                }
            }
        }
        finally
        {
            _running.Release();
        }

        return Orders(person).FirstOrDefault(o => o.Id == id);
    }

    /// <summary>Has [person]'s playlists start at their next unwatched title, or be whole.</summary>
    public async Task StartAtNextAsync(Guid person, bool on, CancellationToken cancellationToken)
    {
        if (!Working)
        {
            return;
        }

        await _running.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            await KeepAsync(person, _store.Follow(person, f => f with { StartAtNext = on }).Lists, cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _running.Release();
        }
    }

    /// <summary>[person]'s watched marks changed: their playlists that start at the next unwatched title follow, unless they hold something they're playing.</summary>
    public async Task WatchedAsync(Guid person, CancellationToken cancellationToken)
    {
        var following = _store.Of(person);
        if (!Working || !following.StartAtNext)
        {
            return;
        }

        await _running.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            await KeepAsync(person, following.Lists, cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _running.Release();
        }
    }

    /// <summary>Whether [person]'s playlists follow what they watch elsewhere.</summary>
    public bool Follows(Guid person) => _store.Of(person).StartAtNext;

    /// <summary>A watch group's new copy, [playlist]: gives it the whole list. False when it's known already.</summary>
    public async Task<bool> CopiedAsync(Guid playlist, CancellationToken cancellationToken)
    {
        if (!Working || _store.Playlists().ContainsKey(playlist))
        {
            return false;
        }

        await _running.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            await FillCopiesAsync(playlist, cancellationToken).ConfigureAwait(false);
            return true;
        }
        finally
        {
            _running.Release();
        }
    }

    /// <summary>What the playlists [person] can open are, those made from a list.</summary>
    public IReadOnlyList<PlaylistGuide> Guides(Guid person, bool admin)
    {
        if (!Working)
        {
            return [];
        }

        var open = _shelf.Open(person);
        var (settings, missing) = (_store.Settings, _store.Missing);
        return _store.Playlists().Where(p => open.Contains(p.Key)).Select(p => new PlaylistGuide(
            p.Key,
            Has(settings.Recommended, p.Value.List),
            p.Value.Breaks ?? [],
            admin && !Has(settings.HideMissing, p.Value.List) ? missing.GetValueOrDefault(p.Value.List) : 0)).ToList();
    }

    /// <summary>
    /// The orders [person] could follow: those with a title they have. With [collection] (its films and
    /// shows), only orders mostly made of those.
    /// </summary>
    public IReadOnlyList<OrderOut> Orders(Guid person, IReadOnlySet<Guid>? collection = null)
    {
        if (!Working)
        {
            return [];
        }

        var lists = _lists.All();
        var found = Look(lists, again: false);
        var about = lists.Where(l => found.TryGetValue(l.Id, out var f) && f.Items.Count > 0 && (collection is null || Mostly(f, collection))).ToList();
        if (about.Count == 0)
        {
            return [];
        }

        var settings = _store.Settings;
        var following = _store.Of(person);
        var mine = _store.Playlists().Where(p => p.Value.Owner == person).ToLookup(p => p.Value.List, p => p.Key);
        var theirs = Theirs(person, lists.Where(l => found.TryGetValue(l.Id, out var f) && f.Items.Count > 0));
        return about.Select(l =>
        {
            var items = theirs.GetValueOrDefault(l.Id) ?? [];
            var here = items.Count;
            var all = found[l.Id];
            var playlist = mine[l.Id].Select(id => (Guid?)id).FirstOrDefault();
            return new OrderOut(
                l.Id,
                l.PlaylistName,
                l.Description,
                // Someone who may not see everything isn't told there's more.
                here < all.Items.Count ? here : all.Entries,
                here,
                Has(settings.Recommended, l.Id),
                Has(following.Lists, l.Id),
                playlist,
                Progress(person, playlist, following, l.Id, items),
                _lists.Cover(l) is not null);
        }).Where(o => o.Here > 0).ToList();
    }

    /// <summary>What each of [lists] has in the library as [person] may see it.</summary>
    private Dictionary<string, List<Guid>> Theirs(Guid person, IEnumerable<WatchOrderList> lists)
    {
        lock (_lock)
        {
            if (_theirs.TryGetValue(person, out var known) && Environment.TickCount64 - known.At < Remembered.TotalMilliseconds)
            {
                return known.Items;
            }

            var library = _shelf.Library(person, _store.Settings.Aliases, _lists.Ids());
            var items = lists.ToDictionary(l => l.Id, l => PlacedBreak.Place(library.Resolve(l).Entries, library.Match).Items);
            _theirs[person] = (Environment.TickCount64, items);
            return items;
        }
    }

    /// <summary>How many of [items] [person] watched in the order [list]: in their playlist of it, or in the last one they had.</summary>
    private int? Progress(Guid person, Guid? playlist, Following following, string list, List<Guid> items)
    {
        if ((playlist ?? (following.Left?.TryGetValue(list, out var left) == true ? left : null)) is not { } last)
        {
            return null;
        }

        // One that starts at the next unwatched title goes by what's marked watched.
        if (playlist is not null && following.StartAtNext)
        {
            return _shelf.Watched(person, items).Count;
        }

        var record = _records.Get(person, last);
        return record is null ? 0 : items.Count(record.Watched.ToHashSet().Contains);
    }

    private static bool Has(IReadOnlyList<string>? lists, string list) => lists?.Contains(list) == true;

    private static bool Mostly(Found found, IReadOnlySet<Guid> collection) => found.Titles.Count(collection.Contains) * 2 > found.Titles.Count;

    /// <summary>The old plugin's settings and playlists become this one's: the same playlists, so everyone's place in them carries on. It knew lists by name; here each goes by its id. Whether there was anything to take over.</summary>
    private async Task<bool> TakeOverAsync(CancellationToken cancellationToken)
    {
        if (_store.Settings.TookOver || _old.Read() is not { } choices)
        {
            return false;
        }

        _old.CopyOwnLists(_lists.OwnFolder);
        _lists.ReadAgain();

        // One that comes with the lists before one of the admins' own of the same name, as the old plugin had it.
        var named = _lists.All().OrderBy(l => l.Own).DistinctBy(l => ListFile.Slug(l.PlaylistName)).ToDictionary(l => ListFile.Slug(l.PlaylistName));
        List<string> Ids(IEnumerable<string> names) => names.Select(n => named.GetValueOrDefault(ListFile.Slug(n))?.Id).OfType<string>().ToList();

        var people = _shelf.People();
        var chosen = choices.People.Where(people.Contains).ToList();
        foreach (var person in chosen.Count > 0 ? chosen : people.Take(1).ToList())
        {
            _store.Follow(person, f => f with { Lists = [.. f.Lists, .. Ids(choices.Lists.Where(l => !choices.Without.Contains(OldPlugin.Without(person, l))))] });
        }

        foreach (var playlist in _shelf.Playlists())
        {
            // One of a list there no longer is stays as it is, its owner's.
            if (named.GetValueOrDefault(ListFile.Slug(playlist.List)) is not { } list)
            {
                continue;
            }

            // One left over from a list since unticked is still somebody's playlist.
            if (playlist.Owner != Guid.Empty)
            {
                _store.Follow(playlist.Owner, f => f with { Lists = [.. f.Lists, list.Id] });
            }

            await _shelf.MarkAsync(playlist.Id, list.Id, cancellationToken).ConfigureAwait(false);
            _store.Keep(playlist.Id, new KeptOrder(list.Id, playlist.Owner, Trimmed: playlist.Owner != Guid.Empty && choices.StartAtNext, Name: list.PlaylistName));
        }

        _store.Settings = new WatchOrderSettings(true, Ids(choices.Recommended), Ids(choices.HideMissing), choices.Aliases, TookOver: true);
        _log.LogInformation("Took over {Count} playlists from the Watch Order Playlists plugin.", _store.Playlists().Count);
        return true;
    }

    /// <summary>Finds every list's titles in the library, or gives back what was found last.</summary>
    private Dictionary<string, Found> Look(IReadOnlyList<WatchOrderList> lists, bool again = true)
    {
        lock (_lock)
        {
            if (!again && _found is not null)
            {
                return _found;
            }

            var library = _shelf.Library(null, _store.Settings.Aliases, _lists.Ids());
            _found = lists.ToDictionary(
                l => l.Id,
                l =>
                {
                    var entries = library.Resolve(l).Entries;
                    var matched = entries.Select(e => (Entry: e, Item: library.Match(e))).ToList();
                    return new Found(
                        entries.Count,
                        matched.Count(m => m.Item is null),
                        matched.Select(m => m.Item).OfType<Guid>().ToHashSet(),
                        matched.Where(m => m.Item is not null).Select(m => library.TitleOf(m.Entry) ?? m.Item!.Value).ToHashSet(),
                        entries.Where(e => e.IsEpisode).DistinctBy(e => (e.SeriesName, e.SeriesYear)).Where(e => !library.HasSeries(e)).Select(e => e.SeriesName!).Distinct(StringComparer.OrdinalIgnoreCase).ToList());
                });
            _theirs.Clear();
            _store.Missing = _found.ToDictionary(f => f.Key, f => f.Value.Missing);
            return _found;
        }
    }

    /// <summary>Someone who deleted their playlist stopped following it.</summary>
    private void ForgetDeleted()
    {
        var there = _shelf.Playlists().Select(p => p.Id).ToHashSet();
        var kept = _store.Playlists();
        var gone = kept.Where(p => !there.Contains(p.Key)).ToList();
        var lost = gone.Count > MostDeleted && gone.Count * 2 > kept.Count;
        foreach (var (id, playlist) in gone)
        {
            Leave(id, playlist.Owner, playlist.List);
            if (!lost && playlist.Owner != Guid.Empty)
            {
                _store.Follow(playlist.Owner, f => f with { Lists = f.Lists.Where(l => l != playlist.List).ToList() });
            }
        }
    }

    /// <summary>The playlist [id] is gone; its owner's record of it is remembered for when they follow [list] again.</summary>
    private void Leave(Guid id, Guid owner, string list)
    {
        _store.Forget(id);
        if (owner != Guid.Empty)
        {
            _store.Follow(owner, f => f with { Left = new Dictionary<string, Guid>(f.Left ?? new Dictionary<string, Guid>()) { [list] = id } });
        }
    }

    /// <summary>A new playlist of an order [person] followed before: their record of the last one becomes its own.</summary>
    private void CarryOn(Guid person, OrderPlaylist playlist)
    {
        if (_store.Of(person).Left is not { } gone || !gone.TryGetValue(playlist.List, out var left))
        {
            return;
        }

        foreach (var broadcast in new[] { false, true })
        {
            if (_records.Get(person, left, broadcast) is { } record)
            {
                _records.Put(person, record with { PlaylistId = playlist.Id });
            }
        }

        _store.Follow(person, f => f with { Left = f.Left!.Where(l => l.Key != playlist.List).ToDictionary(l => l.Key, l => l.Value) });
    }

    private async Task KeepAsync(Guid person, IReadOnlyList<string> ids, CancellationToken cancellationToken)
    {
        var lists = _lists.All();
        var settings = _store.Settings;
        var startAtNext = _store.Of(person).StartAtNext;
        var mine = _shelf.Playlists().Where(p => p.Owner == person).ToList();

        // As they may see it: a title they can't open could never be watched, and would hold up their playlist.
        var library = _shelf.Library(person, settings.Aliases, _lists.Ids());
        foreach (var list in ids.Select(id => lists.FirstOrDefault(l => l.Id == id)).OfType<WatchOrderList>())
        {
            cancellationToken.ThrowIfCancellationRequested();
            try
            {
                var (items, breaks) = PlacedBreak.Place(library.Resolve(list).Entries, library.Match);
                var playlist = mine.FirstOrDefault(p => p.List == list.Id);
                if (items.Count == 0)
                {
                    // Nothing here (yet), or a library that's away: a playlist already made is left as it is.
                    continue;
                }

                if (playlist is null)
                {
                    playlist = await _shelf.MakeAsync(person, list, cancellationToken).ConfigureAwait(false);
                    if (playlist is null)
                    {
                        continue;
                    }

                    CarryOn(person, playlist);
                }

                var was = _store.Playlists().GetValueOrDefault(playlist.Id) ?? new KeptOrder(list.Id, person, Name: list.PlaylistName);
                var wanted = items;
                if (startAtNext)
                {
                    var (watched, playing) = (_shelf.Watched(person, items), _shelf.Playing(person));
                    wanted = WatchProgress.FromNextUnwatched(items, i => watched.Contains(i) && !playing.Contains(i));
                }
                else if (was.Trimmed)
                {
                    BringBack(person, playlist, items);
                }

                if (!playlist.Items.SequenceEqual(wanted))
                {
                    await _shelf.FillAsync(playlist, wanted, cancellationToken).ConfigureAwait(false);
                    _log.LogInformation("Updated {List} for a user ({Count} of {Total} titles).", list.PlaylistName, wanted.Count, list.Entries.Count);
                }

                await FollowNameAsync(playlist.Id, was, list, cancellationToken).ConfigureAwait(false);
                await _shelf.DressAsync(playlist.Id, list.Description, playlist.Bare ? _lists.Cover(list) : null, cancellationToken).ConfigureAwait(false);
                _store.Keep(playlist.Id, new KeptOrder(list.Id, person, startAtNext, breaks, list.PlaylistName));
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning(e, "{List} couldn't be updated for a user.", list.PlaylistName);
            }
        }
    }

    /// <summary>[list] was given another name: its playlist takes it too, unless somebody named that themselves.</summary>
    private Task FollowNameAsync(Guid playlist, KeptOrder? was, WatchOrderList list, CancellationToken cancellationToken) =>
        was?.Name is { } name && name != list.PlaylistName ? _shelf.RenameAsync(playlist, name, list.PlaylistName, cancellationToken) : Task.CompletedTask;

    /// <summary>
    /// The titles taken off the playlist's front as they were watched come back: watched in it, so it
    /// carries on where it stood rather than from the beginning.
    /// </summary>
    private void BringBack(Guid person, OrderPlaylist playlist, List<Guid> items)
    {
        var first = playlist.Items.Count == 0 ? items.Count : items.IndexOf(playlist.Items[0]);
        if (first <= 0)
        {
            return;
        }

        var front = items.Take(first).ToList();
        var watched = _shelf.Watched(person, front);
        if (watched.Count > 0)
        {
            var record = _records.Get(person, playlist.Id) ?? PlaylistRecord.Empty(playlist.Id);
            _records.Put(person, record with { Watched = front.Where(watched.Contains).Concat(record.Watched).Distinct().ToList() });
        }
    }

    /// <summary>Watch groups' copies ([only] one): the whole list from the whole library, whatever anyone has watched; each member sees what they may.</summary>
    private async Task FillCopiesAsync(Guid? only, CancellationToken cancellationToken)
    {
        var copies = _shelf.Playlists().Where(p => p.Owner == Guid.Empty && (only is null || p.Id == only)).ToList();
        if (copies.Count == 0)
        {
            return;
        }

        var lists = _lists.All();
        var library = _shelf.Library(null, _store.Settings.Aliases, _lists.Ids());
        foreach (var copy in copies)
        {
            if (lists.FirstOrDefault(l => l.Id == copy.List) is not { } list)
            {
                continue;
            }

            try
            {
                var (items, breaks) = PlacedBreak.Place(library.Resolve(list).Entries, library.Match);
                if (items.Count == 0)
                {
                    continue;
                }

                if (!copy.Items.SequenceEqual(items))
                {
                    await _shelf.FillAsync(copy, items, cancellationToken).ConfigureAwait(false);
                }

                await FollowNameAsync(copy.Id, _store.Playlists().GetValueOrDefault(copy.Id), list, cancellationToken).ConfigureAwait(false);
                await _shelf.DressAsync(copy.Id, list.Description, copy.Bare ? _lists.Cover(list) : null, cancellationToken).ConfigureAwait(false);
                _store.Keep(copy.Id, new KeptOrder(list.Id, Guid.Empty, false, breaks, list.PlaylistName));
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning(e, "A watch group's {List} couldn't be updated.", list.PlaylistName);
            }
        }
    }

    /// <summary>What a list has in the whole library.</summary>
    /// <param name="Entries">How many titles it has.</param>
    /// <param name="Missing">How many aren't here.</param>
    /// <param name="Items">Its films and episodes here.</param>
    /// <param name="Titles">Its films and shows here.</param>
    /// <param name="NotFound">Its shows that aren't here.</param>
    private sealed record Found(int Entries, int Missing, IReadOnlySet<Guid> Items, IReadOnlySet<Guid> Titles, IReadOnlyList<string> NotFound);
}
