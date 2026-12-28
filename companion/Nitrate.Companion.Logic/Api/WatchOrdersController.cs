using System.Net.Mime;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.WatchOrders;

namespace Nitrate.Companion.Api;

/// <summary>Following a watch order, or stopping (which deletes the caller's playlist of it).</summary>
/// <param name="Id">The order's id.</param>
/// <param name="On">Whether to follow it.</param>
public record FollowPost(string Id, bool On = true);

/// <summary>How the caller's playlists begin.</summary>
/// <param name="StartAtNext">At their next unwatched title, rather than whole.</param>
public record OrderPlaylistsPost(bool StartAtNext);

/// <summary>Watch orders: which there are, who follows them, and what Jellyfin's playlists can't hold (<see cref="WatchOrderKeeper"/>).</summary>
[ApiController]
[Authorize]
[Route("Nitrate/WatchOrders")]
[Produces(MediaTypeNames.Application.Json)]
public class WatchOrdersController : ControllerBase
{
    private readonly IUserManager _users;
    private readonly ILibraryManager _library;
    private readonly WatchOrderKeeper _keeper;
    private readonly OrderLists _lists;

    /// <summary>Initializes a new instance of the <see cref="WatchOrdersController"/> class.</summary>
    public WatchOrdersController(IUserManager users, ILibraryManager library, WatchOrderKeeper keeper, OrderLists lists)
    {
        _users = users;
        _library = library;
        _keeper = keeper;
        _lists = lists;
    }

    /// <summary>The orders the caller could follow; with [collectionId], those of that collection's titles.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<IReadOnlyList<OrderOut>> Orders([FromQuery] Guid? collectionId = null)
    {
        if (Me() is not { } user)
        {
            return Unauthorized();
        }

        if (collectionId is not { } id)
        {
            return Ok(_keeper.Orders(user.Id));
        }

        return _library.GetItemById<BoxSet>(id, user) is { } set ? Ok(_keeper.Orders(user.Id, set.GetLinkedChildren().Select(c => c.Id).ToHashSet())) : NotFound();
    }

    /// <summary>Follows an order, or stops.</summary>
    [HttpPut("Following")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<OrderOut>> Follow([FromBody] FollowPost post, CancellationToken cancellationToken) =>
        Me() is not { } user ? Unauthorized()
        : await _keeper.FollowAsync(user.Id, post.Id ?? string.Empty, post.On, cancellationToken).ConfigureAwait(false) is { } order ? order : NotFound();

    /// <summary>How the caller's playlists begin.</summary>
    [HttpGet("Playlists")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<OrderPlaylistsPost> Playlists() => Me() is { } user ? new OrderPlaylistsPost(_keeper.StartsAtNext(user.Id)) : Unauthorized();

    /// <summary>The cover that comes with an order (text and shapes, no artwork). Pictures are asked for without an account, as Jellyfin's are.</summary>
    [HttpGet("Cover")]
    [AllowAnonymous]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Cover([FromQuery] string? id)
    {
        if (_lists.Find(id) is not { } list || _lists.Cover(list) is not { } path)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "public, max-age=86400";
        return PhysicalFile(path, "image/jpeg");
    }

    /// <summary>How the caller's playlists begin, from now on.</summary>
    [HttpPut("Playlists")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public async Task<ActionResult> Playlists([FromBody] OrderPlaylistsPost post, CancellationToken cancellationToken)
    {
        if (Me() is not { } user)
        {
            return Unauthorized();
        }

        await _keeper.StartAtNextAsync(user.Id, post.StartAtNext, cancellationToken).ConfigureAwait(false);
        return NoContent();
    }

    /// <summary>Which of the caller's playlists are Recommended, the breaks in them and, for admins, how many titles they lack.</summary>
    [HttpGet("Guides")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<IReadOnlyList<PlaylistGuide>> Guides() =>
        Me() is { } user ? Ok(_keeper.Guides(user.Id, User.IsInRole("Administrator"))) : Unauthorized();

    private User? Me() => Guid.TryParse(User.FindFirst("Jellyfin-UserId")?.Value, out var id) ? _users.GetUserById(id) : null;
}
