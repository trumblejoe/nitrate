using System.Net.Mime;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Cutouts;

namespace Nitrate.Companion.Api;

/// <summary>One cutout as the apps see it.</summary>
/// <param name="Id">Its id (its picture: GET /Nitrate/Cutouts/{itemId}/{id}).</param>
/// <param name="Kind">"backdrop" or "frame".</param>
/// <param name="Width">Pixels across.</param>
/// <param name="Height">Pixels down.</param>
/// <param name="Place">For a frame: where it stands in its scene (GET /Nitrate/Cutouts/{itemId}/{id}/scene, the frame blurred and darkened), as fractions of the scene; null without one.</param>
public record CutoutOut(string Id, string Kind, int Width, int Height, ScenePlace? Place = null);

/// <summary>A title's cutouts.</summary>
/// <param name="Cutouts">Best first; frames only from what the caller has watched.</param>
/// <param name="Making">Whether they're on the list for the overnight work (ask again another day).</param>
public record CutoutsOut(IReadOnlyList<CutoutOut> Cutouts, bool Making);

/// <summary>
/// Title themes' cutouts (feature <c>cutouts</c>): a show's or film's characters cut out of its own
/// backdrops and frames on the server, made overnight after an app first asks.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Cutouts")]
[Produces(MediaTypeNames.Application.Json)]
public class CutoutsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private static DateTimeOffset _tidied = DateTimeOffset.MinValue;

    private readonly CutoutMaker _maker;
    private readonly CutoutStore _store;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="CutoutsController"/> class.</summary>
    public CutoutsController(CutoutMaker maker, CutoutStore store, ILibraryManager library, IUserManager users)
    {
        _maker = maker;
        _store = store;
        _library = library;
        _users = users;
    }

    /// <summary>
    /// The cutouts of the show or film [itemId] (an episode or season gives its show's); puts it on the
    /// overnight list when there are none yet or its pictures changed.
    /// </summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<CutoutsOut> Get([FromRoute] Guid itemId)
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        if (!Guid.TryParse(claim, out var userId) || _users.GetUserById(userId) is not { } user)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(itemId);
        if (item == null || !item.IsVisibleStandalone(user) || _maker.OwnerOf(item) is not { } owner)
        {
            return NotFound();
        }

        TidyNowAndThen();
        var (cutouts, making) = _maker.For(owner, user);
        return Ok(new CutoutsOut(cutouts.Select(c => new CutoutOut(c.Id, c.Kind, c.Width, c.Height, c.Place)).ToList(), making));
    }

    /// <summary>
    /// A cutout's picture (WebP or PNG with transparency). Open to any caller, as the server's own
    /// images are: its id is new and random each time it's made, and only the list above names it.
    /// </summary>
    [HttpGet("{itemId}/{cutoutId}")]
    [AllowAnonymous]
    [Produces("image/webp", "image/png")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Picture([FromRoute] Guid itemId, [FromRoute] string cutoutId)
    {
        if (_maker.FileOf(cutoutId) is not { } path)
        {
            return NotFound();
        }

        // A cutout never changes under its id (one made again gets a new id).
        Response.Headers.CacheControl = "public, max-age=31536000, immutable";
        return PhysicalFile(path, path.EndsWith(".webp", StringComparison.Ordinal) ? "image/webp" : "image/png");
    }

    /// <summary>A frame cutout's scene: the frame it was cut from, blurred and darkened (JPEG). Open to any caller, like the picture.</summary>
    [HttpGet("{itemId}/{cutoutId}/scene")]
    [AllowAnonymous]
    [Produces("image/jpeg")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Scene([FromRoute] Guid itemId, [FromRoute] string cutoutId)
    {
        if (_maker.SceneOf(cutoutId) is not { } path)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "public, max-age=31536000, immutable";
        return PhysicalFile(path, "image/jpeg");
    }

    /// <summary>Once a day, forgets the cutouts of titles no longer in the library.</summary>
    private void TidyNowAndThen()
    {
        var now = DateTimeOffset.UtcNow;
        if (now - _tidied < TimeSpan.FromDays(1))
        {
            return;
        }

        _tidied = now;
        var present = _library.GetItemIds(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
        });
        _store.KeepOnly(present.ToHashSet());
    }
}
