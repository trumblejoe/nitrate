using Nitrate.Companion.TestClipsCode;
using Xunit;

namespace Nitrate.Companion.Tests;

public class TestClipTests
{
    [Fact]
    public void EveryCheckClipShipsAndOpens()
    {
        var clips = TestClipCatalog.All();
        Assert.Equal(34, clips.Count);
        Assert.Equal("blacklevel", Assert.Single(clips, c => c.Kind == TestClipKind.Look).Format);
        // The decoding clips the TV check plays as playback would.
        Assert.Equal(
            new[] { "av1", "h264-10bit", "h264-422", "interlaced", "mp2", "vp9" },
            clips.Where(c => c.Kind == TestClipKind.Decode).Select(c => c.Format).Order(StringComparer.Ordinal).ToArray());
        Assert.Equal("video/mp2t", TestClipCatalog.Open("decode_mp2")!.Value.ContentType);
        Assert.Equal(4, clips.Count(c => c.Kind == TestClipKind.Picture));
        // The phone's audio sync check: one flash-and-beep clip per sound format.
        Assert.Equal(
            new[] { "ac3", "dts", "eac3", "pcm", "pcm6", "pcm8", "picture:2160", "picture:50", "picture:60", "picture:dovi", "picture:dovi7", "picture:hdr10", "picture:hdr10plus", "picture:hlg", "truehd", "walk6", "walk8" },
            clips.Where(c => c.Kind == TestClipKind.Sync).Select(c => c.Format).Order(StringComparer.Ordinal).ToArray());
        // The playback test's disc-like profile 7 clip: big (disc-like bitrate), Matroska, not for the TV check.
        var heavy = Assert.Single(clips, c => c.Kind == TestClipKind.Playback);
        Assert.Equal("dolby_vision_7_fel_heavy", heavy.Id);
        Assert.True(heavy.Size > 10_000_000);
        Assert.Equal("video/x-matroska", heavy.ContentType);
        Assert.All(clips, c => Assert.True(c.Size > 100_000, c.Id));
        var hdr10 = TestClipCatalog.Open("hdr10");
        Assert.NotNull(hdr10);
        Assert.Equal("video/mp4", hdr10.Value.ContentType);
        hdr10.Value.Stream.Dispose();
        Assert.Null(TestClipCatalog.Open("../Plugin"));
    }
}
