using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;

namespace Raven.Companion.WatchOrders;

/// <summary>A show's or movie's ids in the databases Jellyfin identifies libraries with.</summary>
public sealed record DatabaseIds(
    [property: JsonPropertyName("tmdb")] int? Tmdb = null,
    [property: JsonPropertyName("imdb")] string? Imdb = null,
    [property: JsonPropertyName("tvdb")] int? Tvdb = null,
    [property: JsonPropertyName("raven")] string? Raven = null)
{
    /// <summary>
    /// The provider name of the Raven Metadata DB plugin (github.com/trumblejoe/raven-metadata-db),
    /// whose ids look like "tv-0a1b2c3d" and "mv-0a1b2c3d".
    /// </summary>
    public const string RavenProvider = "RavenDb";

    /// <summary>Sets <see cref="Raven"/> from id files written before the database was called Raven.</summary>
    [JsonPropertyName("nitrate")]
    public string? FirstNamed
    {
        init => Raven ??= value;
    }

    [JsonIgnore]
    public bool IsEmpty => Tmdb is null && Imdb is null && Tvdb is null && Raven is null;
}

/// <summary>
/// The ids for shows and for the MCU guide's movies (<c>Lists/ids.json</c>, written by
/// <c>tools/lists/ids.py</c> in the lists' repository). Movies in the lists carry theirs on the "movie:" line.
/// </summary>
public sealed partial class IdStore
{
    public const string FileName = "ids.json";

    private readonly Dictionary<string, List<(int Year, DatabaseIds Ids)>> _shows = new(StringComparer.Ordinal);
    private readonly Dictionary<string, DatabaseIds> _movies;

    private IdStore(IdFile file)
    {
        foreach (var (key, ids) in file.Shows ?? [])
        {
            if (KeyYear().Match(key) is not { Success: true } m || ids is null || ids.IsEmpty)
            {
                continue;
            }

            var name = LibraryMatcher.Normalize(key);
            if (!_shows.TryGetValue(name, out var list))
            {
                _shows[name] = list = [];
            }

            list.Add((int.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture), ids));
        }

        _movies = file.Movies ?? [];
    }

    public int Count => _shows.Count + _movies.Count;

    public static IdStore Empty { get; } = new(new IdFile(null, null));

    /// <exception cref="JsonException">The text isn't an id file.</exception>
    public static IdStore Parse(string json) =>
        new(JsonSerializer.Deserialize<IdFile>(json) ?? throw new JsonException("Empty id file."));

    /// <summary>
    /// The ids of a list's or guide's show. With a strict premiere year ("@ Doctor Who (2023)"), the
    /// show that premiered nearest to it; else the newest one that had started by the air year.
    /// </summary>
    public DatabaseIds? Show(string name, int? premiered, int? aired)
    {
        if (!_shows.TryGetValue(LibraryMatcher.Normalize(name), out var candidates))
        {
            return null;
        }

        if (premiered is { } year)
        {
            var best = candidates.MinBy(c => Math.Abs(c.Year - year));
            return Math.Abs(best.Year - year) <= 1 ? best.Ids : null;
        }

        // A name shared by several shows says nothing without a year.
        return candidates.Count == 1
            ? candidates[0].Ids
            : candidates.Where(c => aired is not null && c.Year <= aired).OrderByDescending(c => c.Year).Select(c => c.Ids).FirstOrDefault();
    }

    /// <summary>The ids of a movie on the MCU guide.</summary>
    public DatabaseIds? Movie(string title, int? year) =>
        year is { } y ? _movies.GetValueOrDefault(MovieKey(title, y)) : null;

    /// <summary>A hash of the title and year, so the file never holds a title from the guide.</summary>
    public static string MovieKey(string title, int year) =>
        Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(
            LibraryMatcher.Normalize(title) + "|" + year.ToString(CultureInfo.InvariantCulture))))[..16];

    [GeneratedRegex(@"\((\d{4})\)$")]
    private static partial Regex KeyYear();

    private sealed record IdFile(
        [property: JsonPropertyName("shows")] Dictionary<string, DatabaseIds>? Shows,
        [property: JsonPropertyName("movies")] Dictionary<string, DatabaseIds>? Movies);
}
