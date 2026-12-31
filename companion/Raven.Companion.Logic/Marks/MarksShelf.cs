using Jellyfin.Database.Implementations;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Entities;
using Microsoft.EntityFrameworkCore;
using Raven.Companion.Partners;

namespace Raven.Companion.Marks;

/// <summary>What a person has on one title in Jellyfin: their watched mark, resume point, play count, when they last played it, and whether it's a favourite.</summary>
public record OwnMark(OwnState State, bool Favorite)
{
    /// <summary>A title nobody touched.</summary>
    public static readonly OwnMark None = new(new OwnState(false, 0, 0, null), false);
}

/// <summary>Everyone's own marks, as Jellyfin keeps them.</summary>
public interface IMarksShelf
{
    /// <summary>Every account there is.</summary>
    IReadOnlyList<(Guid Id, string Name)> People();

    /// <summary>What [person] is playing now, on any device.</summary>
    IReadOnlySet<Guid> Playing(Guid person);

    /// <summary>[person]'s marks, on every title in the library that has any. Shows, seasons and other folders have only their favourite: their watched mark is their titles'.</summary>
    IReadOnlyDictionary<Guid, OwnMark> Of(Guid person);

    /// <summary>When [item] was added (ms).</summary>
    long? AddedAt(Guid item);

    /// <summary>Whether [person] can see [item].</summary>
    bool Visible(Guid person, Guid item);

    /// <summary>Makes [mark] [person]'s own on [item]; throws when it couldn't be saved.</summary>
    void Put(Guid person, Guid item, OwnMark mark);
}

/// <summary>Jellyfin's own.</summary>
public class JellyfinMarksShelf(IUserManager users, ILibraryManager library, IUserDataManager userData, ISessionManager sessions, IDbContextFactory<JellyfinDbContext> database) : IMarksShelf
{
    /// <inheritdoc />
    public IReadOnlyList<(Guid Id, string Name)> People() => users.GetUsers().Select(u => (u.Id, u.Username)).ToList();

    /// <inheritdoc />
    public IReadOnlySet<Guid> Playing(Guid person) =>
        sessions.Sessions.Where(s => s.UserId.Equals(person) || s.AdditionalUsers.Any(u => u.UserId.Equals(person))).Select(s => s.NowPlayingItem?.Id).OfType<Guid>().ToHashSet();

    /// <inheritdoc />
    public IReadOnlyDictionary<Guid, OwnMark> Of(Guid person)
    {
        var marks = new Dictionary<Guid, OwnMark>();
        if (users.GetUserById(person) is not { } user)
        {
            return marks;
        }

        List<Guid> ids;
        using (var db = database.CreateDbContext())
        {
            ids = db.UserData.AsNoTracking()
                .Where(u => u.UserId == person && (u.Played || u.IsFavorite || u.PlaybackPositionTicks > 0 || u.PlayCount > 0 || u.LastPlayedDate != null))
                .Select(u => u.ItemId).Distinct().ToList();
        }

        // A title can have a row for each key it has been known by: which one counts is Jellyfin's to say.
        foreach (var part in ids.Chunk(500))
        {
            var items = part.Select(library.GetItemById).OfType<BaseItem>().ToList();
            var states = userData.GetUserDataBatch(items, user);
            foreach (var item in items)
            {
                if (states.TryGetValue(item.Id, out var data) && Of(item, data) is var mark && mark != OwnMark.None)
                {
                    marks[item.Id] = mark;
                }
            }
        }

        return marks;
    }

    /// <inheritdoc />
    public long? AddedAt(Guid item) =>
        library.GetItemById(item) is { } i ? new DateTimeOffset(DateTime.SpecifyKind(i.DateCreated, DateTimeKind.Utc)).ToUnixTimeMilliseconds() : null;

    /// <inheritdoc />
    public bool Visible(Guid person, Guid item) => users.GetUserById(person) is { } user && library.GetItemById<BaseItem>(item, user) is not null;

    /// <inheritdoc />
    public void Put(Guid person, Guid item, OwnMark mark)
    {
        if (users.GetUserById(person) is not { } user || library.GetItemById<BaseItem>(item, user) is not { } title || userData.GetUserData(user, title) is not { } data)
        {
            return;
        }

        var now = Of(title, data);
        if (now == mark)
        {
            return;
        }

        if (title is not Folder)
        {
            GroupPlays.Apply(data, mark.State);
        }

        data.IsFavorite = mark.Favorite;
        // As the apps' own presses are heard by whoever listens (Trakt and the like): watched changing is a toggle.
        var reason = title is Folder || now.State == mark.State ? UserDataSaveReason.UpdateUserRating
            : now.State.Played != mark.State.Played ? UserDataSaveReason.TogglePlayed
            : UserDataSaveReason.UpdateUserData;
        userData.SaveUserData(user, title, data, reason, CancellationToken.None);
    }

    private static OwnMark Of(BaseItem item, UserItemData data) => new(item is Folder ? OwnMark.None.State : OwnState.Of(data), data.IsFavorite);
}
