using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;
using MediaBrowser.Common.Extensions;
using MediaBrowser.Controller;
using MediaBrowser.Controller.Library;

namespace Raven.Companion.Titles;

/// <summary>Everyone's settings as the apps keep them on the server.</summary>
public interface IAppSettings
{
    /// <summary>Everyone who can have any.</summary>
    IReadOnlyList<Guid> People();

    /// <summary>A person's, by the entries' names (values are JSON).</summary>
    Dictionary<string, string> Of(Guid person);

    /// <summary>Keeps a person's.</summary>
    void Save(Guid person, Dictionary<string, string> settings);
}

/// <summary>Where the apps' settings sync puts them: Jellyfin's display preferences (the app's <c>SettingsSync</c>).</summary>
public class JellyfinAppSettings(IUserManager users, IDisplayPreferencesManager preferences) : IAppSettings
{
    private const string Client = "raven";
    private static readonly Guid Id = "raven-display".GetMD5();

    /// <inheritdoc />
    public IReadOnlyList<Guid> People() => users.GetUsers().Select(u => u.Id).ToList();

    /// <inheritdoc />
    public Dictionary<string, string> Of(Guid person) =>
        preferences.ListCustomItemDisplayPreferences(person, Id, Client).Where(p => p.Value is not null).ToDictionary(p => p.Key, p => p.Value!);

    /// <inheritdoc />
    public void Save(Guid person, Dictionary<string, string> settings) =>
        preferences.SetCustomItemDisplayPreferences(person, Id, Client, settings.ToDictionary(p => p.Key, p => (string?)p.Value)!);
}

/// <summary>
/// Moves titles in the apps' synced settings: watchlists, a show's own languages and theme, and whatever
/// else names one. Changed on the server alone: a device takes the server's side of every entry it hasn't
/// changed itself; one that sends the old id after all is put right at the next look.
/// </summary>
public class TitleSettings(IAppSettings settings) : IFollowsTitles
{
    /// <summary>Every id in anyone's settings.</summary>
    public IReadOnlyCollection<Guid> Titles() =>
        settings.People().SelectMany(p => settings.Of(p)).SelectMany(e => TitleFollower.Ids(e.Key + " " + e.Value)).ToHashSet();

    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        foreach (var person in settings.People())
        {
            if (Move(settings.Of(person), from.ToString("D"), to.ToString("D")) is { } moved)
            {
                settings.Save(person, moved);
            }
        }
    }

    /// <summary>The settings with [to] wherever [from] was, or null when it's nowhere in them. Where both are, [to]'s own stays.</summary>
    public static Dictionary<string, string>? Move(IReadOnlyDictionary<string, string> entries, string from, string to)
    {
        bool Named(string s) => s.Contains(from, StringComparison.Ordinal);
        if (!entries.Any(e => Named(e.Key) || Named(e.Value)))
        {
            return null;
        }

        var moved = entries.Where(e => !Named(e.Key)).ToDictionary(e => e.Key, e => Named(e.Value) ? Value(e.Value, from, to) : e.Value);
        foreach (var (key, value) in entries.Where(e => Named(e.Key)))
        {
            moved.TryAdd(key.Replace(from, to, StringComparison.Ordinal), Named(value) ? Value(value, from, to) : value);
        }

        return moved;
    }

    private static string Value(string json, string from, string to)
    {
        try
        {
            return Node(JsonNode.Parse(json), from, to)?.ToJsonString(new JsonSerializerOptions { Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping }) ?? json;
        }
        catch (JsonException)
        {
            return json.Replace(from, to, StringComparison.Ordinal);
        }
    }

    private static JsonNode? Node(JsonNode? node, string from, string to)
    {
        string Said(string s) => s.Replace(from, to, StringComparison.Ordinal);
        switch (node)
        {
            case JsonObject o:
                var made = new JsonObject();
                foreach (var (key, value) in o)
                {
                    if (Said(key) is var name && (name == key || !o.ContainsKey(name)))
                    {
                        made[name] = Node(value, from, to);
                    }
                }

                return made;
            case JsonArray a:
                var list = new JsonArray();
                foreach (var item in a)
                {
                    // On a watchlist (or in a set) under both ids: once.
                    if (Name(item) is not { } id || id != from || !a.Any(other => Name(other) == to))
                    {
                        list.Add(Node(item, from, to));
                    }
                }

                return list;
            case JsonValue v when v.TryGetValue<string>(out var s):
                return JsonValue.Create(Said(s));
            default:
                return node?.DeepClone();
        }
    }

    private static string? Name(JsonNode? item) => (item is JsonObject o ? o["id"] : item) is JsonValue v && v.TryGetValue<string>(out var s) ? s : null;
}
