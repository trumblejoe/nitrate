namespace Nitrate.Companion.WatchOrders;

/// <summary>A break in one playlist.</summary>
/// <param name="AfterId">The library item it comes after.</param>
/// <param name="Amount">How many <paramref name="Unit"/>s; 0: no countdown.</param>
/// <param name="Unit">"Day", "Week" or "Month".</param>
public sealed record PlacedBreak(Guid AfterId, int Amount, string Unit)
{
    /// <summary>
    /// The library items of a list in order, and its breaks. A break whose entry isn't in the library
    /// moves to the last item before it (the longer of two that meet); one with nothing before or
    /// after it is left out.
    /// </summary>
    public static (List<Guid> Items, List<PlacedBreak> Breaks) Place(IEnumerable<WatchOrderEntry> entries, Func<WatchOrderEntry, Guid?> match)
    {
        var items = new List<Guid>();
        var seen = new HashSet<Guid>();
        var breaks = new List<PlacedBreak>();
        ListBreak? pending = null;
        foreach (var entry in entries)
        {
            if (match(entry) is { } id && seen.Add(id))
            {
                if (pending is not null && items.Count > 0)
                {
                    breaks.Add(new PlacedBreak(items[^1], pending.Amount, pending.Unit.ToString()));
                }

                pending = null;
                items.Add(id);
            }

            if (entry.BreakAfter is { } pause)
            {
                pending = ListBreak.Longer(pending, pause);
            }
        }

        return (items, breaks);
    }
}
