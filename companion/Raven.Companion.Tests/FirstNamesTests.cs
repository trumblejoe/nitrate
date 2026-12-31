using System.Security.Cryptography;
using System.Text;
using Jellyfin.Database.Implementations;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Database.Implementations.Locking;
using MediaBrowser.Common.Configuration;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging.Abstractions;
using Xunit;
using Fake = Raven.Companion.Tests.SmartCollectionTriggerTests.Fake;

namespace Raven.Companion.Tests;

/// <summary>What was kept under the plugin's first name is carried over whole (FirstNames, KeptRenamed).</summary>
public sealed class FirstNamesTests : IDisposable
{
    private readonly string _root = Directory.CreateTempSubdirectory("raven-first-names").FullName;

    public void Dispose() => Directory.Delete(_root, true);

    private string Data => Path.Combine(_root, "data");

    private string Config => Path.Combine(_root, "config");

    private IApplicationPaths Paths => Fake.Of<IApplicationPaths>(f =>
    {
        f.Answers["DataPath"] = _ => Data;
        f.Answers["CachePath"] = _ => Path.Combine(_root, "cache");
        f.Answers["ConfigurationDirectoryPath"] = _ => Config;
        f.Answers["PluginConfigurationsPath"] = _ => Path.Combine(_root, "plugins", "configurations");
    });

    private static string Id(string name) => new Guid(MD5.HashData(Encoding.Unicode.GetBytes(name))).ToString("D");

    private string Put(string text, params string[] path)
    {
        var file = Path.Combine([_root, .. path]);
        Directory.CreateDirectory(Path.GetDirectoryName(file)!);
        File.WriteAllText(file, text);
        return file;
    }

    private void Move() => FirstNames.Move(Paths, typeof(Plugin).Assembly);

    [Fact]
    public void TheFoldersSettingsAndSchedulesMoveOnce()
    {
        Put("records", "data", "nitrate-companion", "companion.db");
        Put("song", "data", "nitrate-companion", "themes", "a.m4a");
        Put("page", "cache", "nitrate-companion", "comics", "1.jpg");
        Put("<PluginConfiguration />", "plugins", "configurations", "Nitrate.Companion.xml");
        Put("nightly", "config", "ScheduledTasks", Id("Nitrate.Companion.Credits.CreditScanner") + ".js");
        Put("last run", "data", "ScheduledTasks", Id("Nitrate.Companion.Unwanted.UnwantedTrackRemover") + ".js");
        Put("another's", "config", "ScheduledTasks", Id("Some.Other.Task") + ".js");

        Move();
        Move();

        Assert.Equal("records", File.ReadAllText(Path.Combine(CompanionFolders.Data(Paths), "companion.db")));
        Assert.True(File.Exists(Path.Combine(Data, "raven-companion", "themes", "a.m4a")));
        Assert.True(File.Exists(Path.Combine(CompanionFolders.Cache(Paths), "comics", "1.jpg")));
        Assert.Equal("<PluginConfiguration />", File.ReadAllText(Path.Combine(_root, "plugins", "configurations", "Raven.Companion.xml")));
        Assert.Equal("nightly", File.ReadAllText(Path.Combine(Config, "ScheduledTasks", Id("Raven.Companion.Credits.CreditScanner") + ".js")));
        Assert.Equal("last run", File.ReadAllText(Path.Combine(Data, "ScheduledTasks", Id("Raven.Companion.Unwanted.UnwantedTrackRemover") + ".js")));
        Assert.True(File.Exists(Path.Combine(Config, "ScheduledTasks", Id("Some.Other.Task") + ".js")));
        Assert.DoesNotContain(Directory.EnumerateFileSystemEntries(_root, "*", SearchOption.AllDirectories), f => Path.GetFileName(f).Contains("nitrate", StringComparison.OrdinalIgnoreCase));
    }

    [Fact]
    public void WhatIsThereUnderTheNewNameIsNeverReplaced()
    {
        Put("old", "data", "nitrate-companion", "companion.db");
        Put("new", "data", "raven-companion", "companion.db");
        Put("old", "plugins", "configurations", "Nitrate.Companion.xml");
        Put("new", "plugins", "configurations", "Raven.Companion.xml");
        Move();
        Assert.Equal("new", File.ReadAllText(Path.Combine(CompanionFolders.Data(Paths), "companion.db")));
        Assert.Equal("old", File.ReadAllText(Path.Combine(Data, "nitrate-companion", "companion.db")));
        Assert.Equal("new", File.ReadAllText(Path.Combine(_root, "plugins", "configurations", "Raven.Companion.xml")));
    }

    [Fact]
    public void AnEmptyFolderDoesNotStandInTheWay()
    {
        Put("records", "data", "nitrate-companion", "companion.db");
        Directory.CreateDirectory(Path.Combine(Data, "raven-companion"));
        Move();
        Assert.True(File.Exists(Path.Combine(CompanionFolders.Data(Paths), "companion.db")));
        Assert.Equal("raven-companion", Path.GetFileName(CompanionFolders.Data(Paths)));
    }

    [Fact]
    public void AFolderThatCouldNotBeMovedGoesOnBeingUsed()
    {
        Assert.Equal("raven-companion", Path.GetFileName(CompanionFolders.Data(Paths)));
        Put("records", "data", "nitrate-companion", "companion.db");
        Assert.True(File.Exists(Path.Combine(CompanionFolders.Data(Paths), "companion.db")));
    }

    [Fact]
    public async Task TheAppsSettingsBackupsAndScriptsMove()
    {
        using var server = new Server();
        var (joe, sam) = (Guid.NewGuid(), Guid.NewGuid());
        const string backup = """{"deviceId":"ab.12-x","deviceName":"TV","settings":{"playback":{"nitrateDecoder":["h264"],"trouble":{"hevc|nitrate|1080":2}}},"note":"I like nitrate film"}""";
        const string saved = """{"slot":1,"profileId":"p-7","device":{"deviceId":"other"}}""";
        using (var db = server.CreateDbContext())
        {
            void Add(Guid user, string id, string key, string value, string client = "nitrate") =>
                db.CustomItemDisplayPreferences.Add(new CustomItemDisplayPreferences(user, Guid.Parse(Id(id)), client, key, value));
            Add(joe, "nitrate-display", "theme", "\"midnight\"");
            Add(joe, "nitrate-display", "hero", "\"old\"");
            Add(joe, "raven-display", "hero", "\"new\"", "raven");
            Add(sam, "nitrate-display", "hero", "\"sam's\"");
            Add(joe, "nitrate-devices", "ab.12-x", "{}");
            Add(joe, "nitrate-device-ab12-x", "backup", backup);
            Add(joe, "nitrate-saved-p-7", "1", saved);
            Add(joe, "nitrate-writing", "script", "\"nitrateFilm\" INT. BOOTH");
            Add(joe, "usersettings", "skin", "dark", "emby");
            db.DisplayPreferences.Add(new DisplayPreferences(joe, Guid.Parse(Id("nitrate-display")), "nitrate"));
            db.DisplayPreferences.Add(new DisplayPreferences(joe, Guid.Parse(Id("nitrate-saved-p-7")), "nitrate"));
            db.SaveChanges();
        }

        await server.Start(Paths);
        await server.Start(Paths);

        using var now = server.CreateDbContext();
        string? Get(Guid user, string id, string key, string client = "raven") =>
            now.CustomItemDisplayPreferences.AsNoTracking().SingleOrDefault(p => p.UserId == user && p.ItemId == Guid.Parse(Id(id)) && p.Client == client && p.Key == key)?.Value;
        Assert.Equal("\"midnight\"", Get(joe, "raven-display", "theme"));
        Assert.Equal("\"new\"", Get(joe, "raven-display", "hero"));
        Assert.Equal("\"sam's\"", Get(sam, "raven-display", "hero"));
        Assert.Equal("{}", Get(joe, "raven-devices", "ab.12-x"));
        Assert.Equal(backup.Replace("nitrateDecoder", "ravenDecoder").Replace("|nitrate|", "|raven|"), Get(joe, "raven-device-ab12-x", "backup"));
        Assert.Equal(saved, Get(joe, "raven-saved-p-7", "1"));
        Assert.Equal("\"nitrateFilm\" INT. BOOTH", Get(joe, "raven-writing", "script"));
        Assert.Equal("dark", Get(joe, "usersettings", "skin", "emby"));
        Assert.Empty(now.CustomItemDisplayPreferences.Where(p => p.Client == "nitrate"));
        Assert.Equal(2, now.DisplayPreferences.Count(p => p.Client == "raven"));
        Assert.Empty(now.DisplayPreferences.Where(p => p.Client == "nitrate"));
    }

    [Fact]
    public async Task MarksAndCoversMove()
    {
        using var server = new Server();
        Directory.CreateDirectory(Path.Combine(Data, "raven-companion"));
        var (collection, playlist, both) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
        using (var db = server.CreateDbContext())
        {
            foreach (var id in new[] { collection, playlist, both })
            {
                db.BaseItems.Add(new BaseItemEntity { Id = id, Type = "Playlist" });
            }

            void Mark(Guid id, string name, string value) => db.BaseItemProviders.Add(new BaseItemProvider { ItemId = id, Item = null!, ProviderId = name, ProviderValue = value });
            Mark(collection, "NitrateFranchise", "alien");
            Mark(collection, "Tmdb", "8091");
            Mark(playlist, "NitrateGroup", "g1");
            Mark(both, "NitrateGroup", "old");
            Mark(both, "RavenGroup", "new");
            db.BaseItemImageInfos.Add(new BaseItemImageInfo { Id = Guid.NewGuid(), ItemId = playlist, Item = null!, Path = "%AppDataPath%/nitrate-companion/watch-orders/pictures/a.jpg" });
            db.BaseItemImageInfos.Add(new BaseItemImageInfo { Id = Guid.NewGuid(), ItemId = collection, Item = null!, Path = "/films/nitrate-companion.jpg" });
            db.SaveChanges();
        }

        await server.Start(Paths);

        using var now = server.CreateDbContext();
        Assert.Equal(
            new[] { "RavenFranchise=alien", "RavenGroup=g1", "RavenGroup=new", "Tmdb=8091" },
            now.BaseItemProviders.AsEnumerable().Select(p => p.ProviderId + "=" + p.ProviderValue).Order(StringComparer.Ordinal));
        Assert.Equal(new[] { "%AppDataPath%/raven-companion/watch-orders/pictures/a.jpg", "/films/nitrate-companion.jpg" }, now.BaseItemImageInfos.Select(i => i.Path).OrderBy(p => p).ToList());
    }

    /// <summary>Jellyfin's own database, empty, in memory.</summary>
    internal sealed class Server : IDbContextFactory<JellyfinDbContext>, IDisposable
    {
        private readonly SqliteConnection _connection = new("Data Source=:memory:;Foreign Keys=False");

        public Server()
        {
            _connection.Open();
            using var db = CreateDbContext();
            db.Database.EnsureCreated();
        }

        public JellyfinDbContext CreateDbContext() => new(
            new DbContextOptionsBuilder<JellyfinDbContext>().UseSqlite(_connection).Options,
            NullLogger<JellyfinDbContext>.Instance,
            Fake.Of<IJellyfinDatabaseProvider>(_ => { }),
            new NoLockBehavior(NullLogger<NoLockBehavior>.Instance));

        public Task Start(IApplicationPaths paths) => new KeptRenamed(this, paths, NullLogger<KeptRenamed>.Instance).StartAsync(CancellationToken.None);

        public void Dispose() => _connection.Dispose();
    }
}
