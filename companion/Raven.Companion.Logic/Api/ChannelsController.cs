using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Channels;
using Raven.Companion.Partners;

namespace Raven.Companion.Api;

/// <summary>A channel; <paramref name="Sources"/>, <paramref name="Blocks"/> and <paramref name="Users"/> (who it's granted to) only for admins, and never in the guide.</summary>
/// <param name="Automatic">Made and kept by the Companion.</param>
/// <param name="Word">What to word its name from ("family", "yours", "new", "decade:1980"; null: the name as it is).</param>
/// <param name="Personal">The caller's own: nobody else sees it, and it isn't edited.</param>
public record ChannelOut(Guid Id, string Name, int Number, IReadOnlyList<ChannelSource> Sources, ChannelMix Mix, int AlignMinutes, IReadOnlyList<ChannelBlock> Blocks, bool Everyone, IReadOnlyList<Guid> Users, DateTimeOffset UpdatedAt, bool Automatic = false, string? Word = null, bool Personal = false);

/// <summary>Whether channels are made from the library.</summary>
public record AutomaticChannels(bool On);

/// <summary>A playback on a channel, said as it starts.</summary>
/// <param name="ItemId">What's playing.</param>
/// <param name="ChannelId">The channel.</param>
/// <param name="Before">The caller's own state for it from before.</param>
public record ChannelSittingPost(Guid ItemId, Guid ChannelId, OwnState? Before);

/// <summary>Something started over on a channel.</summary>
/// <param name="ItemId">One of its titles.</param>
/// <param name="GroupId">The watch group whose watching of the channel it is (null: alone).</param>
public record ChannelStartOver(Guid ItemId, Guid? GroupId = null);

/// <summary>A channel and its programs in the asked-for time.</summary>
public record GuideChannel(ChannelOut Channel, IReadOnlyList<GuideProgram> Programs);

/// <summary>
/// The household's channels: a TV guide made from the library, watched on demand. Everyone sees
/// the channels granted to them; admins make and change them.
/// </summary>
[ApiController]
[Authorize]
[Route("Raven/Channels")]
[Produces(MediaTypeNames.Application.Json)]
public class ChannelsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly ChannelHub _channels;
    private readonly IUserManager _users;
    private readonly ChannelKeeper _keeper;
    private readonly Raven.Companion.Playlists.PlaylistSittings _sittings;
    private readonly Raven.Companion.Watched.WatchedQueue _watched;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="ChannelsController"/> class.</summary>
    public ChannelsController(ChannelHub channels, IUserManager users, ChannelKeeper keeper, Raven.Companion.Playlists.PlaylistSittings sittings, Raven.Companion.Watched.WatchedQueue watched, TimeProvider time)
    {
        _keeper = keeper;
        _sittings = sittings;
        _watched = watched;
        _time = time;
        _channels = channels;
        _users = users;
    }

    /// <summary>The channels the caller can watch.</summary>
    [HttpGet]
    public ActionResult<IReadOnlyList<ChannelOut>> List() =>
        Run<IReadOnlyList<ChannelOut>>((me, admin) => _channels.List(me, admin).Select(c => Out(c, admin)).ToList());

    /// <summary>The guide from <paramref name="fromMs"/> to <paramref name="toMs"/> (Unix milliseconds), as the caller would watch it alone or with <paramref name="groupId"/>.</summary>
    [HttpGet("Guide")]
    public ActionResult<IReadOnlyList<GuideChannel>> Guide([FromQuery] long fromMs, [FromQuery] long toMs, [FromQuery] Guid? groupId = null) =>
        Run<IReadOnlyList<GuideChannel>>((me, admin) => _channels.Guide(me, admin, DateTimeOffset.FromUnixTimeMilliseconds(fromMs), DateTimeOffset.FromUnixTimeMilliseconds(toMs), groupId)
            .Select(g => new GuideChannel(Out(g.Channel, false), g.Programs)).ToList());

    /// <summary>
    /// Tuning in: what's on now, or at <paramref name="fromMs"/> (Unix milliseconds), as the caller is to see it. Once it has ended, the next one:
    /// after the program that began at <paramref name="afterMs"/>, having <paramref name="finished"/> the title it played. None when there's nothing for them.
    /// </summary>
    [HttpGet("{id}/Tune")]
    public ActionResult<IReadOnlyList<GuideProgram>> Tune([FromRoute] Guid id, [FromQuery] long? fromMs = null, [FromQuery] long? afterMs = null, [FromQuery] Guid? finished = null) =>
        Run<IReadOnlyList<GuideProgram>>((me, admin) => _channels.Tune(id, me, admin, At(fromMs), At(afterMs), finished) is { } program ? new[] { program } : Array.Empty<GuideProgram>());

    /// <summary>What the caller has a place in on their channels, alone or with <paramref name="groupId"/>.</summary>
    [HttpGet("Places")]
    public ActionResult<IReadOnlyList<ChannelPlace>> Places([FromQuery] Guid? groupId = null) => Run((me, admin) => _channels.Places(me, admin, groupId));

    /// <summary>A show, film series or list starts from its beginning again for the caller on this channel (nowhere else, and for nobody else).</summary>
    [HttpPost("{id}/StartOver")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult StartOver([FromRoute] Guid id, [FromBody] ChannelStartOver body)
    {
        var result = Run((me, admin) =>
        {
            _channels.StartOver(me, admin, new ChannelUse(id, body.GroupId), body.ItemId);
            return true;
        });
        return result.Result ?? NoContent();
    }

    /// <summary>Whether channels are made from the library.</summary>
    [HttpGet("Automatic")]
    public ActionResult<AutomaticChannels> Automatic() => Run((_, _) => new AutomaticChannels(_keeper.On));

    /// <summary>Turns that on, making them at once (those deleted before too), or off, removing them (admins).</summary>
    [HttpPut("Automatic")]
    public ActionResult<AutomaticChannels> SetAutomatic([FromBody] AutomaticChannels body) => Run((_, admin) =>
    {
        ChannelHub.RequireAdmin(admin);
        _keeper.Turn(body.On);
        return new AutomaticChannels(_keeper.On);
    });

    /// <summary>
    /// A playback the caller is watching on a channel (said as it starts): when it stops, their own watched
    /// state, resume point, play count and last-played date for it are put back as they were, and their
    /// place on the channel moves on if it was watched to the end.
    /// </summary>
    [HttpPost("Sitting")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public ActionResult Sitting([FromBody] ChannelSittingPost body)
    {
        if (body.Before is not { } given)
        {
            return BadRequest(Said.It("partner_own_state_before_playback_required", "Your own state from before the playback is required.").Body);
        }

        var result = Run((me, _) =>
        {
            // A Watched/Unwatched still waiting is saved first, and is what's put back afterwards.
            _sittings.OnChannel(me, body.ItemId, body.ChannelId, _watched.SaveNow(me, body.ItemId) is { } pressed ? pressed.Over(given, _time.GetUtcNow().ToUnixTimeMilliseconds()) : given);
            return true;
        });
        return result.Result ?? NoContent();
    }

    /// <summary>Makes a channel (admins).</summary>
    [HttpPost]
    public ActionResult<ChannelOut> Create([FromBody] ChannelEdit body) =>
        Run((me, admin) => Out(_channels.Create(body, me, admin), admin));

    /// <summary>Changes a channel (admins); <paramref name="startOver"/> starts every show from its beginning.</summary>
    [HttpPost("{id}")]
    public ActionResult<ChannelOut> Update([FromRoute] Guid id, [FromBody] ChannelEdit body, [FromQuery] bool startOver = false) =>
        Run((me, admin) => Out(_channels.Update(id, body, admin, startOver), admin));

    /// <summary>Deletes a channel (admins).</summary>
    [HttpDelete("{id}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult Delete([FromRoute] Guid id)
    {
        var result = Run((me, admin) =>
        {
            _channels.Delete(id, admin);
            return true;
        });
        return result.Result ?? NoContent();
    }

    private static DateTimeOffset? At(long? ms) => ms is { } at ? DateTimeOffset.FromUnixTimeMilliseconds(at) : null;

    private static ChannelOut Out(StoredChannel c, bool admin) =>
        new(c.Id, c.Name, c.Number, admin ? c.Sources : Array.Empty<ChannelSource>(), c.Mix, c.AlignMinutes, admin ? c.Blocks : Array.Empty<ChannelBlock>(), c.Everyone, admin ? c.Users : Array.Empty<Guid>(), c.UpdatedAt,
            c.Automatic is not null, c.Word, c.Person is not null);

    private ActionResult<T> Run<T>(Func<Guid, bool, T> action)
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(claim, out var id) ? _users.GetUserById(id) : null;
        if (user is null)
        {
            return Unauthorized();
        }

        try
        {
            return action(user.Id, user.HasPermission(PermissionKind.IsAdministrator));
        }
        catch (ChannelException e)
        {
            return e.Error switch
            {
                ChannelError.NotFound => NotFound(e.Said.Body),
                ChannelError.NotAdmin => StatusCode(StatusCodes.Status403Forbidden, e.Said.Body),
                _ => BadRequest(e.Said.Body),
            };
        }
    }
}
