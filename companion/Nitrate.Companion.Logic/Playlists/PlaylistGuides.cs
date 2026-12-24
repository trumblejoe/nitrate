using System.Text.Json;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Playlists;

/// <summary>A break in a playlist (core <c>PlaylistBreak</c>).</summary>
/// <param name="Id">Its own id: in a person's record's Watched once they passed it.</param>
/// <param name="AfterId">The entry it comes after.</param>
/// <param name="Amount">How many of <paramref name="Unit"/> to wait; 0: a place to stop, no countdown.</param>
/// <param name="Unit">DAY, WEEK or MONTH.</param>
public record PlaylistBreak(Guid Id, Guid AfterId, int Amount, string Unit);

/// <summary>What an admin said about a playlist, for everyone who can see it.</summary>
/// <param name="PlaylistId">The playlist.</param>
/// <param name="Recommended">Whether it's marked as the one to watch.</param>
/// <param name="Breaks">Its breaks.</param>
public record PlaylistGuide(Guid PlaylistId, bool Recommended, IReadOnlyList<PlaylistBreak> Breaks);

/// <summary>The playlists' guides, one row each in the plugin's database.</summary>
public class PlaylistGuideBook
{
    /// <summary>The most breaks one playlist keeps.</summary>
    public const int MaxBreaks = 1_000;

    /// <summary>The longest wait, in any unit.</summary>
    public const int MaxAmount = 30;

    private const string Kind = "plguide";
    private const string Everyone = "all";
    private static readonly string[] Units = ["DAY", "WEEK", "MONTH"];
    private readonly CompanionDb _db;

    /// <summary>Initializes a new instance of the <see cref="PlaylistGuideBook"/> class.</summary>
    public PlaylistGuideBook(CompanionDb db) => _db = db;

    /// <summary>Every guide kept.</summary>
    public IReadOnlyList<PlaylistGuide> All() => _db.Records(Kind, Everyone).Select(r => Read(r.Value)).OfType<PlaylistGuide>().ToList();

    /// <summary>Keeps [guide] (one saying nothing is dropped).</summary>
    public void Put(PlaylistGuide guide, long atMs)
    {
        if (guide.Breaks.Count > MaxBreaks || guide.Breaks.Any(b => b.Id == Guid.Empty || b.AfterId == Guid.Empty || b.Amount < 0 || b.Amount > MaxAmount || !Units.Contains(b.Unit)))
        {
            throw new ArgumentException("A break is not valid");
        }

        var key = guide.PlaylistId.ToString("N");
        if (!guide.Recommended && guide.Breaks.Count == 0)
        {
            _db.DeleteRecord(Kind, Everyone, key);
            return;
        }

        _db.PutRecord(Kind, Everyone, key, JsonSerializer.Serialize(guide), atMs);
    }

    private static PlaylistGuide? Read(string json)
    {
        try
        {
            return JsonSerializer.Deserialize<PlaylistGuide>(json);
        }
        catch (JsonException)
        {
            return null;
        }
    }
}
