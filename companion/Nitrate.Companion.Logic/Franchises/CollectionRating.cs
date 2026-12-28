namespace Nitrate.Companion.Franchises;

/// <summary>A title's parental rating, on Jellyfin's scale (a score is the age a rating is for; null: one Jellyfin doesn't know).</summary>
public sealed record TitleRating(string Rating, int? Score, int? SubScore = null);

/// <summary>
/// The parental rating of the collections the Companion keeps (franchises and smart rules), as the owner
/// set it: PG-13, unless everything in one is below PG-13, or everything is R or above; then the highest
/// in it. Jellyfin's own is the lowest (12.4, <c>BaseItem.UpdateRatingToItems</c>), so one children's
/// show makes the whole Marvel Cinematic Universe TV-Y7.
/// </summary>
public static class CollectionRating
{
    private const string Between = "PG-13";

    /// <summary>PG-13's place on Jellyfin's scale: the age it's for.</summary>
    private const int Teen = 13;

    /// <summary>R's (and TV-MA's).</summary>
    private const int Restricted = 17;

    /// <summary>The rating for a collection of [titles]; null when none has one Jellyfin knows (those that haven't don't count).</summary>
    public static string? Of(IEnumerable<TitleRating> titles)
    {
        var known = titles.Where(t => t.Score is not null).OrderByDescending(t => t.Score).ThenByDescending(t => t.SubScore ?? 0).ThenBy(t => t.Rating, StringComparer.Ordinal).ToList();
        return known.Count == 0 ? null
            : known[0].Score < Teen || known[^1].Score >= Restricted ? known[0].Rating
            : Between;
    }

    /// <summary>
    /// Gives [collection] the rating for the titles it has [after] a change (or the same ones as [before]),
    /// unless a person chose the [rating] it had; theirs is put back when the change had Jellyfin work it
    /// out again. Once ours is locked, Jellyfin only does that when somebody adds a title itself ([addedTo]), so
    /// any other rating is a person's. Returns the rating last written by us ([was] before; null: never).
    /// </summary>
    public static async Task<string?> KeepAsync(ICollectionShelf shelf, Guid collection, string? rating, bool locked, string? was, IReadOnlyCollection<Guid> before, IReadOnlyCollection<Guid> after, bool addedTo = false)
    {
        var changed = !before.ToHashSet().SetEquals(after);
        var ours = was is not null && Same(rating, was);
        if (!ours && ((locked && !addedTo) || !IsJellyfins(rating, shelf.Ratings(before))))
        {
            if (changed && rating is not null)
            {
                await shelf.RateAsync(collection, rating).ConfigureAwait(false);
            }

            return was;
        }

        if (Of(shelf.Ratings(after)) is not { } wanted)
        {
            return was;
        }

        if (changed || !locked || !Same(rating, wanted))
        {
            await shelf.RateAsync(collection, wanted).ConfigureAwait(false);
        }

        return wanted;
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
