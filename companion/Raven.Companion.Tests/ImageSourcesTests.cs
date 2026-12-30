using MediaBrowser.Model.Entities;
using MediaBrowser.Model.Providers;
using Raven.Companion.Images;
using Xunit;

namespace Raven.Companion.Tests;

public class ImageSourcesTests
{
    /// <summary>TMDb's plugin's settings, by the names it has them under.</summary>
    private sealed class Settings
    {
        public string? PosterSize { get; set; }

        public string? BackdropSize { get; set; } = "original";

        public string? LogoSize { get; set; } = "w45";

        public string? StillSize { get; set; } = string.Empty;

        public string? ProfileSize { get; set; } = "h632";
    }

    private static RemoteImageInfo Logo(string url, int? width, int? height) => new() { Type = ImageType.Logo, Url = url, Width = width, Height = height };

    [Fact]
    public void OnlySizesSetToLessThanTheOriginalShrink()
    {
        var settings = new Settings();
        Assert.Equal(new[] { new ShrunkKind("Logo", "w45"), new ShrunkKind("Profile", "h632") }, TmdbSizes.Shrunk(settings));

        Assert.True(TmdbSizes.SetOriginal(settings, "Logo"));
        Assert.Equal("original", settings.LogoSize);
        Assert.Equal("h632", settings.ProfileSize);
        Assert.False(TmdbSizes.SetOriginal(settings, "Disc"));
        // A plugin without these settings shrinks nothing and refuses the change.
        Assert.Empty(TmdbSizes.Shrunk(new object()));
        Assert.False(TmdbSizes.SetOriginal(new object(), "Logo"));
    }

    [Fact]
    public void AShrunkenLogoFindsItsOriginal()
    {
        Assert.True(LogoMatch.Shrunken(45));
        Assert.True(LogoMatch.Shrunken(499));
        Assert.False(LogoMatch.Shrunken(400));
        Assert.False(LogoMatch.Shrunken(800));

        // Mockingjay Part 1's own logos: another shape is passed over, and one no larger.
        var found = new[] { Logo("tall", 995, 561), Logo("same", 500, 109), Logo("gold", 4301, 941), Logo("white", 4293, 917) };
        Assert.Equal("gold", LogoMatch.Original(500, 109, found)?.Url);
        Assert.Equal("gold", LogoMatch.Original(45, 10, found[2..])?.Url);
        // Nothing of that shape, or no size given: left alone.
        Assert.Null(LogoMatch.Original(500, 300, found));
        Assert.Null(LogoMatch.Original(500, 109, new[] { Logo("unknown", null, null) }));
    }

    [Fact]
    public void AProviderFailsOnlyWhenEveryAskDoes()
    {
        Assert.Equal("off", ImageSources.Answer([]));
        Assert.Equal("failed", ImageSources.Answer([(true, false), (true, false)]));
        Assert.Equal("nothing", ImageSources.Answer([(true, false), (false, false)]));
        Assert.Equal("ok", ImageSources.Answer([(true, false), (false, true)]));
    }
}
