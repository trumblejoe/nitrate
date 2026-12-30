using System.Collections.Concurrent;

namespace Raven.Companion.Catalogs;

/// <summary>
/// Where each person is in catalog books (a page, or for an EPUB thousandths of the book), one row
/// per person and book in the plugin's database, written as the place changes. Kept here rather
/// than on the catalog, which the whole household reaches with one sign-in and so can't tell people
/// apart.
/// </summary>
public sealed class CatalogPositions
{
    /// <summary>The most books remembered per person (the least recently read go first).</summary>
    public const int Keep = 2000;

    private const string Kind = "catalog-place";
    private readonly Raven.Companion.Storage.CompanionDb _db;
    private readonly ConcurrentDictionary<Guid, int> _sets = new();

    /// <summary>Initializes a new instance of the <see cref="CatalogPositions"/> class.</summary>
    public CatalogPositions(Raven.Companion.Storage.CompanionDb db) => _db = db;

    /// <summary>Where <paramref name="user"/> is in a book, or null.</summary>
    public int? Get(Guid user, string catalogId, string bookId) =>
        int.TryParse(_db.Record(Kind, user.ToString("N"), Key(catalogId, bookId)), out var page) ? page : null;

    /// <summary>Remembers where <paramref name="user"/> is in a book.</summary>
    public void Set(Guid user, string catalogId, string bookId, int page)
    {
        var owner = user.ToString("N");
        _db.PutRecord(Kind, owner, Key(catalogId, bookId), Math.Max(0, page).ToString(System.Globalization.CultureInfo.InvariantCulture), DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
        // Now and then, only the most recently read books are kept.
        if (_sets.AddOrUpdate(user, 1, (_, n) => n + 1) % 100 == 1)
        {
            _db.KeepNewest(Kind, owner, Keep);
        }
    }

    private static string Key(string catalogId, string bookId) => catalogId + "|" + bookId;
}
