namespace Nitrate.Companion.Intros;

/// <summary>A piece of an episode's sound compared with other shows' to learn logos.</summary>
/// <param name="Key">Which piece (a season's opening, or the intro it shares): compared again only when [Signature] changes.</param>
/// <param name="Signature">What it was taken from.</param>
/// <param name="Series">The show.</param>
/// <param name="SeriesName">Its name.</param>
/// <param name="Print">Its fingerprint, at most <see cref="LogoFinder.HeadMs"/>.</param>
public record LogoHead(string Key, string Signature, Guid Series, string SeriesName, uint[] Print);

/// <summary>A logo learned, and the two shows it was first heard in.</summary>
public record KnownLogo(uint[] Print, string First, string Second);

/// <summary>
/// The logos learned from this library, in the plugin's database, and which openings have been
/// compared with every other show's, so a new season only costs its own comparisons.
/// </summary>
public class LogoBook
{
    private const string Kind = "logos";
    private const string HeadKind = "logoheads";
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly object _lock = new();
    private readonly List<KnownLogo> _logos;
    private readonly Dictionary<string, string> _compared;

    /// <summary>Initializes a new instance of the <see cref="LogoBook"/> class ([db] null: in memory only).</summary>
    public LogoBook(Nitrate.Companion.Storage.CompanionDb? db)
    {
        _db = db;
        _logos = db?.Results<KnownLogo>(Kind).Values.ToList() ?? new();
        _compared = db?.Pairs(HeadKind) ?? new();
    }

    /// <summary>The logos known now.</summary>
    public IReadOnlyList<uint[]> Prints
    {
        get
        {
            lock (_lock)
            {
                return _logos.Select(l => l.Print).ToList();
            }
        }
    }

    /// <summary>Whether [key] was already compared as [signature].</summary>
    public bool Compared(string key, string signature)
    {
        lock (_lock)
        {
            return _compared.TryGetValue(key, out var s) && s == signature;
        }
    }

    /// <summary>
    /// Compares the heads not compared yet with every other show's. [found] is told each time which
    /// heads hold a logo just learned, before that is kept as done, so nothing is lost when a run is stopped.
    /// </summary>
    public void Learn(IReadOnlyList<LogoHead> heads, Action<IReadOnlyList<LogoHead>> found, CancellationToken cancellationToken)
    {
        // Compared ones first: each new head meets those before it, and the later ones meet it.
        var known = heads.Where(h => Compared(h.Key, h.Signature)).ToList();
        foreach (var head in heads.Where(h => !Compared(h.Key, h.Signature)).ToList())
        {
            var learned = new List<uint[]>();
            foreach (var other in known)
            {
                cancellationToken.ThrowIfCancellationRequested();
                if (other.Series == head.Series || LogoFinder.SameFamily(other.SeriesName, head.SeriesName))
                {
                    continue;
                }

                foreach (var piece in LogoFinder.Shared(head.Print, other.Print))
                {
                    // Most of it known already: the same logo, heard in one more show.
                    if (LogoFinder.Covered(piece, Prints).Count(c => c) >= piece.Length * 0.8)
                    {
                        continue;
                    }

                    var logo = new KnownLogo(piece, other.SeriesName, head.SeriesName);
                    lock (_lock)
                    {
                        _logos.Add(logo);
                    }

                    _db?.PutResult(Kind, Guid.NewGuid(), logo);
                    learned.Add(piece);
                }
            }

            known.Add(head);
            if (learned.Count > 0)
            {
                found(heads.Where(h => LogoFinder.Covered(h.Print, learned).Any(c => c)).ToList());
            }

            lock (_lock)
            {
                _compared[head.Key] = head.Signature;
            }

            _db?.PutPair(HeadKind, head.Key, head.Signature);
        }
    }

    /// <summary>Forgets that heads no longer there were compared.</summary>
    public void KeepOnly(ISet<string> keys)
    {
        lock (_lock)
        {
            foreach (var key in _compared.Keys.Where(k => !keys.Contains(k)).ToList())
            {
                _compared.Remove(key);
                _db?.DeletePair(HeadKind, key);
            }
        }
    }
}
