using System.Text.Json;
using System.Text.Json.Serialization;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using MediaBrowser.Model.Entities;
using Raven.Companion.Storage;

namespace Raven.Companion.Titles;

/// <summary>Jellyfin's playlists and collections, as putting titles back needs them.</summary>
public interface IListShelf
{
    /// <summary>Every playlist and collection people keep (not those the Companion fills itself), with what's in it, in order.</summary>
    IReadOnlyList<(Guid Id, IReadOnlyList<Guid> Entries)> All();

    /// <summary>Gives a list these entries, in this order.</summary>
    void Fill(Guid list, IReadOnlyList<Guid> entries);
}

/// <summary><see cref="IListShelf"/> over Jellyfin.</summary>
public class JellyfinListShelf(ILibraryManager library) : IListShelf
{
    /// <inheritdoc />
    public IReadOnlyList<(Guid Id, IReadOnlyList<Guid> Entries)> All() =>
        library.GetItemList(new InternalItemsQuery { IncludeItemTypes = [BaseItemKind.Playlist, BaseItemKind.BoxSet], Recursive = true })
            // A watch order's playlist is filled from its order.
            .Where(l => string.IsNullOrEmpty(l.GetProviderId(Partners.JellyfinGroupCopies.ListKey)))
            .Select(l => library.GetItemById(l.Id)).OfType<Folder>().Where(l => l is Playlist or BoxSet)
            .Select(l => (l.Id, (IReadOnlyList<Guid>)l.LinkedChildren.Select(c => c.ItemId).OfType<Guid>().ToList())).ToList();

    /// <inheritdoc />
    public void Fill(Guid list, IReadOnlyList<Guid> entries)
    {
        if (library.GetItemById(list) is not Folder item)
        {
            return;
        }

        var there = item.LinkedChildren.ToList();
        var filled = new List<LinkedChild>();
        foreach (var id in entries)
        {
            if (there.FirstOrDefault(c => c.ItemId == id) is { } same)
            {
                there.Remove(same);
                filled.Add(same);
            }
            else if (library.GetItemById(id) is { } title)
            {
                filled.Add(LinkedChild.Create(title));
            }
        }

        // Added by someone in this very moment: kept.
        item.LinkedChildren = [.. filled, .. there];
        item.DateLastMediaAdded = DateTime.UtcNow;
        item.UpdateToRepositoryAsync(ItemUpdateType.MetadataEdit, CancellationToken.None).GetAwaiter().GetResult();
    }
}

/// <summary>
/// Puts a title whose file was replaced back where it was in people's playlists and collections. Jellyfin
/// takes an entry out as soon as its file's old name is gone, so what each list holds is remembered at every
/// look: an entry gone from its list while the title is still in the library was taken out by someone, and
/// stays out; one gone with the title is waited for (<see cref="Wait"/>), whatever name it comes back under.
/// </summary>
public class TitleLists : IFollowsTitles
{
    /// <summary>How long a title gone from the library keeps its places.</summary>
    public static readonly TimeSpan Wait = TimeSpan.FromDays(30);

    private const string Kind = "list-entries";
    private readonly CompanionDb _db;
    private readonly IListShelf _shelf;
    private readonly ITitleLibrary _library;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="TitleLists"/> class.</summary>
    public TitleLists(CompanionDb db, IListShelf shelf, ITitleLibrary library, TimeProvider time)
    {
        _db = db;
        _shelf = shelf;
        _library = library;
        _time = time;
    }

    private sealed record Entry(Guid Id, [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] long? Gone = null);

    /// <summary>Remembers what every list holds now, putting back what returned under its own name; every title in them, those waited for too.</summary>
    public IReadOnlyCollection<Guid> Look()
    {
        var kept = _db.Pairs(Kind);
        var titles = new HashSet<Guid>();
        var now = _time.GetUtcNow();
        foreach (var (list, entries) in _shelf.All())
        {
            var key = list.ToString("N");
            var was = kept.Remove(key, out var json) ? Read(json) : [];
            var next = entries.Select(e => new Entry(e)).ToList();
            var held = entries.ToHashSet();
            var back = false;
            for (var i = 0; i < was.Count; i++)
            {
                var e = was[i];
                var there = _library.Has(e.Id);
                if (held.Contains(e.Id) || (there && e.Gone is null) || (e.Gone is { } since && now - DateTimeOffset.FromUnixTimeMilliseconds(since) > Wait))
                {
                    continue;
                }

                back |= there;
                Place(next, was, i, there ? new Entry(e.Id) : e with { Gone = e.Gone ?? now.ToUnixTimeMilliseconds() });
            }

            if (back)
            {
                Fill(list, next);
            }

            titles.UnionWith(next.Select(e => e.Id));
            var said = JsonSerializer.Serialize(next);
            if (said != json)
            {
                _db.PutPair(Kind, key, said);
            }
        }

        foreach (var key in kept.Keys.Where(k => !_library.Has(Guid.ParseExact(k, "N"))))
        {
            _db.DeletePair(Kind, key);
        }

        return titles;
    }

    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        foreach (var (key, json) in _db.Pairs(Kind).Where(p => p.Value.Contains(from.ToString("D"), StringComparison.Ordinal)))
        {
            var entries = Read(json);
            var at = entries.FindIndex(e => e.Id == from);
            if (at < 0)
            {
                continue;
            }

            var gone = entries[at].Gone is not null;
            var twice = entries.Any(e => e.Id == to);
            entries = entries.Where((e, i) => i == at ? !twice : e.Id != from).Select(e => e.Id == from ? new Entry(to) : e).ToList();
            if (gone && !twice)
            {
                Fill(Guid.ParseExact(key, "N"), entries);
            }

            _db.PutPair(Kind, key, JsonSerializer.Serialize(entries));
        }
    }

    /// <summary>After the nearest entry that came before it and is still there; first when there's none.</summary>
    private static void Place(List<Entry> next, List<Entry> was, int at, Entry entry)
    {
        for (var i = at - 1; i >= 0; i--)
        {
            var before = next.FindIndex(e => e.Id == was[i].Id);
            if (before >= 0)
            {
                next.Insert(before + 1, entry);
                return;
            }
        }

        next.Insert(0, entry);
    }

    private static List<Entry> Read(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<List<Entry>>(json) ?? [];
        }
        catch (JsonException)
        {
            return [];
        }
    }

    private void Fill(Guid list, IEnumerable<Entry> entries) => _shelf.Fill(list, entries.Where(e => e.Gone is null).Select(e => e.Id).ToList());
}
