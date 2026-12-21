using System.Text.Json;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.Session;
using Nitrate.Companion.Insights;
using Nitrate.Companion.Storage;
using Xunit;

namespace Nitrate.Companion.Tests;

public class PlaybackStatsTests
{
    private const long Hour = 3_600_000;
    private const long Now = (20_000 * 24 * Hour) + (21 * Hour);

    private static PlayRecord Play(PlayWay way, double hoursAgo = 2, double hours = 1, string? app = "Nitrate", bool? hardware = null, string? range = "SDR", bool sound = false, params string[] reasons) =>
        new(Now - (long)(hoursAgo * Hour), Now - (long)((hoursAgo - hours) * Hour), app, new PlayNow(way, sound, hardware, reasons), "hevc", range, false, "dts");

    private static PlaybackStats Build(IEnumerable<PlayRecord> plays, int days = 7) => PlaybackStatsBuilder.Build(plays.ToList(), Now - (400 * 24 * Hour), Now, days, 0);

    [Fact]
    public void EachPlayIsCountedByTheMostTheServerDid()
    {
        var s = Build(new[] { Play(PlayWay.AsIs), Play(PlayWay.Repackaged), Play(PlayWay.Sound, sound: true), Play(PlayWay.Picture, hardware: true), Play(PlayWay.Picture, hardware: false), Play(PlayWay.AsIs, 24 * 9) });
        Assert.Equal((5, 1, 1, 1, 2, 1), (s.Plays, s.AsIs, s.Repackaged, s.Sound, s.Picture, s.Hardware));
        Assert.Equal(6, Build(new[] { Play(PlayWay.AsIs), Play(PlayWay.AsIs), Play(PlayWay.AsIs), Play(PlayWay.AsIs), Play(PlayWay.AsIs), Play(PlayWay.AsIs, 24 * 9) }, 0).Plays);
        Assert.Equal(new PlayLine("Nitrate", null, false, 5, 1, 2, 2), s.Apps.Single());
        // A sound format is only as it is or converted.
        Assert.Equal(new PlayLine("dts", null, false, 5, 4, 0, 1), s.Audio.Single());
    }

    [Fact]
    public void OnlyPictureConversionsCountAsAtOnce()
    {
        var s = Build(new[] { Play(PlayWay.Picture, 5, 2), Play(PlayWay.Picture, 4, 2), Play(PlayWay.Picture, 3, 1), Play(PlayWay.Sound, 4, 2) });
        Assert.Equal((2, 20_000L), (s.MostAtOnce, s.MostAtOnceDay));
        Assert.Equal((0, (long?)null), (Build(new[] { Play(PlayWay.AsIs) }).MostAtOnce, Build(new[] { Play(PlayWay.AsIs) }).MostAtOnceDay));
    }

    [Fact]
    public void ReasonsAndFormats()
    {
        var s = Build(new[]
        {
            Play(PlayWay.Picture, range: "DOVIWithEL", reasons: new[] { "VideoCodecNotSupported", "AudioCodecNotSupported" }),
            Play(PlayWay.Sound, range: "DOVI", reasons: "AudioCodecNotSupported"),
            Play(PlayWay.AsIs),
        });
        Assert.Equal(new[] { new PlayReason("AudioCodecNotSupported", 2), new PlayReason("VideoCodecNotSupported", 1) }, s.Reasons);
        Assert.Equal(new[] { new PlayLine("hevc", "DOVI", false, 2, 0, 1, 1), new PlayLine("hevc", null, false, 1, 1, 0, 0) }, s.Video);
    }

    [Fact]
    public void HowAPlayIsSentIsReadFromTheSession()
    {
        Assert.Null(SittingRecorder.How(null, null));
        Assert.Null(SittingRecorder.How(PlayMethod.Transcode, null));
        Assert.Equal(PlayWay.AsIs, SittingRecorder.How(PlayMethod.DirectStream, null)!.Way);
        var stale = new TranscodingInfo { IsVideoDirect = false };
        Assert.Equal(PlayWay.AsIs, SittingRecorder.How(PlayMethod.DirectPlay, stale)!.Way);
        Assert.Equal(PlayWay.Repackaged, SittingRecorder.How(PlayMethod.Transcode, new TranscodingInfo { IsVideoDirect = true, IsAudioDirect = true })!.Way);
        Assert.Equal(PlayWay.Sound, SittingRecorder.How(PlayMethod.Transcode, new TranscodingInfo { IsVideoDirect = true, IsAudioDirect = false })!.Way);
        var both = SittingRecorder.How(PlayMethod.Transcode, new TranscodingInfo { HardwareAccelerationType = HardwareAccelerationType.qsv, TranscodeReasons = TranscodeReason.VideoCodecNotSupported | TranscodeReason.AudioCodecNotSupported })!;
        Assert.Equal((PlayWay.Picture, true, (bool?)true), (both.Way, both.SoundConverted, both.Hardware));
        Assert.Equal(new[] { "AudioCodecNotSupported", "VideoCodecNotSupported" }, both.Reasons.Order());
        Assert.False(SittingRecorder.How(PlayMethod.Transcode, new TranscodingInfo())!.Hardware);
    }

    [Fact]
    public void TheHeaviestMomentOfAPlayCounts()
    {
        var direct = new PlayNow(PlayWay.AsIs, false, null, Array.Empty<string>());
        var converted = new PlayNow(PlayWay.Picture, false, true, new[] { "x" });
        Assert.Equal(PlayWay.Picture, PlayNow.Heavier(converted, direct)!.Way);
        Assert.True(PlayNow.Heavier(direct, converted)!.Hardware);
        Assert.Same(direct, PlayNow.Heavier(null, direct));
    }

    [Fact]
    public void NothingKeptSaysWhoOrWhat()
    {
        using var db = new CompanionDb(":memory:");
        var records = new PeopleRecords(db);
        Assert.Null(records.FirstPlay());
        records.AddPlay(Play(PlayWay.Sound, sound: true, reasons: "a"));
        records.AddPlay(Play(PlayWay.AsIs));
        Assert.Equal(2, records.Plays(0, Now).Count);
        Assert.Equal(Now - (2 * Hour), records.FirstPlay());
        Assert.Equal(new[] { "App", "Audio", "EndedAt", "Play", "Range", "StartedAt", "Uhd", "Video" }, JsonSerializer.SerializeToElement(records.Plays(0, Now)[0]).EnumerateObject().Select(p => p.Name).Order());
    }
}
