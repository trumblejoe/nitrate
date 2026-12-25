using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Dto;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Entities;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Diary;
using Nitrate.Companion.Insights;
using Nitrate.Companion.Partners;
using Nitrate.Companion.Playlists;

namespace Nitrate.Companion.Space;

/// <summary>Why a title wasn't deleted.</summary>
public class SpaceException : SaidException
{
    /// <summary>Initializes a new instance of the <see cref="SpaceException"/> class.</summary>
    /// <param name="said">Why.</param>
    public SpaceException(Said said)
        : base(said)
    {
    }
}

/// <summary>
/// Free up space on a real server (<see cref="SpaceSurvey"/> has the rules): the library's films and
/// shows with their sizes from the database, everything anyone has watched (Jellyfin's own record of
/// every account, the diaries, the viewings the Companion saw, and the groups' and playlists' own
/// records, which Jellyfin doesn't have), and what's being kept. No media file is opened or looked at, so no disk is woken.
/// </summary>
public class SpaceKeeper
{
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly ISessionManager _sessions;
    private readonly IDbContextFactory<JellyfinDbContext> _database;
    private readonly DiaryHub _diary;
    private readonly PartnerHub _partners;
    private readonly PlaylistRecordBook _playlists;
    private readonly PeopleRecords _records;
    private readonly Channels.ChannelHub _channels;
    private readonly ILogger<SpaceKeeper> _log;

    /// <summary>Initializes a new instance of the <see cref="SpaceKeeper"/> class.</summary>
    public SpaceKeeper(
        ILibraryManager library,
        IUserManager users,
        ISessionManager sessions,
        IDbContextFactory<JellyfinDbContext> database,
        DiaryHub diary,
        PartnerHub partners,
        PlaylistRecordBook playlists,
        PeopleRecords records,
        Channels.ChannelHub channels,
        ILogger<SpaceKeeper> log)
    {
        _library = library;
        _users = users;
        _sessions = sessions;
        _database = database;
        _diary = diary;
        _partners = partners;
        _playlists = playlists;
        _records = records;
        _channels = channels;
        _log = log;
    }

    /// <summary>What could go from one library (or all) for [user]: nothing of it watched or added since [beforeMs].</summary>
    public SpaceOverview Overview(User user, Guid? libraryId, long beforeMs, bool neverOnly, bool watchedOnly, int limit)
    {
        var (watches, held) = InUse();
        return SpaceSurvey.Run(Items(user, libraryId), watches, held, beforeMs, neverOnly, watchedOnly, limit);
    }

    /// <summary>
    /// Deletes a title and its files as Jellyfin's own Delete does, once it's sure it could still
    /// go: read again now, since someone may have started it after the list was made.
    /// </summary>
    public SpaceTitle Delete(User user, Guid itemId, long beforeMs)
    {
        if (_library.GetItemById(itemId) is not { } item || item is not (Movie or Series) || !item.IsVisibleStandalone(user))
        {
            throw new SpaceException(Said.It("space_gone", "This title is no longer in the library."));
        }

        if (!item.CanDelete(user))
        {
            throw new SpaceException(Said.It("space_not_allowed", "Your account is not allowed to delete from this library. The setting is in Jellyfin's Dashboard, under Users."));
        }

        var (watches, held) = InUse();
        var of = Items(user, null).Where(i => i.Id == itemId).ToList();
        if (SpaceSurvey.Run(of, watches, held, beforeMs, false, false, 1).Titles.FirstOrDefault() is not { } title)
        {
            throw new SpaceException(Said.It("space_in_use", "This title was not deleted: someone has watched it or is keeping it since the list was made."));
        }

        try
        {
            _library.DeleteItem(item, new DeleteOptions { DeleteFileLocation = true }, true);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            _log.LogWarning(e, "Free up space: the server could not delete {Name}", item.Name);
            throw new SpaceException(Said.It("space_files_refused", "The server could not delete the files. Jellyfin may only be able to read that folder."));
        }

        _log.LogInformation("Free up space: {User} deleted {Name} ({Bytes} bytes, {Files} files)", user.Username, title.Name, title.Bytes, title.Files);
        return title;
    }

    /// <summary>
    /// Every library's films and shows as [user] sees them, and everything anyone watched, with who:
    /// for counting (<see cref="Nitrate.Companion.Insights.LibraryUseBuilder"/>), never to be sent.
    /// </summary>
    public (IReadOnlyList<(Guid Id, string Name, IReadOnlyList<SpaceItem> Items)> Libraries, IReadOnlyList<SpaceWatch> Watches) Everything(User user)
    {
        var libraries = new List<(Guid Id, string Name, IReadOnlyList<SpaceItem> Items)>();
        foreach (var folder in _library.GetVirtualFolders())
        {
            if (Guid.TryParse(folder.ItemId, out var id)
                && folder.CollectionType is null or CollectionTypeOptions.movies or CollectionTypeOptions.tvshows or CollectionTypeOptions.mixed)
            {
                libraries.Add((id, folder.Name ?? string.Empty, Items(user, id, merged: true)));
            }
        }

        return (libraries, InUse().Watches);
    }

    /// <summary>Every film, and every show with its episodes, that has files here; [merged]: films merged by hand from several titles too.</summary>
    private List<SpaceItem> Items(User user, Guid? libraryId, bool merged = false)
    {
        List<BaseItem> Of(params BaseItemKind[] kinds) => _library.GetItemList(new InternalItemsQuery(user)
        {
            IncludeItemTypes = kinds,
            Recursive = true,
            IsVirtualItem = false,
            ParentId = libraryId ?? Guid.Empty,
            DtoOptions = new DtoOptions(false) { EnableImages = false },
        }).ToList();

        var movies = Of(BaseItemKind.Movie).OfType<Movie>().Where(m => m.PrimaryVersionId is null).ToList();
        var parts = Of(BaseItemKind.Episode).OfType<Episode>().ToList();

        // Which have other versions at all, asked once for everything: only those are looked at one by one.
        var several = _library.GetItemIdsWithAlternateVersions(movies.Select(m => m.Id).Concat(parts.Select(e => e.Id)).ToList()).ToHashSet();
        List<SpaceFile> Files(Video v) => several.Contains(v.Id) ? WithVersions(v) : new List<SpaceFile> { FileOf(v) };

        // Versions merged by hand are several titles in one: deleting one leaves the others, so they're never offered.
        var films = movies.Where(m => merged || !several.Contains(m.Id) || !_library.GetLinkedAlternateVersions(m).Any())
            .Select(m => new SpaceItem(m.Id, m.Name ?? string.Empty, "Movie", m.ProductionYear, Files(m), m.CanDelete(user), m.Genres));
        var episodes = parts.ToLookup(e => e.SeriesId);
        var shows = Of(BaseItemKind.Series).Where(s => episodes.Contains(s.Id))
            .Select(s => new SpaceItem(s.Id, s.Name ?? string.Empty, "Series", s.ProductionYear, episodes[s.Id].SelectMany(Files).ToList(), s.CanDelete(user), s.Genres));
        return films.Concat(shows).ToList();
    }

    /// <summary>A video's own file and the other versions kept beside it, which go with it.</summary>
    private List<SpaceFile> WithVersions(Video v) =>
        _library.GetLocalAlternateVersionIds(v).Where(id => id != v.Id).Select(id => _library.GetItemById(id)).OfType<Video>().Prepend(v)
            .DistinctBy(f => f.Path)
            .Select(FileOf)
            .ToList();

    private static SpaceFile FileOf(Video f) => new(f.Id, (f as Episode)?.SeasonId, f.Size, Ms(f.DateCreated), (f as Episode)?.ParentIndexNumber, (f as Episode)?.IndexNumber);

    private (List<SpaceWatch> Watches, HashSet<Guid> Held) InUse()
    {
        var watches = new List<SpaceWatch>();
        var held = new HashSet<Guid>();

        // Jellyfin's own record, every account's. The rows as they are, never a type of ours in the
        // query: the server keeps compiled queries, which would hold this logic after a swap.
        using (var db = _database.CreateDbContext())
        {
            foreach (var d in db.UserData.AsNoTracking().Where(u => u.Played || u.IsFavorite || u.PlaybackPositionTicks > 0 || u.LastPlayedDate != null))
            {
                if (d.Played || d.LastPlayedDate is not null || d.PlayCount > 0)
                {
                    watches.Add(new SpaceWatch(d.ItemId, d.LastPlayedDate is { } at ? Ms(at) : null, d.UserId));
                }

                if (d.IsFavorite || d.PlaybackPositionTicks > 0)
                {
                    held.Add(d.ItemId);
                }
            }
        }

        // Watching for a group or from a playlist is kept out of Jellyfin's record: the diaries and
        // the groups' and playlists' own records have it.
        foreach (var user in _users.GetUsers())
        {
            watches.AddRange(_diary.List(user.Id, null, null).Select(e => new SpaceWatch(e.ItemId, e.WatchedAt, user.Id)));
            foreach (var record in _playlists.All(user.Id))
            {
                watches.AddRange(record.Watched.Select(id => new SpaceWatch(id, null, user.Id)));
                held.UnionWith(record.Resume.Keys);
            }
        }

        // Every viewing the Companion saw: marking a title unwatched clears Jellyfin's record of it, and
        // one left part-way for a group is in no record above.
        watches.AddRange(_records.EveryonesSittings(0, long.MaxValue).Select(s => new SpaceWatch(s.Sitting.ItemId, s.Sitting.EndedAt, Guid.TryParse(s.Who, out var who) ? who : null)));

        var groups = _partners.InUse();
        watches.AddRange(groups.Watched.Select(w => new SpaceWatch(w.ItemId, w.At?.ToUnixTimeMilliseconds(), w.Member)));
        held.UnionWith(groups.Resuming);
        held.UnionWith(groups.Titles);

        // A show a channel follows at broadcast pace comes round for years.
        held.UnionWith(_channels.List(Guid.Empty, admin: true).Where(c => c.StartYear is not null).SelectMany(c => c.Sources).Select(s => s.Id));

        // Whatever is on a playlist (an episode there keeps its show), and what a group's collection holds.
        var lists = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Playlist }, Recursive = true }).OfType<Folder>()
            .Concat(groups.Titles.Select(id => _library.GetItemById(id)).OfType<BoxSet>());
        held.UnionWith(lists.SelectMany(l => l.GetLinkedChildren()).Select(i => i.Id));

        held.UnionWith(_sessions.Sessions.Select(s => s.NowPlayingItem?.Id).OfType<Guid>());
        return (watches, held);
    }

    private static long Ms(DateTime at) => new DateTimeOffset(DateTime.SpecifyKind(at, DateTimeKind.Utc)).ToUnixTimeMilliseconds();
}
