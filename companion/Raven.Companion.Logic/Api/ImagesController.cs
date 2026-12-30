using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Dto;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Images;

namespace Raven.Companion.Api;

/// <summary>
/// Library images overview (admins): every film, show, season, episode and collection's images,
/// their files' sizes, and what's missing, small, the wrong shape or gone, by the app's guide.
/// </summary>
[ApiController]
[Authorize]
[Route("Raven/Images")]
[Produces(MediaTypeNames.Application.Json)]
public class ImagesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";

    /// <summary>Kinds always looked at (besides those the app names in its expectations).</summary>
    private static readonly BaseItemKind[] DefaultKinds = { BaseItemKind.Movie, BaseItemKind.Series, BaseItemKind.Season, BaseItemKind.Episode, BaseItemKind.BoxSet, BaseItemKind.MusicVideo, BaseItemKind.Video };

    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly ImageFiles _files;
    private readonly ImageSources _sources;

    /// <summary>Initializes a new instance of the <see cref="ImagesController"/> class.</summary>
    public ImagesController(ILibraryManager library, IUserManager users, ImageFiles files, ImageSources sources)
    {
        _library = library;
        _users = users;
        _files = files;
        _sources = sources;
    }

    /// <summary>The overview of one library's images (or every library's), by the guide in the body.</summary>
    [HttpPost("Overview")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<ImageOverview>> Overview([FromBody] ImageOverviewPost post, CancellationToken cancellationToken)
    {
        if (NotAdmin(out var user) is { } refused)
        {
            return refused;
        }

        var kinds = DefaultKinds.ToHashSet();
        foreach (var name in post.Expected?.Keys ?? Enumerable.Empty<string>())
        {
            if (Enum.TryParse<BaseItemKind>(name, true, out var kind))
            {
                kinds.Add(kind);
            }
        }

        return await Task.Run(
            () =>
            {
                var items = _library.GetItemList(new InternalItemsQuery(user)
                {
                    IncludeItemTypes = kinds.ToArray(),
                    Recursive = true,
                    IsVirtualItem = false,
                    ParentId = post.LibraryId ?? Guid.Empty,
                    DtoOptions = new DtoOptions(false) { EnableImages = true },
                });
                var survey = items.Select(Of).Where(_ => !cancellationToken.IsCancellationRequested);
                return Ok(ImageSurvey.Run(survey, post, _files.Of));
            },
            cancellationToken).ConfigureAwait(false);
    }

    /// <summary>The image providers: sizes TMDb's plugin shrinks to, and whether each answers for a few titles. Changes nothing.</summary>
    [HttpGet("Providers")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<ImageProvidersCheck>> Providers(CancellationToken cancellationToken) =>
        NotAdmin(out _) is { } refused ? refused : await _sources.CheckAsync(cancellationToken).ConfigureAwait(false);

    /// <summary>Has TMDb's plugin fetch this kind of picture at its original size from now on.</summary>
    [HttpPost("Providers/FullSize")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public ActionResult FullSize([FromQuery] string kind)
    {
        if (NotAdmin(out _) is { } refused)
        {
            return refused;
        }

        try
        {
            _sources.FetchOriginal(kind);
            return NoContent();
        }
        catch (SaidException e)
        {
            return Conflict(e.Said.Body);
        }
    }

    /// <summary>Saved logos as small as TMDb's shrunken ones, in one library or all.</summary>
    [HttpGet("ShrunkLogos")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<ShrunkLogo>> ShrunkLogos([FromQuery] Guid? libraryId) =>
        NotAdmin(out _) is { } refused ? refused : Ok(_sources.ShrunkLogos(libraryId));

    /// <summary>Replaces one title's shrunken logo with the original of the same picture.</summary>
    [HttpPost("ShrunkLogos/{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<RestoredLogo>> Restore([FromRoute] Guid itemId, CancellationToken cancellationToken)
    {
        if (NotAdmin(out var user) is { } refused)
        {
            return refused;
        }

        if (_library.GetItemById<BaseItem>(itemId, user!.Id) is not { } item)
        {
            return NotFound();
        }

        try
        {
            return new RestoredLogo(await _sources.RestoreAsync(item, cancellationToken).ConfigureAwait(false));
        }
        catch (SaidException e)
        {
            return Conflict(e.Said.Body);
        }
    }

    /// <summary>The refusal for anyone but an administrator, or null and who's asking.</summary>
    private ActionResult? NotAdmin(out Jellyfin.Database.Implementations.Entities.User? user)
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        user = Guid.TryParse(claim, out var id) ? _users.GetUserById(id) : null;
        return user is null ? Unauthorized() : user.HasPermission(PermissionKind.IsAdministrator) ? null : StatusCode(StatusCodes.Status403Forbidden);
    }

    private static SurveyItem Of(BaseItem item)
    {
        var images = item.ImageInfos
            .Where(i => i.Type != MediaBrowser.Model.Entities.ImageType.Chapter && !string.IsNullOrEmpty(i.Path))
            .GroupBy(i => i.Type)
            .SelectMany(g => g.Select((i, index) => new SurveyImage(i.Type.ToString(), index, i.Path, i.Width, i.Height, i.IsLocalFile, i.DateModified)))
            .ToList();
        return item switch
        {
            Episode e => new SurveyItem(item.Id, item.Name ?? string.Empty, "Episode", e.SeriesName, e.ParentIndexNumber, e.IndexNumber, images),
            Season s => new SurveyItem(item.Id, item.Name ?? string.Empty, "Season", s.SeriesName, s.IndexNumber, null, images),
            _ => new SurveyItem(item.Id, item.Name ?? string.Empty, item.GetBaseItemKind().ToString(), null, null, null, images),
        };
    }
}
