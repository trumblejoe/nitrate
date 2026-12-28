using System.Net.Mime;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Franchises;

namespace Nitrate.Companion.Api;

/// <summary>A franchise's collection, for the Collections page.</summary>
/// <param name="CollectionId">Jellyfin's collection.</param>
/// <param name="Kind"><c>franchise</c>, <c>series</c> or <c>list</c>.</param>
/// <param name="Films">Its films the caller can open.</param>
/// <param name="Shows">Its shows the caller can open.</param>
/// <param name="Missing">Its titles that aren't in the library (0 for an account with an age limit).</param>
/// <param name="From">The year of the first the caller can open.</param>
/// <param name="To">The year of the last.</param>
public record FranchiseSummary(Guid CollectionId, string Kind, int Films, int Shows, int Missing, int? From, int? To);

/// <summary>One title of a franchise, in release order.</summary>
/// <param name="Key">What parts and orders name it by.</param>
/// <param name="Type"><c>movie</c> or <c>series</c>.</param>
/// <param name="Title">Its name.</param>
/// <param name="Released">When it came out: a date or a year.</param>
/// <param name="ItemIds">The library's copies of it the caller can open; empty when it's missing.</param>
public record FranchiseTitleOut(string Key, string Type, string? Title, string? Released, IReadOnlyList<Guid> ItemIds);

/// <summary>A franchise's page: what's in it, missing titles too, its film series and its other orders.</summary>
public record FranchiseOut(
    Guid CollectionId,
    string Kind,
    IReadOnlyList<FranchiseTitleOut> Titles,
    IReadOnlyList<FranchisePart> Parts,
    IReadOnlyList<FranchiseOrder> Orders);

/// <summary>
/// What Jellyfin can't say about the collections the Companion keeps for franchises
/// (<see cref="FranchiseKeeper"/>): kinds, missing titles, the film series inside and other orders.
/// Each account is told only of titles it can open; one with an age limit isn't told of missing
/// ones, whose ratings nobody knows.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Franchises")]
[Produces(MediaTypeNames.Application.Json)]
public class FranchisesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly FranchiseStore _store;

    /// <summary>Initializes a new instance of the <see cref="FranchisesController"/> class.</summary>
    public FranchisesController(ILibraryManager library, IUserManager users, FranchiseStore store)
    {
        _library = library;
        _users = users;
        _store = store;
    }

    /// <summary>Every franchise collection the caller can open.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<IReadOnlyList<FranchiseSummary>> List()
    {
        if (Me() is not { } user)
        {
            return Unauthorized();
        }

        // One question to the library for all of them, rather than one for each title.
        var seen = _library.GetItemIds(new InternalItemsQuery(user)
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
            IsVirtualItem = false,
            CollapseBoxSetItems = false,
        }).ToHashSet();
        return _store.All().Values.Where(k => k is { Collection: not null, Plan: not null }).Select(k =>
        {
            var titles = Titles(k, user, seen.Contains);
            var here = titles.Where(t => t.ItemIds.Count > 0).ToList();
            var years = here.Select(t => t.Released is { Length: >= 4 } r && int.TryParse(r.AsSpan(0, 4), out var y) ? y : (int?)null).OfType<int>().ToList();
            return new FranchiseSummary(k.Collection!.Value, k.Plan!.Kind, here.Count(t => t.Type == "movie"), here.Count(t => t.Type == "series"), titles.Count - here.Count, years.Count == 0 ? null : years.Min(), years.Count == 0 ? null : years.Max());
        }).Where(f => f.Films + f.Shows > 0).ToList();
    }

    /// <summary>One franchise collection (404 for any other collection).</summary>
    [HttpGet("{collectionId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<FranchiseOut> One([FromRoute] Guid collectionId)
    {
        if (Me() is not { } user)
        {
            return Unauthorized();
        }

        if (_store.Of(collectionId) is not { Plan: { } plan } kept || _library.GetItemById<BoxSet>(collectionId, user) is not { } set)
        {
            return NotFound();
        }

        var titles = Titles(kept, user, id => _library.GetItemById<BaseItem>(id, user) is not null);
        var known = plan.Items().ToHashSet();
        // What people put in it themselves.
        var added = set.GetLinkedChildren(user).Where(i => i is Movie or Series && !known.Contains(i.Id)).Select(JellyfinShelf.TitleOf)
            .Select(t => new FranchiseTitleOut("item:" + t.Id.ToString("N"), t.Type, t.Name, t.Released, new[] { t.Id }));
        var all = titles.Concat(added).OrderBy(t => t.Released is null).ThenBy(t => t.Released, StringComparer.Ordinal).ToList();
        var keys = all.Select(t => t.Key).ToHashSet();
        return new FranchiseOut(
            collectionId, plan.Kind, all,
            plan.Parts.Select(p => p with { Titles = p.Titles.Where(keys.Contains).ToList() }).Where(p => p.Titles.Count > 0).ToList(),
            plan.Orders.Select(o => o with { Titles = o.Titles.Where(keys.Contains).ToList() }).Where(o => o.Titles.Count > 0).ToList());
    }

    /// <summary>The franchise's titles as [user] may know of them: hidden ones and those people took out are left out, not called missing.</summary>
    private List<FranchiseTitleOut> Titles(KeptFranchise kept, User user, Func<Guid, bool> opens)
    {
        var limited = user.MaxParentalRatingScore is not null;
        var titles = new List<FranchiseTitleOut>();
        foreach (var t in kept.Plan!.Titles)
        {
            var here = t.Items.Where(i => _library.GetItemById(i) is not null).ToList();
            var open = here.Where(i => !kept.KeptOut.Contains(i) && opens(i)).ToList();
            if (open.Count > 0 || (here.Count == 0 && !limited))
            {
                titles.Add(new FranchiseTitleOut(t.Key, t.Type, t.Title, t.Released, open));
            }
        }

        return titles;
    }

    private User? Me() => Guid.TryParse(User.FindFirst(UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
}
