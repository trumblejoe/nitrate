using System.Globalization;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Drawing;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using Microsoft.EntityFrameworkCore;
using Nitrate.Companion.SmartCollections;

namespace Nitrate.Companion.Franchises;

/// <summary>A title in a collection, with where the caller is in it.</summary>
/// <param name="Type">Jellyfin's kind: <c>Movie</c>, <c>Series</c>…</param>
/// <param name="PremiereMs">When it came out (since 1970).</param>
/// <param name="Played">Watched; a show once every episode is.</param>
/// <param name="Unplayed">A show's episodes left.</param>
/// <param name="Episodes">A show's episodes.</param>
/// <param name="LastPlayedMs">When it (or one of its episodes) was last played.</param>
/// <param name="Primary">The tag of its poster.</param>
/// <param name="Backdrop">The tag of its first backdrop.</param>
public record CollectedTitle(Guid Id, string Type, string Name, string? SortName, int? Year, long? PremiereMs, long? RuntimeMs, bool Played, long PositionMs, int? Unplayed, int? Episodes, long? LastPlayedMs, string? Primary, string? Backdrop);

/// <summary>A title a franchise has and the library doesn't.</summary>
public record MissingTitle(string Key, string Type, string? Name, string? Released);

/// <summary>Titles under a name: a film series inside a franchise, or an order to watch it in. By item id, a missing one by its key.</summary>
public record NamedTitles(string Name, IReadOnlyList<string> Titles);

/// <summary>A collection on the shelf.</summary>
/// <param name="Kind"><c>franchise</c>, <c>series</c>, <c>list</c>, <c>smart</c> (kept by a rule) or <c>own</c> (made by hand).</param>
/// <param name="Titles">Its titles the caller can open, by their place in <see cref="CollectionShelfOut.Titles"/>.</param>
/// <param name="Missing">How many of its titles the library doesn't have.</param>
public record ShelvedCollection(Guid Id, string Kind, IReadOnlyList<int> Titles, int Missing);

/// <summary>Every collection the caller can open; each title once, however many hold it.</summary>
public record CollectionShelfOut(IReadOnlyList<CollectedTitle> Titles, IReadOnlyList<ShelvedCollection> Collections);

/// <summary>One collection's page.</summary>
public record CollectionOut(string Kind, IReadOnlyList<CollectedTitle> Titles, IReadOnlyList<MissingTitle> Missing, IReadOnlyList<NamedTitles> Parts, IReadOnlyList<NamedTitles> Orders);

/// <summary>What an account has played of one item.</summary>
public record struct PlayMark(bool Played, long PositionTicks, DateTime? At);

/// <summary>
/// Reads collections for the apps' Collections page: what each holds and how far the caller is, which
/// Jellyfin only answers one collection and one show at a time. An account is told only of titles it
/// can open: one hidden from it is left out, never called missing, and one with an age limit isn't
/// told of missing ones, whose ratings nobody knows.
/// </summary>
public class CollectionReader
{
    private readonly ILibraryManager _library;
    private readonly IImageProcessor _images;
    private readonly IDbContextFactory<JellyfinDbContext> _database;
    private readonly FranchiseStore _store;
    private readonly SmartCollectionStore _smart;

    /// <summary>Initializes a new instance of the <see cref="CollectionReader"/> class.</summary>
    public CollectionReader(ILibraryManager library, IImageProcessor images, IDbContextFactory<JellyfinDbContext> database, FranchiseStore store, SmartCollectionStore smart)
    {
        _library = library;
        _images = images;
        _database = database;
        _store = store;
        _smart = smart;
    }

    /// <summary>Every collection [user] can open that has something in it for them.</summary>
    public CollectionShelfOut Shelf(User user)
    {
        var sets = _library.GetItemList(new InternalItemsQuery(user) { IncludeItemTypes = new[] { BaseItemKind.BoxSet }, Recursive = true, CollapseBoxSetItems = false }).OfType<BoxSet>().ToList();
        // One question for every film and show, rather than one for each title of each collection.
        var open = _library.GetItemIds(new InternalItemsQuery(user)
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false, CollapseBoxSetItems = false,
        }).ToHashSet();
        var held = sets.Select(s => (Set: s, Items: s.GetLinkedChildren().Where(i => i is Movie or Series ? open.Contains(i.Id) : i.IsVisibleStandalone(user)).DistinctBy(i => i.Id).ToList()))
            .Where(s => s.Items.Count > 0).ToList();
        var titles = Titles(user, held.SelectMany(h => h.Items).DistinctBy(i => i.Id).ToList());
        var places = titles.Select((t, i) => (t.Id, i)).ToDictionary(t => t.Id, t => t.i);
        var smart = Smart();
        var kept = _store.All().Values.Where(k => k.Collection is not null).DistinctBy(k => k.Collection).ToDictionary(k => k.Collection!.Value);
        return new CollectionShelfOut(titles, held.Select(h =>
        {
            var plan = kept.GetValueOrDefault(h.Set.Id)?.Plan;
            return new ShelvedCollection(h.Set.Id, KindOf(h.Set, plan, smart), h.Items.Select(i => places[i.Id]).ToList(), Missing(plan, user).Count);
        }).ToList());
    }

    /// <summary>One collection, or null when [user] can't open it.</summary>
    public CollectionOut? One(User user, Guid id)
    {
        if (_library.GetItemById<BoxSet>(id, user) is not { } set)
        {
            return null;
        }

        var plan = _store.Of(id)?.Plan;
        var items = set.GetLinkedChildren().Where(i => i.IsVisibleStandalone(user)).DistinctBy(i => i.Id).ToList();
        var missing = Missing(plan, user);
        // Parts and orders name titles by the plan's keys: here by the items the caller has, and the missing by key.
        var named = missing.ToDictionary(m => m.Key, m => new[] { m.Key });
        var held = items.Select(i => i.Id).ToHashSet();
        foreach (var t in plan?.Titles ?? Array.Empty<FranchiseTitle>())
        {
            if (t.Items.Where(held.Contains).Select(i => i.ToString("D", CultureInfo.InvariantCulture)).ToArray() is { Length: > 0 } here)
            {
                named[t.Key] = here;
            }
        }

        List<string> Of(IEnumerable<string> keys) => keys.SelectMany(k => named.GetValueOrDefault(k) ?? Array.Empty<string>()).Distinct().ToList();
        return new CollectionOut(
            KindOf(set, plan, Smart()), Titles(user, items), missing,
            (plan?.Parts ?? Array.Empty<FranchisePart>()).Where(p => p.Name is not null).Select(p => new NamedTitles(p.Name!, Of(p.Titles))).Where(p => p.Titles.Count > 0).ToList(),
            (plan?.Orders ?? Array.Empty<FranchiseOrder>()).Where(o => o.Name is not null).Select(o => new NamedTitles(o.Name!, Of(o.Titles))).Where(o => o.Titles.Count > 0).ToList());
    }

    /// <summary>A show from its episodes' marks: watched once all are, last played when any was.</summary>
    public static (bool Played, int Left, long? LastPlayedMs) ShowOf(IReadOnlyCollection<Guid> episodes, IReadOnlyDictionary<Guid, PlayMark> marks)
    {
        var left = episodes.Count(e => !marks.GetValueOrDefault(e).Played);
        return (episodes.Count > 0 && left == 0, left, episodes.Select(e => Ms(marks.GetValueOrDefault(e).At)).Max());
    }

    /// <summary>What sort of collection it is.</summary>
    public static string KindOf(BaseItem set, FranchisePlan? plan, IReadOnlySet<Guid> smart) =>
        smart.Contains(set.Id) ? "smart"
        : plan is not null ? plan.Kind
        // Made by Jellyfin or another plugin from TMDB's film collections.
        : set.ProviderIds.ContainsKey(nameof(MetadataProvider.Tmdb)) || set.ProviderIds.ContainsKey(nameof(MetadataProvider.TmdbCollection)) ? "series"
        : "own";

    private static long? Ms(DateTime? at) => at is { } t ? new DateTimeOffset(DateTime.SpecifyKind(t, DateTimeKind.Utc)).ToUnixTimeMilliseconds() : null;

    private HashSet<Guid> Smart() => _smart.Rules().Select(_smart.Get).OfType<Guid>().ToHashSet();

    private List<MissingTitle> Missing(FranchisePlan? plan, User user) => plan is null || user.MaxParentalRatingScore is not null
        ? new List<MissingTitle>()
        : plan.Titles.Where(t => t.Title is not null && !t.Items.Any(i => _library.GetItemById(i) is not null)).Select(t => new MissingTitle(t.Key, t.Type == "series" ? "Series" : "Movie", t.Title, t.Released)).ToList();

    private List<CollectedTitle> Titles(User user, List<BaseItem> items)
    {
        var shows = items.OfType<Series>().Select(s => s.Id).ToList();
        var episodes = new List<(Guid Show, Guid Id)>();
        var marks = new Dictionary<Guid, PlayMark>();
        var kind = typeof(Episode).FullName;
        using (var db = _database.CreateDbContext())
        {
            foreach (var part in shows.Chunk(200))
            {
                episodes.AddRange(db.BaseItems.AsNoTracking()
                    .Where(e => e.Type == kind && !e.IsVirtualItem && e.PrimaryVersionId == null && e.SeriesId != null && part.Contains(e.SeriesId.Value))
                    .Select(e => new { Show = e.SeriesId!.Value, e.Id }).AsEnumerable().Select(e => (e.Show, e.Id)));
            }

            foreach (var part in items.Select(i => i.Id).Concat(episodes.Select(e => e.Id)).Distinct().Chunk(500))
            {
                foreach (var u in db.UserData.AsNoTracking().Where(u => u.UserId == user.Id && part.Contains(u.ItemId)).Select(u => new { u.ItemId, u.Played, u.PlaybackPositionTicks, u.LastPlayedDate }))
                {
                    // An item can have more than one row, one for each key it has been known by.
                    var was = marks.GetValueOrDefault(u.ItemId);
                    marks[u.ItemId] = new PlayMark(was.Played || u.Played, Math.Max(was.PositionTicks, u.PlaybackPositionTicks), was.At > u.LastPlayedDate ? was.At : u.LastPlayedDate ?? was.At);
                }
            }
        }

        var byShow = episodes.ToLookup(e => e.Show, e => e.Id);
        return items.Select(i =>
        {
            var mark = marks.GetValueOrDefault(i.Id);
            var show = i is Series ? ShowOf(byShow[i.Id].ToList(), marks) : default;
            return new CollectedTitle(
                i.Id, i.GetBaseItemKind().ToString(), i.Name ?? string.Empty, i.SortName, i.ProductionYear, Ms(i.PremiereDate), i.RunTimeTicks / TimeSpan.TicksPerMillisecond,
                i is Series ? show.Played : mark.Played, i is Series ? 0 : mark.PositionTicks / TimeSpan.TicksPerMillisecond,
                i is Series ? show.Left : null, i is Series ? byShow[i.Id].Count() : null, i is Series ? show.LastPlayedMs : Ms(mark.At),
                Tag(i, ImageType.Primary), Tag(i, ImageType.Backdrop));
        }).ToList();
    }

    private string? Tag(BaseItem item, ImageType type) => item.GetImageInfo(type, 0) is { } image ? _images.GetImageCacheTag(item, image) : null;
}
