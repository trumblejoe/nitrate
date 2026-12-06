using System.Text.Json;

namespace Nitrate.Companion.Tracks;

/// <summary>One person's subtitle look for a show, as their apps send it.</summary>
/// <param name="Look">The look's stored name (SubtitleLook in the apps), or null when only a colour was picked.</param>
/// <param name="Accent">The colour picked for the show ("#RRGGBB"), or null for the artwork's.</param>
public record MyLookIn(string? Look, string? Accent);

/// <summary>The household's subtitle look for one show: the most chosen look and colour, and how many people picked one (counts only).</summary>
/// <param name="Look">The look most chosen, or null when nobody picked one.</param>
/// <param name="Accent">The colour most chosen, or null.</param>
/// <param name="People">How many people picked a look or colour for the show.</param>
public record HouseholdLookOut(string? Look, string? Accent, int People);

/// <summary>
/// Smart subtitle styling learned from the household (stage 4): each person's own looks and colours
/// per show, as their apps send them (records kind "looks.people", one summary per account), and the
/// most chosen per show for someone who hasn't picked their own. Counts only, never who.
/// </summary>
public class HouseholdLooks
{
    /// <summary>The looks the apps know, by their stored names.</summary>
    public static readonly IReadOnlySet<string> Looks = new HashSet<string>(StringComparer.Ordinal) { "SMART", "FILE", "MINE", "SMART_MINE" };

    /// <summary>At most this many shows a person.</summary>
    public const int MaxShows = 500;

    private const string PeopleKind = "looks.people";
    private const string Summary = "summary";
    private readonly Nitrate.Companion.Storage.CompanionDb _db;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="HouseholdLooks"/> class.</summary>
    public HouseholdLooks(Nitrate.Companion.Storage.CompanionDb db, TimeProvider time)
    {
        _db = db;
        _time = time;
    }

    /// <summary>A colour as kept ("#RRGGBB", upper case), or null when it isn't one.</summary>
    public static string? Colour(string? hex)
    {
        var h = hex?.Trim().TrimStart('#').ToUpperInvariant();
        return h is { Length: 6 } && h.All(Uri.IsHexDigit) ? "#" + h : null;
    }

    /// <summary>Keeps [user]'s looks per show (unknown looks, bad colours and ids left out).</summary>
    public void SetMine(Guid user, IReadOnlyDictionary<string, MyLookIn>? looks)
    {
        var clean = new Dictionary<string, MyLookIn>();
        foreach (var (show, look) in looks ?? new Dictionary<string, MyLookIn>())
        {
            if (clean.Count >= MaxShows || !Guid.TryParse(show, out var id) || look == null)
            {
                continue;
            }

            var l = look.Look != null && Looks.Contains(look.Look) ? look.Look : null;
            var a = Colour(look.Accent);
            if (l != null || a != null)
            {
                clean[id.ToString("N")] = new MyLookIn(l, a);
            }
        }

        var owner = user.ToString("N");
        if (clean.Count == 0)
        {
            _db.DeleteRecord(PeopleKind, owner, Summary);
            return;
        }

        _db.PutRecord(PeopleKind, owner, Summary, JsonSerializer.Serialize(clean), _time.GetUtcNow().ToUnixTimeMilliseconds());
    }

    /// <summary>Forgets an account's looks (the account was removed).</summary>
    public void Forget(Guid user) => _db.DeleteRecord(PeopleKind, user.ToString("N"), Summary);

    /// <summary>
    /// The household's look for [show]: the look and colour most chosen by the people who picked one
    /// ([exists]: accounts still on the server; a tie goes to the smart looks, then the first named).
    /// </summary>
    public HouseholdLookOut For(Guid show, Func<Guid, bool>? exists = null)
    {
        var key = show.ToString("N");
        var looks = new Dictionary<string, int>();
        var accents = new Dictionary<string, int>();
        var people = 0;
        foreach (var record in _db.Records(PeopleKind, null))
        {
            if (exists != null && (!Guid.TryParse(record.Key.Split('|')[0], out var owner) || !exists(owner)))
            {
                continue;
            }

            Dictionary<string, MyLookIn>? mine;
            try
            {
                mine = JsonSerializer.Deserialize<Dictionary<string, MyLookIn>>(record.Value);
            }
            catch (JsonException)
            {
                continue;
            }

            if (mine == null || !mine.TryGetValue(key, out var look))
            {
                continue;
            }

            people++;
            if (look.Look != null)
            {
                looks[look.Look] = looks.GetValueOrDefault(look.Look) + 1;
            }

            if (look.Accent != null)
            {
                accents[look.Accent] = accents.GetValueOrDefault(look.Accent) + 1;
            }
        }

        static int Order(string look) => look switch { "SMART" => 0, "SMART_MINE" => 1, "FILE" => 2, _ => 3 };
        var best = looks.OrderByDescending(l => l.Value).ThenBy(l => Order(l.Key)).Select(l => l.Key).FirstOrDefault();
        var accent = accents.OrderByDescending(a => a.Value).ThenBy(a => a.Key, StringComparer.Ordinal).Select(a => a.Key).FirstOrDefault();
        return new HouseholdLookOut(best, accent, people);
    }
}
