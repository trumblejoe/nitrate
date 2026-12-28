using System.Reflection;
using System.Text.Json;
using MediaBrowser.Common.Plugins;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Franchises;

/// <summary>
/// The collections of the Nitrate Metadata DB, as its plugin hands them over (its
/// <c>Api/CollectionFeed</c>): JSON, since two plugins share no types.
/// </summary>
public sealed record FranchiseFeed(int Contract, IReadOnlyList<FeedCollection> Collections)
{
    /// <summary>The newest shape read here.</summary>
    public const int KnownContract = 1;

    /// <summary>The feed in [json], or null when it isn't one this Companion can read.</summary>
    public static FranchiseFeed? Read(string? json)
    {
        if (json is null)
        {
            return null;
        }

        try
        {
            return JsonSerializer.Deserialize<FranchiseFeed>(json) is { Contract: KnownContract, Collections.Count: > 0 } feed ? feed : null;
        }
        catch (JsonException)
        {
            return null;
        }
    }
}

/// <summary>A collection: [Kind] is <c>franchise</c>, <c>series</c> or <c>list</c>; its items are in release order.</summary>
public sealed record FeedCollection(
    string Id,
    string Kind,
    string Name,
    string? Overview,
    IReadOnlyDictionary<string, string> ExternalIds,
    IReadOnlyList<FeedItem> Items,
    IReadOnlyDictionary<string, FeedOrder> Orders)
{
    /// <summary>Whether it only lists titles (a studio's films, a poll) rather than being a story's own.</summary>
    public bool IsList => Kind == "list";
}

/// <summary>A <c>movie</c>, <c>series</c> or <c>collection</c> in one: with no id, a title the database doesn't have.</summary>
public sealed record FeedItem(string? Id, string Type, string? Title, string? Released, IReadOnlyDictionary<string, string> ExternalIds)
{
    /// <summary>What orders name it by: its id, or the Wikidata item (else TMDB number) of a title the database doesn't have.</summary>
    public string Key => Id ?? ExternalIds.GetValueOrDefault("wikidata") ?? "tmdb-" + ExternalIds.GetValueOrDefault("tmdb");
}

/// <summary>An order other than release.</summary>
public sealed record FeedOrder(string? Name, IReadOnlyList<string> Items);

/// <summary>Where the collections come from.</summary>
public interface IFranchiseSource
{
    /// <summary>The collections, named in [language]; null when the Nitrate Metadata DB isn't there (or not downloaded yet).</summary>
    FranchiseFeed? Read(string? language);
}

/// <summary>
/// The Nitrate Metadata DB plugin in this server, asked through its plugin object by the method's
/// name (<c>CollectionsJson(string)</c>): each plugin's code is loaded apart, so there's no type to call.
/// </summary>
public class PluginFranchiseSource : IFranchiseSource
{
    private static readonly Guid MetadataDb = Guid.Parse("86cf5789-82f2-482f-b482-5a017e2e420b");
    private readonly IPluginManager _plugins;
    private readonly ILogger<PluginFranchiseSource> _log;

    /// <summary>Initializes a new instance of the <see cref="PluginFranchiseSource"/> class.</summary>
    public PluginFranchiseSource(IPluginManager plugins, ILogger<PluginFranchiseSource> log)
    {
        _plugins = plugins;
        _log = log;
    }

    /// <inheritdoc />
    public FranchiseFeed? Read(string? language)
    {
        try
        {
            var plugin = _plugins.GetPlugin(MetadataDb)?.Instance;
            return FranchiseFeed.Read(plugin?.GetType().GetMethod("CollectionsJson", new[] { typeof(string) })?.Invoke(plugin, new object?[] { language }) as string);
        }
        catch (Exception e) when (e is TargetInvocationException or InvalidOperationException)
        {
            _log.LogWarning("The Nitrate Metadata DB's collections couldn't be read: {Message}", (e.InnerException ?? e).Message);
            return null;
        }
    }
}
