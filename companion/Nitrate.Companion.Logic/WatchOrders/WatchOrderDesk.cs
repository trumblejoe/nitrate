namespace Nitrate.Companion.WatchOrders;

/// <summary>A show filed under another name here.</summary>
/// <param name="Listed">Its name in the lists.</param>
/// <param name="Here">Its name in the library.</param>
public sealed record ShowName(string Listed, string Here);

/// <summary>A watch order as an admin sees it: against the whole library.</summary>
/// <param name="Id">What it's kept by.</param>
/// <param name="Name">Its name.</param>
/// <param name="Description">What it is.</param>
/// <param name="Titles">How many titles it has.</param>
/// <param name="Here">How many are in the library.</param>
/// <param name="Recommended">Whether it's marked as the one to watch.</param>
/// <param name="ShowMissing">Whether admins are told, on its playlists, how many it lacks.</param>
/// <param name="Own">Made on this server.</param>
/// <param name="Cover">It comes with a cover.</param>
public sealed record DeskOrder(string Id, string Name, string? Description, int Titles, int Here, bool Recommended, bool ShowMissing, bool Own, bool Cover);

/// <summary>Everything the watch orders' settings show.</summary>
/// <param name="On">Whether they're kept.</param>
/// <param name="OldPlugin">The plugin that used to do this is still installed, so they aren't kept here yet.</param>
/// <param name="Names">Shows filed under another name here.</param>
/// <param name="NotFound">Shows in the lists that the library doesn't have, by any name known.</param>
/// <param name="Orders">Every order with a title here, and the admins' own.</param>
public sealed record DeskOut(bool On, bool OldPlugin, IReadOnlyList<ShowName> Names, IReadOnlyList<string> NotFound, IReadOnlyList<DeskOrder> Orders);

/// <summary>What an order lacks of one show: numbers only, never an episode's title.</summary>
/// <param name="Name">The show.</param>
/// <param name="Here">The library has the show.</param>
/// <param name="Episodes">How many of its episodes are missing.</param>
/// <param name="Codes">Which, as "S01E02" and "S01E04-E07".</param>
public sealed record MissingShow(string Name, bool Here, int Episodes, IReadOnlyList<string> Codes);

/// <summary>What one order lacks, and its breaks.</summary>
/// <param name="Shows">Its shows with episodes missing.</param>
/// <param name="Films">How many of its films are missing (which ones isn't said: a title can give away what's coming).</param>
/// <param name="Breaks">How many breaks it recommends.</param>
public sealed record DeskOrderDetail(IReadOnlyList<MissingShow> Shows, int Films, int Breaks);

/// <summary>A list made on this server.</summary>
/// <param name="Name">Its name.</param>
/// <param name="Description">What it is.</param>
/// <param name="Lines">Its lines as its file has them ("@ Show (2014)", "S01E01-E05", "movie: …", "break: 1 week").</param>
/// <param name="Id">What it's kept by, whatever its name; null: a new one.</param>
public sealed record OwnListOut(string Name, string? Description, IReadOnlyList<string> Lines, string? Id = null);

/// <summary>The admins' side of watch orders: turning them on, what each lacks, names that don't match, and lists of their own.</summary>
public class WatchOrderDesk
{
    private readonly WatchOrderStore _store;
    private readonly OrderLists _lists;
    private readonly WatchOrderKeeper _keeper;

    /// <summary>Initializes a new instance of the <see cref="WatchOrderDesk"/> class.</summary>
    public WatchOrderDesk(WatchOrderStore store, OrderLists lists, WatchOrderKeeper keeper)
    {
        _store = store;
        _lists = lists;
        _keeper = keeper;
    }

    /// <summary>Everything the settings show.</summary>
    public DeskOut Read()
    {
        var settings = _store.Settings;
        var orders = new List<DeskOrder>();
        var notFound = new SortedSet<string>(StringComparer.OrdinalIgnoreCase);
        if (_keeper.Working)
        {
            foreach (var (list, counted) in _keeper.Counted().Where(l => l.Count.Here > 0 || l.List.Own))
            {
                orders.Add(new DeskOrder(
                    list.Id, list.PlaylistName, list.Description, counted.Titles, counted.Here, Has(settings.Recommended, list.Id),
                    !Has(settings.HideMissing, list.Id), list.Own, _lists.Cover(list) is not null));
                notFound.UnionWith(counted.NotFound);
            }
        }

        return new DeskOut(settings.On, _keeper.OldPluginRuns, Names(settings.Aliases), notFound.ToList(), orders);
    }

    /// <summary>Turns them on or off for everyone; the playlists there are stay.</summary>
    public void Turn(bool on) => _store.Settings = _store.Settings with { On = on };

    /// <summary>Marks the order [id], or stops; null leaves a mark as it is. False: no such order.</summary>
    public bool Mark(string id, bool? recommended, bool? showMissing)
    {
        if (_lists.Find(id) is not { } list)
        {
            return false;
        }

        var settings = _store.Settings;
        _store.Settings = settings with
        {
            Recommended = recommended is { } r ? With(settings.Recommended, list.Id, r) : settings.Recommended,
            HideMissing = showMissing is { } s ? With(settings.HideMissing, list.Id, !s) : settings.HideMissing,
        };
        return true;
    }

    /// <summary>What the order [id] lacks; null: no such order.</summary>
    public DeskOrderDetail? Detail(string id)
    {
        if (!_keeper.Working || _lists.Find(id) is not { } list)
        {
            return null;
        }

        var (entries, missing, hasShow) = _keeper.Missing(list);
        var shows = missing.Where(e => e.IsEpisode)
            .GroupBy(ShowOf, StringComparer.OrdinalIgnoreCase)
            .Select(g => (Entry: g.First(), Numbers: g.Select(e => (Season: e.Season!.Value, Episode: e.Episode!.Value)).Distinct().Order().ToList(), Name: g.Key))
            .Select(g => new MissingShow(g.Name, hasShow(g.Entry), g.Numbers.Count, Codes(g.Numbers)))
            .OrderBy(s => s.Here).ThenBy(s => s.Name, StringComparer.OrdinalIgnoreCase).ToList();
        return new DeskOrderDetail(shows, missing.Count(e => !e.IsEpisode), entries.Count(e => e.BreakAfter is not null));
    }

    /// <summary>[listed] in the lists is [here] in the library; null [here]: no longer.</summary>
    public void Name(string listed, string? here)
    {
        listed = Clean(listed);
        here = here is null ? null : Clean(here);
        if (listed.Length == 0)
        {
            return;
        }

        var names = Names(_store.Settings.Aliases).Where(n => !Same(n.Listed, listed)).ToList();
        if (here is { Length: > 0 })
        {
            names.Add(new ShowName(listed, here));
        }

        _store.Settings = _store.Settings with { Aliases = string.Join('\n', names.OrderBy(n => n.Listed, StringComparer.OrdinalIgnoreCase).Select(n => $"{n.Listed} = {n.Here}")) };
        _keeper.LookAgain();
    }

    /// <summary>The list of the admins' own [id], to be edited.</summary>
    public OwnListOut? Own(string id) =>
        _lists.Find(id) is { Own: true } list && OwnLists.Lines(_lists.OwnFolder, list.Id) is { } lines ? new OwnListOut(list.PlaylistName, list.Description, lines, list.Id) : null;

    /// <summary>Changes one of their own lists, its name included, or makes one (no id, or that of one deleted meanwhile). Its id.</summary>
    /// <exception cref="SaidException">It can't be saved as it is.</exception>
    public async Task<string> SaveAsync(OwnListOut list, CancellationToken cancellationToken)
    {
        var name = list.Name.Trim();
        if (name.Length is 0 or > 100)
        {
            throw new SaidException(Said.It("order_name", "Give the watch order a name of at most 100 characters."));
        }

        // Kept by its id, but people tell them apart by their names.
        var id = _lists.Find(list.Id) is { Own: true } own ? own.Id : OwnLists.NewId();
        if (_lists.All().FirstOrDefault(l => l.Id != id && Alike(l.PlaylistName, name)) is { } there)
        {
            throw new SaidException(Said.It("order_name_taken", $"There is already a watch order called {there.PlaylistName}.", there.PlaylistName));
        }

        if (list.Lines.All(l => l.StartsWith('@') || l.StartsWith("break:", StringComparison.OrdinalIgnoreCase)))
        {
            throw new SaidException(Said.It("order_empty", "Add at least one film or episode."));
        }

        try
        {
            await OwnLists.SaveAsync(_lists.OwnFolder, id, name, list.Description, list.Lines, cancellationToken).ConfigureAwait(false);
            _keeper.LookAgain();
            return id;
        }
        catch (InvalidDataException)
        {
            throw new SaidException(Said.It("order_line", "Part of this list could not be read, so it was not saved."));
        }
    }

    /// <summary>Deletes a list of the admins' own. The playlists made from it stay, as ordinary ones.</summary>
    public bool Delete(string id)
    {
        if (_lists.Find(id) is not { Own: true } list)
        {
            return false;
        }

        OwnLists.Delete(_lists.OwnFolder, list.Id);
        var settings = _store.Settings;
        _store.Settings = settings with { Recommended = With(settings.Recommended, list.Id, false), HideMissing = With(settings.HideMissing, list.Id, false) };
        _keeper.Release(list.Id);
        _keeper.LookAgain();
        return true;
    }

    /// <summary>The "listed = here" lines as pairs.</summary>
    public static IReadOnlyList<ShowName> Names(string aliases) =>
        aliases.Split('\n').Select(l => l.Split('=', 2)).Where(p => p.Length == 2 && p[0].Trim().Length > 0 && p[1].Trim().Length > 0).Select(p => new ShowName(p[0].Trim(), p[1].Trim())).ToList();

    /// <summary>"Doctor Who (2023)" and "Doctor Who (2005)" are different shows.</summary>
    public static string ShowOf(WatchOrderEntry entry) => entry.SeriesYear is { } year ? $"{entry.SeriesName} ({year})" : entry.SeriesName!;

    private static List<string> Codes(List<(int Season, int Episode)> numbers)
    {
        var codes = new List<string>();
        for (var i = 0; i < numbers.Count;)
        {
            var last = i;
            while (last + 1 < numbers.Count && numbers[last + 1] == (numbers[i].Season, numbers[last].Episode + 1))
            {
                last++;
            }

            codes.Add(ListLines.Code(numbers[i].Season, numbers[i].Episode, numbers[last].Episode));
            i = last + 1;
        }

        return codes;
    }

    /// <summary>A name on one line, without the sign that ends it there.</summary>
    private static string Clean(string name) => string.Join(' ', name.Replace('=', ' ').Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries));

    private static bool Same(string a, string b) => string.Equals(a, b, StringComparison.OrdinalIgnoreCase);

    /// <summary>"Island: Release" and "island release" would be taken for the same.</summary>
    private static bool Alike(string a, string b) => Same(a, b) || (ListFile.Slug(a) is { Length: > 0 } slug && slug == ListFile.Slug(b));

    private static bool Has(IReadOnlyList<string>? lists, string list) => lists?.Contains(list) == true;

    private static List<string> With(IReadOnlyList<string>? lists, string list, bool on) =>
        (lists ?? []).Where(l => l != list).Concat(on ? [list] : []).ToList();
}
