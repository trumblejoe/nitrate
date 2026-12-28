using System.Net.Mime;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Franchises;

namespace Nitrate.Companion.Api;

/// <summary>The apps' Collections page: every collection with the caller's place in it (<see cref="CollectionReader"/>).</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Collections")]
[Produces(MediaTypeNames.Application.Json)]
public class CollectionsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly IUserManager _users;
    private readonly CollectionReader _reader;

    /// <summary>Initializes a new instance of the <see cref="CollectionsController"/> class.</summary>
    public CollectionsController(IUserManager users, CollectionReader reader)
    {
        _users = users;
        _reader = reader;
    }

    /// <summary>Every collection the caller can open.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<CollectionShelfOut> Shelf() => Me() is { } user ? _reader.Shelf(user) : Unauthorized();

    /// <summary>One collection: its titles, missing ones, film series and orders.</summary>
    [HttpGet("{collectionId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<CollectionOut> One([FromRoute] Guid collectionId) =>
        Me() is not { } user ? Unauthorized() : _reader.One(user, collectionId) is { } one ? one : NotFound();

    private User? Me() => Guid.TryParse(User.FindFirst(UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
}
