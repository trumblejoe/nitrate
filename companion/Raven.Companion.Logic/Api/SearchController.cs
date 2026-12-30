using System.Net.Mime;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Search;

namespace Raven.Companion.Api;

/// <summary>Search's close matches (see <see cref="TitleIndex"/>).</summary>
[ApiController]
[Authorize]
[Route("Raven/Search")]
[Produces(MediaTypeNames.Application.Json)]
public class SearchController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly TitleIndex _index;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="SearchController"/> class.</summary>
    public SearchController(TitleIndex index, IUserManager users)
    {
        _index = index;
        _users = users;
    }

    /// <summary>The films, shows, collections and people the caller can see whose names are close to <paramref name="query"/>, exact ones included.</summary>
    [HttpGet("Close")]
    public ActionResult<CloseMatchesOut> Close([FromQuery] string? query, [FromQuery] int titles = 12, [FromQuery] int people = 6, CancellationToken cancel = default)
    {
        if (!Guid.TryParse(User.FindFirst(UserIdClaim)?.Value, out var userId) || _users.GetUserById(userId) is not { } user)
        {
            return Forbid();
        }

        return _index.Find(user, query, Math.Clamp(titles, 0, 40), Math.Clamp(people, 0, 20), cancel);
    }
}
