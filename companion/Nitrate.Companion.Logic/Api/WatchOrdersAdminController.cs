using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.WatchOrders;

namespace Nitrate.Companion.Api;

/// <summary>Turning watch orders on or off.</summary>
public record DeskPost(bool On);

/// <summary>One order's marks; those left out stay as they are.</summary>
public record DeskOrderPost(string Name, bool? Recommended = null, bool? ShowMissing = null);

/// <summary>A show's name here; null takes the pair away.</summary>
public record ShowNamePost(string Listed, string? Here = null);

/// <summary>A film or show to put in a list.</summary>
/// <param name="Line">Its line there: "movie: …" or "@ Show (2014)".</param>
/// <param name="Name">Its name.</param>
/// <param name="Year">When it came out.</param>
/// <param name="Seasons">A show's seasons here; null for a film.</param>
public record ListTitle(string Line, string Name, int? Year, IReadOnlyList<ListSeason>? Seasons);

/// <summary>A season's episodes here, from the first number to the last.</summary>
public record ListSeason(int Number, int First, int Last);

/// <summary>A playlist as a new list's beginning.</summary>
/// <param name="Name">The playlist's name.</param>
/// <param name="Description">Its description.</param>
/// <param name="Lines">Its titles as lines.</param>
/// <param name="Skipped">How many of its titles a list can't hold (music, home videos).</param>
public record ListFromPlaylist(string Name, string? Description, IReadOnlyList<string> Lines, int Skipped);

/// <summary>Watch orders' settings, for admins (<see cref="WatchOrderDesk"/>); answered while they're off, so they can be turned on.</summary>
[ApiController]
[Authorize]
[Route("Nitrate/WatchOrders/Admin")]
[Produces(MediaTypeNames.Application.Json)]
public class WatchOrdersAdminController : ControllerBase
{
    private const int MostFound = 20;

    /// <summary>How long a change waits for the playlists to follow; after it, they do so by themselves.</summary>
    private static readonly TimeSpan Wait = TimeSpan.FromSeconds(15);

    private readonly IUserManager _users;
    private readonly ILibraryManager _library;
    private readonly IPlaylistManager _playlists;
    private readonly WatchOrderDesk _desk;
    private readonly WatchOrderKeeper _keeper;
    private readonly ILogger<WatchOrdersAdminController> _log;

    /// <summary>Initializes a new instance of the <see cref="WatchOrdersAdminController"/> class.</summary>
    public WatchOrdersAdminController(IUserManager users, ILibraryManager library, IPlaylistManager playlists, WatchOrderDesk desk, WatchOrderKeeper keeper, ILogger<WatchOrdersAdminController> log)
    {
        _users = users;
        _library = library;
        _playlists = playlists;
        _desk = desk;
        _keeper = keeper;
        _log = log;
    }

    /// <summary>Everything the settings show.</summary>
    [HttpGet]
    public ActionResult<DeskOut> Read() => Admin() is null ? Forbidden() : _desk.Read();

    /// <summary>Turns watch orders on or off for everyone.</summary>
    [HttpPut]
    public async Task<ActionResult<DeskOut>> Turn([FromBody] DeskPost post)
    {
        if (Admin() is null)
        {
            return Forbidden();
        }

        _desk.Turn(post.On);
        await RunAsync().ConfigureAwait(false);
        return _desk.Read();
    }

    /// <summary>Marks an order Recommended, or has admins told what it lacks.</summary>
    [HttpPut("Order")]
    public ActionResult Mark([FromBody] DeskOrderPost post) =>
        Admin() is null ? Forbidden() : _desk.Mark(post.Name, post.Recommended, post.ShowMissing) ? NoContent() : NotFound();

    /// <summary>What one order lacks: shows, episodes' numbers and a count of films.</summary>
    [HttpGet("Order")]
    public ActionResult<DeskOrderDetail> Order([FromQuery] string? name) =>
        Admin() is null ? Forbidden() : _desk.Detail(name ?? string.Empty) is { } detail ? detail : NotFound();

    /// <summary>A show in the lists goes by another name here, or no longer.</summary>
    [HttpPut("Name")]
    public async Task<ActionResult<DeskOut>> Name([FromBody] ShowNamePost post)
    {
        if (Admin() is null)
        {
            return Forbidden();
        }

        _desk.Name(post.Listed ?? string.Empty, post.Here);
        await RunAsync().ConfigureAwait(false);
        return _desk.Read();
    }

    /// <summary>One of the admins' own lists, to edit.</summary>
    [HttpGet("Own")]
    public ActionResult<OwnListOut> Own([FromQuery] string? name) =>
        Admin() is null ? Forbidden() : _desk.Own(name ?? string.Empty) is { } list ? list : NotFound();

    /// <summary>Changes a list of their own, or with [made] makes one.</summary>
    [HttpPut("Own")]
    public async Task<ActionResult> Save([FromBody] OwnListOut list, [FromQuery] bool made = false, CancellationToken cancellationToken = default)
    {
        if (Admin() is null)
        {
            return Forbidden();
        }

        try
        {
            await _desk.SaveAsync(new OwnListOut(list.Name ?? string.Empty, list.Description, list.Lines ?? []), made, cancellationToken).ConfigureAwait(false);
        }
        catch (SaidException e)
        {
            return BadRequest(e.Said.Body);
        }

        await RunAsync().ConfigureAwait(false);
        return NoContent();
    }

    /// <summary>Deletes a list of their own; playlists made from it stay.</summary>
    [HttpDelete("Own")]
    public ActionResult Delete([FromQuery] string? name) => Admin() is null ? Forbidden() : _desk.Delete(name ?? string.Empty) ? NoContent() : NotFound();

    /// <summary>Films and shows whose name has [term] in it, as a list's lines.</summary>
    [HttpGet("Titles")]
    public ActionResult<IReadOnlyList<ListTitle>> Titles([FromQuery] string? term)
    {
        if (Admin() is not { } user)
        {
            return Forbidden();
        }

        if (string.IsNullOrWhiteSpace(term))
        {
            return Ok(Array.Empty<ListTitle>());
        }

        return Ok(_library.GetItemList(new InternalItemsQuery(user)
            {
                SearchTerm = term.Trim(),
                IncludeItemTypes = [BaseItemKind.Series, BaseItemKind.Movie],
                IsVirtualItem = false,
                Recursive = true,
                Limit = MostFound,
            })
            .Select(i => i switch
            {
                Series s => new ListTitle(ListLines.Show(s), s.Name, s.PremiereDate?.Year ?? s.ProductionYear, Seasons(s)),
                Movie m => new ListTitle(ListLines.Movie(m), m.Name, m.ProductionYear ?? m.PremiereDate?.Year, null),
                _ => null,
            })
            .OfType<ListTitle>().DistinctBy(t => t.Line).ToList());
    }

    /// <summary>One of the caller's own playlists as a list's lines; nothing is saved yet.</summary>
    [HttpGet("FromPlaylist")]
    public ActionResult<ListFromPlaylist> FromPlaylist([FromQuery] Guid id)
    {
        if (Admin() is not { } user)
        {
            return Forbidden();
        }

        if (_playlists.GetPlaylists(user.Id).FirstOrDefault(p => p.Id == id && p.OwnerUserId == user.Id) is not { } playlist)
        {
            return NotFound();
        }

        var items = playlist.LinkedChildren.Select(c => c.ItemId is { } item ? _library.GetItemById(item) : null).SelectMany(i => i switch
        {
            Series s => Episodes(s).Where(e => e.ParentIndexNumber > 0),
            Season s => Episodes(s),
            null => Enumerable.Empty<BaseItem>(),
            _ => [i],
        });
        var (lines, skipped) = ListLines.From(items, series => _library.GetItemById(series) as Series);
        return new ListFromPlaylist(playlist.Name, playlist.Overview, lines, skipped);
    }

    /// <summary>Has the playlists follow a change, waiting for them only so long.</summary>
    private async Task RunAsync()
    {
        var run = Task.Run(async () =>
        {
            try
            {
                await _keeper.RunAsync(CancellationToken.None).ConfigureAwait(false);
            }
            catch (Exception e)
            {
                _log.LogWarning(e, "The watch orders couldn't be updated after a change.");
            }
        });
        await Task.WhenAny(run, Task.Delay(Wait)).ConfigureAwait(false);
    }

    private List<Episode> Episodes(BaseItem parent) =>
        _library.GetItemList(new InternalItemsQuery { AncestorIds = [parent.Id], IncludeItemTypes = [BaseItemKind.Episode], IsVirtualItem = false, Recursive = true })
            .OfType<Episode>().OrderBy(e => e.ParentIndexNumber).ThenBy(e => e.IndexNumber).ToList();

    private List<ListSeason> Seasons(Series series) =>
        Episodes(series).Where(e => e.ParentIndexNumber is not null && e.IndexNumber is not null).GroupBy(e => e.ParentIndexNumber!.Value)
            .Select(g => new ListSeason(g.Key, g.Min(e => e.IndexNumber!.Value), g.Max(e => e.IndexNumberEnd ?? e.IndexNumber!.Value))).ToList();

    private ActionResult Forbidden() => StatusCode(StatusCodes.Status403Forbidden);

    private User? Admin() =>
        Guid.TryParse(User.FindFirst("Jellyfin-UserId")?.Value, out var id) && _users.GetUserById(id) is { } user && user.HasPermission(PermissionKind.IsAdministrator) ? user : null;
}
