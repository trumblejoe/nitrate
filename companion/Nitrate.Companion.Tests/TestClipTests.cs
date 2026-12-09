using Nitrate.Companion.TestClipsCode;
using Xunit;

namespace Nitrate.Companion.Tests;

public class TestClipTests
{
    [Fact]
    public void ClipWordsAreSentAsCodes()
    {
        var clip = TestClipCatalog.All().First(c => c.Id == "hdr10");
        var json = System.Text.Json.JsonSerializer.Serialize(clip);
        var title = System.Text.Json.JsonDocument.Parse(json).RootElement.GetProperty("Title");
        Assert.Equal("clip_hdr10", title.GetProperty("Code").GetString());
        Assert.Equal("HDR10 · 4K", title.GetProperty("English").GetString());
        Assert.Equal(0, title.GetProperty("Args").GetArrayLength());
        Assert.DoesNotContain("Body", json);
    }

    [Fact]
    public void EveryCheckClipShipsAndOpens()
    {
        var clips = TestClipCatalog.All();
        Assert.Equal(41, clips.Count);
        // How the picture looks: the colour range, and whether AV1's film grain is drawn; and, for a
        // phone's camera to measure, HDR highlights, black steps and film motion.
        Assert.Equal(
            new[] { "blacklevel", "blacksteps", "cadence", "grain", "peaks:HDR10", "peaks:HLG" },
            clips.Where(c => c.Kind == TestClipKind.Look).Select(c => c.Format).Order(StringComparer.Ordinal).ToArray());
        Assert.Equal("video/mp4", TestClipCatalog.Open("look_peaks_hdr10")!.Value.ContentType);
        Assert.Equal("video/x-matroska", TestClipCatalog.Open("look_cadence")!.Value.ContentType);
        // The decoding clips the TV check plays as playback would.
        Assert.Equal(
            new[] { "av1", "h264-10bit", "h264-422", "interlaced", "mp2", "vp9" },
            clips.Where(c => c.Kind == TestClipKind.Decode).Select(c => c.Format).Order(StringComparer.Ordinal).ToArray());
        Assert.Equal("video/mp2t", TestClipCatalog.Open("decode_mp2")!.Value.ContentType);
        Assert.Equal(
            new[] { "DOVI", "DOVI", "HDR10", "HDR10Plus", "HLG" },
            clips.Where(c => c.Kind == TestClipKind.Picture).Select(c => c.Format).Order(StringComparer.Ordinal).ToArray());
        // The phone's audio sync check: one flash-and-beep clip per sound format.
        Assert.Equal(
            new[] { "ac3", "dts", "eac3", "pcm", "pcm6", "pcm8", "picture:2160", "picture:50", "picture:60", "picture:dovi", "picture:dovi7", "picture:hdr10", "picture:hdr10plus", "picture:hlg", "truehd", "walk6", "walk6:opus", "walk8" },
            clips.Where(c => c.Kind == TestClipKind.Sync).Select(c => c.Format).Order(StringComparer.Ordinal).ToArray());
        // The playback test's disc-like profile 7 clip: big (disc-like bitrate), Matroska, not for the TV check.
        var heavy = Assert.Single(clips, c => c.Kind == TestClipKind.Playback);
        Assert.Equal("dolby_vision_7_fel_heavy", heavy.Id);
        Assert.True(heavy.Size > 10_000_000);
        Assert.Equal("video/x-matroska", heavy.ContentType);
        // Real clips, not placeholders (the grain clip's clean AV1 picture is the smallest).
        Assert.All(clips, c => Assert.True(c.Size > 50_000, c.Id));
        var hdr10 = TestClipCatalog.Open("hdr10");
        Assert.NotNull(hdr10);
        Assert.Equal("video/mp4", hdr10.Value.ContentType);
        hdr10.Value.Stream.Dispose();
        Assert.Null(TestClipCatalog.Open("../Plugin"));
    }
}
