namespace Nitrate.Companion.Mix;

/// <summary>Titles' mix measurements kept in the Companion's database, one per title.</summary>
public class MixStore
{
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, MixResult> _results;

    /// <summary>Initializes a new instance of the <see cref="MixStore"/> class ([db] null: in memory only).</summary>
    public MixStore(Nitrate.Companion.Storage.CompanionDb? db)
    {
        _db = db;
        _results = db?.Results<MixResult>("mix") ?? new();
    }

    /// <summary>The result for [item], if it was measured.</summary>
    public MixResult? Get(Guid item)
    {
        lock (_lock)
        {
            return _results.TryGetValue(item, out var r) ? r : null;
        }
    }

    /// <summary>Whether [item] needs measuring (never measured, or measured as another version).</summary>
    public bool Needs(Guid item, string version) => Get(item) is not { } r || r.Version != version;

    /// <summary>Keeps [item]'s result.</summary>
    public void Put(Guid item, MixResult result)
    {
        lock (_lock)
        {
            _results[item] = result;
            _db?.PutResult("mix", item, result);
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
            _db?.DeleteResults("mix", gone);
        }
    }
}
