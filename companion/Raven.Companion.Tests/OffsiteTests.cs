using System.Net;
using System.Text;
using System.Text.Json;
using Microsoft.Extensions.Time.Testing;
using Raven.Companion.Offsite;
using Raven.Companion.Storage;
using Raven.Companion.Tests.Hosting;
using Xunit;

namespace Raven.Companion.Tests;

/// <summary>The encrypted off-site backup: sealing, GitHub, the weekly rule, and restoring here or on a server set up anew.</summary>
public sealed class OffsiteTests : IDisposable
{
    private const string Pass = "correct horse battery";
    private readonly HostingKit.TempDir _dir = HostingKit.Temp();
    private readonly FakeTimeProvider _time = new(DateTimeOffset.UtcNow);
    private readonly GitHub _github = new();
    private readonly House _house = new();
    private readonly List<CompanionDb> _open = [];
    private readonly Guid _sam = Guid.NewGuid();

    public OffsiteTests() => _house.Accounts.Add((_sam, "Sam"));

    public void Dispose()
    {
        _open.ForEach(d => d.Dispose());
        Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
        _dir.Dispose();
    }

    private string Db(string server) => Path.Combine(_dir.Path, server, "companion.db");

    private (OffsiteKeeper Keeper, CompanionDb Db) Server(string name)
    {
        var db = new CompanionDb(Db(name));
        _open.Add(db);
        return (new OffsiteKeeper(Db(name), db, new OffsiteStore(Path.GetDirectoryName(Db(name))!), new GitHubShelf(new HttpClient(_github)), _house, _time, 10), db);
    }

    private void Close(CompanionDb db)
    {
        db.Dispose();
        Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
    }

    private static string Code(Action what) => Assert.Throws<SaidException>(what).Said.Code;

    private static async Task<string> Code(Func<Task> what) => (await Assert.ThrowsAsync<SaidException>(what)).Said.Code;

    [Theory]
    [InlineData(0)]
    [InlineData(5)]
    [InlineData(1 << 20)]
    [InlineData((1 << 20) + 1)]
    [InlineData(3 << 20)]
    public void WhatIsSealedOpensWithItsPassphraseOnlyAndWhole(int length)
    {
        var plain = new byte[length];
        new Random(1).NextBytes(plain);
        var key = SealKey.New(Pass, 10);
        byte[] Seal()
        {
            var to = new MemoryStream();
            SealedFile.Seal(new MemoryStream(plain), to, key);
            return to.ToArray();
        }

        byte[] Open(byte[] file, string pass = Pass)
        {
            var to = new MemoryStream();
            SealedFile.Open(new MemoryStream(file), to, pass);
            return to.ToArray();
        }

        var file = Seal();
        Assert.Equal(plain, Open(file));
        Assert.NotEqual(file, Seal());
        Assert.Equal("offsite_wrong_passphrase", Code(() => Open(file, "another passphrase")));

        // Cut off (also between two pieces), added to, changed, or its pieces swapped.
        Assert.Throws<SaidException>(() => Open(file[..^1]));
        Assert.Throws<SaidException>(() => Open([.. file, 0]));
        Assert.Throws<SaidException>(() => Open(file[..20]));
        foreach (var at in new[] { 0, 9, 13, 30, file.Length - 1 })
        {
            var changed = file.ToArray();
            changed[at] ^= 1;
            Assert.Throws<SaidException>(() => Open(changed));
        }

        const int Piece = (1 << 20) + 16;
        if (length > 1 << 20)
        {
            Assert.Throws<SaidException>(() => Open(file[..(44 + Piece)]));
        }

        if (length == 3 << 20)
        {
            Assert.Throws<SaidException>(() => Open([.. file[..44], .. file[(44 + Piece)..(44 + (2 * Piece))], .. file[44..(44 + Piece)], .. file[(44 + (2 * Piece))..]]));
        }
    }

    [Theory]
    [InlineData("joe/raven-backup", "joe/raven-backup")]
    [InlineData(" https://github.com/joe/raven-backup.git ", "joe/raven-backup")]
    [InlineData("github.com/joe/b/", "joe/b")]
    [InlineData("joe", null)]
    [InlineData("joe/..", null)]
    [InlineData("joe/a/b", null)]
    [InlineData("joe/a?x=1", null)]
    [InlineData("https://example.com/joe/b", null)]
    public void OnlyARepositorysNameIsTaken(string typed, string? name)
    {
        if (name is null)
        {
            Assert.Equal("offsite_repository_name", Code(() => GitHubShelf.Repository(typed)));
        }
        else
        {
            Assert.Equal(name, GitHubShelf.Repository(typed));
        }
    }

    [Fact]
    public async Task OnlyAPrivateRepositoryTheTokenMayWriteToIsTaken()
    {
        var (keeper, _) = Server("a");
        Assert.Equal("offsite_short", await Code(() => keeper.Connect("joe/b", "t", "too short", default)));
        Assert.Equal("offsite_token", await Code(() => keeper.Connect("joe/b", "wrong", Pass, default)));
        Assert.Equal("offsite_not_found", await Code(() => keeper.Connect("joe/other", "t", Pass, default)));
        _github.Private = false;
        Assert.Equal("offsite_public", await Code(() => keeper.Connect("joe/b", "t", Pass, default)));
        _github.Private = true;
        _github.ReadOnly = true;
        Assert.Equal("offsite_no_write", await Code(() => keeper.Connect("joe/b", "t", Pass, default)));
        _github.Down = true;
        Assert.Equal("offsite_unreachable", await Code(() => keeper.Connect("joe/b", "t", Pass, default)));
        Assert.Null(keeper.Status().Repository);

        // An empty one gets its first file, so that it can have a release.
        (_github.Down, _github.ReadOnly, _github.Empty) = (false, false, true);
        await keeper.Connect("joe/b", "t", Pass, default);
        Assert.False(_github.Empty);
        Assert.True(keeper.IsDue());
        var kept = await File.ReadAllTextAsync(Path.Combine(_dir.Path, "a", "offsite.json"));
        Assert.DoesNotContain(Pass, kept, StringComparison.Ordinal);
        Assert.DoesNotContain("\"t\"", JsonSerializer.Serialize(keeper.Status()), StringComparison.Ordinal);
        if (!OperatingSystem.IsWindows())
        {
            Assert.Equal(UnixFileMode.UserRead | UnixFileMode.UserWrite, File.GetUnixFileMode(Path.Combine(_dir.Path, "a", "offsite.json")));
        }

        // Made public since: nothing more goes there, and it says why.
        _github.Private = false;
        Assert.Equal("offsite_public", await Code(() => keeper.BackUp(default)));
        Assert.Equal("offsite_public", keeper.Status().Problem!.Code);
        Assert.Empty(_github.Files);
        Assert.False(keeper.IsDue());
        _time.Advance(TimeSpan.FromHours(6));
        Assert.True(keeper.IsDue());
    }

    [Fact]
    public async Task OneAWeekTheNewestFourKept()
    {
        var (keeper, db) = Server("a");
        db.PutRecord("big", "x", "x", Convert.ToHexString(System.Security.Cryptography.RandomNumberGenerator.GetBytes(200_000)), 1);
        await keeper.Connect("joe/b", "t", Pass, default);
        _github.Files.Add((1, "holiday.jpg", [1], true));
        for (var week = 0; week < 6; week++)
        {
            Assert.True(keeper.IsDue());
            await keeper.BackUp(default);
            Assert.False(keeper.IsDue());
            Assert.Null(keeper.Status().Working);
            _time.Advance(OffsiteKeeper.Every);
        }

        var files = await keeper.List(default);
        Assert.Equal(4, files.Count);
        Assert.Equal(keeper.Status().Last, files[0]);
        // Somebody else's file is left alone, and nothing readable went there.
        Assert.Contains(_github.Files, f => f.Name == "holiday.jpg");
        Assert.All(_github.Files.Where(f => f.Name != "holiday.jpg"), f => Assert.DoesNotContain("SQLite", Encoding.Latin1.GetString(f.Bytes), StringComparison.Ordinal));

        // An upload cut off is no backup: the earlier ones all stay, and the next try clears it away.
        _github.CutOff = true;
        await Assert.ThrowsAsync<SaidException>(() => keeper.BackUp(default));
        Assert.Equal(files, await keeper.List(default));
        _github.CutOff = false;

        // A database started over: smaller by far, so nothing earlier goes.
        db.DeleteRecord("big", "x", "x");
        _time.Advance(TimeSpan.FromDays(1));
        await keeper.BackUp(default);
        Assert.Equal(5, (await keeper.List(default)).Count);
        Assert.All(_github.Files, f => Assert.True(f.Whole));
        Assert.Empty(Directory.GetFiles(Path.Combine(_dir.Path, "a", "offsite-work")));
    }

    [Fact]
    public async Task RestoredOnTheSameServerAfterItRestarts()
    {
        var (keeper, db) = Server("a");
        db.PutRecord("diary", _sam.ToString("N"), "1", "\"then\"", 1);
        _house.Kept.Add(new(_sam, Guid.Empty, "watchlist:1", "then"));
        await keeper.Connect("joe/b", "t", Pass, default);
        await keeper.BackUp(default);
        db.PutRecord("diary", _sam.ToString("N"), "1", "\"now\"", 1);
        _house.Kept[0] = _house.Kept[0] with { Value = "now" };

        var file = (await keeper.List(default))[0].Id;
        Assert.Equal("offsite_wrong_passphrase", await Code(() => keeper.Open(file, "not the passphrase", default)));
        Assert.Equal("offsite_wrong_passphrase", keeper.Status().OpenProblem!.Code);
        Assert.Equal("offsite_open_first", Code(() => keeper.Restore(false)));
        await keeper.Open(file, Pass, default);
        Assert.Equal([new BackedUpPerson("Sam", "same")], keeper.Status().Opened!.People);
        keeper.Restore(false);
        Assert.True(keeper.Status().RestartNeeded);
        Assert.False(keeper.IsDue());
        Assert.Equal("now", _house.Kept[0].Value);
        Assert.Equal("\"now\"", db.Record("diary", _sam.ToString("N"), "1"));

        // Not for a new logic in the same server, only for a server started since.
        Close(db);
        Assert.False(PendingRestore.Apply(Db("a"), _time.GetUtcNow().AddHours(-1)));
        Assert.True(PendingRestore.Apply(Db("a"), _time.GetUtcNow().AddMinutes(1)));
        var (_, after) = Server("a");
        Assert.Equal("\"then\"", after.Record("diary", _sam.ToString("N"), "1"));
        Assert.False(PendingRestore.Apply(Db("a"), _time.GetUtcNow().AddMinutes(1)));

        // The one it replaced is kept a while.
        string[] Aside() => Directory.GetFiles(Path.Combine(_dir.Path, "a"), "*.before-restore-*");
        PendingRestore.Tidy(Db("a"), _time.GetUtcNow().AddDays(29));
        Assert.NotEmpty(Aside());
        PendingRestore.Tidy(Db("a"), _time.GetUtcNow().AddDays(31));
        Assert.Empty(Aside());
    }

    [Fact]
    public async Task OnAServerSetUpAnewPeopleGetTheirsByName()
    {
        var kim = Guid.NewGuid();
        _house.Accounts.Add((kim, "Kim"));
        var (old, db) = Server("a");
        db.PutRecord("diary", _sam.ToString("N"), "1", "{\"With\":\"" + kim.ToString("D") + "\",\"Me\":\"" + _sam.ToString("D") + "\"}", 1);
        db.PutPair("who", _sam.ToString("N") + "|x", "1");
        _house.Kept.Add(new(_sam, Guid.Empty, "watchlist:1", "{\"with\":\"" + _sam.ToString("D") + "\"}"));
        _house.Kept.Add(new(kim, Guid.Empty, "watchlist:2", "x"));
        await old.Connect("joe/b", "t", Pass, default);
        await old.BackUp(default);

        var sam = Guid.NewGuid();
        _house.Accounts.Clear();
        _house.Accounts.Add((sam, "sam"));
        _house.Kept.Clear();
        _house.Kept.Add(new(sam, Guid.Empty, "theme", "mine"));
        _house.Kept.Add(new(sam, Guid.Empty, "watchlist:1", "empty"));
        var (keeper, fresh) = Server("b");
        await keeper.Connect("https://github.com/joe/b", "t", "a new passphrase", default);
        // There are some already: one can be restored before any is made.
        Assert.False(keeper.IsDue());
        Assert.Equal((await keeper.List(default))[0], keeper.Status().Last);
        await keeper.Open((await keeper.List(default))[0].Id, Pass, default);
        Assert.Equal([new("Sam", "renamed"), new("Kim", "missing")], keeper.Status().Opened!.People);
        keeper.Restore(true);
        Assert.Equal(["theme=mine", "watchlist:1={\"with\":\"" + sam.ToString("D") + "\"}"], _house.Kept.Select(k => k.Key + "=" + k.Value).Order());
        Assert.All(_house.Kept, k => Assert.Equal(sam, k.Person));
        Close(fresh);
        Assert.True(PendingRestore.Apply(Db("b"), _time.GetUtcNow().AddMinutes(1)));
        var (_, after) = Server("b");
        Assert.Equal("{\"With\":\"" + kim.ToString("D") + "\",\"Me\":\"" + sam.ToString("D") + "\"}", after.Record("diary", sam.ToString("N"), "1"));
        Assert.Equal("1", after.Pair("who", sam.ToString("N") + "|x"));
    }

    [Fact]
    public async Task ARestoreCanBeCalledOffAndABackupFromANewerCompanionWaits()
    {
        var (keeper, db) = Server("a");
        await keeper.Connect("joe/b", "t", Pass, default);
        await keeper.BackUp(default);
        var file = (await keeper.List(default))[0].Id;
        await keeper.Open(file, Pass, default);
        keeper.Restore(false);
        keeper.Discard();
        Assert.False(keeper.Status().RestartNeeded);

        db.Execute("PRAGMA user_version = 99");
        _time.Advance(TimeSpan.FromHours(2));
        await keeper.BackUp(default);
        Assert.Equal("offsite_newer", await Code(async () => await keeper.Open((await keeper.List(default))[0].Id, Pass, default)));
        Assert.Null(keeper.Status().Opened);
        keeper.Disconnect();
        Assert.False(File.Exists(Path.Combine(_dir.Path, "a", "offsite.json")));
        Assert.Equal(2, _github.Files.Count);
    }

    /// <summary>Only what Raven's apps keep in Jellyfin's own database, for everyone.</summary>
    [Fact]
    public void RavensSettingsAreReadFromJellyfin()
    {
        using var server = new FirstNamesTests.Server();
        using (var db = server.CreateDbContext())
        {
            db.CustomItemDisplayPreferences.Add(new(_sam, Guid.Empty, "raven", "watchlist:1", "films"));
            db.CustomItemDisplayPreferences.Add(new(_sam, Guid.Empty, "emby", "landing", "home"));
            db.CustomItemDisplayPreferences.Add(new(_sam, Guid.Empty, "raven", "gone", null));
            db.SaveChanges();
        }

        Assert.Equal([new KeptSetting(_sam, Guid.Empty, "watchlist:1", "films")], new JellyfinHousehold(null!, null!, server).Settings());
    }

    private sealed class House : IHousehold
    {
        public List<(Guid Id, string Name)> Accounts { get; } = [];

        public List<KeptSetting> Kept { get; } = [];

        public IReadOnlyList<(Guid Id, string Name)> People() => Accounts.ToList();

        public IReadOnlyList<KeptSetting> Settings() => Kept.ToList();

        public void Save(IReadOnlyList<KeptSetting> settings)
        {
            foreach (var s in settings)
            {
                Kept.RemoveAll(k => (k.Person, k.Place, k.Key) == (s.Person, s.Place, s.Key));
                Kept.Add(s);
            }
        }
    }

    /// <summary>GitHub as its REST API answers, for one repository.</summary>
    private sealed class GitHub : HttpMessageHandler
    {
        private long _next = 10;
        private bool _released;

        public bool Private { get; set; } = true;

        public bool ReadOnly { get; set; }

        public bool Down { get; set; }

        public bool Empty { get; set; }

        public bool CutOff { get; set; }

        public List<(long Id, string Name, byte[] Bytes, bool Whole)> Files { get; } = [];

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            if (Down)
            {
                throw new HttpRequestException("no route");
            }

            var path = request.RequestUri!.AbsolutePath;
            Assert.Equal("Raven-Companion", request.Headers.UserAgent.ToString());
            if (request.Headers.Authorization?.Parameter != "t")
            {
                return new(HttpStatusCode.Unauthorized);
            }

            if (!path.StartsWith("/repos/joe/b", StringComparison.Ordinal))
            {
                return new(HttpStatusCode.NotFound);
            }

            path = path["/repos/joe/b".Length..];
            var asset = path.StartsWith("/releases/assets/", StringComparison.Ordinal) ? long.Parse(path["/releases/assets/".Length..], System.Globalization.CultureInfo.InvariantCulture) : 0;
            if (request.Method != HttpMethod.Get && ReadOnly)
            {
                return new(HttpStatusCode.Forbidden);
            }

            switch (request.Method.Method)
            {
                case "GET" when path.Length == 0:
                    return Json(new { @private = Private });
                case "GET" when path == "/releases/tags/raven-backup":
                    return _released ? Json(new { id = 7 }) : new(HttpStatusCode.NotFound);
                case "PUT" when path == "/contents/README.md":
                    Empty = false;
                    return Json(new { });
                case "POST" when path == "/releases":
                    if (Empty)
                    {
                        return new(HttpStatusCode.UnprocessableEntity);
                    }

                    _released = true;
                    return Json(new { id = 7 });
                case "GET" when path == "/releases/7/assets":
                    return Json(Files.Select(f => new { id = f.Id, name = f.Name, size = f.Bytes.Length, state = f.Whole ? "uploaded" : "starter" }));
                case "POST" when path == "/releases/7/assets" && request.RequestUri.Host == "uploads.github.com":
                    Files.Add((_next++, request.RequestUri.Query["?name=".Length..], await request.Content!.ReadAsByteArrayAsync(cancellationToken), !CutOff));
                    return Json(new { });
                case "GET" when asset > 0:
                    Assert.Equal("application/octet-stream", request.Headers.Accept.ToString());
                    return new(HttpStatusCode.OK) { Content = new ByteArrayContent(Files.Single(f => f.Id == asset).Bytes) };
                case "DELETE" when asset > 0:
                    Files.RemoveAll(f => f.Id == asset);
                    return new(HttpStatusCode.NoContent);
                default:
                    return new(HttpStatusCode.InternalServerError);
            }
        }

        private static HttpResponseMessage Json(object body) => new(HttpStatusCode.OK) { Content = new StringContent(JsonSerializer.Serialize(body), Encoding.UTF8, "application/json") };
    }
}
