using System.Text.Json;
using System.Text.Json.Serialization;
using Raven.Companion.Storage;

namespace Raven.Companion.Insights;

/// <summary>
/// One conversation of a watch group on one of its titles (a show, a film, a playlist or a
/// collection): every message any member writes on any part of that title, whenever they watch,
/// goes into the group's current thread for it. Stored per part (each note carries its thread's id
/// in <see cref="TimelineNote.ChatId"/>) and linked by the thread. The group's creator can start a
/// new thread (a rewatch); the earlier ones are kept and can be replayed. Kept under the group and
/// title (one database row each, kind <c>thread</c>). An Individual thread (<see cref="SoloThreads"/>)
/// has no group (<paramref name="GroupId"/> empty) and an <paramref name="Owner"/>, kept under the
/// owner and title instead.
/// </summary>
/// <param name="Id">The thread.</param>
/// <param name="GroupId">The watch group (empty for an Individual thread).</param>
/// <param name="TitleId">The group's title it's on (an Individual thread: the show or film).</param>
/// <param name="Started">When it was started (ms).</param>
/// <param name="StartedBy">Who started it (the first writer, or the member starting a new one).</param>
/// <param name="Owner">An Individual thread's owner, who alone writes in it (null for a group's).</param>
/// <param name="SharedWith">Who an Individual thread is shared with now (null: nobody).</param>
public record ChatThread(
    Guid Id,
    Guid GroupId,
    Guid TitleId,
    long Started,
    Guid StartedBy,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] Guid? Owner = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] IReadOnlyList<ThreadShare>? SharedWith = null)
{
    /// <summary>Gets a value indicating whether it's an Individual thread (its owner's, no group).</summary>
    [JsonIgnore]
    public bool Solo => Owner is not null && GroupId == Guid.Empty;
}

/// <summary>One share of an Individual thread: a watch group (its members as they are now) or one person.</summary>
/// <param name="GroupId">The watch group, or null.</param>
/// <param name="UserId">The person (by id, or the account a typed name named; null when it named none).</param>
/// <param name="At">When it was shared (ms).</param>
/// <param name="Name">What the owner sees it as: the group's title, the person's name, or the name as typed.</param>
/// <param name="Typed">Shared to a typed name: the owner is never told whether it named an account.</param>
public record ThreadShare(Guid? GroupId, Guid? UserId, long At, string? Name = null, bool Typed = false);

/// <summary>A share of an Individual thread as its owner sees it (a typed name never says whether it exists).</summary>
/// <param name="GroupId">The watch group, or null.</param>
/// <param name="UserId">The person picked by id (never for a typed name).</param>
/// <param name="Name">The group's title, the person's name, or the name as typed.</param>
/// <param name="At">When it was shared (ms).</param>
/// <param name="Typed">Shared to a typed name (stop it with <c>UserNames</c>).</param>
public record ThreadShareView(Guid? GroupId, Guid? UserId, string Name, long At, bool Typed = false);

/// <summary>A thread as one person sees it on one part.</summary>
/// <param name="Id">The thread.</param>
/// <param name="Started">When it was started (ms).</param>
/// <param name="Count">How many of its messages on this part the caller may read.</param>
/// <param name="Current">The group's current thread for the title (what's written goes here).</param>
/// <param name="Favourite">The caller made it a favourite: never deleted by the time rules.</param>
/// <param name="Owner">An Individual thread's owner (null for a group's).</param>
/// <param name="SharedBy">Shared with the caller: its owner's name ("Will's chat").</param>
/// <param name="SharedAt">Shared with the caller: when they were first given it (ms; the apps announce it once).</param>
/// <param name="SharedWith">The caller's own Individual thread: who it's shared with now.</param>
/// <param name="TitleId">An Individual thread's title (the show or film).</param>
public record ThreadView(
    Guid Id,
    long Started,
    int Count,
    bool Current,
    bool Favourite = false,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] Guid? Owner = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? SharedBy = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] long? SharedAt = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] IReadOnlyList<ThreadShareView>? SharedWith = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] Guid? TitleId = null);

/// <summary>One of the caller's watch groups on a title, with its threads on it, the current one first.</summary>
/// <param name="GroupId">The group.</param>
/// <param name="Title">Its title's name.</param>
/// <param name="TitleId">Its title holding the part.</param>
/// <param name="CanStart">The caller may start a new thread (any member of the group).</param>
/// <param name="Threads">Its threads on the title, newest first (the first is current); empty until someone writes.</param>
public record ThreadGroupView(Guid GroupId, string Title, Guid TitleId, bool CanStart, IReadOnlyList<ThreadView> Threads);

/// <summary>
/// A part's conversations for the caller: their groups on it, each group's threads, and the
/// messages of the current threads on the part they may read (the apps pop them up as playback
/// reaches them).
/// </summary>
/// <param name="Groups">The caller's watch groups whose title holds the part.</param>
/// <param name="Threads">Each of those groups' threads on its title.</param>
/// <param name="Notes">The current threads' messages on the part the caller may read (the caller's current Individual thread's too), earliest in it first.</param>
/// <param name="Individual">
/// Individual threads on the part's title (feature <c>solothreads</c>): the caller's own, newest
/// first (the first is current), then those shared with them; null without the feature.
/// </param>
/// <param name="Quick">The part's own quick replies, worked out beforehand; null when there are none yet.</param>
public record ThreadsPage(
    IReadOnlyList<NoteGroupView> Groups,
    IReadOnlyList<ThreadGroupView> Threads,
    IReadOnlyList<NoteView> Notes,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] IReadOnlyList<ThreadView>? Individual = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] Raven.Companion.Replies.TitleRepliesView? Quick = null);

/// <summary>
/// A watch group's whole conversation on one of its titles, as one member sees it (the group's page):
/// every message of the thread they may read, on any part or between parts, in the order written.
/// The apps show only what's up to where the viewer has watched (spoilers), and for what's further on
/// only who wrote it and on which part.
/// </summary>
/// <param name="ThreadId">The thread shown (the current one unless an older one was asked for); null before anyone wrote.</param>
/// <param name="Started">When it was started (ms; 0 without one).</param>
/// <param name="CanStart">The caller may start a new thread (any member of the group).</param>
/// <param name="Threads">The group's threads on the title, newest first (the first is current), each counting the messages the caller may read in it.</param>
/// <param name="Notes">The thread's messages the caller may read, earliest written first.</param>
/// <param name="ReadUpTo">When the newest message the caller had read in the current thread was written (ms; 0: none).</param>
public record ConversationPage(Guid? ThreadId, long Started, bool CanStart, IReadOnlyList<ThreadView> Threads, IReadOnlyList<NoteView> Notes, long ReadUpTo);

/// <summary>How far one person has read a thread (kind <c>threadread</c> under the thread, one row per person).</summary>
/// <param name="UserId">Who.</param>
/// <param name="ThreadId">The thread.</param>
/// <param name="UpTo">When the newest message they have read was written (ms).</param>
public record ThreadRead(Guid UserId, Guid ThreadId, long UpTo);

/// <summary>One person's favourite thread (kind <c>threadfav</c> under the thread, one row per person).</summary>
/// <param name="UserId">Whose favourite.</param>
/// <param name="ThreadId">The thread.</param>
/// <param name="At">When it was made one (ms).</param>
public record ThreadFavourite(Guid UserId, Guid ThreadId, long At);

/// <summary>
/// The watch groups' threads over the timeline notes (<see cref="TimelineNoteBook"/>). Who may read
/// a message stays its audience's alone (<see cref="TimelineNoteBook.View"/>): a thread never makes
/// anything readable to anyone who wasn't there for it.
/// </summary>
public class ThreadBook : Raven.Companion.Titles.IFollowsTitles
{
    /// <summary>The database kind of threads.</summary>
    public const string Kind = "thread";

    /// <summary>The database kind of people's favourite threads.</summary>
    public const string FavouriteKind = "threadfav";

    /// <summary>The database kind of how far each person has read a thread.</summary>
    public const string ReadKind = "threadread";

    private readonly CompanionDb _db;
    private readonly TimelineNoteBook _notes;
    private readonly TimeProvider _time;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="ThreadBook"/> class.</summary>
    public ThreadBook(CompanionDb db, TimelineNoteBook notes, TimeProvider time)
    {
        _db = db;
        _notes = notes;
        _time = time;
    }

    /// <summary>The notes the threads are made of.</summary>
    public TimelineNoteBook Notes => _notes;

    private static string Owner(Guid groupId, Guid titleId) => groupId.ToString("N") + "|" + titleId.ToString("N");

    /// <summary>Where a person's Individual threads on a title are kept: <c>user:&lt;id&gt;:&lt;title&gt;</c>.</summary>
    private static string SoloOwner(Guid user, Guid titleId) => "user:" + user.ToString("N") + ":" + titleId.ToString("N");

    private static string OwnerOf(ChatThread thread) =>
        thread.Solo ? SoloOwner(thread.Owner!.Value, thread.TitleId) : Owner(thread.GroupId, thread.TitleId);

    /// <summary>A group's threads on a title, newest first (the first is current).</summary>
    public IReadOnlyList<ChatThread> Of(Guid groupId, Guid titleId) =>
        _db.Records(Kind, Owner(groupId, titleId)).Select(r => DbDiaryStorage.Read<ChatThread>(r.Value)).OfType<ChatThread>()
            .OrderByDescending(t => t.Started).ToList();

    /// <summary>The group's current thread on a title, or null before anyone wrote there.</summary>
    public ChatThread? Current(Guid groupId, Guid titleId) => Of(groupId, titleId).FirstOrDefault();

    /// <summary>The current thread a message goes into, started by <paramref name="writer"/> when there's none yet.</summary>
    public ChatThread CurrentOrNew(Guid groupId, Guid titleId, Guid writer)
    {
        lock (_lock)
        {
            return Current(groupId, titleId) ?? Put(new ChatThread(Guid.NewGuid(), groupId, titleId, Now(), writer));
        }
    }

    /// <summary>Starts a new thread (the group's creator, before a rewatch): what's written from now goes into it.</summary>
    public ChatThread StartNew(Guid groupId, Guid titleId, Guid by)
    {
        lock (_lock)
        {
            // Never two threads started in the same millisecond (the newest is the current one).
            var at = Math.Max(Now(), (Current(groupId, titleId)?.Started ?? 0) + 1);
            return Put(new ChatThread(Guid.NewGuid(), groupId, titleId, at, by));
        }
    }

    /// <summary>A group's title goes by another id now (its own copy of a playlist): its threads go with it.</summary>
    public void Move(Guid groupId, Guid titleId, Guid to)
    {
        lock (_lock)
        {
            foreach (var t in Of(groupId, titleId))
            {
                Put(t with { TitleId = to });
                _db.DeleteRecord(Kind, Owner(groupId, titleId), t.Id.ToString("N"));
            }
        }
    }

    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        lock (_lock)
        {
            foreach (var row in _db.Rows("SELECT owner, json FROM records WHERE kind = $k AND json LIKE $p", ("$k", Kind), ("$p", "%" + from.ToString("D") + "%")))
            {
                if (DbDiaryStorage.Read<ChatThread>(row.Value) is { } t && t.TitleId == from)
                {
                    Put(t with { TitleId = to });
                    _db.DeleteRecord(Kind, row.Key, t.Id.ToString("N"));
                }
            }
        }
    }

    private ChatThread Put(ChatThread thread)
    {
        _db.PutRecord(Kind, OwnerOf(thread), thread.Id.ToString("N"), JsonSerializer.Serialize(thread), thread.Started);
        return thread;
    }

    /// <summary>A person's Individual threads on a title, newest first (the first is current).</summary>
    public IReadOnlyList<ChatThread> SoloOf(Guid owner, Guid titleId) =>
        _db.Records(Kind, SoloOwner(owner, titleId)).Select(r => DbDiaryStorage.Read<ChatThread>(r.Value)).OfType<ChatThread>()
            .Where(t => t.Solo && t.Owner == owner).OrderByDescending(t => t.Started).ToList();

    /// <summary>Everyone's Individual threads on a title (for the access rules to filter), newest first.</summary>
    public IReadOnlyList<ChatThread> SoloOn(Guid titleId) =>
        _db.Rows("SELECT key, json FROM records WHERE kind = $k AND owner LIKE $o", ("$k", Kind), ("$o", "user:%:" + titleId.ToString("N")))
            .Select(r => DbDiaryStorage.Read<ChatThread>(r.Value)).OfType<ChatThread>()
            .Where(t => t.Solo && t.TitleId == titleId).OrderByDescending(t => t.Started).ToList();

    /// <summary>An Individual thread by its id, whoever's it is (callers check who may read it), or null.</summary>
    public ChatThread? Solo(Guid threadId) =>
        _db.Rows("SELECT key, json FROM records WHERE kind = $k AND key = $key AND owner LIKE 'user:%'", ("$k", Kind), ("$key", threadId.ToString("N")))
            .Select(r => DbDiaryStorage.Read<ChatThread>(r.Value)).OfType<ChatThread>().FirstOrDefault(t => t.Solo && t.Id == threadId);

    /// <summary>The person's current Individual thread on a title, started now when there's none yet.</summary>
    public ChatThread SoloCurrentOrNew(Guid owner, Guid titleId)
    {
        lock (_lock)
        {
            return SoloOf(owner, titleId).FirstOrDefault() ?? Put(new ChatThread(Guid.NewGuid(), Guid.Empty, titleId, Now(), owner, owner));
        }
    }

    /// <summary>Starts a new Individual thread for the person on a title: what they write from now goes into it.</summary>
    public ChatThread SoloStartNew(Guid owner, Guid titleId)
    {
        lock (_lock)
        {
            var at = Math.Max(Now(), (SoloOf(owner, titleId).FirstOrDefault()?.Started ?? 0) + 1);
            return Put(new ChatThread(Guid.NewGuid(), Guid.Empty, titleId, at, owner, owner));
        }
    }

    /// <summary>Changes who an Individual thread is shared with (kept in place: the same row).</summary>
    public ChatThread Reshare(ChatThread thread, IReadOnlyList<ThreadShare> sharedWith) =>
        Put(thread with { SharedWith = sharedWith.Count == 0 ? null : sharedWith });

    /// <summary>Forgets a thread, its favourites and how far people read it (its notes go separately).</summary>
    public void Delete(ChatThread thread)
    {
        _db.DeleteRecord(Kind, OwnerOf(thread), thread.Id.ToString("N"));
        foreach (var f in Favourites(thread.Id))
        {
            _db.DeleteRecord(FavouriteKind, thread.Id.ToString("N"), f.UserId.ToString("N"));
        }

        foreach (var r in _db.Records(ReadKind, thread.Id.ToString("N")).ToList())
        {
            _db.DeleteRecord(ReadKind, thread.Id.ToString("N"), r.Key);
        }
    }

    /// <summary>
    /// A group's whole conversation on its title for <paramref name="caller"/> (a member of
    /// <paramref name="group"/>): the current thread, or <paramref name="threadId"/> when it's one of
    /// the group's on the title; null when it isn't.
    /// </summary>
    public ConversationPage? Conversation(Guid caller, GroupMembers group, Guid? threadId, IReadOnlyList<GroupMembers> callerGroups)
    {
        var threads = group.TitleId == Guid.Empty ? Array.Empty<ChatThread>() : Of(group.Id, group.TitleId);
        var shown = threadId is { } id ? threads.FirstOrDefault(t => t.Id == id) : threads.FirstOrDefault();
        if (threadId is not null && shown is null)
        {
            return null;
        }

        IReadOnlyList<NoteView> Readable(ChatThread t) =>
            _notes.InThread(t.Id).Select(n => TimelineNoteBook.View(n, caller, callerGroups)).OfType<NoteView>()
                .OrderBy(n => n.At).ToList();

        var notes = shown is null ? Array.Empty<NoteView>() : Readable(shown);
        var views = threads.Select((t, i) => new ThreadView(
            t.Id, t.Started, t.Id == shown?.Id ? notes.Count : Readable(t).Count, i == 0, IsFavourite(caller, t.Id))).ToList();
        var current = threads.FirstOrDefault();
        return new ConversationPage(shown?.Id, shown?.Started ?? 0, true, views, notes, current is null ? 0 : ReadUpTo(caller, current.Id));
    }

    /// <summary>When the newest message <paramref name="user"/> has read in a thread was written (ms; 0: none).</summary>
    public long ReadUpTo(Guid user, Guid threadId) =>
        _db.Record(ReadKind, threadId.ToString("N"), user.ToString("N")) is { } json && DbDiaryStorage.Read<ThreadRead>(json) is { } r ? r.UpTo : 0;

    /// <summary>Notes that <paramref name="user"/> has read a thread up to <paramref name="upTo"/> (never moving back).</summary>
    public void MarkRead(Guid user, Guid threadId, long upTo)
    {
        lock (_lock)
        {
            if (upTo <= ReadUpTo(user, threadId))
            {
                return;
            }

            _db.PutRecord(ReadKind, threadId.ToString("N"), user.ToString("N"), JsonSerializer.Serialize(new ThreadRead(user, threadId, upTo)), Now());
        }
    }

    /// <summary>Every thread kept (for the time rules).</summary>
    public IReadOnlyList<ChatThread> All() =>
        _db.Records(Kind, null).Select(r => DbDiaryStorage.Read<ChatThread>(r.Value)).OfType<ChatThread>().ToList();

    private long Now() => _time.GetUtcNow().ToUnixTimeMilliseconds();

    /// <summary>
    /// A part's conversations for <paramref name="caller"/>: each of their groups on it with its
    /// threads (counting only messages on this part they may read), and the current threads'
    /// messages they may read.
    /// </summary>
    public ThreadsPage Page(Guid caller, Guid itemId, IReadOnlyList<GroupMembers> callerGroups)
    {
        var notes = _notes.All(itemId);
        var views = new List<ThreadGroupView>();
        var current = new HashSet<Guid>();
        foreach (var g in callerGroups)
        {
            var threads = g.TitleId == Guid.Empty ? Array.Empty<ChatThread>() : Of(g.Id, g.TitleId);
            if (threads.FirstOrDefault() is { } c)
            {
                current.Add(c.Id);
            }

            var mine = threads.Select((t, i) => new ThreadView(
                t.Id, t.Started,
                notes.Count(n => n.ChatId == t.Id && TimelineNoteBook.Readable(n, caller, callerGroups)),
                i == 0,
                IsFavourite(caller, t.Id))).ToList();
            views.Add(new ThreadGroupView(g.Id, g.Title, g.TitleId, true, mine));
        }

        var readable = notes.Where(n => n.ChatId is { } id && current.Contains(id))
            .Select(n => TimelineNoteBook.View(n, caller, callerGroups)).OfType<NoteView>()
            .OrderBy(n => n.PositionMs).ThenBy(n => n.At).ToList();
        return new ThreadsPage(callerGroups.Select(g => new NoteGroupView(g.Id, g.Title)).ToList(), views, readable);
    }

    /// <summary>The thread, when it's one of <paramref name="callerGroups"/>' threads on their titles.</summary>
    public ChatThread? Find(Guid threadId, IReadOnlyList<GroupMembers> callerGroups) =>
        callerGroups.Where(g => g.TitleId != Guid.Empty).SelectMany(g => Of(g.Id, g.TitleId)).FirstOrDefault(t => t.Id == threadId);

    /// <summary>
    /// A thread's messages on a part that <paramref name="caller"/> may read (to replay an older
    /// one); null when it isn't one of their groups' threads.
    /// </summary>
    public IReadOnlyList<NoteView>? Read(Guid caller, Guid itemId, Guid threadId, IReadOnlyList<GroupMembers> callerGroups)
    {
        if (Find(threadId, callerGroups) is null)
        {
            return null;
        }

        return _notes.All(itemId).Where(n => n.ChatId == threadId)
            .Select(n => TimelineNoteBook.View(n, caller, callerGroups)).OfType<NoteView>()
            .OrderBy(n => n.PositionMs).ThenBy(n => n.At).ToList();
    }

    /// <summary>
    /// A thread's messages on a part that <paramref name="picker"/> may read, as
    /// <paramref name="viewer"/> (someone in the same live session) gets them: marked brought,
    /// never naming a group, leaving out messages by private accounts the viewer wasn't there for.
    /// Never kept for the viewer.
    /// </summary>
    public IReadOnlyList<NoteView> ReadFor(Guid picker, Guid itemId, Guid threadId, IReadOnlyList<GroupMembers> pickerGroups, Guid viewer, Func<Guid, bool> isPrivate) =>
        _notes.All(itemId)
            .Where(n => n.ChatId == threadId && TimelineNoteBook.Readable(n, picker, pickerGroups))
            .Where(n => n.UserId == picker || n.UserId == viewer || !isPrivate(n.UserId) || (n.Audience ?? n.Shares.SelectMany(s => s.Members).ToList()).Contains(viewer))
            .Select(n => new NoteView(n.Id, n.UserId, n.UserName, n.ItemId, n.PositionMs, n.Kind, n.Text, Array.Empty<Guid>(), n.At, Brought: n.UserId != viewer && n.Audience?.Contains(viewer) != true, ChatId: threadId))
            .OrderBy(n => n.PositionMs).ThenBy(n => n.At).ToList();

    /// <summary>Who made a thread one of their favourites.</summary>
    public IReadOnlyList<ThreadFavourite> Favourites(Guid threadId) =>
        _db.Records(FavouriteKind, threadId.ToString("N")).Select(r => DbDiaryStorage.Read<ThreadFavourite>(r.Value)).OfType<ThreadFavourite>().ToList();

    private bool IsFavourite(Guid user, Guid threadId) => _db.Record(FavouriteKind, threadId.ToString("N"), user.ToString("N")) is not null;

    /// <summary>
    /// Makes a thread one of <paramref name="user"/>'s favourites, or not. Only one of their groups'
    /// threads can be made one; taking one away always works.
    /// </summary>
    /// <returns>False when it isn't one of their groups' threads.</returns>
    public bool SetFavourite(Guid user, Guid threadId, bool favourite, IReadOnlyList<GroupMembers> userGroups)
    {
        if (!favourite)
        {
            _db.DeleteRecord(FavouriteKind, threadId.ToString("N"), user.ToString("N"));
            return true;
        }

        if (Find(threadId, userGroups) is null)
        {
            return false;
        }

        PutFavourite(user, threadId);
        return true;
    }

    /// <summary>Makes a thread one of <paramref name="user"/>'s favourites (the caller checked they may read it).</summary>
    public void PutFavourite(Guid user, Guid threadId)
    {
        var at = Now();
        _db.PutRecord(FavouriteKind, threadId.ToString("N"), user.ToString("N"), JsonSerializer.Serialize(new ThreadFavourite(user, threadId, at)), at);
    }

    /// <summary>Whether <paramref name="user"/> made the thread one of their favourites.</summary>
    public bool Favourite(Guid user, Guid threadId) => IsFavourite(user, threadId);

    /// <summary>
    /// Once, as threads arrive: the chats kept before them (per-playback chat histories, their
    /// favourites and their notes) are deleted; they were test data. Likewise, once, the older
    /// "Earlier chat" log.
    /// </summary>
    public void ForgetChatHistoriesOnce()
    {
        const string flagKind = "migrations";
        const string flag = "threads.v1";
        if (_db.Pair(flagKind, flag) is null)
        {
            _db.Execute("DELETE FROM records WHERE kind IN ('note', 'notechat', 'chatfav')");
            _db.PutPair(flagKind, flag, "done");
        }

        // Then, once more: the older "Earlier chat" log, from before conversations (nothing reads it any more).
        if (_db.Pair(flagKind, "earlierchat.v1") is null)
        {
            _db.Execute("DELETE FROM records WHERE kind = 'chat'");
            _db.PutPair(flagKind, "earlierchat.v1", "done");
        }
    }
}
