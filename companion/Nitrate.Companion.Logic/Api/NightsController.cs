using System.Net.Mime;
using System.Security.Cryptography;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Nights;
using Nitrate.Companion.Partners;

namespace Nitrate.Companion.Api;

/// <summary>Start a movie night, with what guests may add.</summary>
/// <param name="Rules">Guest rules (null: guests may join but add nothing until the host allows a library).</param>
public record NightPost(GuestRules? Rules = null);

/// <summary>Accounts (by id).</summary>
/// <param name="UserIds">The accounts.</param>
public record NightPeoplePost(IReadOnlyList<Guid> UserIds);

/// <summary>Titles (by id).</summary>
/// <param name="ItemIds">The films and episodes.</param>
public record NightItemsPost(IReadOnlyList<Guid> ItemIds);

/// <summary>The titles a host would deal from, and how much having watched one before keeps it out.</summary>
/// <param name="ItemIds">The films and episodes.</param>
/// <param name="Watched">unwatched_only, mostly_unwatched or rewatches (none: mostly unwatched).</param>
public record NightNarrowPost(IReadOnlyList<Guid> ItemIds, string? Watched);

/// <summary>One title, and whether it's up (queue votes).</summary>
/// <param name="ItemId">The film, show or episode.</param>
/// <param name="Up">Up, or taking the vote back.</param>
public record NightItemPost(Guid ItemId, bool Up = true);

/// <summary>An answer to an ask to join.</summary>
/// <param name="Join">Yes or no.</param>
public record NightAnswerPost(bool Join);

/// <summary>A guest's first name.</summary>
/// <param name="Name">Their first name.</param>
public record GuestJoinPost(string Name);

/// <summary>A guest's action.</summary>
/// <param name="Guest">The guest's own id on this night.</param>
/// <param name="ItemId">The title.</param>
/// <param name="Up">Up, or taking it back.</param>
public record GuestPost(Guid Guest, Guid ItemId, bool Up = true);

/// <summary>A guest who just joined: their own id (kept by their browser) and the night.</summary>
/// <param name="Guest">Their id on this night.</param>
/// <param name="Night">The night as they see it.</param>
public record GuestJoined(Guid Guest, GuestView Night);

/// <summary>
/// Movie nights (<see cref="MovieNights"/>): the accounts' calls under <c>/Nitrate/Nights</c>, and the
/// guests' page and calls under <c>/Nitrate/Night/{code}</c>, open (no account) and reached only by
/// the night's random code; anything wrong there answers the same "ended" as a night that's over.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate")]
[Produces(MediaTypeNames.Application.Json)]
public class NightsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private const string DeviceIdClaim = "Jellyfin-DeviceId";
    private readonly MovieNights _nights;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="NightsController"/> class.</summary>
    public NightsController(MovieNights nights, IUserManager users)
    {
        _nights = nights;
        _users = users;
    }

    /// <summary>The nights the caller hosts, is in, or is asked to join.</summary>
    [HttpGet("Nights")]
    public ActionResult<IReadOnlyList<NightView>> Mine() => Run(me => _nights.Mine(me));

    /// <summary>Starts a night on the caller's device (ending any other of theirs).</summary>
    [HttpPost("Nights")]
    public ActionResult<NightView> Start([FromBody] NightPost? body) => Run(me => _nights.Start(me, User.Claims.FirstOrDefault(c => c.Type == DeviceIdClaim)?.Value ?? string.Empty, body?.Rules));

    /// <summary>One night.</summary>
    [HttpGet("Nights/{id}")]
    public ActionResult<NightView> Get([FromRoute] Guid id) => Run(me => _nights.Get(me, id));

    /// <summary>The host: who's here of the accounts on this device.</summary>
    [HttpPost("Nights/{id}/Here")]
    public ActionResult<NightView> Here([FromRoute] Guid id, [FromBody] NightPeoplePost body) => Run(me => _nights.SetHere(me, id, body.UserIds ?? Array.Empty<Guid>()));

    /// <summary>The host: ask people from their watch groups to join from their phones.</summary>
    [HttpPost("Nights/{id}/Ask")]
    public ActionResult<NightView> Ask([FromRoute] Guid id, [FromBody] NightPeoplePost body) => Run(me => _nights.Ask(me, id, body.UserIds ?? Array.Empty<Guid>()));

    /// <summary>Someone asked: join, or not.</summary>
    [HttpPost("Nights/{id}/Answer")]
    public ActionResult Answer([FromRoute] Guid id, [FromBody] NightAnswerPost body)
    {
        var r = Run(me => _nights.Answer(me, id, body.Join));
        return r.Result ?? (r.Value is null ? NoContent() : Ok(r.Value));
    }

    /// <summary>Someone in it leaves.</summary>
    [HttpPost("Nights/{id}/Leave")]
    public ActionResult Leave([FromRoute] Guid id) => Done(me => _nights.Leave(me, id));

    /// <summary>The host: of these, what nobody else here has watched and everyone here can open.</summary>
    [HttpPost("Nights/{id}/Narrow")]
    public ActionResult<NarrowedDeal> Narrow([FromRoute] Guid id, [FromBody] NightNarrowPost body) =>
        Run(me => _nights.Narrow(me, id, (body.ItemIds ?? Array.Empty<Guid>()).Take(400).ToList(), WatchedRule(body.Watched)));

    /// <summary>The apps' name for a <see cref="WatchedBefore"/> (unwatched_only, mostly_unwatched, rewatches); unknown or none: mostly unwatched.</summary>
    private static WatchedBefore WatchedRule(string? name) => name switch
    {
        "unwatched_only" => WatchedBefore.UnwatchedOnly,
        "rewatches" => WatchedBefore.RewatchesWelcome,
        _ => WatchedBefore.MostlyUnwatched,
    };

    /// <summary>The host: tonight's three (votes start again).</summary>
    [HttpPost("Nights/{id}/Picks")]
    public ActionResult<NightView> Picks([FromRoute] Guid id, [FromBody] NightItemsPost body) => Run(me => _nights.SetPicks(me, id, body.ItemIds ?? Array.Empty<Guid>()));

    /// <summary>A vote for one of the three.</summary>
    [HttpPost("Nights/{id}/Vote")]
    public ActionResult<NightView> Vote([FromRoute] Guid id, [FromBody] NightItemPost body) => Run(me => _nights.Vote(me, id, body.ItemId));

    /// <summary>Adds a title to tonight's queue.</summary>
    [HttpPost("Nights/{id}/Queue")]
    public ActionResult<NightView> Add([FromRoute] Guid id, [FromBody] NightItemPost body) => Run(me => _nights.Add(me, id, body.ItemId));

    /// <summary>Votes a queued title up (or takes it back).</summary>
    [HttpPost("Nights/{id}/Queue/Up")]
    public ActionResult<NightView> Up([FromRoute] Guid id, [FromBody] NightItemPost body) => Run(me => _nights.Up(me, id, body.ItemId, body.Up));

    /// <summary>The host: takes a title out of the queue.</summary>
    [HttpDelete("Nights/{id}/Queue/{itemId}")]
    public ActionResult<NightView> RemoveQueued([FromRoute] Guid id, [FromRoute] Guid itemId) => Run(me => _nights.RemoveQueued(me, id, itemId));

    /// <summary>The host: removes a guest, with what they added and their votes.</summary>
    [HttpDelete("Nights/{id}/Guests/{guestId}")]
    public ActionResult<NightView> RemoveGuest([FromRoute] Guid id, [FromRoute] Guid guestId) => Run(me => _nights.RemoveGuest(me, id, guestId));

    /// <summary>The host: what guests may add, and whether they may join now.</summary>
    [HttpPut("Nights/{id}/Rules")]
    public ActionResult<NightView> Rules([FromRoute] Guid id, [FromBody] GuestRules body) => Run(me => _nights.SetRules(me, id, body));

    /// <summary>The host ends it for everyone.</summary>
    [HttpDelete("Nights/{id}")]
    public ActionResult End([FromRoute] Guid id) => Done(me => _nights.End(me, id));

    // ---- Guests (no account) ----

    /// <summary>The guest page (plain HTML, everything inline, nothing from anywhere else).</summary>
    [HttpGet("Night/{code}")]
    [AllowAnonymous]
    [Produces(MediaTypeNames.Text.Html)]
    public ContentResult Page([FromRoute] string code)
    {
        var nonce = Convert.ToBase64String(RandomNumberGenerator.GetBytes(16));
        Response.Headers["Content-Security-Policy"] = $"default-src 'none'; script-src 'nonce-{nonce}'; style-src 'nonce-{nonce}'; img-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
        Response.Headers["Referrer-Policy"] = "no-referrer";
        Response.Headers["Cache-Control"] = "no-store";
        Response.Headers["X-Robots-Tag"] = "noindex, nofollow";
        return new ContentResult { ContentType = "text/html; charset=utf-8", Content = GuestPage.Html(nonce) };
    }

    /// <summary>The night as a guest sees it (<paramref name="guest"/>: their id, once joined).</summary>
    [HttpGet("Night/{code}/State")]
    [AllowAnonymous]
    public ActionResult<GuestView> GuestState([FromRoute] string code, [FromQuery] Guid? guest) => Guest(() => _nights.GuestGet(code, guest));

    /// <summary>A guest joins with their first name.</summary>
    [HttpPost("Night/{code}/Join")]
    [AllowAnonymous]
    public ActionResult<GuestJoined> GuestJoin([FromRoute] string code, [FromBody] GuestJoinPost body) => Guest(() =>
    {
        var (id, view) = _nights.GuestJoin(code, body.Name);
        return new GuestJoined(id, view);
    });

    /// <summary>A guest searches what they may add.</summary>
    [HttpGet("Night/{code}/Search")]
    [AllowAnonymous]
    public ActionResult<IReadOnlyList<NightTitle>> GuestSearch([FromRoute] string code, [FromQuery] Guid guest, [FromQuery] string? q) => Guest(() => _nights.GuestSearch(code, guest, q ?? string.Empty));

    /// <summary>A guest adds a title to tonight's queue.</summary>
    [HttpPost("Night/{code}/Add")]
    [AllowAnonymous]
    public ActionResult<GuestView> GuestAdd([FromRoute] string code, [FromBody] GuestPost body) => Guest(() => _nights.GuestAdd(code, body.Guest, body.ItemId));

    /// <summary>A guest votes a queued title up (or takes it back).</summary>
    [HttpPost("Night/{code}/Up")]
    [AllowAnonymous]
    public ActionResult<GuestView> GuestUp([FromRoute] string code, [FromBody] GuestPost body) => Guest(() => _nights.GuestUp(code, body.Guest, body.ItemId, body.Up));

    /// <summary>A guest votes for one of tonight's three.</summary>
    [HttpPost("Night/{code}/Vote")]
    [AllowAnonymous]
    public ActionResult<GuestView> GuestVote([FromRoute] string code, [FromBody] GuestPost body) => Guest(() => _nights.GuestVote(code, body.Guest, body.ItemId));

    private static ActionResult<T> Guest<T>(Func<T> action)
    {
        try
        {
            return action();
        }
        catch (PartnerException e)
        {
            // A wrong code and an ended night read alike.
            return e.Error == PartnerError.NotFound ? new NotFoundObjectResult(MovieNights.Ended.Body) : new BadRequestObjectResult(e.Said.Body);
        }
    }

    private Guid? Me()
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        return Guid.TryParse(claim, out var id) && _users.GetUserById(id) is not null ? id : null;
    }

    private ActionResult<T> Run<T>(Func<Guid, T> action)
    {
        if (Me() is not { } me)
        {
            return Unauthorized();
        }

        try
        {
            return action(me);
        }
        catch (PartnerException e)
        {
            return e.Error == PartnerError.NotFound ? NotFound(e.Said.Body) : BadRequest(e.Said.Body);
        }
    }

    private ActionResult Done(Action<Guid> action)
    {
        var result = Run(me =>
        {
            action(me);
            return true;
        });
        return result.Result ?? NoContent();
    }
}
