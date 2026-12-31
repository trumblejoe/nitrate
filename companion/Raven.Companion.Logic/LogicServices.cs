using System.Reflection;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Devices;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Microsoft.AspNetCore.Mvc;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Raven.Companion.Channels;
using Raven.Companion.Chat;
using Raven.Companion.Partners;
using Raven.Companion.Scripts;
using Raven.Companion.Sso;

namespace Raven.Companion.Logic;

/// <summary>
/// The logic's own services, in its own container (never the server's, so nothing of the logic is
/// kept by the server after a swap). The server's services it needs are passed through from the
/// server's container; logging comes from the server's logger factory.
/// </summary>
public static class LogicServices
{
    /// <summary>The logic's API controllers.</summary>
    public static IReadOnlyList<Type> Controllers { get; } = typeof(LogicServices).Assembly.GetTypes()
        .Where(t => typeof(ControllerBase).IsAssignableFrom(t) && !t.IsAbstract && t.GetCustomAttribute<RouteAttribute>() is not null)
        .ToList();

    /// <summary>Registers everything the plugin does.</summary>
    public static void Register(IServiceCollection serviceCollection, IServiceProvider host, ILoggerFactory logs)
    {
        serviceCollection.AddSingleton(logs);
        serviceCollection.AddSingleton(typeof(ILogger<>), typeof(Logger<>));
        serviceCollection.AddSingleton(TimeProvider.System);
        serviceCollection.AddSingleton<ChatHub>();
        serviceCollection.AddSingleton(sp => new Raven.Companion.Insights.QueryTrendStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddHostedService<Raven.Companion.Insights.QueryTrendRecorder>();
        serviceCollection.AddSingleton(sp => new Raven.Companion.Insights.SegmentVotes(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Insights.PeopleRecords(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Insights.TimelineNoteBook(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), TimeProvider.System));
        serviceCollection.AddSingleton<Raven.Companion.Insights.SittingRecorder>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Insights.SittingRecorder>());
        serviceCollection.AddSingleton<Raven.Companion.Recommendations.BecauseStore>();
        serviceCollection.AddSingleton<Raven.Companion.Recommendations.BecauseRowsBuilder>();
        serviceCollection.AddSingleton<Raven.Companion.Recommendations.BecauseWarmup>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Recommendations.BecauseWarmup>());
        // "Anything changed since?" for the apps' kept rows (GET /Raven/Changes).
        serviceCollection.AddSingleton<Raven.Companion.Changes.ChangeCounters>();
        serviceCollection.AddSingleton<Raven.Companion.Changes.ChangeStamps>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Changes.ChangeStamps>());
        serviceCollection.AddSingleton<Raven.Companion.Formats.FormatIndex>();
        serviceCollection.AddSingleton<Raven.Companion.Images.ImageFiles>();
        serviceCollection.AddSingleton<Raven.Companion.Images.ImageSources>();
        // The library's names, for search's close matches (GET /Raven/Search/Close).
        serviceCollection.AddSingleton(sp => new Raven.Companion.Search.TitleIndex(sp.GetRequiredService<MediaBrowser.Controller.Library.ILibraryManager>(), sp.GetRequiredService<MediaBrowser.Controller.Drawing.IImageProcessor>(), TimeProvider.System));
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Search.TitleIndex>());
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Formats.FormatIndex>());
        // The server's own time for each request Raven tags (the apps' query analyzer); the shell's middleware times them.
        serviceCollection.AddSingleton<Raven.Companion.QueryTimes.QueryTimeStore>();
        // Shared scripts live in the plugin's database, in the server's data folder (not the plugin's own, which each version replaces).
        serviceCollection.AddSingleton<IScriptStorage>(sp =>
            new DbScriptStorage(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton<ScriptHub>();
        serviceCollection.AddSingleton(sp => new Raven.Companion.Diary.DiaryHub(
            new Raven.Companion.Storage.DbDiaryStorage(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()),
            sp.GetRequiredService<TimeProvider>()));
        // Before the group plays and playlist sittings below, which forget whom a playback was for as it stops.
        serviceCollection.AddHostedService<Raven.Companion.Diary.DiaryRecorder>();
        // What changed each person's watched marks, for finding out why afterwards; also before the group plays.
        serviceCollection.AddSingleton(sp => new Raven.Companion.WatchLog.WatchLogBook(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddHostedService<Raven.Companion.WatchLog.WatchLogRecorder>();
        // A group watch kept out of the person's own history (their state put back when it stops).
        serviceCollection.AddSingleton<GroupPlays>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<GroupPlays>());
        // Playlists' own records, and sittings of them kept out of the person's own state.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Playlists.PlaylistRecordBook(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton<Raven.Companion.Playlists.PlaylistSittings>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Playlists.PlaylistSittings>());
        // Children's screen time across their devices (limits, minutes, extra time; never a PIN).
        serviceCollection.AddSingleton(sp => new Raven.Companion.Family.FamilyHub(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Lines.LineIndex(
            Path.Combine(CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()), "lines.db")));
        serviceCollection.AddSingleton(sp => new ChannelHub(
            new DbChannelStorage(
                sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), Path.Combine(CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()), "channels"), sp.GetRequiredService<TimeProvider>()),
            new JellyfinChannelLibrary(sp.GetRequiredService<ILibraryManager>(), sp.GetRequiredService<IUserManager>(), sp.GetRequiredService<ChannelFranchises>(),
                sp.GetRequiredService<MediaBrowser.Controller.Playlists.IPlaylistManager>(), sp.GetRequiredService<Raven.Companion.Playlists.PlaylistRecordBook>(),
                // A smart collection or a list of titles (a studio's films) tells no story.
                id => sp.GetRequiredService<Raven.Companion.Franchises.FranchiseStore>().Of(id)?.Plan?.Kind == "list"
                    || sp.GetRequiredService<Raven.Companion.SmartCollections.SmartCollectionStore>() is var smart && smart.Rules().Any(r => smart.Get(r) == id)),
            sp.GetRequiredService<TimeProvider>(),
            null,
            sp.GetRequiredService<ChannelPlaces>(),
            sp.GetRequiredService<AutoChannelStore>()));
        // Each person's places on channels, alone and with each group, apart from their own marks; and the channels made from the library.
        serviceCollection.AddSingleton(sp => new ChannelPlaces(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton(sp => new AutoChannelStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton<ChannelFranchises>();
        serviceCollection.AddSingleton<ChannelKeeper>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<ChannelKeeper>());
        serviceCollection.AddSingleton<IWatchState>(sp => new JellyfinWatchState(
            sp.GetRequiredService<ILibraryManager>(), sp.GetRequiredService<IUserManager>(), sp.GetRequiredService<IUserDataManager>(),
            sp.GetRequiredService<Raven.Companion.Changes.ChangeCounters>()));
        // Playlists' and shows' broadcast dates, worked out as asked for; who follows one is in their record or their group's schedule.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Playlists.BroadcastSchedules(
            new JellyfinChannelLibrary(sp.GetRequiredService<ILibraryManager>(), sp.GetRequiredService<IUserManager>()), sp.GetRequiredService<IWatchState>(), sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton(sp => new PartnerHub(
            new DbPartnerStorage(
                sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
                sp.GetRequiredService<TimeProvider>()),
            new JellyfinPartnerDirectory(sp.GetRequiredService<IUserManager>()),
            sp.GetRequiredService<IWatchState>(),
            sp.GetRequiredService<TimeProvider>(),
            sp.GetRequiredService<Raven.Companion.Playlists.BroadcastSchedules>(),
            new JellyfinGroupCopies(sp.GetRequiredService<ILibraryManager>(), sp.GetRequiredService<MediaBrowser.Controller.Playlists.IPlaylistManager>(),
                sp.GetRequiredService<MediaBrowser.Controller.Providers.IProviderManager>(), sp.GetRequiredService<MediaBrowser.Model.IO.IFileSystem>()),
            // The group's chat threads are kept by title too.
            (group, from, to) => sp.GetRequiredService<Raven.Companion.Insights.ThreadBook>().Move(group, from, to)));
        // Live Group Sessions: a group watching one part at the same moment, each on their own player.
        serviceCollection.AddSingleton(sp => new WatchSessions(
            sp.GetRequiredService<PartnerHub>(), sp.GetRequiredService<TimeProvider>(),
            new SessionChannels(sp.GetRequiredService<ChannelHub>(), id => sp.GetRequiredService<IUserManager>().GetUserById(id)?.HasPermission(PermissionKind.IsAdministrator) == true)));
        // Asks to watch together: a member asks the group to start a session, someone else hosts it.
        serviceCollection.AddSingleton(sp => new WatchAsks(sp.GetRequiredService<PartnerHub>(), sp.GetRequiredService<TimeProvider>()));
        // Movie nights (the apps' Tonight): who's here, three picks, votes and guests, held for one evening.
        serviceCollection.AddSingleton<Raven.Companion.Nights.INightLibrary, Raven.Companion.Nights.JellyfinNightLibrary>();
        serviceCollection.AddSingleton(sp => new Raven.Companion.Nights.MovieNights(
            sp.GetRequiredService<PartnerHub>(), sp.GetRequiredService<Raven.Companion.Nights.INightLibrary>(),
            id => sp.GetRequiredService<IUserManager>().GetUserById(id)?.Username, sp.GetRequiredService<TimeProvider>()));
        // Groups' own watched records, from the server's playback reports of live sessions.
        serviceCollection.AddSingleton<TogetherRecorder>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<TogetherRecorder>());
        // Watch party reminders and news, sent to the members' open Raven apps over Jellyfin's own connection.
        serviceCollection.AddHostedService<PartyPush>();
        // Group chat pinned to the timeline: one note per message, live sessions getting each at once.
        serviceCollection.AddSingleton<Raven.Companion.Insights.ILiveSessions>(sp => new JellyfinLiveSessions(
            sp.GetRequiredService<MediaBrowser.Controller.SyncPlay.ISyncPlayManager>(), sp.GetRequiredService<ISessionManager>(), sp.GetRequiredService<IUserManager>(), sp.GetRequiredService<WatchSessions>()));
        // Each watch group's conversation per title (threads); the chat histories kept before them were test data, deleted once.
        serviceCollection.AddSingleton(sp =>
        {
            var threads = new Raven.Companion.Insights.ThreadBook(
                sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<Raven.Companion.Insights.TimelineNoteBook>(), sp.GetRequiredService<TimeProvider>());
            threads.ForgetChatHistoriesOnce();
            return threads;
        });
        // Chats' time rules: the admin's "Delete chats after" (ten years unless set), favourites and kept people (daily).
        serviceCollection.AddSingleton(sp => new Raven.Companion.Insights.ChatKeeping(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<Raven.Companion.Insights.TimelineNoteBook>(), sp.GetRequiredService<Raven.Companion.Insights.ThreadBook>()));
        serviceCollection.AddHostedService<Raven.Companion.Insights.ChatPruner>();
        // Individual chat: a person's own thread on a title (an episode's is its show's), shared on purpose.
        serviceCollection.AddSingleton(sp =>
        {
            var partners = sp.GetRequiredService<PartnerHub>();
            var library = sp.GetRequiredService<ILibraryManager>();
            return new Raven.Companion.Insights.SoloThreads(
                sp.GetRequiredService<Raven.Companion.Insights.ThreadBook>(),
                partners,
                id => library.GetItemById(id) switch
                {
                    MediaBrowser.Controller.Entities.TV.Episode e => e.SeriesId,
                    MediaBrowser.Controller.Entities.TV.Season s => s.SeriesId,
                    _ => id,
                },
                partners.GroupsHolding,
                sp.GetRequiredService<TimeProvider>());
        });
        serviceCollection.AddSingleton(sp =>
        {
            var partners = sp.GetRequiredService<PartnerHub>();
            return new Raven.Companion.Insights.GroupNotes(
                sp.GetRequiredService<Raven.Companion.Insights.TimelineNoteBook>(),
                sp.GetRequiredService<ChatHub>(),
                sp.GetRequiredService<Raven.Companion.Insights.ILiveSessions>(),
                partners.GroupsHolding,
                partners.IsPrivate,
                sp.GetRequiredService<TimeProvider>(),
                sp.GetRequiredService<Raven.Companion.Insights.ThreadBook>(),
                sp.GetRequiredService<Raven.Companion.Insights.SoloThreads>());
        });
        serviceCollection.AddSingleton(sp => new Raven.Companion.Devices.DeviceHub(
            new Raven.Companion.Storage.DbDeviceReportStorage(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()),
            sp.GetRequiredService<TimeProvider>()));
        // Devices that can prove who they are after losing their sign-in.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Trusted.TrustedDevices(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
            new Raven.Companion.Trusted.JellyfinTrustedAccounts(sp.GetRequiredService<IUserManager>(), sp.GetRequiredService<IDeviceManager>(), sp.GetRequiredService<ISessionManager>()),
            sp.GetRequiredService<TimeProvider>()));
        // Sign-ins to other services passed from a phone to a TV, locked, in memory only.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Handover.SignInHandover(sp.GetRequiredService<TimeProvider>()));
        // Problem reports from the household's devices, with the server's own log lines from those minutes.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Reports.ReportHub(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
            sp.GetRequiredService<TimeProvider>(),
            (from, to, address, user) => Raven.Companion.Reports.ServerLogWindow.Read(sp.GetRequiredService<IApplicationPaths>().LogDirectoryPath, from, to, address, user)));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Together.InviteHub(sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.SmartCollections.SmartCollectionStore(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        // A collection for each franchise, from the Raven Metadata DB's records (the smart collections' task keeps them too).
        serviceCollection.AddSingleton(sp => new Raven.Companion.Franchises.FranchiseStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton<Raven.Companion.Franchises.IFranchiseSource, Raven.Companion.Franchises.PluginFranchiseSource>();
        serviceCollection.AddSingleton<Raven.Companion.Franchises.ICollectionShelf, Raven.Companion.Franchises.JellyfinShelf>();
        serviceCollection.AddSingleton<Raven.Companion.Franchises.FranchiseKeeper>();
        serviceCollection.AddSingleton<Raven.Companion.Franchises.CollectionReader>();
        // Playlists in watch orders (the smart collections' task keeps them too), with each one's place, breaks and cover.
        serviceCollection.AddSingleton(sp => new Raven.Companion.WatchOrders.WatchOrderStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.WatchOrders.OldPlugin(sp.GetRequiredService<MediaBrowser.Common.Plugins.IPluginManager>(), sp.GetRequiredService<IApplicationPaths>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.WatchOrders.OrderLists(
            Path.Combine(CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()), "watch-orders"),
            new Raven.Companion.WatchOrders.OwnLists(
                sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
                Path.Combine(CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()), "watch-orders", "own"),
                sp.GetRequiredService<TimeProvider>()),
            new HttpClient { Timeout = TimeSpan.FromMinutes(2) },
            sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton<Raven.Companion.WatchOrders.IOrderShelf>(sp => new Raven.Companion.WatchOrders.JellyfinOrderShelf(
            sp.GetRequiredService<ILibraryManager>(),
            sp.GetRequiredService<MediaBrowser.Controller.Playlists.IPlaylistManager>(),
            sp.GetRequiredService<IUserManager>(),
            sp.GetRequiredService<IUserDataManager>(),
            sp.GetRequiredService<ISessionManager>(),
            sp.GetRequiredService<MediaBrowser.Model.IO.IFileSystem>(),
            sp.GetRequiredService<Raven.Companion.WatchOrders.OldPlugin>(),
            Path.Combine(CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()), "watch-orders", "pictures")));
        serviceCollection.AddSingleton<Raven.Companion.WatchOrders.WatchOrderKeeper>();
        serviceCollection.AddSingleton<Raven.Companion.WatchOrders.WatchOrderDesk>();
        serviceCollection.AddHostedService<Raven.Companion.WatchOrders.WatchOrderWatcher>();
        serviceCollection.AddHostedService<Raven.Companion.SmartCollections.SmartCollectionWatcher>();
        // Watched/Unwatched answered at once and saved to Jellyfin a moment later (kept in the database meanwhile).
        serviceCollection.AddSingleton(sp => new Raven.Companion.Watched.WatchedQueue(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
            new Raven.Companion.Watched.JellyfinWatchMarker(sp.GetRequiredService<IUserManager>(), sp.GetRequiredService<ILibraryManager>(), sp.GetRequiredService<IUserDataManager>()),
            sp.GetRequiredService<IUserDataManager>(),
            sp.GetRequiredService<TimeProvider>(),
            logs.CreateLogger("Raven.Companion.Watched")));
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Watched.WatchedQueue>());
        // Timing Watched/Unwatched and each watch-state listener for an admin (registered last, so it's
        // stopped first: the listeners are put back before anything else lets go of its own).
        serviceCollection.AddSingleton(sp =>
        {
            var plugins = sp.GetService<MediaBrowser.Common.Plugins.IPluginManager>();
            return new Raven.Companion.WatchTiming.WatchChangeTiming(
                sp.GetRequiredService<IUserDataManager>(),
                assembly => plugins?.Plugins.FirstOrDefault(p => p.Instance?.GetType().Assembly == assembly)?.Name,
                sp.GetRequiredService<TimeProvider>());
        });
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.WatchTiming.WatchChangeTiming>());
        // The nightly tasks' results, fingerprints and unreadable files: one database, one row per
        // title.
        serviceCollection.AddSingleton(sp =>
        {
            var path = Path.Combine(CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()), "companion.db");
            using var server = System.Diagnostics.Process.GetCurrentProcess();
            if (Raven.Companion.Offsite.PendingRestore.Apply(path, server.StartTime))
            {
                sp.GetRequiredService<ILogger<Raven.Companion.Storage.CompanionDb>>().LogInformation("Raven Companion: its database was restored from a backup; the one before is kept beside it for 30 days");
            }

            return new Raven.Companion.Storage.CompanionDb(path, sp.GetRequiredService<ILogger<Raven.Companion.Storage.CompanionDb>>());
        });
        serviceCollection.AddHostedService<Raven.Companion.Storage.DatabaseCopier>();
        // The encrypted weekly backup in an admin's private GitHub repository.
        serviceCollection.AddSingleton<Raven.Companion.Offsite.IHousehold, Raven.Companion.Offsite.JellyfinHousehold>();
        serviceCollection.AddSingleton(sp =>
        {
            var folder = CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>());
            return new Raven.Companion.Offsite.OffsiteKeeper(
                Path.Combine(folder, "companion.db"),
                sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
                new Raven.Companion.Offsite.OffsiteStore(folder),
                new Raven.Companion.Offsite.GitHubShelf(new HttpClient { Timeout = TimeSpan.FromHours(1) }),
                sp.GetRequiredService<Raven.Companion.Offsite.IHousehold>(),
                sp.GetRequiredService<TimeProvider>());
        });
        serviceCollection.AddSingleton<Raven.Companion.Offsite.OffsiteKeeping>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Offsite.OffsiteKeeping>());
        // What's kept by a title follows it when its file is replaced under another name.
        serviceCollection.AddSingleton<Raven.Companion.Titles.ITitleLibrary, Raven.Companion.Titles.JellyfinTitleLibrary>();
        serviceCollection.AddSingleton<Raven.Companion.Titles.IListShelf, Raven.Companion.Titles.JellyfinListShelf>();
        serviceCollection.AddSingleton<Raven.Companion.Titles.TitleLists>();
        serviceCollection.AddSingleton<Raven.Companion.Titles.IAppSettings, Raven.Companion.Titles.JellyfinAppSettings>();
        serviceCollection.AddSingleton<Raven.Companion.Titles.TitleSettings>();
        serviceCollection.AddSingleton(sp =>
        {
            var channels = sp.GetRequiredService<ChannelHub>();
            var lists = sp.GetRequiredService<Raven.Companion.Titles.TitleLists>();
            var settings = sp.GetRequiredService<Raven.Companion.Titles.TitleSettings>();
            var records = sp.GetRequiredService<Raven.Companion.Insights.PeopleRecords>();
            return new Raven.Companion.Titles.TitleFollower(
                sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
                sp.GetRequiredService<Raven.Companion.Titles.ITitleLibrary>(),
                [
                    sp.GetRequiredService<PartnerHub>(), sp.GetRequiredService<Raven.Companion.Playlists.PlaylistRecordBook>(), sp.GetRequiredService<Raven.Companion.Diary.DiaryHub>(),
                    channels, sp.GetRequiredService<ChannelPlaces>(),
                    sp.GetRequiredService<Raven.Companion.Insights.ThreadBook>(), sp.GetRequiredService<Raven.Companion.Insights.TimelineNoteBook>(),
                    sp.GetRequiredService<Raven.Companion.Franchises.FranchiseStore>(), lists, settings, records,
                ],
                () => lists.Look().Concat(channels.Titles()).Concat(settings.Titles()).Concat(records.Titles()),
                sp.GetRequiredService<ILogger<Raven.Companion.Titles.TitleFollower>>());
        });
        serviceCollection.AddHostedService<Raven.Companion.Titles.TitleFollowing>();
        // Titles' own quick replies for their chats, worked out as titles come and change.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Replies.TitleReplies(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<MediaBrowser.Controller.Library.ILibraryManager>(), TimeProvider.System));
        serviceCollection.AddHostedService(sp => new Raven.Companion.Replies.TitleRepliesKeeping(
            sp.GetRequiredService<Raven.Companion.Replies.TitleReplies>(), sp.GetRequiredService<MediaBrowser.Controller.Library.ILibraryManager>(), TimeProvider.System,
            sp.GetRequiredService<ILogger<Raven.Companion.Replies.TitleRepliesKeeping>>()));
        // What was a deleted account's alone goes with it.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Accounts.AccountKeeper(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
            () => sp.GetRequiredService<IUserManager>().GetUsers().Select(u => u.Id).ToList(),
            sp.GetRequiredService<Raven.Companion.Diary.DiaryHub>(), sp.GetRequiredService<PartnerHub>(), sp.GetRequiredService<Raven.Companion.Devices.DeviceHub>(),
            sp.GetRequiredService<Raven.Companion.Trusted.TrustedDevices>(), sp.GetRequiredService<ChannelHub>(),
            sp.GetRequiredService<Raven.Companion.Metadata.MetadataEditorStore>(), sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddHostedService<Raven.Companion.Accounts.AccountKeeping>();
        // A daily copy of everyone's own marks in Jellyfin, to restore from.
        serviceCollection.AddSingleton<Raven.Companion.Marks.IMarksShelf, Raven.Companion.Marks.JellyfinMarksShelf>();
        serviceCollection.AddSingleton<Raven.Companion.Marks.MarksKeeper>();
        serviceCollection.AddSingleton<Raven.Companion.Marks.MarksKeeping>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Marks.MarksKeeping>());
        // Subtitle readings for track kinds, and the household's ways of watching.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Tracks.TrackFactsStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        // Theme songs kept beside the database, so details pages' music never wakes a media disk.
        serviceCollection.AddSingleton<Raven.Companion.Themes.ThemeKeeper>();
        // Catch up's pictures, kept beside the database from what each person last watched, so opening it wakes no media disk.
        serviceCollection.AddSingleton(sp => new Raven.Companion.Stills.StillStore(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
            Path.Combine(CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()), "stills"),
            sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton<Raven.Companion.Stills.StillKeeper>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Stills.StillKeeper>());
        // A newly added title read soon after it arrives instead of that night: everything the nightly tasks would find in it.
        serviceCollection.AddSingleton<Raven.Companion.Scanning.TogetherReader>();
        serviceCollection.AddSingleton<Raven.Companion.Tracks.NewTitleWork>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<Raven.Companion.Tracks.NewTitleWork>());
        serviceCollection.AddHostedService(sp => new Raven.Companion.Tracks.NewTitleReader(
            sp.GetRequiredService<ILibraryManager>(), sp.GetRequiredService<IMediaSourceManager>(), sp.GetRequiredService<ISessionManager>(), sp.GetRequiredService<Raven.Companion.Tracks.NewTitleWork>(), sp.GetRequiredService<Raven.Companion.TrackFixes.PictureLines>(), sp.GetRequiredService<Raven.Companion.Unwanted.UnwantedTracks>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Tracks.HouseholdLooks(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Timing.TimingStore(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Bars.BarStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        // What the retired title clips (openings, moments, cutouts) left on the server, cleared at start.
        serviceCollection.AddHostedService(sp => new Raven.Companion.Storage.RetiredClipsCleaner(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(),
            CompanionFolders.Data(sp.GetRequiredService<IApplicationPaths>()),
            sp.GetRequiredService<ILogger<Raven.Companion.Storage.RetiredClipsCleaner>>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Mix.MixStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Credits.CreditStore(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Intros.IntroStore(sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Comics.ComicStore(
            Path.Combine(CompanionFolders.Cache(sp.GetRequiredService<IApplicationPaths>()), "comics")));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Catalogs.CatalogFetcher(
            Raven.Companion.Catalogs.CatalogFetcher.NewClient(),
            Path.Combine(CompanionFolders.Cache(sp.GetRequiredService<IApplicationPaths>()), "catalog-books")));
        serviceCollection.AddSingleton(sp => new Raven.Companion.Catalogs.CatalogPositions(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>()));
        serviceCollection.AddSingleton(sp => new SsoService(
            () => SsoSettings.From(Plugin.Instance?.Configuration),
            new JellyfinSsoAccounts(sp.GetRequiredService<IUserManager>(), sp.GetRequiredService<IDeviceManager>(), sp.GetRequiredService<ISessionManager>()),
            new HttpClient { Timeout = TimeSpan.FromSeconds(20) },
            sp.GetRequiredService<TimeProvider>()));

        // Metadata editors: who may edit where, the log of every change, and per-editor limits (memory only).
        serviceCollection.AddSingleton(sp => new Raven.Companion.Metadata.MetadataEditorStore(
            sp.GetRequiredService<Raven.Companion.Storage.CompanionDb>(), sp.GetRequiredService<TimeProvider>()));
        serviceCollection.AddSingleton<Raven.Companion.Metadata.MetadataLimiter>();
        serviceCollection.AddSingleton<Raven.Companion.Metadata.IMetadataServer, Raven.Companion.Metadata.JellyfinMetadataServer>();

        // The nightly tasks (run through the shell's adapters, which keep their old names) and the segment provider.
        serviceCollection.AddSingleton<Raven.Companion.Credits.CreditScanJob>();
        serviceCollection.AddSingleton<Raven.Companion.Intros.IntroScanJob>();
        serviceCollection.AddSingleton<Raven.Companion.Lines.LineIndexJob>();
        // Admin tools that change files: tags fixed in place, signs and foreign-lines tracks made beside videos.
        serviceCollection.AddSingleton<Raven.Companion.TrackFixes.TrackFixer>();
        // Free up space: what nobody has watched for a long time, and deleting one of them.
        serviceCollection.AddSingleton<Raven.Companion.Space.SpaceKeeper>();
        // Unwanted tracks: the rules, one title's preview and a dry run over a library; and removing what a dry run listed.
        serviceCollection.AddSingleton<Raven.Companion.Unwanted.TrackLists>();
        serviceCollection.AddSingleton<Raven.Companion.Unwanted.OriginalLanguages>();
        serviceCollection.AddSingleton<Raven.Companion.Unwanted.UnwantedTracks>();
        serviceCollection.AddSingleton<Raven.Companion.Unwanted.TrackRemover>();
        serviceCollection.AddSingleton<Raven.Companion.Unwanted.TrackCheckJob>();
        serviceCollection.AddSingleton<Raven.Companion.Unwanted.TrackRemoveJob>();
        serviceCollection.AddSingleton<Microsoft.Extensions.Hosting.IHostedService>(sp => sp.GetRequiredService<Raven.Companion.Unwanted.TrackRemover>());
        // Smart subtitle styling's picture reading: signs' places and writing low in the picture.
        serviceCollection.AddSingleton<Raven.Companion.TrackFixes.PictureLines>();
        serviceCollection.AddSingleton<Raven.Companion.Lines.SpokenLinesNight>();
        serviceCollection.AddSingleton<Raven.Companion.Timing.TimingScanJob>();
        serviceCollection.AddSingleton<Raven.Companion.Subtitles.PictureSubtitles>();
        serviceCollection.AddSingleton<Raven.Companion.Subtitles.PgsSubtitles>();
        serviceCollection.AddSingleton<Raven.Companion.SmartCollections.SmartCollectionJob>();
        serviceCollection.AddSingleton<Raven.Companion.Segments.CompanionSegmentProvider>();

        ForwardServerServices(serviceCollection, host, Controllers);
    }

    /// <summary>
    /// Passes through every server service the logic's classes take that the logic doesn't make
    /// itself (Jellyfin's managers, paths, the encoder...), looked up in the server's container.
    /// Each goes in as the server's own instance, never through a factory: a container disposes
    /// what its factories made when it's disposed, so the logic's container (disposed on every
    /// swap) used to dispose Jellyfin's SessionManager, SyncPlay and the rest, breaking sign-in,
    /// live connections and every request needing a session until the server restarted.
    /// </summary>
    public static void ForwardServerServices(IServiceCollection services, IServiceProvider host, IEnumerable<Type> alsoBuilt)
    {
        var registered = services.Select(d => d.ServiceType).ToHashSet();
        var built = services.Select(d => d.ImplementationType).OfType<Type>().Concat(alsoBuilt).ToList();
        var wanted = new HashSet<Type>
        {
            typeof(IApplicationPaths), typeof(ILibraryManager), typeof(IUserManager), typeof(IUserDataManager),
            typeof(ISessionManager), typeof(IDeviceManager), typeof(MediaBrowser.Controller.SyncPlay.ISyncPlayManager),
            typeof(MediaBrowser.Common.Plugins.IPluginManager), typeof(MediaBrowser.Controller.Playlists.IPlaylistManager),
            typeof(MediaBrowser.Controller.Providers.IProviderManager), typeof(MediaBrowser.Model.IO.IFileSystem),
        };
        foreach (var type in built)
        {
            var constructor = type.GetConstructors().OrderByDescending(c => c.GetParameters().Length).FirstOrDefault();
            foreach (var p in constructor?.GetParameters() ?? [])
            {
                wanted.Add(p.ParameterType);
            }
        }

        foreach (var type in wanted)
        {
            if (registered.Contains(type) || (type.IsGenericType && type.GetGenericTypeDefinition() == typeof(ILogger<>))
                || type == typeof(IServiceProvider) || type.Assembly == typeof(LogicServices).Assembly || type.IsValueType || type == typeof(string))
            {
                continue;
            }

            // The server's instance as it is (not owned here, so never disposed with the logic);
            // one the server doesn't have stays unregistered and fails only where it's asked for.
            if (host.GetService(type) is { } instance)
            {
                services.AddSingleton(type, instance);
            }
        }
    }

    /// <summary>The hosted services, in the order they're started.</summary>
    public static IReadOnlyList<IHostedService> Hosted(IServiceProvider services) => services.GetServices<IHostedService>().ToList();
}
