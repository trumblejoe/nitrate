namespace Nitrate.Companion.Franchises;

/// <summary>A title's parental rating, on Jellyfin's scale (a score is the age a rating is for; null: one Jellyfin doesn't know).</summary>
public sealed record TitleRating(string Rating, int? Score, int? SubScore = null);

/// <summary>
/// The parental rating of a collection. Jellyfin gives one the lowest of its titles' (12.4,
/// <c>BaseItem.UpdateRatingToItems</c>), so one children's show makes the whole Marvel Cinematic
/// Universe TV-Y7; ours has the middle one, the higher of two.
/// </summary>
public static class CollectionRating
{
    /// <summary>The middle of [titles]' ratings; null when none has one Jellyfin knows.</summary>
    public static string? Middle(IEnumerable<TitleRating> titles)
    {
        var known = titles.Where(t => t.Score is not null).OrderBy(t => t.Score).ThenBy(t => t.SubScore ?? 0).ThenBy(t => t.Rating, StringComparer.Ordinal).ToList();
        return known.Count == 0 ? null : known[known.Count / 2].Rating;
    }

    /// <summary>Whether [rating] is what Jellyfin itself gives a collection of [titles]: none, or one of their lowest.</summary>
    public static bool IsJellyfins(string? rating, IReadOnlyCollection<TitleRating> titles)
    {
        if (string.IsNullOrEmpty(rating))
        {
            return true;
        }

        static (int Score, int Sub) Place(TitleRating t) => t.Score is { } s ? (s, t.SubScore ?? 1001) : (1001, 1001);
        return titles.Count > 0 && titles.Where(t => Same(t.Rating, rating)).Any(t => Place(t).CompareTo(titles.Min(Place)) == 0);
    }

    /// <summary>Whether two ratings are the same one.</summary>
    public static bool Same(string? a, string? b) => string.Equals(a ?? string.Empty, b ?? string.Empty, StringComparison.OrdinalIgnoreCase);
}
