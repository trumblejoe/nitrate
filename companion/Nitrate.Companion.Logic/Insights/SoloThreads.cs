using Nitrate.Companion.Chat;

namespace Nitrate.Companion.Insights;

/// <summary>The people and groups an Individual thread can be shared with, as the watch groups know them.</summary>
public interface IChatPeople
{
    /// <summary>The watch groups <paramref name="user"/> is in now.</summary>
    IReadOnlyCollection<Guid> GroupsOf(Guid user);

    /// <summary>An enabled account's name, or null.</summary>
    string? NameOf(Guid user);

    /// <summary>Whether <paramref name="caller"/> may pick <paramref name="other"/> by id: an enabled account that isn't private, or one they share a group with.</summary>
    bool Knows(Guid caller, Guid other);

    /// <summary>The enabled account named exactly <paramref name="name"/> (any case), private ones too: never told to whoever typed it.</summary>
    Guid? FindAny(string name);

    /// <summary>The people <paramref name="caller"/> can pick: enabled, not private, not themselves.</summary>
    IReadOnlyList<(Guid Id, string Name)> VisibleTo(Guid caller);
}

/// <summary>Someone the owner can share an Individual thread with.</summary>
/// <param name="Id">The account.</param>
/// <param name="Name">Its name.</param>
public record SharePerson(Guid Id, string Name);

/// <summary>Who the owner can share an Individual thread with: their watch groups on its title, and the people they can see (never private accounts).</summary>
/// <param name="Groups">The owner's groups on the thread's title.</param>
/// <param name="People">The people the owner can see.</param>
public record ShareChoices(IReadOnlyList<NoteGroupView> Groups, IReadOnlyList<SharePerson> People);

/// <summary>Who an Individual thread is shared with now (its owner's view).</summary>
/// <param name="Id">The thread.</param>
/// <param name="SharedWith">Its shares, oldest first.</param>
public record ThreadSharing(Guid Id, IReadOnlyList<ThreadShareView> SharedWith);

/// <summary>
/// Individual chat: a person watching alone writes into their own thread on the title (a show or a
/// film), kept beside the groups' threads (<see cref="ThreadBook"/>, under <c>user:&lt;id&gt;:&lt;title&gt;</c>).
/// Its notes' audience is the owner alone. The owner may share the thread, on purpose, with their
/// watch groups on the title (each group's members as they are now, later ones too) and with people
/// (picked, or by a typed name: the answer never says whether it named an account); readers read the
/// whole thread while it's shared with them, checked on every read, and never write in it. Anyone
/// else gets the same answer as for a thread that doesn't exist. Only the owner shares, stops sharing
/// or deletes it.
/// </summary>
public class SoloThreads
{
    /// <summary>Most shares one thread keeps.</summary>
    public const int MaxShares = 50;

    private readonly ThreadBook _threads;
    private readonly IChatPeople _people;
    private readonly Func<Guid, Guid> _titleOf;
    private readonly Func<Guid, Guid, IReadOnlyList<GroupMembers>> _groupsHolding;
    private readonly TimeProvider _time;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="SoloThreads"/> class.</summary>
    /// <param name="threads">Where threads are kept.</param>
    /// <param name="people">Who's who.</param>
    /// <param name="titleOf">The title an item is part of (an episode's show; anything else itself).</param>
    /// <param name="groupsHolding">A person's watch groups whose title holds an item (<c>PartnerHub.GroupsHolding</c>).</param>
    /// <param name="time">The clock.</param>
    public SoloThreads(ThreadBook threads, IChatPeople people, Func<Guid, Guid> titleOf, Func<Guid, Guid, IReadOnlyList<GroupMembers>> groupsHolding, TimeProvider time)
    {
        _threads = threads;
        _people = people;
        _titleOf = titleOf;
        _groupsHolding = groupsHolding;
        _time = time;
    }

    /// <summary>The title an item is part of.</summary>
    public Guid TitleOf(Guid itemId) => _titleOf(itemId) is var t && t != Guid.Empty ? t : itemId;

    /// <summary>Writes a message into the caller's current Individual thread on the item's title (made when there's none).</summary>
    /// <exception cref="ChatRejectedException">The message breaks the chat's rules.</exception>
    public NoteView Pin(Guid caller, string name, Guid itemId, long positionMs, ChatKind kind, string? text)
    {
        var title = TitleOf(itemId);
        var note = _threads.Notes.PinSolo(caller, name, itemId, positionMs, kind, text, () => _threads.SoloCurrentOrNew(caller, title).Id);
        return TimelineNoteBook.View(note, caller, Array.Empty<GroupMembers>())!;
    }

    /// <summary>Starts a new Individual thread for the caller on the item's title: what they write from now goes into it.</summary>
    public ThreadView Start(Guid caller, Guid itemId)
    {
        var t = _threads.SoloStartNew(caller, TitleOf(itemId));
        return new ThreadView(t.Id, t.Started, 0, true, Owner: caller, SharedWith: Array.Empty<ThreadShareView>(), TitleId: t.TitleId);
    }

    /// <summary>Whether <paramref name="caller"/> may read the thread now: its owner, a member now of a group it's shared with, or a person it's shared with.</summary>
    public bool Readable(ChatThread thread, Guid caller)
    {
        if (!thread.Solo)
        {
            return false;
        }

        if (thread.Owner == caller)
        {
            return true;
        }

        var shares = thread.SharedWith ?? Array.Empty<ThreadShare>();
        if (shares.Any(s => s.UserId == caller))
        {
            return true;
        }

        if (!shares.Any(s => s.GroupId is not null))
        {
            return false;
        }

        var mine = _people.GroupsOf(caller);
        return shares.Any(s => s.GroupId is { } g && mine.Contains(g));
    }

    /// <summary>An Individual thread the caller may read now, or null (also when there's no such thread).</summary>
    public ChatThread? Find(Guid caller, Guid threadId) => _threads.Solo(threadId) is { } t && Readable(t, caller) ? t : null;

    /// <summary>
    /// The Individual threads on the part's title for the caller: their own (newest first, the first
    /// current, with who each is shared with), then those shared with them (their owner's name, never
    /// who else has them); each counting its messages on the part.
    /// </summary>
    public IReadOnlyList<ThreadView> Views(Guid caller, Guid itemId, IReadOnlyList<TimelineNote> notesOnPart)
    {
        var title = TitleOf(itemId);
        int Count(Guid id) => notesOnPart.Count(n => n.ChatId == id);
        var own = _threads.SoloOf(caller, title).Select((t, i) => new ThreadView(
            t.Id, t.Started, Count(t.Id), i == 0, _threads.Favourite(caller, t.Id), Owner: caller, SharedWith: ShareViews(t), TitleId: title));
        var shared = _threads.SoloOn(title).Where(t => t.Owner != caller && Readable(t, caller)).Select(t => new ThreadView(
            t.Id, t.Started, Count(t.Id), false, _threads.Favourite(caller, t.Id), Owner: t.Owner,
            SharedBy: _people.NameOf(t.Owner!.Value) ?? "Former account", SharedAt: SharedAt(t, caller), TitleId: title));
        return own.Concat(shared).ToList();
    }

    /// <summary>The caller's current Individual thread's messages on the part (to pop up as playback reaches them).</summary>
    public IReadOnlyList<NoteView> CurrentNotes(Guid caller, Guid itemId, IReadOnlyList<TimelineNote> notesOnPart)
    {
        if (_threads.SoloOf(caller, TitleOf(itemId)).FirstOrDefault() is not { } current)
        {
            return Array.Empty<NoteView>();
        }

        return notesOnPart.Where(n => n.ChatId == current.Id && n.UserId == caller)
            .Select(n => TimelineNoteBook.View(n, caller, Array.Empty<GroupMembers>())).OfType<NoteView>().ToList();
    }

    /// <summary>An Individual thread's messages on a part, for its owner or a reader now (to replay it); null when they may not read it.</summary>
    public IReadOnlyList<NoteView>? Read(Guid caller, Guid itemId, Guid threadId)
    {
        if (Find(caller, threadId) is not { } thread)
        {
            return null;
        }

        // Only the owner writes in it; their notes keep their own audience, read here through the share.
        return _threads.Notes.All(itemId).Where(n => n.ChatId == thread.Id && n.UserId == thread.Owner)
            .Select(n => new NoteView(n.Id, n.UserId, n.UserName, n.ItemId, n.PositionMs, n.Kind, n.Text, Array.Empty<Guid>(), n.At, ChatId: thread.Id))
            .OrderBy(n => n.PositionMs).ThenBy(n => n.At).ToList();
    }

    /// <summary>Who the owner can share the thread with (null: not their thread).</summary>
    public ShareChoices? Choices(Guid caller, Guid threadId)
    {
        if (Owned(caller, threadId) is not { } thread)
        {
            return null;
        }

        return new ShareChoices(
            _groupsHolding(caller, thread.TitleId).Select(g => new NoteGroupView(g.Id, g.Title)).ToList(),
            _people.VisibleTo(caller).Select(p => new SharePerson(p.Id, p.Name)).ToList());
    }

    /// <summary>
    /// Shares the caller's own thread with some of their groups on its title, with people they can
    /// pick, and with typed names (kept as typed, whether or not they name an account: the answer is
    /// the same either way). Groups and ids the caller can't pick are left out. Null: not their thread.
    /// </summary>
    public ThreadSharing? Share(Guid caller, Guid threadId, IReadOnlyList<Guid>? groupIds, IReadOnlyList<Guid>? userIds, IReadOnlyList<string>? userNames)
    {
        lock (_lock)
        {
            if (Owned(caller, threadId) is not { } thread)
            {
                return null;
            }

            var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
            var shares = (thread.SharedWith ?? Array.Empty<ThreadShare>()).ToList();
            var groups = (groupIds ?? Array.Empty<Guid>()).Count == 0 ? Array.Empty<GroupMembers>() : _groupsHolding(caller, thread.TitleId);
            foreach (var g in (groupIds ?? Array.Empty<Guid>()).Distinct())
            {
                if (groups.FirstOrDefault(x => x.Id == g && x.Members.Contains(caller)) is { } group && !shares.Any(s => s.GroupId == g))
                {
                    shares.Add(new ThreadShare(g, null, now, group.Title));
                }
            }

            foreach (var id in (userIds ?? Array.Empty<Guid>()).Distinct())
            {
                // By id only someone the caller can pick (as invites); anyone else is left out.
                if (id != caller && _people.Knows(caller, id) && _people.NameOf(id) is { } name && !shares.Any(s => !s.Typed && s.UserId == id))
                {
                    shares.Add(new ThreadShare(null, id, now, name));
                }
            }

            foreach (var typed in (userNames ?? Array.Empty<string>()).Where(n => !string.IsNullOrWhiteSpace(n)).Select(n => n.Trim()).Distinct(StringComparer.OrdinalIgnoreCase))
            {
                if (shares.Any(s => s.Typed && string.Equals(s.Name, typed, StringComparison.OrdinalIgnoreCase)))
                {
                    continue;
                }

                // Kept as typed either way: the owner only ever sees the name they typed.
                var found = _people.FindAny(typed);
                shares.Add(new ThreadShare(null, found is { } f && f != caller ? f : null, now, typed, Typed: true));
            }

            thread = _threads.Reshare(thread, shares.Take(MaxShares).ToList());
            return new ThreadSharing(thread.Id, ShareViews(thread));
        }
    }

    /// <summary>Stops sharing the caller's own thread with the groups, people and typed names given, or with everyone (<paramref name="all"/>); null: not their thread.</summary>
    public ThreadSharing? Unshare(Guid caller, Guid threadId, IReadOnlyList<Guid>? groupIds, IReadOnlyList<Guid>? userIds, IReadOnlyList<string>? userNames, bool all)
    {
        lock (_lock)
        {
            if (Owned(caller, threadId) is not { } thread)
            {
                return null;
            }

            var groups = (groupIds ?? Array.Empty<Guid>()).ToHashSet();
            var ids = (userIds ?? Array.Empty<Guid>()).ToHashSet();
            var names = (userNames ?? Array.Empty<string>()).Select(n => n.Trim()).ToHashSet(StringComparer.OrdinalIgnoreCase);
            var kept = all ? new List<ThreadShare>() : (thread.SharedWith ?? Array.Empty<ThreadShare>()).Where(s =>
                !(s.GroupId is { } g && groups.Contains(g))
                && !(!s.Typed && s.UserId is { } u && ids.Contains(u))
                && !(s.Typed && s.Name is { } n && names.Contains(n))).ToList();
            thread = _threads.Reshare(thread, kept);
            return new ThreadSharing(thread.Id, ShareViews(thread));
        }
    }

    /// <summary>Deletes the caller's own thread with its messages and favourites: gone for everyone it was shared with. False: not their thread.</summary>
    public bool Delete(Guid caller, Guid threadId)
    {
        lock (_lock)
        {
            if (Owned(caller, threadId) is not { } thread)
            {
                return false;
            }

            _threads.Delete(thread);
            _threads.Notes.DeleteInThread(thread.Id);
            return true;
        }
    }

    /// <summary>Makes a thread the caller may read one of their favourites, or not; false when they may not read it.</summary>
    public bool SetFavourite(Guid caller, Guid threadId, bool favourite)
    {
        if (favourite && Find(caller, threadId) is null)
        {
            return false;
        }

        if (favourite)
        {
            _threads.PutFavourite(caller, threadId);
        }

        return true;
    }

    private ChatThread? Owned(Guid caller, Guid threadId) => _threads.Solo(threadId) is { } t && t.Owner == caller ? t : null;

    /// <summary>The owner's view of a thread's shares: a typed name stays as typed, never saying whether it named anyone.</summary>
    private IReadOnlyList<ThreadShareView> ShareViews(ChatThread thread) =>
        (thread.SharedWith ?? Array.Empty<ThreadShare>()).Select(s => s.Typed
            ? new ThreadShareView(null, null, s.Name ?? string.Empty, s.At, Typed: true)
            : s.GroupId is { } g
                ? new ThreadShareView(g, null, s.Name ?? string.Empty, s.At)
                : new ThreadShareView(null, s.UserId, (s.UserId is { } u ? _people.NameOf(u) : null) ?? s.Name ?? string.Empty, s.At)).ToList();

    /// <summary>When the reader was first given the thread (through a group they're in now, or by name).</summary>
    private long? SharedAt(ChatThread thread, Guid reader)
    {
        var shares = thread.SharedWith ?? Array.Empty<ThreadShare>();
        var mine = shares.Any(s => s.GroupId is not null) ? _people.GroupsOf(reader) : Array.Empty<Guid>();
        return shares.Where(s => s.UserId == reader || (s.GroupId is { } g && mine.Contains(g))).Select(s => (long?)s.At).Min();
    }
}
