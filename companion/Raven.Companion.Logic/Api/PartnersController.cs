using System.Net.Mime;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Partners;

namespace Raven.Companion.Api;

/// <summary>Whether the caller is private: by their own choice, or an admin's.</summary>
public record PrivacyOut(bool Private, bool ByAdmin);

/// <summary>Make the caller private, or not.</summary>
public record PrivacyPut(bool Private);

/// <summary>The caller's watch groups and invites.</summary>
public record PartnersOut(IReadOnlyList<GroupView> Groups, IReadOnlyList<IncomingView> Incoming, IReadOnlyList<OutgoingView> Outgoing);

/// <summary>
/// An invite: to someone the caller can see (<paramref name="ToUserId"/>) or an exact user name,
/// into one of the caller's groups (<paramref name="GroupId"/>) or a new one for
/// <paramref name="Titles"/> (older apps send one title as <paramref name="SeriesId"/>).
/// </summary>
public record PartnerRequestPost(Guid? ToUserId, string? ToName, Guid SeriesId, string SeriesName, Guid? GroupId = null, GroupSchedule? Schedule = null, IReadOnlyList<GroupTitle>? Titles = null, Guid? Batch = null, string? Name = null);

/// <summary>A title to add to a group.</summary>
public record GroupTitlePost(Guid Id, string? Name);

/// <summary>Parts marked watched (or, <paramref name="Watched"/> false, not) for the caller in one or more of their groups.</summary>
/// <summary>Where the caller stopped a part watching it for a group (0: clear).</summary>
public record GroupResumePut(Guid ItemId, long PositionMs);

/// <summary>A break in one of the group's playlists, by the part it comes after: passed for the whole group, or brought back.</summary>
public record GroupBreakPut(Guid AfterId, bool Passed);

public record GroupMarkPost(IReadOnlyList<Guid>? ItemIds, bool Watched = true, IReadOnlyList<GroupRef>? GroupIds = null);

/// <summary>The groups it was marked in.</summary>
public record GroupMarkOut(IReadOnlyList<GroupRef> GroupIds);

/// <summary>The live (SyncPlay) session started for a group.</summary>
public record GroupSessionPut(string SessionId);

/// <summary>What a group is to be called (empty: by its members' names).</summary>
public record GroupNamePut(string? Name);

/// <summary>A vote on a group's waiting schedule change.</summary>
public record VotePost(bool Yes);

/// <summary>An episode watched together with a group.</summary>
public record TogetherPost(Guid ItemId, GroupRef GroupId);

/// <summary>Who an episode was marked watched for.</summary>
public record TogetherOut(IReadOnlyList<Guid> MarkedFor);

/// <summary>"Watching in the same room": parts of the group's title watched with <paramref name="Present"/> (members of the group; the caller counts as there).</summary>
public record WatchedWithPost(IReadOnlyList<Guid> ItemIds, IReadOnlyList<Guid>? Present);

/// <summary>Who it counted for, the caller included.</summary>
public record WatchedWithOut(IReadOnlyList<Guid> CountedFor);

/// <summary>Push tonight's watch party back by 15 (at once), 30 or 60 minutes (asks the group).</summary>
public record PartyLaterPost(int Minutes);

/// <summary>Can't make tonight's watch party (or can after all).</summary>
public record PartyCantPost(bool Cant = true);

/// <summary>The live session the starter of tonight's watch party made.</summary>
public record PartySessionPut(string SessionId);

/// <summary>The part the group's next session should play.</summary>
public record PartyPartPut(Guid PartId);

/// <summary>A playback being watched for groups, as it starts: the caller's own state before it, to be put back when it stops.</summary>
/// <param name="ItemId">The part playing.</param>
/// <param name="GroupIds">The groups it's watched for (the caller must be in each); empty: it's the caller's own after all.</param>
/// <param name="Before">The caller's own state for it before the playback.</param>
/// <param name="Record">It plays on a device that isn't Raven: the (one) group's record moves on here as it stops.</param>
/// <param name="Present">With <paramref name="Record"/>, the members watching in the same room.</param>
public record GroupPlayPost(Guid ItemId, IReadOnlyList<GroupRef>? GroupIds, OwnState? Before, bool Record = false, IReadOnlyList<Guid>? Present = null);

/// <summary>A playback being restarted.</summary>
/// <param name="ItemId">The part playing.</param>
public record GoesOnPost(Guid ItemId);

/// <summary>Watch partners and private accounts (see <see cref="PartnerHub"/>).</summary>
[ApiController]
[Authorize]
[Route("Raven")]
[Produces(MediaTypeNames.Application.Json)]
public class PartnersController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly PartnerHub _partners;
    private readonly IUserManager _users;
    private readonly GroupPlays _groupPlays;
    private readonly Raven.Companion.Watched.WatchedQueue _watched;
    private readonly Raven.Companion.Playlists.PlaylistSittings _sittings;
    private readonly Raven.Companion.WatchLog.WatchLogBook _log;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="PartnersController"/> class.</summary>
    public PartnersController(PartnerHub partners, IUserManager users, GroupPlays groupPlays, Raven.Companion.Watched.WatchedQueue watched, Raven.Companion.Playlists.PlaylistSittings sittings, Raven.Companion.WatchLog.WatchLogBook log, TimeProvider time)
    {
        _log = log;
        _sittings = sittings;
        _watched = watched;
        _time = time;
        _groupPlays = groupPlays;
        _partners = partners;
        _users = users;
    }

    /// <summary>Whether the caller is private.</summary>
    [HttpGet("Privacy")]
    public ActionResult<PrivacyOut> Privacy() => Run(me =>
    {
        var (self, admin) = _partners.Privacy(me);
        return new PrivacyOut(self || admin, admin);
    });

    /// <summary>Makes the caller private (or not). An admin's choice still holds either way.</summary>
    [HttpPut("Privacy")]
    public ActionResult<PrivacyOut> SetPrivacy([FromBody] PrivacyPut body) => Run(me =>
    {
        _partners.SetPrivate(me, body.Private);
        var (self, admin) = _partners.Privacy(me);
        return new PrivacyOut(self || admin, admin);
    });

    /// <summary>People the caller can ask: enabled and not private.</summary>
    [HttpGet("Partners/People")]
    public ActionResult<IReadOnlyList<UserRef>> People() =>
        Run<IReadOnlyList<UserRef>>(me => _partners.VisibleTo(me).Select(u => new UserRef(u.Id, u.Name)).ToList());

    /// <summary>The caller's groups, invites to answer, and invites waiting.</summary>
    [HttpGet("Partners")]
    public ActionResult<PartnersOut> List() => Run(me => new PartnersOut(_partners.Groups(me), _partners.Incoming(me), _partners.Outgoing(me)));

    /// <summary>The caller's groups whose schedule could ask about a title as it is about to play, with only their titles that hold it.</summary>
    [HttpGet("Partners/Playing/{itemId}")]
    public ActionResult<IReadOnlyList<GroupView>> Playing([FromRoute] Guid itemId) => Run(me => _partners.GroupsPlaying(me, itemId));

    /// <summary>Invites someone to watch a show together. Always answers "sent".</summary>
    [HttpPost("Partners/Requests")]
    public ActionResult<OutgoingView> Ask([FromBody] PartnerRequestPost body) =>
        Run(me => _partners.Request(me, body.ToUserId, body.ToName, body.SeriesId, body.SeriesName ?? string.Empty, body.GroupId, body.Schedule, body.Titles, body.Batch, body.Name));

    /// <summary>Names the caller's group for everyone in it (any member may; feature <c>groupnames</c>); empty takes its name away.</summary>
    [HttpPut("Partners/Groups/{id}/Name")]
    public ActionResult Rename([FromRoute] Guid id, [FromBody] GroupNamePut body) => Done(me => _partners.Rename(me, id, body.Name ?? string.Empty));

    /// <summary>Adds a title to the caller's group (any member may).</summary>
    [HttpPost("Partners/Groups/{id}/Titles")]
    public ActionResult AddTitle([FromRoute] Guid id, [FromBody] GroupTitlePost body) => Done(me => _partners.AddTitle(me, id, body.Id, body.Name ?? string.Empty));

    /// <summary>Removes a title from the caller's group (any member may; a group keeps at least one): its broadcast schedule only, the group's own pace only, or both when not said.</summary>
    [HttpDelete("Partners/Groups/{id}/Titles/{titleId}")]
    public ActionResult RemoveTitle([FromRoute] Guid id, [FromRoute] Guid titleId, [FromQuery] bool? broadcast = null) => Done(me => _partners.RemoveTitle(me, id, titleId, broadcast));

    /// <summary>
    /// The caller's playback is only being restarted (another audio track, a conversion): the stop Jellyfin is
    /// about to hear isn't its end, so it stays the group's, or the playlist's, until the one that is.
    /// </summary>
    [HttpPost("Partners/GroupPlay/GoesOn")]
    public ActionResult GoesOn([FromBody] GoesOnPost body) => Done(me =>
    {
        _groupPlays.GoesOn(me, body.ItemId);
        _sittings.GoesOn(me, body.ItemId);
    });

    /// <summary>
    /// A playback the caller is watching for groups (said as it starts, or when they change who it counts
    /// for): when it stops, their own watched state, resume point, play count and last-played date for it
    /// are put back as they were, so a group watch never shows in their own history. No groups: it's
    /// their own after all, and nothing is put back.
    /// </summary>
    [HttpPost("Partners/GroupPlay")]
    public ActionResult GroupPlay([FromBody] GroupPlayPost body) => Done(me =>
    {
        var groups = (body.GroupIds ?? Array.Empty<GroupRef>()).Select(g => g.Group).Distinct().ToList();
        if (groups.Count == 0)
        {
            _groupPlays.NotForGroups(me, body.ItemId);
            return;
        }

        var mine = _partners.Groups(me).Select(g => g.Id).ToHashSet();
        if (groups.Any(g => !mine.Contains(g)))
        {
            throw new PartnerException(PartnerError.NotFound, Said.It("partner_not_one_groups", "This is not one of your groups."));
        }

        if (body.Before is null)
        {
            throw new PartnerException(PartnerError.Invalid, Said.It("partner_own_state_before_playback_required", "Your own state from before the playback is required."));
        }

        // A Watched/Unwatched still waiting is saved first, and is what's put back afterwards.
        var before = _watched.SaveNow(me, body.ItemId) is { } pressed ? pressed.Over(body.Before, _time.GetUtcNow().ToUnixTimeMilliseconds()) : body.Before;
        _groupPlays.Playing(me, body.ItemId, groups, before, body.Record ? body.GroupIds![0] : null, body.Record ? body.Present : null);
    });

    /// <summary>The caller's resume point in a group (a part stopped part-way while watching it for the group).</summary>
    [HttpPut("Partners/Groups/{id}/Resume")]
    public ActionResult GroupResume([FromRoute] GroupRef id, [FromBody] GroupResumePut body) => Done(me =>
    {
        _partners.SetResume(me, id, body.ItemId, body.PositionMs);
        _log.Note(me, Raven.Companion.WatchLog.WatchLogBook.GroupResume, body.ItemId, e => e with { GroupIds = new[] { id.Group }, PositionMs = body.PositionMs });
    });

    /// <summary>Passes a break in one of the group's playlists for everyone in the group, or brings it back.</summary>
    [HttpPut("Partners/Groups/{id}/Break")]
    public ActionResult GroupBreak([FromRoute] GroupRef id, [FromBody] GroupBreakPut body) => Done(me => _partners.PassBreak(me, id, body.AfterId, body.Passed));

    /// <summary>Marks parts watched or not for the caller in one group's own record only.</summary>
    [HttpPost("Partners/Groups/{id}/Mark")]
    public ActionResult<GroupMarkOut> Mark([FromRoute] GroupRef id, [FromBody] GroupMarkPost body) =>
        Run(me => Marked(me, new[] { id }, body));

    /// <summary>Marks parts watched or not for the caller in several of their groups at once ("All groups where it's next").</summary>
    [HttpPost("Partners/Mark")]
    public ActionResult<GroupMarkOut> MarkMany([FromBody] GroupMarkPost body) =>
        Run(me => Marked(me, body.GroupIds ?? Array.Empty<GroupRef>(), body));

    /// <summary>Says which live session was started for the group ("Watch now together"): what it plays counts for the group.</summary>
    [HttpPut("Partners/Groups/{id}/Session")]
    public ActionResult GroupSession([FromRoute] GroupRef id, [FromBody] GroupSessionPut body) => Done(me => _partners.SessionFor(me, id, body.SessionId ?? string.Empty));

    /// <summary>Asks the group to change its schedule (it takes effect once more than half agree).</summary>
    [HttpPost("Partners/Groups/{id}/Schedule")]
    public ActionResult ProposeSchedule([FromRoute] Guid id, [FromBody] GroupSchedule body) => Done(me => _partners.ProposeSchedule(me, id, body));

    /// <summary>Says yes or no to the group's waiting schedule change.</summary>
    [HttpPost("Partners/Groups/{id}/Schedule/{changeId}/Vote")]
    public ActionResult VoteSchedule([FromRoute] Guid id, [FromRoute] Guid changeId, [FromBody] VotePost body) => Done(me => _partners.Vote(me, id, changeId, body.Yes));

    /// <summary>Says yes to an invite.</summary>
    [HttpPost("Partners/Requests/{id}/Accept")]
    public ActionResult<GroupView> Accept([FromRoute] Guid id) => Run(me => _partners.Accept(me, id));

    /// <summary>Says no to a request (the asker isn't told).</summary>
    [HttpPost("Partners/Requests/{id}/Decline")]
    public ActionResult Decline([FromRoute] Guid id) => Done(me => _partners.Decline(me, id));

    /// <summary>Withdraws the caller's own request.</summary>
    [HttpDelete("Partners/Requests/{id}")]
    public ActionResult Cancel([FromRoute] Guid id) => Done(me => _partners.Cancel(me, id));

    /// <summary>Leaves a watch group (a group left with one person ends).</summary>
    [HttpDelete("Partners/Groups/{id}")]
    public ActionResult Leave([FromRoute] Guid id) => Done(me => _partners.Leave(me, id));

    /// <summary>The group's own numbers (feature <c>groupstats</c>), by the caller's days. Members only.</summary>
    [HttpGet("Partners/Groups/{id}/Stats")]
    public ActionResult<GroupStatsView> Stats([FromRoute] Guid id, [FromQuery] int offsetMinutes = 0) =>
        Run(me => _partners.Stats(me, id, TimeSpan.FromMinutes(Math.Clamp(offsetMinutes, -14 * 60, 14 * 60))));

    /// <summary>Where the other members of the caller's groups on a show are.</summary>
    [HttpGet("Partners/Progress")]
    public ActionResult<IReadOnlyList<PartnerProgressView>> Progress([FromQuery] Guid seriesId) => Run(me => _partners.Progress(me, seriesId));

    /// <summary>Counts an episode in the group's record for the caller and the rest of the group (who watched it with them).</summary>
    [HttpPost("Partners/Together")]
    public ActionResult<TogetherOut> Together([FromBody] TogetherPost body) =>
        Run(me => new TogetherOut(_partners.MarkTogether(me, body.ItemId, body.GroupId)));

    /// <summary>
    /// Counts parts as watched with the group by the members who were there (the same room), in
    /// the group's own record. Members only.
    /// </summary>
    [HttpPost("Partners/Groups/{id}/Watched")]
    public ActionResult<WatchedWithOut> WatchedWith([FromRoute] GroupRef id, [FromBody] WatchedWithPost body) =>
        Run(me => new WatchedWithOut(_partners.WatchedWith(me, id, body.ItemIds ?? Array.Empty<Guid>(), body.Present ?? Array.Empty<Guid>())));

    /// <summary>The group's next (or current) Live Group Session; 204 when it has no time set.</summary>
    [HttpGet("Partners/Groups/{id}/Party")]
    public ActionResult<PartyView?> Party([FromRoute] GroupRef id) => Party(me => _partners.Party(me, id));

    /// <summary>Pushes tonight's watch party back: 15 minutes at once (once each per night), 30 or 60 if the group agrees.</summary>
    [HttpPost("Partners/Groups/{id}/Party/Later")]
    public ActionResult<PartyView?> PartyLater([FromRoute] GroupRef id, [FromBody] PartyLaterPost body) => Party(me => _partners.PushBack(me, id, body.Minutes));

    /// <summary>Asks the group to skip tonight's watch party.</summary>
    [HttpPost("Partners/Groups/{id}/Party/Skip")]
    public ActionResult<PartyView?> PartySkip([FromRoute] GroupRef id) => Party(me => _partners.SkipTonight(me, id));

    /// <summary>The caller can't make tonight's watch party (or can after all).</summary>
    [HttpPost("Partners/Groups/{id}/Party/CantMake")]
    public ActionResult<PartyView?> PartyCantMake([FromRoute] GroupRef id, [FromBody] PartyCantPost body) => Party(me => _partners.CantMake(me, id, body?.Cant ?? true));

    /// <summary>Says yes or no to tonight's waiting postponement or "Not tonight".</summary>
    [HttpPost("Partners/Groups/{id}/Party/Requests/{requestId}/Vote")]
    public ActionResult<PartyView?> PartyVote([FromRoute] GroupRef id, [FromRoute] Guid requestId, [FromBody] VotePost body) => Party(me => _partners.PartyVote(me, id, requestId, body.Yes));

    /// <summary>Joins tonight's watch party: the first to join starts it.</summary>
    [HttpPost("Partners/Groups/{id}/Party/Join")]
    public ActionResult<PartyJoin> PartyJoin([FromRoute] GroupRef id) => Run(me => _partners.JoinParty(me, id));

    /// <summary>The group's next Live Group Session plays the title the id names (any member may say; the last choice stands, for that session only).</summary>
    [HttpPut("Partners/Groups/{id}/Party/Title")]
    public ActionResult<PartyView?> PartyTitle([FromRoute] GroupRef id) => Party(me => _partners.ChooseTitle(me, id));

    /// <summary>What the group's next session could play instead, watched already or not.</summary>
    [HttpGet("Partners/Groups/{id}/Party/Choices")]
    public ActionResult<IReadOnlyList<PartyOption>> PartyChoices([FromRoute] GroupRef id) => Run(me => _partners.PartyChoices(me, id));

    /// <summary>The group's next session plays this part of the title the id names; any member may choose.</summary>
    [HttpPut("Partners/Groups/{id}/Party/Part")]
    public ActionResult<PartyView?> PartyPart([FromRoute] GroupRef id, [FromBody] PartyPartPut body) => Party(me => _partners.ChoosePart(me, id, body.PartId));

    /// <summary>The starter says which live session tonight's watch party is.</summary>
    [HttpPut("Partners/Groups/{id}/Party/Session")]
    public ActionResult PartySession([FromRoute] GroupRef id, [FromBody] PartySessionPut body) => Done(me => _partners.PartySession(me, id, body.SessionId ?? string.Empty));

    private ActionResult<PartyView?> Party(Func<Guid, PartyView?> action)
    {
        var result = Run(action);
        return result.Result is null && result.Value is null ? NoContent() : result;
    }

    private Guid? Me()
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        return Guid.TryParse(claim, out var id) && _users.GetUserById(id) is not null ? id : null;
    }

    private GroupMarkOut Marked(Guid me, IReadOnlyList<GroupRef> groups, GroupMarkPost body)
    {
        var items = body.ItemIds ?? Array.Empty<Guid>();
        var done = _partners.Mark(me, groups, items, body.Watched);
        foreach (var item in items)
        {
            _log.Note(me, body.Watched ? Raven.Companion.WatchLog.WatchLogBook.GroupMarked : Raven.Companion.WatchLog.WatchLogBook.GroupUnmarked, item, e => e with { GroupIds = groups.Select(g => g.Group).Distinct().ToList(), Reason = "sent by the app" });
        }

        return new GroupMarkOut(done);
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
