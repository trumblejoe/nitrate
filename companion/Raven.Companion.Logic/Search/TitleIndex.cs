using System.Collections.Concurrent;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Drawing;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Hosting;

namespace Raven.Companion.Search;

/// <summary>A person close to what was typed, with the tag of their picture.</summary>
public record ClosePerson(Guid Id, string Name, string? ImageTag);

/// <summary>What's close to what was typed, closest first: films, shows and collections by id, and people.</summary>
public record CloseMatchesOut(IReadOnlyList<Guid> Titles, IReadOnlyList<ClosePerson> People);

/// <summary>
/// The library's names in memory, for search's close matches (<see cref="CloseMatch"/>): read once, the first time
/// anyone needs them, then kept in step by the library's own events (people, who come and go with titles, are read
/// again at most every <see cref="PeopleEvery"/>). Only names are kept: who may see what is asked of Jellyfin for each match.
/// </summary>
public sealed class TitleIndex : IHostedService
{
    /// <summary>How long people's names are used before a changed library has them read again.</summary>
    public static readonly TimeSpan PeopleEvery = TimeSpan.FromMinutes(30);

    /// <summary>Matches this much further off than the closest are left out: beside a good one they're noise.</summary>
    private const double Behind = 0.15;

    private static readonly BaseItemKind[] Kinds = [BaseItemKind.Movie, BaseItemKind.Series, BaseItemKind.BoxSet];

    private readonly ILibraryManager _library;
    private readonly IImageProcessor _images;
    private readonly TimeProvider _time;
    private readonly ConcurrentDictionary<Guid, CloseName[]> _titles = new();
    private readonly Lock _reading = new();
    private volatile bool _read;
    private volatile bool _peopleChanged;
    private (string Name, CloseName Close)[]? _people;
    private DateTimeOffset _peopleAt;

    /// <summary>Initializes a new instance of the <see cref="TitleIndex"/> class.</summary>
    public TitleIndex(ILibraryManager library, IImageProcessor images, TimeProvider time)
    {
        _library = library;
        _images = images;
        _time = time;
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded += OnChanged;
        _library.ItemUpdated += OnChanged;
        _library.ItemRemoved += OnRemoved;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _library.ItemAdded -= OnChanged;
        _library.ItemUpdated -= OnChanged;
        _library.ItemRemoved -= OnRemoved;
        return Task.CompletedTask;
    }

    /// <summary>What [user] can see that's close to <paramref name="typed"/>.</summary>
    public CloseMatchesOut Find(User user, string? typed, int titles, int people, CancellationToken cancel)
    {
        if (CloseMatch.Query(typed) is not { } query)
        {
            return new CloseMatchesOut([], []);
        }

        Read();
        cancel.ThrowIfCancellationRequested();
        var foundTitles = Closest(_titles.Select(t => (t.Key, Score: t.Value.Max(n => CloseMatch.Score(query, n, initials: true)), t.Value[0].Joined)))
            .Where(id => _library.GetItemById(id) is { } item && item.IsVisibleStandalone(user))
            .Take(titles).ToList();
        cancel.ThrowIfCancellationRequested();
        var foundPeople = Closest(People().Select(p => (p.Name, Score: CloseMatch.Score(query, p.Close, initials: false), p.Close.Joined)))
            // A few more than asked for: some may be in nothing this person can see.
            .Take(people * 2)
            .Select(name => _library.GetPerson(name)).OfType<Person>().DistinctBy(p => p.Id)
            .Where(p => Seen(user, p)).Take(people)
            .Select(p => new ClosePerson(p.Id, p.Name, p.GetImageInfo(ImageType.Primary, 0) is { } image ? _images.GetImageCacheTag(p, image) : null))
            .ToList();
        return new CloseMatchesOut(foundTitles, foundPeople);
    }

    private static List<T> Closest<T>(IEnumerable<(T What, double Score, string Name)> scored)
    {
        var close = scored.Where(s => s.Score > 0).ToList();
        var least = close.Count == 0 ? 0 : close.Max(s => s.Score) - Behind;
        return close.Where(s => s.Score >= least).OrderByDescending(s => s.Score).ThenBy(s => s.Name, StringComparer.Ordinal).Select(s => s.What).ToList();
    }

    /// <summary>Whether a person is in a film or show this user can open: someone known only from a hidden title isn't offered.</summary>
    private bool Seen(User user, Person person) => _library.GetItemIds(new InternalItemsQuery(user)
    {
        PersonIds = [person.Id], IncludeItemTypes = [BaseItemKind.Movie, BaseItemKind.Series], Recursive = true, IsVirtualItem = false, Limit = 1,
    }).Count > 0;

    private static CloseName[] NamesOf(BaseItem item) =>
        new[] { item.Name, item.OriginalTitle }.Where(n => !string.IsNullOrWhiteSpace(n)).Distinct(StringComparer.OrdinalIgnoreCase)
            .Select(CloseName.Of).OfType<CloseName>().ToArray();

    private void Read()
    {
        if (_read)
        {
            return;
        }

        lock (_reading)
        {
            if (_read)
            {
                return;
            }

            foreach (var item in _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = Kinds, Recursive = true, IsVirtualItem = false }))
            {
                // (One changed while this was read is in already, as it is now.)
                if (NamesOf(item) is { Length: > 0 } names)
                {
                    _titles.TryAdd(item.Id, names);
                }
            }

            _read = true;
        }
    }

    private (string Name, CloseName Close)[] People()
    {
        lock (_reading)
        {
            var now = _time.GetUtcNow();
            if (_people is null || (_peopleChanged && now - _peopleAt >= PeopleEvery))
            {
                _peopleChanged = false;
                _peopleAt = now;
                _people = _library.GetPeopleNames(new InternalPeopleQuery()).Distinct(StringComparer.Ordinal)
                    .Select(n => (Name: n, Close: CloseName.Of(n))).Where(p => p.Close is not null).Select(p => (p.Name, p.Close!)).ToArray();
            }

            return _people;
        }
    }

    private void OnChanged(object? sender, ItemChangeEventArgs e)
    {
        if (e.Item is Movie or Series or Episode)
        {
            _peopleChanged = true;
        }

        // Another version of a film is the film's own, which has its place already.
        if (e.Item is not (Movie or Series or BoxSet) || e.Item is Video { PrimaryVersionId: not null })
        {
            return;
        }

        if (NamesOf(e.Item) is { Length: > 0 } names)
        {
            _titles[e.Item.Id] = names;
        }
        else
        {
            _titles.TryRemove(e.Item.Id, out _);
        }
    }

    private void OnRemoved(object? sender, ItemChangeEventArgs e)
    {
        _titles.TryRemove(e.Item.Id, out _);
        _peopleChanged |= e.Item is Movie or Series or Episode;
    }
}
