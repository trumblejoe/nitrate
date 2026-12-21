using Nitrate.Companion.Partners;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>A watch group's own numbers: counted from its record, for its members, and never when others met without the caller.</summary>
public class GroupStatsTests
{
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Sam = Guid.NewGuid();
    private static readonly Guid Kim = Guid.NewGuid();
    private static readonly Guid Show = Guid.NewGuid();
    private static readonly Guid Film = Guid.NewGuid();
    private static readonly Guid[] Eps = Enumerable.Range(0, 5).Select(_ => Guid.NewGuid()).ToArray();

    private readonly Guid _group = Guid.NewGuid();
    private readonly Storage _storage = new();

    private sealed class Storage : IPartnerStorage
    {
        public PartnerState State { get; set; } = new();

        public PartnerState Load() => State;

        public void Save(PartnerState state) => State = state;
    }

    private sealed class People : IPartnerDirectory
    {
        public Dictionary<Guid, string> Names { get; } = new() { [Joe] = "Joe", [Sam] = "Sam", [Kim] = "Kim" };

        public IReadOnlyList<(Guid Id, string Name)> Users() => Names.Select(n => (n.Key, n.Value)).ToList();

        public (Guid Id, string Name)? Find(string name) => null;

        public string? NameOf(Guid id) => Names.GetValueOrDefault(id);

        public bool AdminPrivate(Guid id) => false;
    }

    private sealed class Watch : IWatchState
    {
        public ShowProgress Progress(Guid userId, Guid titleId) => new(new List<Guid>(), null, null, titleId == Show ? Eps : new[] { Film }, null);

        public bool Belongs(Guid titleId, Guid itemId, Guid userId) => true;

        public long RuntimeMs(Guid itemId) => itemId == Film ? 120 * 60_000 : 30 * 60_000;
    }

    private readonly People _people = new();

    private PartnerHub Hub(params GroupWatch[] watched)
    {
        _storage.State.Groups.Add(new WatchGroup
        {
            Id = _group, Members = new List<Guid> { Joe, Sam, Kim }, RecordKept = true, Since = At(1, 0),
            SeriesId = Show, SeriesName = "Show", Watched = watched.ToList(),
            Titles = new List<GroupTitle> { new() { Id = Show, Name = "Show" }, new() { Id = Film, Name = "Film" } },
        });
        return new PartnerHub(_storage, _people, new Watch(), TimeProvider.System);
    }

    // 2 January 2026 was a Friday.
    private static DateTimeOffset At(int day, int hour, int minute = 0) => new(2026, 1, day, hour, minute, 0, TimeSpan.Zero);

    private static GroupWatch W(Guid who, Guid item, DateTimeOffset? at) => new() { Member = who, ItemId = item, At = at };

    [Fact]
    public void PartsCountOnceAndTitlesByWhoHasWatchedThem()
    {
        var hub = Hub(
            W(Joe, Eps[0], At(2, 20)), W(Sam, Eps[0], At(2, 20)), W(Kim, Eps[0], At(5, 20)),
            W(Joe, Eps[1], At(9, 20)), W(Joe, Film, At(10, 20)), W(Sam, Film, At(12, 20)), W(Kim, Film, null));
        var s = hub.Stats(Joe, _group, TimeSpan.Zero);
        Assert.Equal((3, 180 * 60_000L), (s.Parts, s.WatchedMs));
        Assert.Equal(new[] { new GroupTitleStats(Show, "Show", 5, 1, 1), new GroupTitleStats(Film, "Film", 1, 1, 0) }, s.Titles);
        Assert.Equal(new[] { ("Joe", 3), ("Kim", 2), ("Sam", 2) }, s.Members.Select(m => (m.Name, m.Parts)));
    }

    [Fact]
    public void TogetherIsOnlyWhatTheCallerWasThereFor()
    {
        var hub = Hub(
            W(Joe, Eps[0], At(2, 20)), W(Sam, Eps[0], At(2, 20, 20)),
            W(Joe, Eps[1], At(2, 21)), W(Sam, Eps[1], At(2, 21)),
            W(Joe, Eps[2], At(9, 20)), W(Sam, Eps[2], At(9, 20)),
            W(Joe, Eps[3], At(10, 20)), W(Sam, Eps[3], At(10, 20)),
            W(Joe, Eps[4], At(11, 20)), W(Sam, Eps[4], At(11, 21)), W(Kim, Eps[4], null));
        var s = hub.Stats(Joe, _group, TimeSpan.Zero);
        Assert.Equal((4, 120 * 60_000L, 3, (int?)5), (s.Together, s.TogetherMs, s.TogetherDays, s.Weekday));

        // Kim wasn't there: she isn't told the others met, or when.
        var kims = hub.Stats(Kim, _group, TimeSpan.Zero);
        Assert.Equal((0, 0L, 0, (int?)null), (kims.Together, kims.TogetherMs, kims.TogetherDays, kims.Weekday));
    }

    [Fact]
    public void ADayIsNamedOnlyWhenOneIsAhead()
    {
        var hub = Hub(
            W(Joe, Eps[0], At(2, 20)), W(Sam, Eps[0], At(2, 20)), W(Joe, Eps[1], At(3, 2)), W(Sam, Eps[1], At(3, 2)),
            W(Joe, Eps[2], At(4, 20)), W(Sam, Eps[2], At(4, 20)), W(Joe, Eps[3], At(9, 23)), W(Sam, Eps[3], At(9, 23)));
        Assert.Equal((4, (int?)5), (hub.Stats(Joe, _group, TimeSpan.Zero).TogetherDays, hub.Stats(Joe, _group, TimeSpan.Zero).Weekday));

        // By the device's own days: 02:00 on Saturday is still Friday evening five hours west.
        Assert.Equal(3, hub.Stats(Joe, _group, TimeSpan.FromHours(-5)).TogetherDays);
        _storage.State.Groups.Single().Watched.RemoveAll(w => w.ItemId == Eps[3]);
        Assert.Null(new PartnerHub(_storage, _people, new Watch(), TimeProvider.System).Stats(Joe, _group, TimeSpan.Zero).Weekday);
    }

    [Fact]
    public void OnlyItsMembersAreToldAndAnAccountThatIsGoneHoldsNobodyBack()
    {
        var hub = Hub(W(Joe, Film, At(2, 20)), W(Sam, Film, At(2, 20)));
        Assert.Equal(PartnerError.NotFound, Assert.Throws<PartnerException>(() => hub.Stats(Guid.NewGuid(), _group, TimeSpan.Zero)).Error);
        _people.Names.Remove(Kim);
        var s = hub.Stats(Joe, _group, TimeSpan.Zero);
        Assert.Equal(1, s.Titles.Single(t => t.Id == Film).Everyone);
        Assert.Equal(2, s.Members.Count);
    }
}
