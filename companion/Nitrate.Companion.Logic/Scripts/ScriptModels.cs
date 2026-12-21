using System.Text.Json;

namespace Nitrate.Companion.Scripts;

/// <summary>A shared script as kept on the server.</summary>
public class StoredScript
{
    /// <summary>Gets or sets its id.</summary>
    public Guid Id { get; set; }

    /// <summary>Gets or sets who made it: only they invite, remove and delete.</summary>
    public Guid OwnerId { get; set; }

    /// <summary>Gets or sets the people invited to write in it (not the owner).</summary>
    public List<Guid> Members { get; set; } = new();

    /// <summary>Gets or sets the text now.</summary>
    public string Text { get; set; } = string.Empty;

    /// <summary>Gets or sets the story data now (lists, entries, links, comments, scene details), by id.</summary>
    public Dictionary<string, StoredRecord> Records { get; set; } = new();

    /// <summary>Gets or sets the text as shared (version 0), the start of the full history.</summary>
    public string InitialText { get; set; } = string.Empty;

    /// <summary>Gets or sets the story data as shared (version 0).</summary>
    public Dictionary<string, StoredRecord> InitialRecords { get; set; } = new();

    /// <summary>Gets or sets the number of changes made so far.</summary>
    public long Version { get; set; }

    /// <summary>Gets or sets the recent changes, oldest first, so apps that were away can catch up.</summary>
    public List<StoredEdit> Edits { get; set; } = new();

    /// <summary>Gets or sets when it was made.</summary>
    public DateTimeOffset CreatedAt { get; set; }

    /// <summary>Gets or sets when it last changed.</summary>
    public DateTimeOffset UpdatedAt { get; set; }

    /// <summary>True when <paramref name="userId"/> may read and write it.</summary>
    public bool CanWrite(Guid userId) => OwnerId == userId || Members.Contains(userId);
}

/// <summary>One accepted change.</summary>
/// <param name="Version">The script's version this change made.</param>
/// <param name="EditId">The app's id for it, so a resent change isn't applied twice.</param>
/// <param name="UserId">Who made it.</param>
/// <param name="Ops">A text change, in the wire form (see <see cref="TextOps"/>), or null.</param>
/// <param name="At">When the server took it.</param>
/// <param name="Records">Story data changes, or null.</param>
/// <param name="SceneId">For a text change: the scene it was in (from the heading's marker).</param>
/// <summary>A script's text and story data as they were at <see cref="Version"/>, so old versions needn't be replayed from the start.</summary>
public record ScriptCheckpoint(long Version, string Text, Dictionary<string, StoredRecord> Records);

/// <summary>One change to a script, as kept in its history.</summary>
public record StoredEdit(long Version, string EditId, Guid UserId, JsonElement? Ops, DateTimeOffset At, List<RecordChange>? Records = null, string? SceneId = null)
{
    /// <summary>Gets a value indicating whether it changed the text.</summary>
    public bool IsText => Ops is { ValueKind: JsonValueKind.Array };
}

/// <summary>A piece of story data: fields replaced one by one by the latest change, with who and when.</summary>
public class StoredRecord
{
    /// <summary>Gets or sets its id.</summary>
    public string Id { get; set; } = string.Empty;

    /// <summary>Gets or sets what it is (list, entry, link, comment, scene).</summary>
    public string Type { get; set; } = string.Empty;

    /// <summary>Gets or sets its fields.</summary>
    public Dictionary<string, string> Fields { get; set; } = new();

    /// <summary>Gets or sets a value indicating whether it was deleted.</summary>
    public bool Deleted { get; set; }

    /// <summary>Gets or sets who made it.</summary>
    public Guid CreatedBy { get; set; }

    /// <summary>Gets or sets when it was made.</summary>
    public DateTimeOffset CreatedAt { get; set; }

    /// <summary>Gets or sets who changed it last.</summary>
    public Guid UpdatedBy { get; set; }

    /// <summary>Gets or sets when it last changed.</summary>
    public DateTimeOffset UpdatedAt { get; set; }

    /// <summary>A copy (the full history replays onto copies).</summary>
    public StoredRecord Clone() => new()
    {
        Id = Id, Type = Type, Fields = new(Fields), Deleted = Deleted,
        CreatedBy = CreatedBy, CreatedAt = CreatedAt, UpdatedBy = UpdatedBy, UpdatedAt = UpdatedAt,
    };
}

/// <summary>A change to one piece of story data: fields set (null removes one), or deleted.</summary>
/// <param name="Id">The record.</param>
/// <param name="Type">What it is.</param>
/// <param name="Set">Fields to set.</param>
/// <param name="Delete">Delete it instead.</param>
public record RecordChange(string Id, string Type, Dictionary<string, string?>? Set = null, bool Delete = false);

/// <summary>Where someone's cursor is in a script, and how recently they were there.</summary>
/// <param name="UserId">Who.</param>
/// <param name="Cursor">Their cursor, as a character offset into the text at <paramref name="Version"/>.</param>
/// <param name="Version">The version the cursor is in.</param>
/// <param name="SeenAt">When they last said so.</param>
/// <param name="Reading">What they share while reading the script together (the apps' own format), or null; never kept.</param>
public record Presence(Guid UserId, int Cursor, long Version, DateTimeOffset SeenAt, string? Reading = null);

/// <summary>What happened to a change.</summary>
public enum EditOutcome
{
    /// <summary>Applied: it made the returned version.</summary>
    Accepted,

    /// <summary>Not applied: it was made on an older version; catch up, rebase and send again.</summary>
    Stale,
}

/// <summary>Changes after a version, who's here, and the version now.</summary>
/// <param name="Edits">Oldest first.</param>
/// <param name="Version">The script's version now.</param>
/// <param name="Presence">Other people with the script open.</param>
/// <param name="Stamp">Goes up with anything that happens to the script; send it back as "seen".</param>
public record EditsPage(IReadOnlyList<StoredEdit> Edits, long Version, IReadOnlyList<Presence> Presence, long Stamp);

/// <summary>Why a request about a script was refused.</summary>
public class ScriptException : SaidException
{
    /// <summary>Initializes a new instance of the <see cref="ScriptException"/> class.</summary>
    public ScriptException(ScriptError error, Said said)
        : base(said) => Error = error;

    /// <summary>Gets what went wrong.</summary>
    public ScriptError Error { get; }
}

/// <summary>What went wrong with a request about a script.</summary>
public enum ScriptError
{
    /// <summary>No such script, or not one this user may see.</summary>
    NotFound,

    /// <summary>Only the owner may do that.</summary>
    NotOwner,

    /// <summary>The request doesn't make sense (bad change, too big...).</summary>
    Invalid,

    /// <summary>The changes asked for are no longer kept: load the script again.</summary>
    Gone,
}
