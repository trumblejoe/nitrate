namespace Raven.Companion.Channels;

/// <summary>An order a title is watched in: a show's episodes, a franchise's films, or a list's entries.</summary>
/// <param name="Id">The show, franchise or list.</param>
/// <param name="Order">Its titles, first to last.</param>
/// <param name="Reached">What the list's owner has watched in it away from channels (null: only what's watched on the channel counts).</param>
/// <param name="OnlyHere">Its earlier entries are played only when the channel has them; with one it hasn't still to come, the title waits.</param>
public record ChannelOrder(Guid Id, IReadOnlyList<Guid> Order, IReadOnlySet<Guid>? Reached = null, bool OnlyHere = false);

/// <summary>Someone tuned in, as picking reads them.</summary>
/// <param name="Watched">Whether they've watched a title in this use of the channel.</param>
/// <param name="CanSee">Whether they may watch it.</param>
/// <param name="Lists">The orders that are theirs alone: their playlists and the watch orders open to them that hold a title.</param>
public record ChannelViewer(Func<Guid, bool> Watched, Func<Guid, bool> CanSee, Func<Guid, IReadOnlyList<ChannelOrder>> Lists);

/// <summary>
/// Chooses what a program plays for whoever is tuned in. The rule everything else on channels rests on:
/// nobody is given a title of a show, a film series or a playlist while an earlier one of it is still
/// unwatched by them in this use of the channel.
/// </summary>
public static class ChannelPicks
{
    /// <summary>
    /// What <paramref name="scheduled"/> plays for <paramref name="people"/> together: itself when they've all
    /// watched it here (a repeat) or nothing it belongs to has an earlier title to come; else the earliest one
    /// to come, itself held to the same rule. Null when there's nothing that's safe for all of them: the program is passed over.
    /// </summary>
    /// <param name="scheduled">What the schedule has.</param>
    /// <param name="people">Who's tuned in.</param>
    /// <param name="shared">The orders a title has for everyone, the most binding first: the playlist the channel plays it from, or its show or franchise.</param>
    /// <param name="here">Whether the channel's own lineup has a title.</param>
    public static Guid? For(Guid scheduled, IReadOnlyList<ChannelViewer> people, Func<Guid, IReadOnlyList<ChannelOrder>> shared, Func<Guid, bool> here)
    {
        if (people.All(p => p.CanSee(scheduled) && p.Watched(scheduled)))
        {
            return scheduled;
        }

        // Two orders can contradict each other (a playlist with the second film first): the least binding gives way.
        for (var binding = int.MaxValue; binding > 0;)
        {
            var most = 0;
            var been = new HashSet<Guid> { scheduled };
            var at = scheduled;
            while (true)
            {
                var all = people;
                var orders = shared(at).Select(o => (Order: o, Of: all)).Concat(people.SelectMany(p => p.Lists(at).Select(o => (Order: o, Of: (IReadOnlyList<ChannelViewer>)new[] { p })))).ToList();
                most = Math.Max(most, orders.Count);
                var before = orders.Take(binding).Select(o => Before(at, o.Order, o.Of, here)).FirstOrDefault(b => b is not null);
                if (before is null)
                {
                    // Nothing earlier to come; hidden from one of them, it can't be played to them all.
                    return people.All(p => p.CanSee(at)) ? at : null;
                }

                if (before is not { Play: { } earlier })
                {
                    return null;
                }

                if (!been.Add(earlier))
                {
                    break;
                }

                at = earlier;
            }

            binding = Math.Min(binding, most) - 1;
        }

        return null;
    }

    /// <summary>What is to be watched before <paramref name="item"/> in <paramref name="order"/>: null for nothing, with no title when it's not one the channel plays.</summary>
    private static Earlier? Before(Guid item, ChannelOrder order, IReadOnlyList<ChannelViewer> people, Func<Guid, bool> here)
    {
        // Not to be watched by any of them (gone from the order, or hidden from them all): the order from its start.
        var hidden = !people.Any(p => p.CanSee(item));
        foreach (var part in order.Order)
        {
            if (part == item && !hidden)
            {
                return null;
            }

            // Hidden from someone, it's never to come for them.
            if (part == item || !people.Any(p => p.CanSee(part) && !p.Watched(part)))
            {
                continue;
            }

            if (!order.OnlyHere || here(part))
            {
                return new Earlier(part);
            }

            if (order.Reached?.Contains(part) != true)
            {
                return new Earlier(null);
            }
        }

        return null;
    }

    private sealed record Earlier(Guid? Play);
}
