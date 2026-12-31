using Raven.Companion.Changes;
using Raven.Companion.Partners;
using Xunit;

namespace Raven.Companion.Tests;

public class KeptOrdersTests
{
    [Fact]
    public void AnOrderIsReadAgainOnlyOnceTheLibraryOrAPlaylistChanges()
    {
        var counters = new ChangeCounters();
        var kept = new KeptOrders();
        var (title, joe, sam) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
        var reads = 0;
        IReadOnlyList<Guid> Read(Guid user) => kept.Get(title, user, counters.Held, () => { reads++; return new[] { Guid.NewGuid() }; });

        var first = Read(joe);
        Assert.Equal(first, Read(joe));
        // Watching something changes no order.
        counters.WatchChanged(joe);
        Assert.Equal(first, kept.Find(title, joe, counters.Held));
        Assert.Equal(1, reads);
        // Each person sees their own.
        Assert.Null(kept.Find(title, sam, counters.Held));
        foreach (var kind in new[] { ChangeCounters.Kind.Title, ChangeCounters.Kind.Playlist, ChangeCounters.Kind.Library })
        {
            counters.ItemChanged(kind);
            Assert.Null(kept.Find(title, joe, counters.Held));
            Read(joe);
        }

        Assert.Equal(4, reads);
    }

    [Fact]
    public void AChangeWhileReadingHasItReadAgain()
    {
        var counters = new ChangeCounters();
        var kept = new KeptOrders();
        var (title, joe) = (Guid.NewGuid(), Guid.NewGuid());
        kept.Get(title, joe, counters.Held, () => { counters.ItemChanged(ChangeCounters.Kind.Playlist); return Array.Empty<Guid>(); });
        Assert.Null(kept.Find(title, joe, counters.Held));
    }
}
