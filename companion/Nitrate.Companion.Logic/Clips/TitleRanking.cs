using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Dto;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;

namespace Nitrate.Companion.Clips;

/// <summary>What the ranking knows of a film or show.</summary>
/// <param name="Id">The title.</param>
/// <param name="InProgress">Someone has it under way: a resume point, or a show with episodes both watched and not.</param>
/// <param name="Favourite">Someone marked it a favourite.</param>
/// <param name="Community">Its community rating (out of 10), when it has one.</param>
/// <param name="Critic">Its critic rating (out of 100), when it has one.</param>
/// <param name="Added">When it was added to the library.</param>
/// <param name="EveryoneFinished">Every account has watched it to the end.</param>
public sealed record TitleFacts(Guid Id, bool InProgress, bool Favourite, float? Community, float? Critic, DateTimeOffset Added, bool EveryoneFinished);

/// <summary>A collection (box set) and the films and shows in it.</summary>
/// <param name="Favourite">Someone marked the collection itself a favourite.</param>
/// <param name="Members">Its films and shows.</param>
public sealed record CollectionFacts(bool Favourite, IReadOnlyList<Guid> Members);

/// <summary>Where a title stands for clips: its tier (1 first) and its rating within the tier.</summary>
/// <param name="Tier">A <see cref="TitleTiers"/> value.</param>
/// <param name="Score">Its rating out of 10 (the better of community and critic), 0 when it has none.</param>
/// <param name="Added">When it was added: newer first among equals.</param>
public sealed record TitleRank(int Tier, double Score, DateTimeOffset Added);

/// <summary>The tiers titles are made in, first to last.</summary>
public static class TitleTiers
{
    /// <summary>Someone is in the middle of it, or marked it (or its collection) a favourite.</summary>
    public const int Watching = 1;

    /// <summary>Acclaimed, or in a collection whose best is.</summary>
    public const int Acclaimed = 2;

    /// <summary>Added within <see cref="TitleRankRules.Recent"/>.</summary>
    public const int Recent = 3;

    /// <summary>Everything else that not everyone has finished.</summary>
    public const int Rest = 4;

    /// <summary>Every account has watched it to the end.</summary>
    public const int Finished = 5;

    /// <summary>The code the apps word each tier by.</summary>
    public static string CodeOf(int tier) => tier switch
    {
        Watching => "watching",
        Acclaimed => "acclaimed",
        Recent => "recent",
        Finished => "finished",
        _ => "rest",
    };
}

/// <summary>
/// Which films and shows get their clips first, apart from the server so they can be tested. What
/// people are watching and what's acclaimed comes first, never what they happen to browse; a
/// title only takes another's room when it ranks clearly higher, and a clip given up for room isn't
/// made again for <see cref="DroppedFor"/> unless its title moves up a tier.
/// </summary>
public static class TitleRankRules
{
    /// <summary>A community rating this high or higher is acclaimed.</summary>
    public const double AcclaimedCommunity = 7.5;

    /// <summary>A critic rating this high or higher is acclaimed.</summary>
    public const double AcclaimedCritic = 80;

    /// <summary>A collection's member rated below this isn't lifted by the rest of it.</summary>
    public const double CollectionFloor = 6.0;

    /// <summary>How much better a title of the same tier must be rated to take another's room.</summary>
    public const double ClearlyBetter = 0.5;

    /// <summary>Added within this long is recent.</summary>
    public static readonly TimeSpan Recent = TimeSpan.FromDays(30);

    /// <summary>A clip given up for room isn't made again within this long, unless its title moves up.</summary>
    public static readonly TimeSpan DroppedFor = TimeSpan.FromDays(30);

    /// <summary>What a title with no facts ranks as.</summary>
    public static readonly TitleRank Unknown = new(TitleTiers.Rest, 0, DateTimeOffset.MinValue);

    /// <summary>Whether ratings this high are acclaimed.</summary>
    public static bool Acclaimed(float? community, float? critic) =>
        community >= AcclaimedCommunity || critic >= AcclaimedCritic;

    /// <summary>A title's rating out of 10: the better of community and critic (out of 100), 0 with neither.</summary>
    public static double Score(float? community, float? critic) =>
        Math.Max(community ?? 0, (critic ?? 0) / 10.0);

    /// <summary>
    /// Every title's rank: those being watched or marked favourite (themselves or their collection),
    /// then the acclaimed (or in a collection whose best is, unless rated poorly themselves), then
    /// those added lately, then the rest, and last those everyone has finished.
    /// </summary>
    public static Dictionary<Guid, TitleRank> Rank(IEnumerable<TitleFacts> titles, IEnumerable<CollectionFacts> collections, DateTimeOffset now)
    {
        var all = titles.ToDictionary(t => t.Id);
        var favourite = new HashSet<Guid>();
        var lifted = new HashSet<Guid>();
        foreach (var c in collections)
        {
            var members = c.Members.Where(all.ContainsKey).Select(m => all[m]).ToList();
            if (c.Favourite)
            {
                favourite.UnionWith(members.Select(m => m.Id));
            }

            if (members.Any(m => Acclaimed(m.Community, m.Critic)))
            {
                lifted.UnionWith(members.Where(m => m.Community is null && m.Critic is null || Score(m.Community, m.Critic) >= CollectionFloor).Select(m => m.Id));
            }
        }

        return all.Values.ToDictionary(t => t.Id, t =>
        {
            var tier = t.InProgress || t.Favourite || favourite.Contains(t.Id) ? TitleTiers.Watching
                : t.EveryoneFinished ? TitleTiers.Finished
                : Acclaimed(t.Community, t.Critic) || lifted.Contains(t.Id) ? TitleTiers.Acclaimed
                : now - t.Added <= Recent ? TitleTiers.Recent
                : TitleTiers.Rest;
            return new TitleRank(tier, Score(t.Community, t.Critic), t.Added);
        });
    }

    /// <summary>Whether [a] ranks clearly above [b]: a better tier, or the same one rated clearly higher.</summary>
    public static bool ClearlyAbove(TitleRank a, TitleRank b) =>
        a.Tier < b.Tier || (a.Tier == b.Tier && a.Score >= b.Score + ClearlyBetter);

    /// <summary>Whether a title of [tier] gets every clip: a film's every moment, a show's later ones.</summary>
    public static bool Full(int tier) => tier <= TitleTiers.Acclaimed;

    /// <summary>The order titles are made in: by tier, then best rated, then newest added.</summary>
    public static IEnumerable<T> InOrder<T>(IEnumerable<T> titles, Func<T, TitleRank> rank) =>
        titles.OrderBy(t => rank(t).Tier).ThenByDescending(t => rank(t).Score).ThenByDescending(t => rank(t).Added);

    /// <summary>Whether a clip given up for room at [dropped] when its title was [droppedTier] waits still, its title now [now].</summary>
    public static bool StillDropped(DateTimeOffset? dropped, int? droppedTier, int tierNow, DateTimeOffset at) =>
        dropped is { } d && at - d < DroppedFor && tierNow >= (droppedTier ?? TitleTiers.Finished);
}

/// <summary>
/// Ranks the library's films and shows for clips once a night (<see cref="TitleRankRules"/>), from
/// every account's watching (resume points, favourites, what they've finished) and the titles'
/// ratings and collections. Nothing a person merely opens counts.
/// </summary>
public sealed class TitleRanking
{
    private readonly ILibraryManager? _library;
    private readonly IUserManager? _users;
    private readonly object _lock = new();
    private Dictionary<Guid, TitleRank> _ranks = new();
    private DateOnly? _on;

    /// <summary>Initializes a new instance of the <see cref="TitleRanking"/> class.</summary>
    public TitleRanking(ILibraryManager library, IUserManager users)
    {
        _library = library;
        _users = users;
    }

    /// <summary>Initializes a new instance of the <see cref="TitleRanking"/> class with ranks already known (tests).</summary>
    public TitleRanking(Dictionary<Guid, TitleRank> ranks)
    {
        _ranks = ranks;
        _on = DateOnly.MaxValue;
    }

    /// <summary>[title]'s rank, as last worked out (ranked first if never).</summary>
    public TitleRank Of(Guid title)
    {
        lock (_lock)
        {
            if (_on is null)
            {
                Refresh(DateOnly.FromDateTime(DateTime.UtcNow));
            }

            return _ranks.GetValueOrDefault(title) ?? TitleRankRules.Unknown;
        }
    }

    /// <summary>Works the ranks out again, at most once on [date].</summary>
    public void Refresh(DateOnly date)
    {
        lock (_lock)
        {
            if (_on == date || _library is null || _users is null)
            {
                return;
            }

            var favourite = new HashSet<Guid>();
            var facts = Facts(favourite);
            _ranks = TitleRankRules.Rank(facts, Collections(favourite), DateTimeOffset.UtcNow);
            _on = date;
        }
    }

    private static DtoOptions Bare => new(false) { EnableImages = false };

    private List<TitleFacts> Facts(HashSet<Guid> favourite)
    {
        var titles = _library!.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
            IsVirtualItem = false,
            DtoOptions = Bare,
        }).Where(t => t is Movie or Series).ToList();
        var episodes = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
            DtoOptions = Bare,
        }).OfType<Episode>().ToList();
        var seriesOf = episodes.ToDictionary(e => e.Id, e => e.SeriesId);
        var episodesOf = episodes.GroupBy(e => e.SeriesId).ToDictionary(g => g.Key, g => g.Count());

        var going = new HashSet<Guid>();
        Dictionary<Guid, int>? finishedBy = null;
        var accounts = _users!.GetUsers().Where(u => !u.HasPermission(PermissionKind.IsDisabled)).ToList();
        foreach (var user in accounts)
        {
            // Under way: a resume point in a film or episode.
            foreach (var item in _library.GetItemList(new InternalItemsQuery(user)
            {
                IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Episode },
                Recursive = true,
                IsResumable = true,
                IsVirtualItem = false,
                DtoOptions = Bare,
            }))
            {
                going.Add(item is Episode e ? e.SeriesId : item.Id);
            }

            foreach (var item in _library.GetItemList(new InternalItemsQuery(user)
            {
                IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series, BaseItemKind.BoxSet },
                Recursive = true,
                IsFavorite = true,
                DtoOptions = Bare,
            }))
            {
                favourite.Add(item.Id);
            }

            // What they've finished: films played, shows with every episode played (a show partly played is under way).
            var played = _library.GetItemList(new InternalItemsQuery(user)
            {
                IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Episode },
                Recursive = true,
                IsPlayed = true,
                IsVirtualItem = false,
                DtoOptions = Bare,
            });
            var finished = played.OfType<Movie>().Select(m => m.Id).ToHashSet();
            foreach (var show in played.OfType<Episode>().Where(e => seriesOf.ContainsKey(e.Id)).GroupBy(e => e.SeriesId))
            {
                if (show.Count() >= episodesOf.GetValueOrDefault(show.Key))
                {
                    finished.Add(show.Key);
                }
                else
                {
                    going.Add(show.Key);
                }
            }

            finishedBy ??= new Dictionary<Guid, int>();
            foreach (var id in finished)
            {
                finishedBy[id] = finishedBy.GetValueOrDefault(id) + 1;
            }
        }

        return titles.Select(t => new TitleFacts(
                t.Id,
                going.Contains(t.Id),
                favourite.Contains(t.Id),
                t.CommunityRating,
                t.CriticRating,
                new DateTimeOffset(DateTime.SpecifyKind(t.DateCreated, DateTimeKind.Utc)),
                accounts.Count > 0 && finishedBy?.GetValueOrDefault(t.Id) == accounts.Count))
            .ToList();
    }

    // Favourite: marked by someone (the films', shows' and collections' favourites gathered with the facts).
    private List<CollectionFacts> Collections(HashSet<Guid> favourite)
    {
        return _library!.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.BoxSet }, Recursive = true, DtoOptions = Bare })
            .OfType<BoxSet>()
            .Select(b => new CollectionFacts(favourite.Contains(b.Id), b.GetLinkedChildren().Where(c => c is Movie or Series).Select(c => c.Id).ToList()))
            .ToList();
    }
}
