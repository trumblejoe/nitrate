using MediaBrowser.Model.Configuration;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>The plugin's change of name in Jellyfin (OwnName): libraries keep their choices about it.</summary>
public class OwnNameTests
{
    [Fact]
    public void ALibrarysChoicesFollowTheNewName()
    {
        var options = new LibraryOptions
        {
            DisabledMediaSegmentProviders = ["Chapter Segments", "nitrate companion"],
            MediaSegmentProviderOrder = [OwnName.First, "Chapter Segments"],
        };
        Assert.True(OwnName.Rename(options));
        Assert.Equal(["Chapter Segments", "Raven Companion"], options.DisabledMediaSegmentProviders);
        Assert.Equal(["Raven Companion", "Chapter Segments"], options.MediaSegmentProviderOrder);
        Assert.False(OwnName.Rename(options));
    }

    [Fact]
    public void ALibraryWithoutItIsLeftAlone()
    {
        Assert.False(OwnName.Rename(new LibraryOptions()));
        Assert.False(OwnName.Rename(new LibraryOptions { DisabledMediaSegmentProviders = ["Chapter Segments"] }));
    }

    [Fact]
    public void TheIdIsRenamedTooAndNeverListedTwice() =>
        Assert.Equal([OwnName.SegmentsId(OwnName.Shown), "Raven Companion"], OwnName.Renamed([OwnName.SegmentsId(OwnName.First), "Nitrate Companion", "Raven Companion"]));
}

/// <summary>What the shell gives Jellyfin's own services.</summary>
public class ShellRegistrationTests
{
    /// <summary>Jellyfin takes segment providers only from its services: without this, no app gets the intros and credits found.</summary>
    [Fact]
    public void TheSegmentProviderIsRegisteredWithTheServer()
    {
        var services = new Microsoft.Extensions.DependencyInjection.ServiceCollection();
        new ServiceRegistrator().RegisterServices(services, null!);
        Assert.Contains(services, s => s.ServiceType == typeof(MediaBrowser.Controller.MediaSegments.IMediaSegmentProvider));
    }
}
