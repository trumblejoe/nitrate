using System.Text.Json;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.WatchOrders;

/// <summary>The admin's choices about watch orders.</summary>
/// <param name="On">Whether the plugin keeps them at all.</param>
/// <param name="Recommended">The ids of the lists marked Recommended, for everyone who has them.</param>
/// <param name="HideMissing">The ids of lists whose missing titles admins aren't told of.</param>
/// <param name="Aliases">"Name in the lists = Name in the library" lines, for a show the matching misses.</param>
/// <param name="TookOver">The Watch Order Playlists plugin's settings were taken over, and it's gone.</param>
public sealed record WatchOrderSettings(bool On = false, IReadOnlyList<string>? Recommended = null, IReadOnlyList<string>? HideMissing = null, string Aliases = "", bool TookOver = false);

/// <summary>The orders one person follows.</summary>
/// <param name="Lists">Their ids (<see cref="WatchOrderList.Id"/>).</param>
/// <param name="StartAtNext">Their playlists begin at their next unwatched title, for apps that keep no place of their own; otherwise they're whole.</param>
/// <param name="Left">Their last playlist of each order that's gone, by the order's id, so one they follow again carries on where they were.</param>
public sealed record Following(IReadOnlyList<string> Lists, bool StartAtNext = false, IReadOnlyDictionary<string, Guid>? Left = null);

/// <summary>A playlist the plugin keeps.</summary>
/// <param name="List">The id of the list it's made from.</param>
/// <param name="Owner">Whose it is; empty: a watch group's copy.</param>
/// <param name="Trimmed">It was last written without the watched titles at its front.</param>
/// <param name="Breaks">Where its breaks fall.</param>
/// <param name="Name">The list's name when it was last written: the playlist follows a new one, unless its owner named it themselves.</param>
public sealed record KeptOrder(string List, Guid Owner, bool Trimmed = false, IReadOnlyList<PlacedBreak>? Breaks = null, string? Name = null);

/// <summary>What the plugin remembers about watch orders, in its database.</summary>
public class WatchOrderStore
{
    private const string SettingsKey = "watch-orders";
    private const string MissingKey = "watch-orders-missing";
    private const string FollowingKind = "watch-order-following";
    private const string PlaylistKind = "watch-order-playlists";
    private readonly CompanionDb? _db;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, Following> _following;
    private readonly Dictionary<Guid, KeptOrder> _playlists;
    private Dictionary<string, int> _missing;
    private WatchOrderSettings _settings;

    /// <summary>Initializes a new instance of the <see cref="WatchOrderStore"/> class ([db] null: in memory).</summary>
    public WatchOrderStore(CompanionDb? db)
    {
        _db = db;
        _settings = Read<WatchOrderSettings>(db?.Pair("settings", SettingsKey)) ?? new WatchOrderSettings();
        _missing = Read<Dictionary<string, int>>(db?.Pair("settings", MissingKey)) ?? new();
        _following = All<Following>(FollowingKind);
        _playlists = All<KeptOrder>(PlaylistKind);
    }

    /// <summary>Gets or sets the admin's choices.</summary>
    public WatchOrderSettings Settings
    {
        get
        {
            lock (_lock)
            {
                return _settings;
            }
        }

        set
        {
            lock (_lock)
            {
                _settings = value;
                _db?.PutPair("settings", SettingsKey, JsonSerializer.Serialize(value));
            }
        }
    }

    /// <summary>Gets or sets how many of each list's titles aren't in the library, as last counted.</summary>
    public IReadOnlyDictionary<string, int> Missing
    {
        get
        {
            lock (_lock)
            {
                return _missing;
            }
        }

        set
        {
            lock (_lock)
            {
                _missing = new(value);
                _db?.PutPair("settings", MissingKey, JsonSerializer.Serialize(_missing));
            }
        }
    }

    /// <summary>What [person] follows.</summary>
    public Following Of(Guid person)
    {
        lock (_lock)
        {
            return _following.GetValueOrDefault(person) ?? new Following(Array.Empty<string>());
        }
    }

    /// <summary>Everyone who ever chose.</summary>
    public IReadOnlyDictionary<Guid, Following> Everyone()
    {
        lock (_lock)
        {
            return new Dictionary<Guid, Following>(_following);
        }
    }

    /// <summary>Changes what [person] follows.</summary>
    public Following Follow(Guid person, Func<Following, Following> change)
    {
        lock (_lock)
        {
            var now = change(_following.GetValueOrDefault(person) ?? new Following(Array.Empty<string>()));
            now = now with { Lists = now.Lists.Distinct().ToList() };
            Put(FollowingKind, _following, person, now);
            return now;
        }
    }

    /// <summary>Every playlist kept.</summary>
    public IReadOnlyDictionary<Guid, KeptOrder> Playlists()
    {
        lock (_lock)
        {
            return new Dictionary<Guid, KeptOrder>(_playlists);
        }
    }

    /// <summary>Remembers [kept] about the playlist [id].</summary>
    public void Keep(Guid id, KeptOrder kept)
    {
        lock (_lock)
        {
            Put(PlaylistKind, _playlists, id, kept);
        }
    }

    /// <summary>The playlist [id] is gone.</summary>
    public void Forget(Guid id)
    {
        lock (_lock)
        {
            if (_playlists.Remove(id))
            {
                _db?.DeletePair(PlaylistKind, id.ToString("N"));
            }
        }
    }

    private static T? Read<T>(string? json)
        where T : class
    {
        try
        {
            return json is null ? null : JsonSerializer.Deserialize<T>(json);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private Dictionary<Guid, T> All<T>(string kind)
        where T : class =>
        (_db?.Pairs(kind) ?? new()).Where(p => Guid.TryParse(p.Key, out _))
            .Select(p => (Id: Guid.Parse(p.Key), Value: Read<T>(p.Value))).Where(p => p.Value is not null).ToDictionary(p => p.Id, p => p.Value!);

    private void Put<T>(string kind, Dictionary<Guid, T> all, Guid id, T value)
    {
        var json = JsonSerializer.Serialize(value);
        if (all.TryGetValue(id, out var was) && JsonSerializer.Serialize(was) == json)
        {
            return;
        }

        all[id] = value;
        _db?.PutPair(kind, id.ToString("N"), json);
    }
}
