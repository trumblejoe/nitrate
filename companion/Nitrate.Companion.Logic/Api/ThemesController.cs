using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Themes;

namespace Nitrate.Companion.Api;

/// <summary>A title's theme song.</summary>
/// <param name="OwnerId">Whose song it is (an episode's is its show's): the same song for the same owner.</param>
/// <param name="State"><c>kept</c>, <c>pending</c>, <c>original</c> or <c>none</c> (<see cref="ThemeKeeper.State"/>).</param>
/// <param name="PlayFromMs">Where the kept song is played from, each time round: after a service's logo at its start.</param>
public record ThemeOut(string OwnerId, string State, long PlayFromMs = 0);

/// <summary>Theme songs kept by the Companion, so details pages never wake a media disk for them.</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Themes")]
public class ThemesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly ThemeKeeper _themes;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="ThemesController"/> class.</summary>
    public ThemesController(ThemeKeeper themes, ILibraryManager library, IUserManager users)
    {
        _themes = themes;
        _library = library;
        _users = users;
    }

    /// <summary>Whether there is a theme song for [itemId], told without waking a media disk; 404 for a title the caller can't see.</summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<ThemeOut> One([FromRoute] Guid itemId)
    {
        if (Visible(itemId) is not { } item)
        {
            return NotFound();
        }

        var owner = ThemeKeeper.OwnerOf(item);
        var state = _themes.Ask(owner);
        return Ok(new ThemeOut(owner.ToString("N"), state.ToString().ToLowerInvariant(), state == ThemeKeeper.State.Kept ? _themes.PlayFromMs(owner) : 0));
    }

    /// <summary>The kept song itself (AAC in MP4); 404 when none is kept.</summary>
    [HttpGet("{itemId}/Song")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Song([FromRoute] Guid itemId) =>
        Visible(itemId) is { } item && _themes.SongPath(ThemeKeeper.OwnerOf(item)) is { } path
            ? PhysicalFile(path, "audio/mp4", enableRangeProcessing: true)
            : NotFound();

    private BaseItem? Visible(Guid itemId)
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        return user != null && _library.GetItemById(itemId) is { } item && item.IsVisibleStandalone(user) ? item : null;
    }
}
