using System.Text.Json;

namespace Raven.Companion.Partners;

/// <summary>One of a watch group's titles: a show, film, playlist or collection.</summary>
public class GroupTitle
{
    /// <summary>Gets or sets the title's id.</summary>
    public Guid Id { get; set; }

    /// <summary>Gets or sets its name.</summary>
    public string Name { get; set; } = string.Empty;

    /// <summary>
    /// Gets or sets a value indicating whether the group follows it on its broadcast schedule
    /// (<see cref="GroupSchedule.Broadcasts"/> has the year). The same title can be in a group twice,
    /// at the group's own pace and on its broadcast schedule, each with progress of its own.
    /// </summary>
    public bool Broadcast { get; set; }

    /// <summary>Gets or sets the list it's the group's own copy of (<see cref="IGroupCopies"/>); null: the title itself.</summary>
    public string? List { get; set; }
}

/// <summary>
/// People and the titles they watch together (shows, films, playlists, collections; e.g. Severance
/// and The Bear with Tommy), with one schedule and one Live Group Session time. Groups stored
/// before titles were a list have only <see cref="SeriesId"/>/<see cref="SeriesName"/>, read as a
/// one-title list (<see cref="PartnerHub"/> moves them in on load); both are still written, as
/// the first title, so an older plugin reads the group as before.
/// </summary>
public class WatchGroup
{
    /// <summary>Gets or sets its id.</summary>
    public Guid Id { get; set; }

    /// <summary>Gets or sets the invite batch it was made from (its other invitees join it), if any.</summary>
    public Guid FromBatch { get; set; }

    /// <summary>Gets or sets the first title (the only one, for groups stored before <see cref="Titles"/>).</summary>
    public Guid SeriesId { get; set; }

    /// <summary>Gets or sets the first title's name.</summary>
    public string SeriesName { get; set; } = string.Empty;

    /// <summary>Gets or sets what its members call it (empty: it goes by their names).</summary>
    public string Name { get; set; } = string.Empty;

    /// <summary>Gets or sets the group's titles, in the order they were added.</summary>
    public List<GroupTitle> Titles { get; set; } = new();

    /// <summary>Gets or sets who's in it (two or more).</summary>
    public List<Guid> Members { get; set; } = new();

    /// <summary>Gets or sets who made it (the inviter); empty for groups made before this was kept.</summary>
    public Guid CreatedBy { get; set; }

    /// <summary>Who made it, while they're in it; else (and for older groups) the longest-standing member (the first, who was the inviter).</summary>
    public Guid Creator => CreatedBy != Guid.Empty && Members.Contains(CreatedBy) ? CreatedBy : Members.FirstOrDefault();

    /// <summary>Gets or sets since when.</summary>
    public DateTimeOffset Since { get; set; }

    /// <summary>Gets or sets how the titles are let out, and whether the group watches together (null: all at once, Together off).</summary>
    public GroupSchedule? Schedule { get; set; }

    /// <summary>Gets or sets a change to the schedule waiting for the others' votes.</summary>
    public ScheduleChange? Pending { get; set; }

    /// <summary>
    /// Gets or sets the group's own watched record: which parts of its titles each member watched
    /// as far as this group goes, for each title apart. Every group keeps one; Jellyfin keeps one watched state per
    /// person, so someone in several groups on one title is counted per group here, and group
    /// marks never change anyone's own (Jellyfin) watched state or another group's record.
    /// </summary>
    public List<GroupWatch> Watched { get; set; } = new();

    /// <summary>
    /// Gets or sets a value indicating whether <see cref="Watched"/> is this group's record. False
    /// for groups stored before every group kept one: a group that watched separately is seeded
    /// once from each member's own watched state then; a together-only group keeps its record.
    /// </summary>
    public bool RecordKept { get; set; }

    /// <summary>
    /// Gets or sets where members stopped a part part-way while watching it for this group: the
    /// group's own resume points, apart from Jellyfin's (which a later solo play moves).
    /// </summary>
    public List<GroupResume> Resume { get; set; } = new();

    /// <summary>
    /// Gets or sets the breaks in the group's playlists someone in it passed for everyone, each by
    /// the part it comes after.
    /// </summary>
    public List<GroupBreak> Passed { get; set; } = new();

    /// <summary>Gets or sets the title its last session played, where its sessions take the titles in turn (<see cref="PartyTime.InTurn"/>).</summary>
    public GroupTitle? LastTurn { get; set; }

    /// <summary>Whether <paramref name="titleId"/> is one of its titles.</summary>
    public bool HasTitle(Guid titleId) => Titles.Any(t => t.Id == titleId);

    /// <summary>"Severance & The Bear".</summary>
    public string TitleNames => Titles.Count == 0 ? SeriesName : string.Join(" & ", Titles.DistinctBy(t => t.Id).Select(t => t.Name));
}

/// <summary>A break in one of a group's playlists passed for everyone in it.</summary>
/// <param name="TitleId">The playlist.</param>
/// <param name="Broadcast">Passed on its broadcast schedule, rather than at the group's own pace.</param>
/// <param name="AfterId">The part it comes after.</param>
public record GroupBreak(Guid TitleId, bool Broadcast, Guid AfterId);

/// <summary>One part (an episode, a film of a list) a member watched as far as a group goes.</summary>
public class GroupWatch
{
    /// <summary>Gets or sets who.</summary>
    public Guid Member { get; set; }

    /// <summary>Gets or sets the part.</summary>
    public Guid ItemId { get; set; }

    /// <summary>Gets or sets when it was first counted; null when the record was started from what had already been watched (before the schedule).</summary>
    public DateTimeOffset? At { get; set; }

    /// <summary>Gets or sets which of the group's titles it was watched in (empty: kept from before they were apart).</summary>
    public Guid TitleId { get; set; }

    /// <summary>Gets or sets a value indicating whether that was on the title's broadcast schedule.</summary>
    public bool Broadcast { get; set; }
}

/// <summary>Where a member stopped a part part-way, watching it for a group.</summary>
public class GroupResume
{
    /// <summary>Gets or sets who.</summary>
    public Guid Member { get; set; }

    /// <summary>Gets or sets the part.</summary>
    public Guid ItemId { get; set; }

    /// <summary>Gets or sets where they stopped.</summary>
    public long PositionMs { get; set; }

    /// <summary>Gets or sets when.</summary>
    public DateTimeOffset At { get; set; }

    /// <summary>Gets or sets which of the group's titles it was watched in (empty: kept from before they were apart).</summary>
    public Guid TitleId { get; set; }

    /// <summary>Gets or sets a value indicating whether that was on the title's broadcast schedule.</summary>
    public bool Broadcast { get; set; }
}

/// <summary>A request to watch a show together, waiting for the other person.</summary>
public class PartnerRequest
{
    /// <summary>Gets or sets its id.</summary>
    public Guid Id { get; set; }

    /// <summary>Gets or sets who asked.</summary>
    public Guid From { get; set; }

    /// <summary>Gets or sets who it's for; empty when no such (visible or private) account: it then just waits and lapses, like an unanswered one.</summary>
    public Guid To { get; set; }

    /// <summary>Gets or sets what the asker chose or typed, shown back to them.</summary>
    public string ToLabel { get; set; } = string.Empty;

    /// <summary>Gets or sets the group it invites to (empty: a new group with the asker).</summary>
    public Guid GroupId { get; set; }

    /// <summary>
    /// Gets or sets the invites sent together for one new group (empty: on its own). The first of a
    /// batch to accept makes the group; the others join that same group when they accept.
    /// </summary>
    public Guid Batch { get; set; }

    /// <summary>Gets or sets the first title (a show, film, playlist or collection).</summary>
    public Guid SeriesId { get; set; }

    /// <summary>Gets or sets the first title's name.</summary>
    public string SeriesName { get; set; } = string.Empty;

    /// <summary>Gets or sets the titles a new group starts with (empty for invites stored before: <see cref="SeriesId"/> alone).</summary>
    public List<GroupTitle> Titles { get; set; } = new();

    /// <summary>Gets or sets what a new group is called to begin with (empty: it goes by its people).</summary>
    public string Name { get; set; } = string.Empty;

    /// <summary>Gets or sets when it was asked.</summary>
    public DateTimeOffset At { get; set; }

    /// <summary>Gets or sets the schedule a new group starts with (accepting means agreeing to it).</summary>
    public GroupSchedule? Schedule { get; set; }

    /// <summary>Gets or sets a value indicating whether the other person said no (the asker still sees it waiting until it lapses).</summary>
    public bool Declined { get; set; }
}

/// <summary>Everything kept: who made themselves private, watch groups and open requests.</summary>
public class PartnerState
{
    /// <summary>Gets or sets the people who made themselves private (admins can also mark people in the plugin's settings).</summary>
    public List<Guid> SelfPrivate { get; set; } = new();

    /// <summary>Gets or sets the watch groups.</summary>
    public List<WatchGroup> Groups { get; set; } = new();

    /// <summary>Gets or sets the open requests.</summary>
    public List<PartnerRequest> Requests { get; set; } = new();

    /// <summary>Gets or sets the groups' watch party nights that something happened to (postponed, skipped, started…); kept for a couple of days.</summary>
    public List<PartyNight> Parties { get; set; } = new();

    /// <summary>
    /// Gets or sets the playlist shares the Companion added so members could see a group's playlist
    /// ("playlistId:userId"): only these are taken back when the playlist leaves the group or the member leaves.
    /// </summary>
    public List<string> PlaylistShares { get; set; } = new();
}

/// <summary>Where the partner state is kept.</summary>
public interface IPartnerStorage
{
    /// <summary>The saved state (empty if none).</summary>
    PartnerState Load();

    /// <summary>Saves it.</summary>
    void Save(PartnerState state);
}

/// <summary>
/// The partners' state (groups, invites, schedules and their votes, private accounts) as one row in
/// the plugin's database: small, written when someone changes something. The older partners.json
/// is moved in once.
/// </summary>
public class DbPartnerStorage : IPartnerStorage
{
    private const string Kind = "state";
    private const string Key = "partners";
    private readonly Raven.Companion.Storage.CompanionDb _db;

    /// <summary>Initializes a new instance of the <see cref="DbPartnerStorage"/> class ([legacyJson]: the older file, moved in once).</summary>
    public DbPartnerStorage(Raven.Companion.Storage.CompanionDb db, string? legacyJson = null)
    {
        _db = db;
        if (legacyJson != null && File.Exists(legacyJson))
        {
            if (db.Pair(Kind, Key) == null)
            {
                db.PutPair(Kind, Key, File.ReadAllText(legacyJson));
            }

            File.Delete(legacyJson);
        }
    }

    /// <inheritdoc />
    public PartnerState Load()
    {
        var json = _db.Pair(Kind, Key);
        try
        {
            return json is null ? new PartnerState() : JsonSerializer.Deserialize<PartnerState>(json) ?? new PartnerState();
        }
        catch (JsonException)
        {
            // Keep the damaged copy for a look; start empty.
            _db.PutPair(Kind, Key + ".damaged", json!);
            return new PartnerState();
        }
    }

    /// <inheritdoc />
    public void Save(PartnerState state) => _db.PutPair(Kind, Key, JsonSerializer.Serialize(state));
}

/// <summary>The server's accounts, as partners need them.</summary>
public interface IPartnerDirectory
{
    /// <summary>Enabled accounts.</summary>
    IReadOnlyList<(Guid Id, string Name)> Users();

    /// <summary>The enabled account named exactly <paramref name="name"/> (any case).</summary>
    (Guid Id, string Name)? Find(string name);

    /// <summary>An enabled account's name, or null.</summary>
    string? NameOf(Guid id);

    /// <summary>Whether an admin marked the account private in the plugin's settings.</summary>
    bool AdminPrivate(Guid id);
}

/// <summary>What one person can see of a title.</summary>
/// <param name="Order">Its parts, in watching order.</param>
/// <param name="Watched">Those they have watched themselves (Jellyfin's Watched).</param>
/// <param name="Episodes">Whether every part is an episode.</param>
public record TitleParts(IReadOnlyList<Guid> Order, IReadOnlyList<Guid> Watched, bool Episodes);

/// <summary>Where someone is in a group's title.</summary>
/// <param name="Watched">What of it they've watched (episodes, films...).</param>
/// <param name="Last">The furthest they've got ("S2 E4", or a film's name), if anywhere.</param>
/// <param name="NextId">What comes after it (their next up), if anything.</param>
/// <param name="Order">The title's parts in watching order (empty when not known).</param>
/// <param name="FurthestAt">When they watched the furthest part they've seen.</param>
public record ShowProgress(IReadOnlyList<Guid> Watched, string? Last, Guid? NextId, IReadOnlyList<Guid>? Order = null, DateTimeOffset? FurthestAt = null);

/// <summary>People's watched state, as partners need it.</summary>
public interface IWatchState
{
    /// <summary>Where <paramref name="userId"/> is in a group's title (a show, film, playlist or collection).</summary>
    ShowProgress Progress(Guid userId, Guid titleId);

    /// <summary>Whether <paramref name="itemId"/> is part of the title (an episode of the show, an item of the list, the film itself).</summary>
    bool Belongs(Guid titleId, Guid itemId, Guid userId);

    /// <summary>What the title holds, in watching order (one library read, no watched state).</summary>
    IReadOnlyList<Guid> Order(Guid titleId, Guid userId) => Progress(userId, titleId).Order ?? Array.Empty<Guid>();

    /// <summary>
    /// What <paramref name="userId"/> can see of the title, in watching order, with their own Watched marks
    /// (one library read); null when the title is gone or not theirs to see.
    /// </summary>
    TitleParts? Parts(Guid titleId, Guid userId) =>
        Progress(userId, titleId) is { Order: { Count: > 0 } order } p ? new TitleParts(order, p.Watched, true) : null;

    /// <summary>"S2 E4" for an episode, else its name (null when unknown).</summary>
    string? Label(Guid itemId) => null;

    /// <summary>How long it is (0 when unknown).</summary>
    long RuntimeMs(Guid itemId) => 0;

    /// <summary>
    /// Whether <paramref name="userId"/> can't see the title only because its owner keeps it to
    /// themselves (someone else's playlist, not shared with them): sharing it would let them.
    /// </summary>
    bool HiddenFrom(Guid titleId, Guid userId) => false;

    /// <summary>
    /// How much of the title <paramref name="userId"/> can open on this server: null when all of
    /// it, else how many of its parts (0: none, the title itself hidden by library access or
    /// parental rating). <paramref name="parts"/> is how many it holds for whoever asks.
    /// </summary>
    int? Reach(Guid titleId, Guid userId, int parts) => null;

    /// <summary>Shares the title (a playlist) with <paramref name="userId"/>, to watch, not change.</summary>
    void ShareWith(Guid titleId, Guid userId)
    {
    }

    /// <summary>Takes back a share <see cref="ShareWith"/> added.</summary>
    void Unshare(Guid titleId, Guid userId)
    {
    }
}
