using System.IO.Compression;
using System.Text.Json;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Raven.Companion.Storage;

namespace Raven.Companion.Offsite;

/// <summary>Someone in a backup, and who has their data once it's restored.</summary>
/// <param name="Name">Their name in the backup.</param>
/// <param name="Here">same (the account is here), renamed (another account of the same name takes it over) or missing.</param>
public record BackedUpPerson(string Name, string Here);

/// <summary>A backup that was downloaded, opened and checked.</summary>
public record OpenedBackup(long At, IReadOnlyList<BackedUpPerson> People);

/// <summary>Where the off-site backup stands. The token and the key are never in it.</summary>
/// <param name="Repository">Where it goes; null when it isn't set up.</param>
/// <param name="Last">The last backup made.</param>
/// <param name="NextAt">When the next is due, ms.</param>
/// <param name="FailedAt">When the last try failed, ms.</param>
/// <param name="Problem">Why.</param>
/// <param name="Working">backup or open, while one is under way.</param>
/// <param name="Opened">The backup opened to be restored.</param>
/// <param name="OpenProblem">Why one couldn't be opened.</param>
/// <param name="RestartNeeded">A restore waits for the server to restart.</param>
public record OffsiteStatus(string? Repository, OffsiteFile? Last, long? NextAt, long? FailedAt, Said? Problem, string? Working, OpenedBackup? Opened, Said? OpenProblem, bool RestartNeeded);

/// <summary>
/// The off-site backup: once a week, the newest copy of the plugin's database and what the apps keep in
/// Jellyfin (<see cref="IHousehold.Settings"/>), encrypted here with the admin's passphrase and put in their
/// private GitHub repository, the newest <see cref="Kept"/> of them. Restoring downloads and checks one,
/// gives people whose accounts are new here their data by name, and waits for a restart to take the
/// database's place (<see cref="PendingRestore"/>).
/// </summary>
public class OffsiteKeeper
{
    /// <summary>How many backups are kept.</summary>
    public const int Kept = 4;

    /// <summary>The shortest passphrase taken.</summary>
    public const int ShortestPassphrase = 12;

    /// <summary>How often one is made.</summary>
    public static readonly TimeSpan Every = TimeSpan.FromDays(7);

    private static readonly TimeSpan TryAgain = TimeSpan.FromHours(6);
    private static readonly TimeSpan FreshCopy = TimeSpan.FromHours(1);
    private readonly string _path;
    private readonly string _work;
    private readonly DatabaseCopies _copies;
    private readonly long _version;
    private readonly OffsiteStore _store;
    private readonly GitHubShelf _shelf;
    private readonly IHousehold _household;
    private readonly TimeProvider _time;
    private readonly int _rounds;
    private readonly SemaphoreSlim _one = new(1, 1);
    private volatile string? _working;
    private volatile OpenedBackup? _opened;
    private volatile Said? _openProblem;

    /// <summary>Initializes a new instance of the <see cref="OffsiteKeeper"/> class for the database at [path].</summary>
    public OffsiteKeeper(string path, CompanionDb db, OffsiteStore store, GitHubShelf shelf, IHousehold household, TimeProvider time, int rounds = SealKey.DefaultRounds)
    {
        _path = path;
        _work = Path.Combine(Path.GetDirectoryName(path)!, "offsite-work");
        _copies = db.Copies ?? throw new ArgumentException("Only a database in a file can be backed up", nameof(db)); // English on purpose: an internal fault
        _version = db.Version;
        _store = store;
        _shelf = shelf;
        _household = household;
        _time = time;
        _rounds = rounds;
    }

    private DateTimeOffset Now => _time.GetUtcNow();

    private string OpenedDb => Path.Combine(_work, "opened.db");

    private string OpenedAbout => Path.Combine(_work, "opened.json");

    /// <summary>Where it stands.</summary>
    public OffsiteStatus Status()
    {
        var setup = _store.Read();
        return new(setup?.Repository, setup?.Last, setup is null ? null : Due(setup).ToUnixTimeMilliseconds(), setup?.FailedAt, setup?.Problem, _working, _opened, _openProblem, File.Exists(PendingRestore.For(_path)));
    }

    /// <summary>Whether a backup is due.</summary>
    public bool IsDue() => _store.Read() is { } setup && Due(setup) <= Now && !File.Exists(PendingRestore.For(_path));

    /// <summary>Sets it up, once GitHub has said the repository is private and the token may write to it.</summary>
    public async Task Connect(string repository, string token, string passphrase, CancellationToken cancellationToken)
    {
        if (passphrase.Length < ShortestPassphrase)
        {
            throw new SaidException(Said.It("offsite_short", $"The passphrase needs at least {ShortestPassphrase} characters.", ShortestPassphrase));
        }

        var place = new GitHubPlace(GitHubShelf.Repository(repository), token.Trim());
        if (place.Token.Length == 0 || place.Token.Any(c => c is < '!' or > '~'))
        {
            throw new SaidException(Said.It("offsite_token", "GitHub did not accept the token. It may be mistyped or expired."));
        }

        await _shelf.Ready(place, cancellationToken).ConfigureAwait(false);
        var there = await _shelf.List(place, cancellationToken).ConfigureAwait(false);
        _store.Write(new OffsiteSetup(place.Repository, place.Token, SealKey.New(passphrase, _rounds), Now.ToUnixTimeMilliseconds(), there.Count > 0, there.Count > 0 ? there[0] : null));
    }

    /// <summary>Forgets the token and key; the backups on GitHub stay.</summary>
    public void Disconnect() => _store.Write(null);

    /// <summary>The backups on GitHub.</summary>
    public Task<IReadOnlyList<OffsiteFile>> List(CancellationToken cancellationToken) => _shelf.List(Place(Setup()), cancellationToken);

    /// <summary>Says [work] (backup, open) is about to be done; false when something is under way.</summary>
    public bool Begin(string work)
    {
        if (Interlocked.CompareExchange(ref _working, work, null) is not null)
        {
            return false;
        }

        if (work == "open")
        {
            _openProblem = null;
        }

        return true;
    }

    /// <summary>Makes a backup. What goes wrong is kept (<see cref="OffsiteStatus.Problem"/>) and thrown.</summary>
    public async Task BackUp(CancellationToken cancellationToken)
    {
        var setup = _store.Read();
        await _one.WaitAsync(cancellationToken).ConfigureAwait(false);
        _working = "backup";
        var plain = Path.Combine(_work, "backup.zip");
        var closed = Path.Combine(_work, "backup.rvnbak");
        Directory.CreateDirectory(_work);
        try
        {
            if (setup is null)
            {
                return;
            }

            var now = Now;
            Fill(plain, now, cancellationToken);
            using (var from = File.OpenRead(plain))
            using (var to = File.Create(closed))
            {
                SealedFile.Seal(from, to, setup.Key, cancellationToken);
            }

            var place = Place(setup);
            var release = await _shelf.Ready(place, cancellationToken).ConfigureAwait(false);
            var before = await _shelf.List(place, cancellationToken).ConfigureAwait(false);
            OffsiteFile made;
            using (var content = File.OpenRead(closed))
            {
                made = await _shelf.Put(place, release, GitHubShelf.NameAt(now), content, cancellationToken).ConfigureAwait(false);
            }

            _store.Change(setup.Since, s => s with { Last = made, Waits = false, FailedAt = null, Problem = null });

            // Suddenly much smaller (a database started over): nothing earlier goes, it may be what's wanted back.
            if (before.Count == 0 || made.Bytes >= before[0].Bytes / 2)
            {
                foreach (var old in before.Skip(Kept - 1))
                {
                    await _shelf.Delete(place, old.Id, cancellationToken).ConfigureAwait(false);
                }
            }
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _store.Change(setup!.Since, s => s with { FailedAt = Now.ToUnixTimeMilliseconds(), Problem = (e as SaidException)?.Said ?? Said.It("offsite_failed", "The backup could not be made. The server's log says why.") });
            throw;
        }
        finally
        {
            File.Delete(plain);
            File.Delete(closed);
            _working = null;
            _one.Release();
        }
    }

    /// <summary>Downloads the backup [file], opens it with [passphrase] and checks it, ready to be restored.</summary>
    public async Task Open(long file, string passphrase, CancellationToken cancellationToken)
    {
        await _one.WaitAsync(cancellationToken).ConfigureAwait(false);
        _working = "open";
        var closed = Path.Combine(_work, "restore.rvnbak");
        var plain = Path.Combine(_work, "restore.zip");
        try
        {
            Forget();
            using (var to = File.Create(closed))
            {
                await _shelf.Get(Place(Setup()), file, to, cancellationToken).ConfigureAwait(false);
            }

            using (var from = File.OpenRead(closed))
            using (var to = File.Create(plain))
            {
                SealedFile.Open(from, to, passphrase, cancellationToken);
            }

            using (var zip = ZipFile.OpenRead(plain))
            {
                (zip.GetEntry("companion.db") ?? throw new InvalidDataException()).ExtractToFile(OpenedDb, overwrite: true);
                (zip.GetEntry("about.json") ?? throw new InvalidDataException()).ExtractToFile(OpenedAbout, overwrite: true);
            }

            if (!DatabaseCopies.IsWhole(OpenedDb))
            {
                throw new InvalidDataException();
            }

            if (PendingRestore.Version(OpenedDb) > _version)
            {
                throw new SaidException(Said.It("offsite_newer", "This backup was made by a newer Raven Companion. Update it on this server first."));
            }

            var about = About();
            var people = _household.People();
            var renamed = Renamed(about, people);
            _opened = new(about.At, about.People.Select(p => new BackedUpPerson(p.Name, people.Any(h => h.Id == p.Id) ? "same" : renamed.ContainsKey(p.Id) ? "renamed" : "missing")).ToList());
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            Forget();
            _openProblem = (e as SaidException)?.Said ?? (e is InvalidDataException or JsonException
                ? Said.It("offsite_damaged", "This backup is damaged or incomplete. Choose another one.")
                : Said.It("offsite_open_failed", "The backup could not be opened. The server's log says why."));
            throw;
        }
        finally
        {
            File.Delete(closed);
            File.Delete(plain);
            _working = null;
            _one.Release();
        }
    }

    /// <summary>
    /// Restores the opened backup: the database at the next restart, and with [settings] everyone's watchlists
    /// and settings now, over theirs here.
    /// </summary>
    public void Restore(bool settings)
    {
        if (!_one.Wait(0))
        {
            throw Busy();
        }

        try
        {
            if (_opened is null || !File.Exists(OpenedDb))
            {
                throw new SaidException(Said.It("offsite_open_first", "Open the backup again first."));
            }

            var about = About();
            var people = _household.People();
            var renamed = Renamed(about, people);
            PendingRestore.Rename(OpenedDb, renamed);
            if (settings)
            {
                _household.Save(about.Settings
                    .Select(s => s with { Person = renamed.GetValueOrDefault(s.Person, s.Person), Value = Rewrite(s.Value, renamed) })
                    .Where(s => people.Any(p => p.Id == s.Person)).ToList());
            }

            PendingRestore.Stage(OpenedDb, _path, Now);
            Forget();
        }
        finally
        {
            _one.Release();
        }
    }

    /// <summary>Lets go of a backup that was opened, or that waits for the restart.</summary>
    public void Discard()
    {
        if (!_one.Wait(0))
        {
            throw Busy();
        }

        try
        {
            Forget();
            File.Delete(PendingRestore.For(_path));
        }
        finally
        {
            _one.Release();
        }
    }

    /// <summary>As the server starts: what a stop part-way left goes, and databases replaced long ago.</summary>
    public void Tidy()
    {
        if (Directory.Exists(_work))
        {
            Directory.Delete(_work, true);
        }

        PendingRestore.Tidy(_path, Now);
    }

    private static SaidException Busy() => new(Said.It("offsite_busy", "A backup is being made or opened. Try again when it is done."));

    private static GitHubPlace Place(OffsiteSetup setup) => new(setup.Repository, setup.Token);

    private static DateTimeOffset Due(OffsiteSetup setup)
    {
        var due = setup.Waits ? DateTimeOffset.FromUnixTimeMilliseconds(setup.Since) + Every
            : setup.Last is { } last ? DateTimeOffset.FromUnixTimeMilliseconds(last.At) + Every
            : DateTimeOffset.FromUnixTimeMilliseconds(setup.Since);
        return setup.FailedAt is { } failed && DateTimeOffset.FromUnixTimeMilliseconds(failed) + TryAgain is var again && again > due ? again : due;
    }

    /// <summary>Those in the backup whose account isn't here, by the account here with their name (and not in the backup itself).</summary>
    private static Dictionary<Guid, Guid> Renamed(Backup about, IReadOnlyList<(Guid Id, string Name)> here) =>
        about.People.Where(p => here.All(h => h.Id != p.Id))
            .Select(p => (Was: p.Id, Now: here.Where(h => string.Equals(h.Name, p.Name, StringComparison.OrdinalIgnoreCase) && about.People.All(b => b.Id != h.Id)).Select(h => h.Id).FirstOrDefault()))
            .Where(p => p.Now != Guid.Empty).ToDictionary(p => p.Was, p => p.Now);

    private static string Rewrite(string value, Dictionary<Guid, Guid> renamed) =>
        renamed.Aggregate(value, (v, p) => v.Replace(p.Key.ToString("N"), p.Value.ToString("N"), StringComparison.Ordinal).Replace(p.Key.ToString("D"), p.Value.ToString("D"), StringComparison.Ordinal));

    private OffsiteSetup Setup() => _store.Read() ?? throw new SaidException(Said.It("offsite_not_set_up", "The off-site backup is not set up."));

    private Backup About() => JsonSerializer.Deserialize<Backup>(File.ReadAllText(OpenedAbout)) is { People: not null, Settings: not null } about ? about : throw new InvalidDataException();

    private void Forget()
    {
        _opened = null;
        Directory.CreateDirectory(_work);
        File.Delete(OpenedDb);
        File.Delete(OpenedAbout);
    }

    private void Fill(string path, DateTimeOffset now, CancellationToken cancellationToken)
    {
        var copy = _copies.NewestAt() is { } newest && newest <= now && now - newest < FreshCopy ? _copies.All()[0] : _copies.Make(now, cancellationToken);
        File.Delete(path);
        using var zip = ZipFile.Open(path, ZipArchiveMode.Create);
        zip.CreateEntryFromFile(copy, "companion.db", CompressionLevel.Optimal);
        using var about = zip.CreateEntry("about.json", CompressionLevel.Optimal).Open();
        JsonSerializer.Serialize(about, new Backup(now.ToUnixTimeMilliseconds(), _household.People().Select(p => new Person(p.Id, p.Name)).ToList(), _household.Settings()));
    }

    private sealed record Person(Guid Id, string Name);

    private sealed record Backup(long At, IReadOnlyList<Person> People, IReadOnlyList<KeptSetting> Settings);
}

/// <summary>Runs <see cref="OffsiteKeeper"/>: hourly when a backup is due, and what an admin asks for at once.</summary>
public class OffsiteKeeping(OffsiteKeeper keeper, TimeProvider time, ILogger<OffsiteKeeping> log) : BackgroundService
{
    private readonly System.Threading.Channels.Channel<Func<CancellationToken, Task>> _asked = System.Threading.Channels.Channel.CreateUnbounded<Func<CancellationToken, Task>>();

    /// <summary>Makes a backup now; false when something is under way.</summary>
    public bool BackUp() => Ask("backup", keeper.BackUp);

    /// <summary>Opens the backup [file]; false when something is under way.</summary>
    public bool Open(long file, string passphrase) => Ask("open", token => keeper.Open(file, passphrase, token));

    /// <inheritdoc />
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        try
        {
            keeper.Tidy();
        }
        catch (IOException e)
        {
            log.LogWarning(e, "Raven Companion: what the off-site backup left couldn't be cleared away");
        }

        await Task.WhenAll(Task.Run(() => Weekly(stoppingToken), CancellationToken.None), Task.Run(() => Working(stoppingToken), CancellationToken.None)).ConfigureAwait(false);
    }

    private bool Ask(string work, Func<CancellationToken, Task> what) => keeper.Begin(work) && _asked.Writer.TryWrite(what);

    private async Task Weekly(CancellationToken stoppingToken)
    {
        try
        {
            // After the day's own copies.
            await Task.Delay(TimeSpan.FromMinutes(10), time, stoppingToken).ConfigureAwait(false);
            while (true)
            {
                if (keeper.IsDue())
                {
                    BackUp();
                }

                await Task.Delay(TimeSpan.FromHours(1), time, stoppingToken).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping (or swapped out): the next logic carries on.
        }
    }

    private async Task Working(CancellationToken stoppingToken)
    {
        try
        {
            await foreach (var what in _asked.Reader.ReadAllAsync(stoppingToken).ConfigureAwait(false))
            {
                try
                {
                    await what(stoppingToken).ConfigureAwait(false);
                }
                catch (SaidException e)
                {
                    log.LogWarning("Raven Companion: off-site backup: {Why}", e.Said.English);
                }
                catch (Exception e) when (!stoppingToken.IsCancellationRequested)
                {
                    log.LogWarning(e, "Raven Companion: the off-site backup failed");
                }
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping.
        }
    }
}
