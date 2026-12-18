using Nitrate.Companion.Clips;
using Nitrate.Companion.Openings;
using Xunit;

namespace Nitrate.Companion.Tests;

public class TitleRankingTests
{
    private static readonly DateTimeOffset Now = new(2026, 12, 1, 0, 0, 0, TimeSpan.Zero);

    private static TitleFacts Title(Guid id, float? community = null, float? critic = null, bool going = false, bool favourite = false, bool finished = false, int daysAgo = 400) =>
        new(id, going, favourite, community, critic, Now.AddDays(-daysAgo), finished);

    [Fact]
    public void WatchingAndAcclaimComeFirstAndWhatEveryoneFinishedLast()
    {
        var (going, loved, great, critics, fresh, plain, done, doneGreat) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
        var ranks = TitleRankRules.Rank(
            new[]
            {
                Title(going, 5, going: true), Title(loved, favourite: true), Title(great, 7.5f), Title(critics, 6, 85),
                Title(fresh, 6, daysAgo: 10), Title(plain, 6.4f), Title(done, 6, finished: true), Title(doneGreat, 9, finished: true),
            },
            Array.Empty<CollectionFacts>(),
            Now);
        Assert.Equal(TitleTiers.Watching, ranks[going].Tier);
        Assert.Equal(TitleTiers.Watching, ranks[loved].Tier);
        Assert.Equal(TitleTiers.Acclaimed, ranks[great].Tier);
        Assert.Equal(TitleTiers.Acclaimed, ranks[critics].Tier);
        Assert.Equal(8.5, ranks[critics].Score, 3);
        Assert.Equal(TitleTiers.Recent, ranks[fresh].Tier);
        Assert.Equal(TitleTiers.Rest, ranks[plain].Tier);
        Assert.Equal(TitleTiers.Finished, ranks[done].Tier);
        Assert.Equal(TitleTiers.Finished, ranks[doneGreat].Tier);
        Assert.True(TitleRankRules.Full(ranks[great].Tier));
        Assert.False(TitleRankRules.Full(ranks[fresh].Tier));
    }

    [Fact]
    public void ACollectionWhoseBestIsAcclaimedLiftsTheRestUnlessRatedPoorly()
    {
        var (best, sequel, unrated, poor, outside) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
        var (fav1, fav2) = (Guid.NewGuid(), Guid.NewGuid());
        var ranks = TitleRankRules.Rank(
            new[] { Title(best, 7.9f), Title(sequel, 6.6f), Title(unrated), Title(poor, 4.2f), Title(outside, 6.6f), Title(fav1, 5), Title(fav2, 3) },
            new[] { new CollectionFacts(false, new[] { best, sequel, unrated, poor }), new CollectionFacts(true, new[] { fav1, fav2 }) },
            Now);
        Assert.Equal(TitleTiers.Acclaimed, ranks[sequel].Tier);
        Assert.Equal(TitleTiers.Acclaimed, ranks[unrated].Tier);
        Assert.Equal(TitleTiers.Rest, ranks[poor].Tier);
        Assert.Equal(TitleTiers.Rest, ranks[outside].Tier);
        Assert.Equal(TitleTiers.Watching, ranks[fav1].Tier);
        Assert.Equal(TitleTiers.Watching, ranks[fav2].Tier);
    }

    [Fact]
    public void ATitleTakesAnothersRoomOnlyWhenRankedClearlyAbove()
    {
        var a = new TitleRank(TitleTiers.Rest, 7.0, Now);
        Assert.True(TitleRankRules.ClearlyAbove(a, new TitleRank(TitleTiers.Rest, 6.5, Now)));
        Assert.False(TitleRankRules.ClearlyAbove(a, new TitleRank(TitleTiers.Rest, 6.6, Now)));
        Assert.False(TitleRankRules.ClearlyAbove(a, a));
        Assert.True(TitleRankRules.ClearlyAbove(new TitleRank(TitleTiers.Acclaimed, 0, Now), new TitleRank(TitleTiers.Recent, 9, Now)));

        Assert.True(TitleRankRules.StillDropped(Now.AddDays(-3), TitleTiers.Rest, TitleTiers.Rest, Now));
        Assert.True(TitleRankRules.StillDropped(Now.AddDays(-3), TitleTiers.Rest, TitleTiers.Finished, Now));
        Assert.False(TitleRankRules.StillDropped(Now.AddDays(-3), TitleTiers.Rest, TitleTiers.Recent, Now));
        Assert.False(TitleRankRules.StillDropped(Now.AddDays(-31), TitleTiers.Rest, TitleTiers.Rest, Now));
        Assert.False(TitleRankRules.StillDropped(null, null, TitleTiers.Rest, Now));
    }

    [Fact]
    public void PastTheCapTheLowestRankedGiveWayAndNothingChurnsAmongEquals()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-ranking-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            var store = new OpeningStore(null, folder);
            var (low, mid, other) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
            var ranks = new Dictionary<Guid, TitleRank>
            {
                [low] = new(TitleTiers.Rest, 5.9, Now),
                [mid] = new(TitleTiers.Rest, 6, Now),
                [other] = new(TitleTiers.Rest, 6.2, Now),
            };
            foreach (var t in new[] { low, mid })
            {
                var id = Guid.NewGuid().ToString("N");
                File.WriteAllText(store.PathOf(id), "clip");
                store.Put(t, new OpeningClip(OpeningStatus.Ready, id, 10, null, "v", Now));
            }

            TitleRank Of(Guid k) => ranks.GetValueOrDefault(k) ?? TitleRankRules.Unknown;

            // A title rated about the same as the ones holding room takes none of it: no churn.
            Assert.False(store.MakeRoom(other, 15, Of(other), (k, _) => Of(k)));
            Assert.Equal(OpeningStatus.Ready, store.Get(low)!.Status);

            // An acclaimed one takes the lowest-ranked's room, which then waits its turn.
            var acclaimed = new TitleRank(TitleTiers.Acclaimed, 8, Now);
            Assert.True(store.MakeRoom(Guid.NewGuid(), 15, acclaimed, (k, _) => Of(k)));
            var dropped = store.Get(low)!;
            Assert.Equal(OpeningStatus.Waiting, dropped.Status);
            Assert.NotNull(dropped.Dropped);
            Assert.Equal(TitleTiers.Rest, dropped.DroppedTier);
            Assert.Equal(OpeningStatus.Ready, store.Get(mid)!.Status);
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }
}
