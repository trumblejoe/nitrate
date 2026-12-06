using System.Text.Json;

namespace Nitrate.Companion.Tracks;

/// <summary>One original language's household line: the admin's way (the "Recommended" one; null: follow the household) and how many people watch it each way.</summary>
/// <param name="Language">The original language ("jpn"), or "*" for every other language.</param>
/// <param name="Way">The admin's way of watching, by name (WayOfWatching in the apps), or null.</param>
/// <param name="People">How many people here watch this language each way (counts only, never who or which titles).</param>
public record HouseholdWayOut(string Language, string? Way, IReadOnlyDictionary<string, int> People);

/// <summary>Every household line.</summary>
/// <param name="Languages">One line per language an admin set or someone watches.</param>
public record HouseholdWaysOut(IReadOnlyList<HouseholdWayOut> Languages);

/// <summary>
/// Ways of watching for the household: an admin's starting way per original language (pairs kind
/// "ways.household") and each person's own most chosen way per language, as their apps send it
/// (records kind "ways.people", one summary per account), counted without names.
/// </summary>
public class HouseholdWays
{
    /// <summary>The ways the apps know, by their stored names.</summary>
    public static readonly IReadOnlySet<string> Ways = new HashSet<string>(StringComparer.Ordinal) { "ORIGINAL_SUBTITLES", "DUB_SIGNS", "DUB", "ORIGINAL_ONLY" };

    /// <summary>The line for every language without its own.</summary>
    public const string Other = "*";

    private const string HouseholdKind = "ways.household";
    private const string PeopleKind = "ways.people";
    private const string Summary = "summary";
    private readonly Nitrate.Companion.Storage.CompanionDb _db;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="HouseholdWays"/> class.</summary>
    public HouseholdWays(Nitrate.Companion.Storage.CompanionDb db, TimeProvider time)
    {
        _db = db;
        _time = time;
    }

    /// <summary>A language code as kept: lower case, at most 8 letters (or "*"); null when it isn't one.</summary>
    public static string? Language(string? code)
    {
        var c = code?.Trim().ToLowerInvariant();
        if (c == Other)
        {
            return c;
        }

        return c is { Length: >= 2 and <= 8 } && c.All(char.IsAsciiLetterLower) ? c : null;
    }

    /// <summary>Sets (or with null clears) the admin's way for [language]; false for an unknown language or way.</summary>
    public bool SetHousehold(string language, string? way)
    {
        if (Language(language) is not { } code || (way != null && !Ways.Contains(way)))
        {
            return false;
        }

        if (way == null)
        {
            _db.DeletePair(HouseholdKind, code);
        }
        else
        {
            _db.PutPair(HouseholdKind, code, way);
        }

        return true;
    }

    /// <summary>Keeps [user]'s own most chosen way per language (unknown languages and ways left out).</summary>
    public void SetMine(Guid user, IReadOnlyDictionary<string, string>? ways)
    {
        var clean = (ways ?? new Dictionary<string, string>())
            .Where(kv => Language(kv.Key) is { } c && c != Other && Ways.Contains(kv.Value))
            .Take(200)
            .ToDictionary(kv => Language(kv.Key)!, kv => kv.Value);
        var owner = user.ToString("N");
        if (clean.Count == 0)
        {
            _db.DeleteRecord(PeopleKind, owner, Summary);
            return;
        }

        _db.PutRecord(PeopleKind, owner, Summary, JsonSerializer.Serialize(clean), _time.GetUtcNow().ToUnixTimeMilliseconds());
    }

    /// <summary>Forgets an account's summary (the account was removed).</summary>
    public void Forget(Guid user) => _db.DeleteRecord(PeopleKind, user.ToString("N"), Summary);

    /// <summary>Every line: the admin's ways and the counts of people per language and way ([exists]: accounts still on the server).</summary>
    public HouseholdWaysOut All(Func<Guid, bool>? exists = null)
    {
        var set = _db.Pairs(HouseholdKind);
        var counts = new Dictionary<string, Dictionary<string, int>>();
        foreach (var record in _db.Records(PeopleKind, null))
        {
            if (exists != null && (!Guid.TryParse(record.Key.Split('|')[0], out var owner) || !exists(owner)))
            {
                continue;
            }

            Dictionary<string, string>? mine;
            try
            {
                mine = JsonSerializer.Deserialize<Dictionary<string, string>>(record.Value);
            }
            catch (JsonException)
            {
                continue;
            }

            foreach (var (language, way) in mine ?? new())
            {
                var line = counts.TryGetValue(language, out var l) ? l : counts[language] = new Dictionary<string, int>();
                line[way] = line.TryGetValue(way, out var n) ? n + 1 : 1;
            }
        }

        var languages = set.Keys.Concat(counts.Keys).Distinct().OrderBy(l => l == Other ? 1 : 0).ThenBy(l => l, StringComparer.Ordinal);
        return new HouseholdWaysOut(languages.Select(l => new HouseholdWayOut(
            l,
            set.TryGetValue(l, out var w) ? w : null,
            counts.TryGetValue(l, out var c) ? c : new Dictionary<string, int>())).ToList());
    }
}
