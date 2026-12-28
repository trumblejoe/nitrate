using Nitrate.Companion.WatchOrders;
using Xunit;

namespace Nitrate.Companion.Tests.WatchOrders;

public class WatchProgressTests
{
    private static readonly Guid[] Items = Enumerable.Range(1, 6).Select(_ => Guid.NewGuid()).ToArray();

    private static Func<Guid, bool> Watched(params int[] positions) =>
        id => positions.Contains(Array.IndexOf(Items, id) + 1);

    [Fact]
    public void Starts_at_the_first_unwatched_item()
    {
        Assert.Equal(Items[2..], WatchProgress.FromNextUnwatched(Items, Watched(1, 2)));
    }

    [Fact]
    public void Something_watched_out_of_order_stays_in_its_place()
    {
        // Watched 1-2 in order, and 5 on its own: the playlist starts at 3 and still has 5.
        var result = WatchProgress.FromNextUnwatched(Items, Watched(1, 2, 5));

        Assert.Equal(Items[2..], result);
        Assert.Contains(Items[4], result);
    }

    [Fact]
    public void Nothing_watched_keeps_everything_and_all_watched_empties_the_list()
    {
        Assert.Equal(Items, WatchProgress.FromNextUnwatched(Items, Watched()));
        Assert.Empty(WatchProgress.FromNextUnwatched(Items, Watched(1, 2, 3, 4, 5, 6)));
    }
}
