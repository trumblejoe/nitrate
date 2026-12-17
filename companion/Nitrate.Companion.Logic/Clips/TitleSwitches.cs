using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Clips;

/// <summary>
/// The admin's per-title switch for everything made overnight for a title (its cutouts, opening and
/// moment): a title turned off has nothing made, and the apps are answered as if the server made
/// none for it. Kept in the database (pairs kind <c>clipsoff</c>, the title's id).
/// </summary>
public sealed class TitleSwitches
{
    private const string Kind = "clipsoff";

    private readonly CompanionDb? _db;
    private readonly HashSet<Guid> _memory = new();
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="TitleSwitches"/> class ([db] null: in memory only).</summary>
    public TitleSwitches(CompanionDb? db)
    {
        _db = db;
        if (db != null)
        {
            foreach (var key in db.Pairs(Kind).Keys)
            {
                if (Guid.TryParse(key, out var id))
                {
                    _memory.Add(id);
                }
            }
        }
    }

    /// <summary>Whether [title]'s clips and cutouts are turned off.</summary>
    public bool IsOff(Guid title)
    {
        lock (_lock)
        {
            return _memory.Contains(title);
        }
    }

    /// <summary>The titles turned off.</summary>
    public IReadOnlySet<Guid> Off
    {
        get
        {
            lock (_lock)
            {
                return _memory.ToHashSet();
            }
        }
    }

    /// <summary>Turns [title]'s clips and cutouts off or back on.</summary>
    public void Set(Guid title, bool off)
    {
        lock (_lock)
        {
            if (off)
            {
                _memory.Add(title);
                _db?.PutPair(Kind, title.ToString("N"), "1");
            }
            else
            {
                _memory.Remove(title);
                _db?.DeletePair(Kind, title.ToString("N"));
            }
        }
    }
}
