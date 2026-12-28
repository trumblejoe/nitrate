using System.Text.Json;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Channels;

/// <summary>A film or show channels can be made from.</summary>
/// <param name="Id">The film or show.</param>
/// <param name="Show">Whether it's a show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Year">When it came out.</param>
/// <param name="Genres">Its genres, as the library gives them.</param>
/// <param name="Age">The age its parental rating is for (null: not known).</param>
/// <param name="RuntimeMs">How long it runs; a show, its episodes together (a long one's first ones).</param>
public record AutoTitle(Guid Id, bool Show, string Name, int? Year, IReadOnlyList<string> Genres, int? Age, long RuntimeMs);

/// <summary>A franchise's films, in order.</summary>
public record AutoFranchise(string Key, string Name, IReadOnlyList<Guid> Films);

/// <summary>A person, for the channels only they see.</summary>
/// <param name="Id">Who.</param>
/// <param name="Playlists">What's in the playlists only they (or some people) can open.</param>
/// <param name="Visible">Every title they may watch.</param>
/// <param name="Started">Films they've watched and shows they've watched any of.</param>
public record AutoPerson(Guid Id, IReadOnlySet<Guid> Playlists, IReadOnlySet<Guid> Visible, IReadOnlySet<Guid> Started);

/// <summary>What automatic channels are made from.</summary>
/// <param name="Titles">Every film and show.</param>
/// <param name="Listed">Those in a collection or a playlist open to everyone: chosen first when a channel has more than it can hold.</param>
/// <param name="Franchises">The library's franchises.</param>
/// <param name="People">Everyone with an account.</param>
public record AutoLibrary(IReadOnlyDictionary<Guid, AutoTitle> Titles, IReadOnlySet<Guid> Listed, IReadOnlyList<AutoFranchise> Franchises, IReadOnlyList<AutoPerson> People);

/// <summary>A channel to keep.</summary>
/// <param name="Key">What it's kept under, the same every night.</param>
/// <param name="Name">Its name.</param>
/// <param name="Word">What the apps word its name from (null: the name as it is).</param>
/// <param name="Person">The only person who sees it (null: the household).</param>
/// <param name="Sources">Its titles.</param>
public record AutoPlan(string Key, string Name, string? Word, Guid? Person, IReadOnlyList<ChannelSource> Sources);

/// <summary>
/// Which channels a library gets by itself, from all its films and shows: the shared guide by genre,
/// decade, family and franchise; and up to two for each person, from their own playlists and what they
/// haven't started. What's in collections and public playlists comes first where not everything fits (what's
/// in someone's own playlists is never given away by it). A channel made before is
/// kept while it still has half of what a new one needs, so the guide doesn't change from night to night.
/// </summary>
public static class AutoChannels
{
    /// <summary>What a shared channel's titles run for at least, so it doesn't repeat itself within two days.</summary>
    public const double LeastHours = 48;

    /// <summary>What a person's own channel's titles run for at least.</summary>
    public const double LeastOwnHours = 10;

    /// <summary>The fewest films a franchise's own channel has.</summary>
    public const int LeastFilms = 8;

    private const int LeastTitles = 5;
    private const int LeastOwnTitles = 3;
    private const int MostTitles = 300;
    private const int MostGenres = 6;
    private const int MostDecades = 3;
    private const int MostFranchises = 2;
    private const int FamilyAge = 10;

    /// <summary>More of a genre's titles than this in one already chosen: it would be the same channel again.</summary>
    private const double TooAlike = 0.8;

    // English on purpose: genres as Jellyfin's metadata names them, films' and television's put together.
    private static readonly Dictionary<string, string[]> SameGenres = new(StringComparer.OrdinalIgnoreCase)
    {
        ["Sci-Fi & Fantasy"] = new[] { "Science Fiction", "Fantasy" },
        ["Sci-Fi"] = new[] { "Science Fiction" },
        ["Action & Adventure"] = new[] { "Action", "Adventure" },
        ["War & Politics"] = new[] { "War" },
    };

    // A genre of its own on no channel: they're the family channel's, or say nothing.
    private static readonly HashSet<string> FamilyGenres = new(StringComparer.OrdinalIgnoreCase) { "Family", "Kids", "Children", "Animation" };
    private static readonly HashSet<string> NoGenre = new(StringComparer.OrdinalIgnoreCase) { "Family", "Kids", "Children", "TV Movie" };

    /// <summary>The channels for <paramref name="library"/>; <paramref name="kept"/>: the keys of those there now.</summary>
    public static IReadOnlyList<AutoPlan> Plan(AutoLibrary library, IReadOnlySet<string> kept)
    {
        var plans = new List<AutoPlan>();
        var shared = library.Titles.Values.Where(t => t.RuntimeMs > 0).OrderBy(t => t.Id).ToList();

        var family = shared.Where(t => t.Age <= FamilyAge && Genres(t).Any(FamilyGenres.Contains)).ToList();
        var genres = shared.SelectMany(t => Genres(t).Select(g => (Genre: g, Title: t))).GroupBy(x => x.Genre, x => x.Title, StringComparer.OrdinalIgnoreCase)
            // Animation that's nearly all for families would be the family channel twice.
            .Where(g => !NoGenre.Contains(g.Key) && !(FamilyGenres.Contains(g.Key) && g.Count(family.Contains) >= g.Count() * TooAlike))
            .Select(g => (Key: "genre:" + g.Key.ToLowerInvariant(), Name: g.Key, Word: (string?)null, Titles: g.ToList()));
        plans.AddRange(Choose(genres, library.Listed, kept, MostGenres));

        var decades = shared.Where(t => t is { Show: false, Year: > 1900 }).GroupBy(t => t.Year!.Value / 10 * 10)
            .Select(g => (Key: "decade:" + g.Key, Name: g.Key + "s", Word: (string?)("decade:" + g.Key), Titles: g.ToList()));
        plans.AddRange(Choose(decades, library.Listed, kept, MostDecades));

        plans.AddRange(Choose(new[] { (Key: "family", Name: "Family", Word: (string?)"family", Titles: family) }, library.Listed, kept, 1));

        plans.AddRange(library.Franchises
            .Select(f => (Franchise: f, Films: f.Films.Where(library.Titles.ContainsKey).Select(id => library.Titles[id]).ToList(), Key: "franchise:" + f.Key))
            .Where(f => f.Films.Count >= (kept.Contains(f.Key) ? LeastFilms / 2 : LeastFilms))
            .OrderByDescending(f => kept.Contains(f.Key)).ThenByDescending(f => f.Films.Count).ThenBy(f => f.Key, StringComparer.Ordinal)
            .Take(MostFranchises)
            // In the franchise's own order, not mixed.
            .Select(f => new AutoPlan(f.Key, f.Franchise.Name, null, null, f.Films.Take(MostTitles).Select(Source).ToList())));

        foreach (var person in library.People)
        {
            foreach (var (what, name, titles) in new[]
            {
                ("yours", "From Your Playlists", person.Playlists.Where(person.Visible.Contains)),
                ("new", "New to You", person.Visible.Where(id => !person.Started.Contains(id))),
            })
            {
                var key = $"{what}:{person.Id:N}";
                var mine = titles.Where(library.Titles.ContainsKey).Select(id => library.Titles[id]).Where(t => t.RuntimeMs > 0).ToList();
                if (Enough(mine, kept.Contains(key), LeastOwnTitles, LeastOwnHours))
                {
                    plans.Add(new AutoPlan(key, name, what, person.Id, Mixed(key, mine, library.Listed)));
                }
            }
        }

        return plans;
    }

    private static IEnumerable<AutoPlan> Choose(IEnumerable<(string Key, string Name, string? Word, List<AutoTitle> Titles)> candidates, IReadOnlySet<Guid> listed, IReadOnlySet<string> kept, int most)
    {
        var chosen = new List<HashSet<Guid>>();
        foreach (var c in candidates.Where(c => Enough(c.Titles, kept.Contains(c.Key), LeastTitles, LeastHours))
            .OrderByDescending(c => kept.Contains(c.Key)).ThenByDescending(c => c.Titles.Count).ThenBy(c => c.Key, StringComparer.Ordinal))
        {
            if (chosen.Count >= most)
            {
                yield break;
            }

            var ids = c.Titles.Select(t => t.Id).ToHashSet();
            if (!kept.Contains(c.Key) && chosen.Any(o => ids.Count(o.Contains) >= ids.Count * TooAlike))
            {
                continue;
            }

            chosen.Add(ids);
            yield return new AutoPlan(c.Key, c.Name, c.Word, null, Mixed(c.Key, c.Titles, listed));
        }
    }

    private static bool Enough(IReadOnlyCollection<AutoTitle> titles, bool kept, int least, double hours)
    {
        var share = kept ? 0.5 : 1;
        return titles.Count >= least * share && titles.Sum(t => t.RuntimeMs / 3_600_000.0) >= hours * share;
    }

    /// <summary>In an order of the channel's own that a title coming or going leaves as it was.</summary>
    private static List<ChannelSource> Mixed(string key, IEnumerable<AutoTitle> titles, IReadOnlySet<Guid> listed)
    {
        var mixed = titles.OrderBy(t => ChannelScheduler.Hash(t.Id.ToString("N") + key)).ThenBy(t => t.Id).ToList();
        var fit = mixed.OrderByDescending(t => listed.Contains(t.Id)).Take(MostTitles).ToHashSet();
        return mixed.Where(fit.Contains).Select(Source).ToList();
    }

    private static ChannelSource Source(AutoTitle t) => new(t.Show ? SourceKind.Series : SourceKind.Item, t.Id, t.Name);

    private static IEnumerable<string> Genres(AutoTitle t) =>
        t.Genres.Select(g => g.Trim()).Where(g => g.Length > 0).SelectMany(g => SameGenres.GetValueOrDefault(g) ?? new[] { g }).Distinct(StringComparer.OrdinalIgnoreCase);
}

/// <summary>The admin's choice about automatic channels, kept in the plugin's database.</summary>
/// <param name="On">Whether they're made.</param>
/// <param name="Hidden">Those an admin deleted or made their own: not made again until this is turned off and on.</param>
/// <param name="Built">When they were last made.</param>
public record AutoChannelSettings(bool On, IReadOnlyList<string> Hidden, DateTimeOffset? Built);

/// <summary>Keeps <see cref="AutoChannelSettings"/>.</summary>
public class AutoChannelStore
{
    private const string Key = "autochannels";
    private readonly CompanionDb? _db;
    private readonly object _lock = new();
    private AutoChannelSettings _settings = new(true, Array.Empty<string>(), null);

    /// <summary>Initializes a new instance of the <see cref="AutoChannelStore"/> class ([db] null: in memory).</summary>
    public AutoChannelStore(CompanionDb? db)
    {
        _db = db;
        try
        {
            _settings = (db?.Pair("settings", Key) is { } json ? JsonSerializer.Deserialize<AutoChannelSettings>(json) : null) ?? _settings;
        }
        catch (JsonException)
        {
            // Unreadable: as new.
        }
    }

    /// <summary>Gets the settings as they stand.</summary>
    public AutoChannelSettings Settings
    {
        get
        {
            lock (_lock)
            {
                return _settings;
            }
        }
    }

    /// <summary>Turns them on (forgetting which were hidden) or off.</summary>
    public void Turn(bool on) => Change(s => s.On == on ? s : new AutoChannelSettings(on, Array.Empty<string>(), null));

    /// <summary>Never makes <paramref name="key"/> again.</summary>
    public void Hide(string key) => Change(s => s.Hidden.Contains(key) ? s : s with { Hidden = s.Hidden.Append(key).ToList() });

    /// <summary>They were made at <paramref name="at"/>.</summary>
    public void Made(DateTimeOffset at) => Change(s => s with { Built = at });

    private void Change(Func<AutoChannelSettings, AutoChannelSettings> change)
    {
        lock (_lock)
        {
            var next = change(_settings);
            if (!ReferenceEquals(next, _settings))
            {
                _settings = next;
                _db?.PutPair("settings", Key, JsonSerializer.Serialize(next));
            }
        }
    }
}
