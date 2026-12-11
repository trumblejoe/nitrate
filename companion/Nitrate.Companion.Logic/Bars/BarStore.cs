namespace Nitrate.Companion.Bars;

/// <summary>The black bars measured inside one title's video, and which version of its file.</summary>
/// <param name="Version">The file and its change date when measured (a new file is measured again).</param>
/// <param name="Top">The bar above the picture, as a share of the frame's height (0: none).</param>
/// <param name="Bottom">The bar below it.</param>
/// <param name="Sure">Enough frames had something to see; when not, the apps find the bars themselves.</param>
/// <param name="Checked">When.</param>
public record BarResult(string Version, double Top, double Bottom, bool Sure, DateTimeOffset Checked);

/// <summary>Bars kept in the Companion's database, one result per title.</summary>
public class BarStore
{
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, BarResult> _results;

    /// <summary>Initializes a new instance of the <see cref="BarStore"/> class ([db] null: in memory only).</summary>
    public BarStore(Nitrate.Companion.Storage.CompanionDb? db)
    {
        _db = db;
        _results = db?.Results<BarResult>("bars") ?? new();
    }

    /// <summary>The result for [item], if it was measured.</summary>
    public BarResult? Get(Guid item)
    {
        lock (_lock)
        {
            return _results.TryGetValue(item, out var r) ? r : null;
        }
    }

    /// <summary>Whether [item] needs measuring (never measured, or measured as another version).</summary>
    public bool Needs(Guid item, string version) => Get(item) is not { } r || r.Version != version;

    /// <summary>Keeps [item]'s result.</summary>
    public void Put(Guid item, BarResult result)
    {
        lock (_lock)
        {
            _results[item] = result;
            _db?.PutResult("bars", item, result);
        }
    }

    /// <summary>Forgets titles no longer in the library.</summary>
    public void KeepOnly(ISet<Guid> present)
    {
        lock (_lock)
        {
            var gone = _results.Keys.Where(k => !present.Contains(k)).ToList();
            if (gone.Count == 0)
            {
                return;
            }

            gone.ForEach(k => _results.Remove(k));
            _db?.DeleteResults("bars", gone);
        }
    }
}
