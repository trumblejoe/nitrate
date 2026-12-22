using System.Globalization;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Stills;

/// <summary>A title's kept pictures.</summary>
/// <param name="Version">The file they're from: a replaced one's no longer count.</param>
/// <param name="Owner">The show, or the film itself.</param>
/// <param name="UntilMs">How far into the title they go.</param>
/// <param name="Moments">Where each is, in order.</param>
/// <param name="Bytes">What they take.</param>
/// <param name="Watchers">Who they're kept for (user id) and when each last watched it.</param>
public record KeptStills(string Version, Guid Owner, long UntilMs, IReadOnlyList<long> Moments, long Bytes, Dictionary<string, long> Watchers);

/// <summary>
/// The pictures kept for Catch up, in the Companion's data folder, so opening it wakes no media disk: two
/// sizes of each, about 4 MB a title. A show's are of the last episode each person watched (one copy
/// where it's the same one), a film's of the film; let go <see cref="Keep"/> after they were last watched, with
/// the title, and beyond <see cref="MaxBytes"/> altogether, those watched longest ago first.
/// </summary>
public class StillStore
{
    /// <summary>The larger size's width.</summary>
    public const int LargeWidth = 1280;

    /// <summary>The smaller size's width.</summary>
    public const int SmallWidth = 320;

    /// <summary>The space all kept pictures may take.</summary>
    public const long MaxBytes = 2L * 1024 * 1024 * 1024;

    /// <summary>How long after they were last watched they're kept: a month past the longest break Catch up can wait for.</summary>
    public static readonly TimeSpan Keep = TimeSpan.FromDays(396);

    private const string Kind = "stills";
    private readonly CompanionDb _db;
    private readonly string _folder;
    private readonly TimeProvider _time;
    private readonly long _maxBytes;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, KeptStills> _kept;

    /// <summary>Initializes a new instance of the <see cref="StillStore"/> class.</summary>
    public StillStore(CompanionDb db, string folder, TimeProvider time, long maxBytes = MaxBytes)
    {
        _db = db;
        _folder = folder;
        _time = time;
        _maxBytes = maxBytes;
        _kept = db.Results<KeptStills>(Kind);
    }

    /// <summary>Where [item]'s kept pictures are, for someone they're kept for; empty for anyone else, so nobody learns what others watched.</summary>
    public IReadOnlyList<long> Moments(Guid item, string version, Guid user)
    {
        lock (_lock)
        {
            return _kept.TryGetValue(item, out var k) && k.Version == version && k.Watchers.ContainsKey(Key(user)) ? k.Moments : Array.Empty<long>();
        }
    }

    /// <summary>The kept picture of [item] at exactly [atMs], in the size nearest above [width]; null when there is none.</summary>
    public byte[]? Picture(Guid item, string version, long atMs, int width)
    {
        lock (_lock)
        {
            if (!_kept.TryGetValue(item, out var k) || k.Version != version || !k.Moments.Contains(atMs))
            {
                return null;
            }

            try
            {
                return File.ReadAllBytes(Path.Combine(FolderOf(item), NameOf(atMs, width <= SmallWidth)));
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                return null;
            }
        }
    }

    /// <summary>
    /// [user] watched [item] of [owner]: when its pictures are kept as far as [untilMs] already, they're kept for
    /// them too, and those of the show's other episodes no longer are. False when they're still to be taken.
    /// </summary>
    public bool Watched(Guid item, Guid owner, string version, long untilMs, Guid user)
    {
        lock (_lock)
        {
            // A minute more isn't worth taking them all again for.
            if (!_kept.TryGetValue(item, out var k) || k.Version != version || k.UntilMs + 60_000 < untilMs || !Directory.Exists(FolderOf(item)))
            {
                return false;
            }

            k.Watchers[Key(user)] = _time.GetUtcNow().ToUnixTimeMilliseconds();
            Put(item, k);
            LetGoOfOthers(item, owner, user);
            return true;
        }
    }

    /// <summary>Keeps [pictures] (moment, large, small) of [item] for [user], in place of any it had.</summary>
    public void Add(Guid item, Guid owner, string version, long untilMs, Guid user, IReadOnlyList<(long AtMs, byte[] Large, byte[] Small)> pictures)
    {
        lock (_lock)
        {
            var watchers = _kept.TryGetValue(item, out var before) ? before.Watchers : new Dictionary<string, long>();
            Forget(item);
            Directory.CreateDirectory(FolderOf(item));
            foreach (var (at, large, small) in pictures)
            {
                File.WriteAllBytes(Path.Combine(FolderOf(item), NameOf(at, false)), large);
                File.WriteAllBytes(Path.Combine(FolderOf(item), NameOf(at, true)), small);
            }

            watchers[Key(user)] = _time.GetUtcNow().ToUnixTimeMilliseconds();
            Put(item, new KeptStills(version, owner, untilMs, pictures.Select(p => p.AtMs).ToList(), pictures.Sum(p => (long)p.Large.Length + p.Small.Length), watchers));
            LetGoOfOthers(item, owner, user);
            Fit();
        }
    }

    /// <summary>Lets go of what's past its time, of titles and people gone ([titleThere], [userThere]), and of folders nothing is known of: how many titles went.</summary>
    public int Tidy(Func<Guid, bool> titleThere, Func<Guid, bool> userThere)
    {
        lock (_lock)
        {
            var before = _kept.Count;
            var since = (_time.GetUtcNow() - Keep).ToUnixTimeMilliseconds();
            foreach (var (item, k) in _kept.ToList())
            {
                var stay = k.Watchers.Where(w => w.Value >= since && Guid.TryParse(w.Key, out var user) && userThere(user)).ToDictionary(w => w.Key, w => w.Value);
                if (stay.Count == 0 || !titleThere(item))
                {
                    Forget(item);
                }
                else if (stay.Count != k.Watchers.Count)
                {
                    Put(item, k with { Watchers = stay });
                }
            }

            Fit();
            if (Directory.Exists(_folder))
            {
                foreach (var folder in Directory.GetDirectories(_folder).Where(f => !Guid.TryParse(Path.GetFileName(f), out var id) || !_kept.ContainsKey(id)))
                {
                    Delete(folder);
                }
            }

            return before - _kept.Count;
        }
    }

    private static string Key(Guid id) => id.ToString("N");

    private static string NameOf(long atMs, bool small) => atMs.ToString(CultureInfo.InvariantCulture) + (small ? "s.jpg" : ".jpg");

    private string FolderOf(Guid item) => Path.Combine(_folder, Key(item));

    private void Put(Guid item, KeptStills kept)
    {
        _kept[item] = kept;
        _db.PutResult(Kind, item, kept);
    }

    /// <summary>[user] has moved on to [item]: the show's other episodes are no longer kept for them.</summary>
    private void LetGoOfOthers(Guid item, Guid owner, Guid user)
    {
        foreach (var (other, k) in _kept.Where(o => o.Key != item && o.Value.Owner == owner && o.Value.Watchers.ContainsKey(Key(user))).ToList())
        {
            k.Watchers.Remove(Key(user));
            if (k.Watchers.Count == 0)
            {
                Forget(other);
            }
            else
            {
                Put(other, k);
            }
        }
    }

    private void Fit()
    {
        var total = _kept.Values.Sum(k => k.Bytes);
        foreach (var (item, k) in _kept.OrderBy(k => k.Value.Watchers.Values.DefaultIfEmpty().Max()).ToList())
        {
            if (total <= _maxBytes)
            {
                return;
            }

            total -= k.Bytes;
            Forget(item);
        }
    }

    private void Forget(Guid item)
    {
        _kept.Remove(item);
        _db.DeleteResults(Kind, new[] { item });
        Delete(FolderOf(item));
    }

    private static void Delete(string folder)
    {
        try
        {
            if (Directory.Exists(folder))
            {
                Directory.Delete(folder, true);
            }
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            // The next tidy finds it with nothing known of it.
        }
    }
}
