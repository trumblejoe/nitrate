namespace Nitrate.Companion.Franchises;

/// <summary>What franchise collections go by.</summary>
/// <param name="On">Whether they're made at all.</param>
/// <param name="Least">The fewest of its titles the library must have.</param>
/// <param name="Lists">Whether lists (a studio's films, a poll) are made too.</param>
/// <param name="Replace">Whether other tools' automatic collections that one of these holds whole are deleted.</param>
/// <param name="DeleteWhenOff">Whether turning them off deletes them.</param>
public sealed record FranchiseSettings(bool On = false, int Least = 2, bool Lists = false, bool Replace = false, bool DeleteWhenOff = false);

/// <summary>A film or show of the library, as collections need it.</summary>
/// <param name="Id">Its Jellyfin id.</param>
/// <param name="Type"><c>movie</c> or <c>series</c>.</param>
/// <param name="Name">Its name.</param>
/// <param name="Released">When it came out (a date or a year).</param>
/// <param name="Ids">Its ids: <c>nitrate</c>, <c>tmdb</c>, <c>imdb</c>, <c>tvdb</c>.</param>
/// <param name="TmdbCollection">The TMDB collection its metadata gives.</param>
/// <param name="CollectionName">That collection's name, as its metadata gives it.</param>
/// <param name="TvdbCollections">The official TheTVDB lists its metadata gives.</param>
public sealed record LibraryTitle(
    Guid Id,
    string Type,
    string Name,
    string? Released,
    IReadOnlyDictionary<string, string> Ids,
    string? TmdbCollection = null,
    string? CollectionName = null,
    IReadOnlyList<string>? TvdbCollections = null);

/// <summary>A title of a franchise: [Items] are the library's copies of it, none when it's missing.</summary>
public sealed record FranchiseTitle(string Key, string Type, string? Title, string? Released, IReadOnlyList<Guid> Items);

/// <summary>A film series (or franchise) inside a franchise: its titles by <see cref="FranchiseTitle.Key"/>.</summary>
public sealed record FranchisePart(string Id, string Kind, string Name, IReadOnlyList<string> Titles);

/// <summary>An order other than release, by <see cref="FranchiseTitle.Key"/>.</summary>
public sealed record FranchiseOrder(string Key, string? Name, IReadOnlyList<string> Titles);

/// <summary>A collection to keep: everything in it at any depth, in release order, missing titles too.</summary>
/// <param name="Key">What it's kept under: the database's id (<c>co-…</c>), <c>tmdb:&lt;number&gt;</c> or <c>tvdb:&lt;number&gt;</c>.</param>
/// <param name="Kind"><c>franchise</c>, <c>series</c> or <c>list</c>.</param>
/// <param name="Name">Its name.</param>
/// <param name="Overview">Its description, if there is one.</param>
/// <param name="Tmdb">Its TMDB collection, which Jellyfin takes artwork from.</param>
/// <param name="Titles">What's in it.</param>
/// <param name="Parts">The film series inside it.</param>
/// <param name="Orders">Its other orders.</param>
public sealed record FranchisePlan(
    string Key,
    string Kind,
    string Name,
    string? Overview,
    string? Tmdb,
    IReadOnlyList<FranchiseTitle> Titles,
    IReadOnlyList<FranchisePart> Parts,
    IReadOnlyList<FranchiseOrder> Orders)
{
    /// <summary>The library's items in it.</summary>
    public IEnumerable<Guid> Items() => Titles.SelectMany(t => t.Items);
}

/// <summary>
/// Which collections a library should have. The Nitrate Metadata DB comes first: one for each
/// franchise or film series that isn't inside another. A title it puts in none goes by the TMDB
/// collection its metadata gives, then by TheTVDB's lists: into the franchise that number (or the
/// other titles with it) belongs to, else into a collection of its own.
/// </summary>
public static class FranchisePlanner
{
    private static readonly string[] Sources = { "tmdb", "imdb", "tvdb" };
    private static readonly HashSet<string> Trailing = new(StringComparer.OrdinalIgnoreCase) { "the", "a", "an", "of", "and", "part", "chapter", "episode", "volume", "vol", "in", "&", "to", "for" };

    /// <summary>The collections for [library]; [feed] null: from the titles' own metadata alone.</summary>
    public static IReadOnlyList<FranchisePlan> Plan(FranchiseFeed? feed, IReadOnlyList<LibraryTitle> library, FranchiseSettings settings)
    {
        var index = new Dictionary<(string Type, string Source, string Id), List<Guid>>();
        foreach (var title in library)
        {
            foreach (var (source, id) in title.Ids)
            {
                var key = (title.Type, source, id.ToLowerInvariant());
                (index.TryGetValue(key, out var there) ? there : index[key] = new List<Guid>()).Add(title.Id);
            }
        }

        var all = (feed?.Collections ?? Array.Empty<FeedCollection>()).ToDictionary(c => c.Id);
        var stories = all.Values.Where(c => !c.IsList).ToList();
        var inside = stories.SelectMany(c => Inner(c, all)).Select(c => c.Id).ToHashSet();
        var drafts = stories.Where(c => !inside.Contains(c.Id)).Select(c => Draft.Of(c, all, index)).ToDictionary(d => d.Key);

        // Where each title is, and which drafts each TMDB collection's number means.
        var places = new Dictionary<Guid, HashSet<string>>();
        void Place(Guid title, string draft) => (places.TryGetValue(title, out var there) ? there : places[title] = new HashSet<string>()).Add(draft);
        foreach (var draft in drafts.Values)
        {
            foreach (var item in draft.Titles.Values.SelectMany(t => t.Items))
            {
                Place(item, draft.Key);
            }
        }

        var byTmdb = drafts.Values.SelectMany(d => d.Tmdbs.Select(t => (t, d.Key))).ToLookup(x => x.t, x => x.Key);
        void Fall(string source, string id, IReadOnlyList<LibraryTitle> group)
        {
            var loose = group.Where(t => !places.ContainsKey(t.Id)).ToList();
            if (loose.Count == 0)
            {
                return;
            }

            // The franchise that number is, or that every placed title with it is in.
            var placed = group.Where(t => places.ContainsKey(t.Id)).Select(t => places[t.Id]).ToList();
            var home = (source == "tmdb" ? byTmdb[id] : Enumerable.Empty<string>()).Order(StringComparer.Ordinal).FirstOrDefault()
                ?? (placed.Count == 0 ? null : placed.Skip(1).Aggregate(placed[0].AsEnumerable(), (a, b) => a.Intersect(b)).Order(StringComparer.Ordinal).FirstOrDefault());
            if (home is null)
            {
                if (loose.Count < settings.Least || NameOf(loose) is not { } name)
                {
                    return;
                }

                home = source + ":" + id;
                drafts[home] = new Draft(home, "series", name, null, source == "tmdb" ? id : null);
            }

            foreach (var title in loose)
            {
                drafts[home].Add(title);
                Place(title.Id, home);
            }
        }

        foreach (var group in library.Where(t => t.Type == "movie" && !string.IsNullOrEmpty(t.TmdbCollection)).GroupBy(t => t.TmdbCollection!).OrderBy(g => g.Key, StringComparer.Ordinal))
        {
            Fall("tmdb", group.Key, group.ToList());
        }

        foreach (var group in library.SelectMany(t => (t.TvdbCollections ?? Array.Empty<string>()).Distinct().Select(l => (List: l, Title: t))).GroupBy(x => x.List, x => x.Title)
            .OrderByDescending(g => g.Count()).ThenBy(g => g.Key, StringComparer.Ordinal))
        {
            Fall("tvdb", group.Key, group.ToList());
        }

        if (settings.Lists)
        {
            foreach (var list in all.Values.Where(c => c.IsList))
            {
                drafts[list.Id] = Draft.Of(list, all, index);
            }
        }

        return drafts.Values
            .Where(d => d.Titles.Values.Count(t => t.Items.Count > 0) >= Math.Max(1, settings.Least))
            .Select(d => d.Plan()).OrderBy(p => p.Key, StringComparer.Ordinal).ToList();
    }

    /// <summary>
    /// What to call a collection known only by a number: the name its titles' metadata gives (without
    /// TMDB's "Collection"), else the words their names all start with; null when there's neither.
    /// </summary>
    public static string? NameOf(IReadOnlyList<LibraryTitle> titles)
    {
        var given = titles.Select(t => t.CollectionName?.Trim()).Where(n => !string.IsNullOrEmpty(n)).GroupBy(n => n!)
            .OrderByDescending(g => g.Count()).ThenBy(g => g.Key, StringComparer.Ordinal).FirstOrDefault()?.Key;
        if (given is not null)
        {
            const string Suffix = " Collection";
            return given.EndsWith(Suffix, StringComparison.OrdinalIgnoreCase) && given.Length > Suffix.Length ? given[..^Suffix.Length].TrimEnd() : given;
        }

        var words = titles.Select(t => t.Name.Split(' ', StringSplitOptions.RemoveEmptyEntries)).ToList();
        var shared = words[0].TakeWhile((w, i) => words.All(o => i < o.Length && Bare(o[i]).Equals(Bare(w), StringComparison.OrdinalIgnoreCase))).Select(Bare).ToList();
        while (shared.Count > 0 && (shared[^1].Length == 0 || Trailing.Contains(shared[^1])))
        {
            shared.RemoveAt(shared.Count - 1);
        }

        var name = string.Join(' ', shared);
        return name.Length >= 3 ? name : null;
    }

    private static string Bare(string word) => word.TrimEnd(':', ',', '-', '–', '—', '.', ';');

    /// <summary>Every collection inside [c], however deep, the nearest first.</summary>
    private static List<FeedCollection> Inner(FeedCollection c, IReadOnlyDictionary<string, FeedCollection> all)
    {
        var seen = new HashSet<string> { c.Id };
        var found = new List<FeedCollection>();
        void Walk(FeedCollection at)
        {
            foreach (var item in at.Items.Where(i => i.Type == "collection"))
            {
                if (item.Id is { } id && all.TryGetValue(id, out var inner) && !inner.IsList && seen.Add(id))
                {
                    found.Add(inner);
                    Walk(inner);
                }
            }
        }

        Walk(c);
        return found;
    }

    private sealed class Draft(string key, string kind, string name, string? overview, string? tmdb)
    {
        private readonly List<FranchisePart> _parts = new();
        private IReadOnlyList<FranchiseOrder> _orders = Array.Empty<FranchiseOrder>();

        public string Key => key;

        public Dictionary<string, FranchiseTitle> Titles { get; } = new();

        /// <summary>Its own TMDB collection and those of the film series inside it.</summary>
        public List<string> Tmdbs { get; } = new();

        public static Draft Of(FeedCollection c, IReadOnlyDictionary<string, FeedCollection> all, Dictionary<(string Type, string Source, string Id), List<Guid>> index)
        {
            var draft = new Draft(c.Id, c.Kind, c.Name, c.Overview, c.ExternalIds.GetValueOrDefault("tmdb"));
            var inner = Inner(c, all);
            foreach (var from in inner.Prepend(c))
            {
                if (from.ExternalIds.GetValueOrDefault("tmdb") is { } number)
                {
                    draft.Tmdbs.Add(number);
                }

                foreach (var item in from.Items.Where(i => i.Type != "collection"))
                {
                    draft.Titles.TryAdd(item.Key, new FranchiseTitle(item.Key, item.Type, item.Title, item.Released, Match(item, index)));
                }
            }

            draft._parts.AddRange(inner.Select(p => new FranchisePart(
                p.Id, p.Kind, p.Name,
                Inner(p, all).Prepend(p).SelectMany(x => x.Items).Where(i => i.Type != "collection").Select(i => i.Key).Distinct().ToList())));
            draft._orders = c.Orders.OrderBy(o => o.Key, StringComparer.Ordinal).Select(o => new FranchiseOrder(o.Key, o.Value.Name, o.Value.Items)).ToList();
            return draft;
        }

        /// <summary>Adds a title the database puts nowhere.</summary>
        public void Add(LibraryTitle t) => Titles["item:" + t.Id.ToString("N")] = new FranchiseTitle("item:" + t.Id.ToString("N"), t.Type, t.Name, t.Released, new[] { t.Id });

        public FranchisePlan Plan() => new(
            key, kind, name, overview, tmdb,
            Titles.Values.OrderBy(t => t.Released is null).ThenBy(t => t.Released, StringComparer.Ordinal).ThenBy(t => t.Title, StringComparer.Ordinal).ThenBy(t => t.Key, StringComparer.Ordinal).ToList(),
            _parts, _orders);

        /// <summary>The library's copies of [item]: by the database's own id, else by the outside ids both have.</summary>
        private static IReadOnlyList<Guid> Match(FeedItem item, Dictionary<(string Type, string Source, string Id), List<Guid>> index)
        {
            var found = item.Id is { } id && index.TryGetValue((item.Type, "nitrate", id.ToLowerInvariant()), out var own) ? own.ToList() : new List<Guid>();
            foreach (var source in Sources)
            {
                if (item.ExternalIds.GetValueOrDefault(source) is { } outside && index.TryGetValue((item.Type, source, outside.ToLowerInvariant()), out var same))
                {
                    found.AddRange(same);
                }
            }

            return found.Distinct().ToList();
        }
    }
}
