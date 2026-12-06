using Nitrate.Companion.Tracks;
using Xunit;

namespace Nitrate.Companion.Tests;

public class HouseholdLooksTests
{
    private static readonly Guid Show = Guid.Parse("11111111-2222-3333-4444-555555555555");

    [Fact]
    public void TheMostChosenLookAndColourAreTheHouseholds()
    {
        var looks = new HouseholdLooks(new Nitrate.Companion.Storage.CompanionDb(":memory:"), TimeProvider.System);
        var (a, b, c) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
        looks.SetMine(a, new Dictionary<string, MyLookIn> { [Show.ToString()] = new("SMART_MINE", "#ffc94a") });
        looks.SetMine(b, new Dictionary<string, MyLookIn> { [Show.ToString("N")] = new("SMART_MINE", null) });
        looks.SetMine(c, new Dictionary<string, MyLookIn> { [Show.ToString()] = new("FILE", "#FFC94A"), ["not an id"] = new("SMART", null) });

        var household = looks.For(Show);
        Assert.Equal("SMART_MINE", household.Look);
        Assert.Equal("#FFC94A", household.Accent);
        Assert.Equal(3, household.People);

        // Removed accounts no longer count.
        Assert.Equal(1, looks.For(Show, id => id == c).People);
        Assert.Equal("FILE", looks.For(Show, id => id == c).Look);
    }

    [Fact]
    public void UnknownLooksAndColoursAreLeftOut()
    {
        var looks = new HouseholdLooks(new Nitrate.Companion.Storage.CompanionDb(":memory:"), TimeProvider.System);
        looks.SetMine(Guid.NewGuid(), new Dictionary<string, MyLookIn> { [Show.ToString()] = new("SPARKLY", "red") });
        Assert.Equal(new HouseholdLookOut(null, null, 0), looks.For(Show));
        Assert.Null(HouseholdLooks.Colour("#12345"));
        Assert.Equal("#ABCDEF", HouseholdLooks.Colour("abcdef"));
    }
}
