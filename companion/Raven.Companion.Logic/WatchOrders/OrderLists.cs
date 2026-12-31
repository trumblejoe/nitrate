using System.IO.Compression;
using System.Net;
using System.Text.Json;

namespace Raven.Companion.WatchOrders;

/// <summary>
/// Every watch order there is, on this server's disk. They're kept up in the Watch Order Playlists
/// repository, whose workflows publish them (lists, breaks, database ids, covers, and copies of the
/// MCU and Arrowverse guides) on its data branch. That branch is fetched whole, at most once a day,
/// and only when it changed, so the server asks one place one question and never the guides' own sites.
/// A file is taken only when it can be read and hasn't shrunk to a fragment; otherwise the last good
/// copy stays. An admin's own lists (<see cref="OwnLists"/>) are in the database.
/// </summary>
/// <remarks>No spoilers: the files hold show names, episode numbers and film titles, never an episode's title.</remarks>
public class OrderLists
{
    /// <summary>The data branch as one archive.</summary>
    public const string Source = "https://codeload.github.com/trumblejoe/Jellyfin-MCU-Arrowverse-Plugin/zip/refs/heads/data";

    /// <summary>A file with fewer than this share of what the last one had is taken to be broken.</summary>
    public const double LeastShare = 0.8;

    private const long LargestFile = 5_000_000;
    private const long LargestArchive = 50_000_000;
    private static readonly TimeSpan AskEvery = TimeSpan.FromHours(20);
    private readonly string _folder;
    private readonly HttpClient? _http;
    private readonly TimeProvider _time;
    private readonly object _lock = new();
    private (DateOnly Day, IReadOnlyList<WatchOrderList> Lists)? _all;
    private IdStore? _ids;
    private DateTimeOffset? _asked;

    /// <summary>Initializes a new instance of the <see cref="OrderLists"/> class, keeping its files in [folder] ([http] null: never downloads).</summary>
    public OrderLists(string folder, OwnLists own, HttpClient? http, TimeProvider time)
    {
        Own = own;
        _folder = folder;
        _http = http;
        _time = time;
    }

    /// <summary>The admins' own lists.</summary>
    public OwnLists Own { get; }

    /// <summary>When the lists last changed here, if they were ever fetched.</summary>
    public DateTimeOffset? Changed => File.Exists(VersionFile) ? File.GetLastWriteTimeUtc(VersionFile) : null;

    private string VersionFile => Path.Combine(_folder, "version.txt");

    /// <summary>Every list, by name.</summary>
    public IReadOnlyList<WatchOrderList> All()
    {
        var today = DateOnly.FromDateTime(_time.GetLocalNow().DateTime);
        lock (_lock)
        {
            // Read again each day: what comes out today joins the MCU's orders today.
            if (_all is not { } all || all.Day != today)
            {
                _all = all = (today, Read(today));
            }

            return all.Lists;
        }
    }

    /// <summary>The ids of the lists' shows.</summary>
    public IdStore Ids()
    {
        lock (_lock)
        {
            return _ids ??= Try(() => IdStore.Parse(File.ReadAllText(Path.Combine(_folder, IdStore.FileName)))) ?? IdStore.Empty;
        }
    }

    /// <summary>The list [id], or null.</summary>
    public WatchOrderList? Find(string? id) => All().FirstOrDefault(l => l.Id == id);

    /// <summary>The cover that comes with [list] (text and shapes, no artwork), or null. Named after the list's name, as the lists' repository draws them.</summary>
    public string? Cover(WatchOrderList list) =>
        Path.Combine(_folder, "covers", ListFile.Slug(list.PlaylistName) + ".jpg") is var path && File.Exists(path) ? path : null;

    /// <summary>The files changed (one of the admin's own, or a download): read them again.</summary>
    public void ReadAgain()
    {
        lock (_lock)
        {
            _all = null;
            _ids = null;
        }
    }

    /// <summary>Fetches the lists if they changed; nothing when asked already today. What went wrong, or null.</summary>
    public async Task<string?> RefreshAsync(CancellationToken cancellationToken)
    {
        if (_http is null || (_asked is { } asked && _time.GetUtcNow() - asked < AskEvery))
        {
            return null;
        }

        try
        {
            using var request = new HttpRequestMessage(HttpMethod.Get, Source);
            if (File.Exists(VersionFile) && await File.ReadAllTextAsync(VersionFile, cancellationToken).ConfigureAwait(false) is { Length: > 0 } version)
            {
                request.Headers.TryAddWithoutValidation("If-None-Match", version);
            }

            using var response = await _http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
            if (response.StatusCode != HttpStatusCode.NotModified)
            {
                response.EnsureSuccessStatusCode();
                using var archive = await DownloadAsync(response, cancellationToken).ConfigureAwait(false);
                Take(archive);
                await File.WriteAllTextAsync(VersionFile, response.Headers.ETag?.ToString() ?? string.Empty, cancellationToken).ConfigureAwait(false);
                ReadAgain();
            }

            _asked = _time.GetUtcNow();
            return null;
        }
        catch (Exception e) when (e is HttpRequestException or IOException or InvalidDataException || (e is OperationCanceledException && !cancellationToken.IsCancellationRequested))
        {
            return e.Message;
        }
    }

    /// <summary>Keeps the good files of a downloaded [archive].</summary>
    public void Take(Stream archive)
    {
        using var zip = new ZipArchive(archive, ZipArchiveMode.Read, leaveOpen: true);
        var (sent, whole) = (new HashSet<string>(), true);
        foreach (var entry in zip.Entries.Where(e => e.Length is > 0 and < LargestFile))
        {
            // Under one folder named after the branch: "x-data/lists/star-wars-release-order.txt".
            var at = entry.FullName.IndexOf('/', StringComparison.Ordinal);
            var (target, good) = Check(at < 0 ? string.Empty : entry.FullName[(at + 1)..]);
            if (target is null || good is null)
            {
                continue;
            }

            using var from = entry.Open();
            using var bytes = new MemoryStream();
            from.CopyTo(bytes);
            var path = Path.Combine(_folder, target);
            var list = Path.GetDirectoryName(target) == "lists";
            if (list)
            {
                sent.Add(Path.GetFileName(target));
            }

            if (!good(bytes.ToArray(), path))
            {
                whole &= !list;
                continue;
            }

            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            File.WriteAllBytes(path + ".tmp", bytes.ToArray());
            File.Move(path + ".tmp", path, overwrite: true);
        }

        // A list whose file was given another name isn't here twice.
        if (whole && sent.Count > 0)
        {
            foreach (var gone in Directory.EnumerateFiles(Path.Combine(_folder, "lists"), "*.txt").Where(f => !sent.Contains(Path.GetFileName(f))).ToList())
            {
                File.Delete(gone);
            }
        }
    }

    private static async Task<MemoryStream> DownloadAsync(HttpResponseMessage response, CancellationToken cancellationToken)
    {
        var archive = new MemoryStream();
        var from = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
        await using (from.ConfigureAwait(false))
        {
            var buffer = new byte[81920];
            for (int read; (read = await from.ReadAsync(buffer, cancellationToken).ConfigureAwait(false)) > 0;)
            {
                archive.Write(buffer, 0, read);
                if (archive.Length > LargestArchive)
                {
                    throw new InvalidDataException("The lists are too large.");
                }
            }
        }

        archive.Position = 0;
        return archive;
    }

    /// <summary>Where a file of the archive goes here, and whether its content is good (against the copy already there); nothing for any other file.</summary>
    private static (string? Target, Func<byte[], string, bool>? Good) Check(string name)
    {
        var parts = name.Split('/');
        var key = Path.GetFileNameWithoutExtension(parts[^1]);
        if (key != "ids" && !name.EndsWith(".snapshot.json", StringComparison.Ordinal) && (key.Length is 0 or > 100 || !key.All(c => char.IsAsciiLetterLower(c) || char.IsAsciiDigit(c) || c == '-')))
        {
            return default;
        }

        return parts switch
        {
            ["mcu.snapshot.json"] => (parts[0], (b, old) => Whole(b, old, t => Snapshot<McuSource.McuItem>(t).Items.Count)),
            ["arrowverse.snapshot.json"] => (parts[0], (b, old) => Whole(b, old, t => Snapshot<WatchOrderEntry>(t).Items.Count)),
            ["lists", IdStore.FileName] => (IdStore.FileName, (b, old) => Whole(b, old, t => IdStore.Parse(t).Count)),
            ["lists", var f] when f.EndsWith(".txt", StringComparison.Ordinal) => (Path.Combine("lists", f), (b, old) => Whole(b, old, t => ListFile.Parse(t).Entries.Count)),
            ["lists", "breaks", var f] when f.EndsWith(".txt", StringComparison.Ordinal) => (Path.Combine("breaks", f), (b, _) => Count(b, t => GuideBreaks.Parse(t).Count) >= 0),
            ["lists", "covers", var f] when f.EndsWith(".jpg", StringComparison.Ordinal) => (Path.Combine("covers", f), (b, _) => b is [0xFF, 0xD8, 0xFF, ..]),
            _ => default,
        };
    }

    private static bool Whole(byte[] fresh, string old, Func<string, int> count) =>
        Count(fresh, count) is > 0 and var now && (!File.Exists(old) || now >= Count(File.ReadAllBytes(old), count) * LeastShare);

    /// <summary>How much is in a file, -1 when it can't be read.</summary>
    private static int Count(byte[] file, Func<string, int> count)
    {
        try
        {
            return count(System.Text.Encoding.UTF8.GetString(file));
        }
        catch (Exception e) when (e is InvalidDataException or JsonException)
        {
            return -1;
        }
    }

    private static Guide<T> Snapshot<T>(string json) => JsonSerializer.Deserialize<Guide<T>>(json) ?? throw new JsonException("Empty.");

    private static T? Try<T>(Func<T> read)
        where T : class
    {
        try
        {
            return read();
        }
        catch (Exception e) when (e is IOException or InvalidDataException or JsonException or UnauthorizedAccessException)
        {
            return null;
        }
    }

    private List<WatchOrderList> Read(DateOnly today)
    {
        var lists = new List<WatchOrderList>();
        if (Directory.Exists(Path.Combine(_folder, "lists")))
        {
            lists.AddRange(Directory.EnumerateFiles(Path.Combine(_folder, "lists"), "*.txt").Select(f => Try(() => ListFile.Parse(File.ReadAllText(f)))).OfType<WatchOrderList>());
        }

        if (Try(() => Snapshot<WatchOrderEntry>(File.ReadAllText(Path.Combine(_folder, "arrowverse.snapshot.json")))) is { } arrowverse)
        {
            lists.Add(Breaks(ArrowverseSource.Build(arrowverse.Items) with { Id = ArrowverseSource.Id }));
        }

        if (Try(() => Snapshot<McuSource.McuItem>(File.ReadAllText(Path.Combine(_folder, "mcu.snapshot.json")))) is { } mcu)
        {
            McuSource.Index(mcu.Items);
            lists.AddRange(Enum.GetValues<McuOrder>().SelectMany(o => new[] { false, true }.Select(extended => Breaks(McuSource.Build(mcu.Items, o, extended, today) with { Id = McuSource.Id(o, extended) }))));
        }

        return lists.Where(l => l.Id.Length > 0).DistinctBy(l => ListFile.Slug(l.PlaylistName)).Concat(Own.Load()).DistinctBy(l => l.Id).OrderBy(l => l.PlaylistName, StringComparer.OrdinalIgnoreCase).ToList();
    }

    private WatchOrderList Breaks(WatchOrderList list) =>
        GuideBreaks.Apply(list, Try(() => GuideBreaks.Parse(File.ReadAllText(Path.Combine(_folder, "breaks", ListFile.Slug(list.PlaylistName) + ".txt")))) ?? []);

    /// <summary>A guide's entries in order, as the lists' repository keeps them.</summary>
    private sealed record Guide<T>(List<T> Items);
}
