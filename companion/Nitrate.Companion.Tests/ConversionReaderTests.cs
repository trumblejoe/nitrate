using Nitrate.Companion.Playback;
using Xunit;

namespace Nitrate.Companion.Tests;

public class ConversionReaderTests
{
    [Fact]
    public void IntelAllTheWayWithToneMapping()
    {
        var parts = ConversionReader.Read(
            "-analyzeduration 200M -probesize 1G -init_hw_device vaapi=va:,kernel_driver=i915,driver=iHD -init_hw_device qsv=qs@va -filter_hw_device qs "
            + "-hwaccel vaapi -hwaccel_output_format vaapi -noautorotate -i file:\"/media/Films/A Film (2021)/a film.mkv\" -map_metadata -1 -map 0:0 -map 0:1 "
            + "-codec:v:0 h264_qsv -preset veryfast -b:v 8000000 "
            + "-vf \"setparams=color_primaries=bt2020:color_trc=smpte2084:colorspace=bt2020nc,hwmap=derive_device=qsv,vpp_qsv=w=1920:h=1080:format=nv12:tonemap=1\" "
            + "-codec:a:0 libfdk_aac -ac 2 -ab 256000 -f hls -hls_time 3");
        Assert.False(parts.PictureCopied);
        Assert.Equal("hardware", parts.Decode);
        Assert.Equal("vaapi", parts.DecodeWith);
        Assert.Equal("hardware", parts.Encode);
        Assert.Equal("h264_qsv", parts.Encoder);
        Assert.Equal("hardware", parts.ToneMap);
        Assert.Equal("vpp_qsv", parts.ToneMapWith);
        Assert.False(parts.SubtitlesBurnedIn);
        Assert.Equal("libfdk_aac", parts.SoundEncoder);
    }

    [Fact]
    public void ProcessorDecodesWhatTheGraphicsCardCannot()
    {
        // AV1 on a GPU without AV1 decoding: no -hwaccel, the frames uploaded to the encoder.
        var parts = ConversionReader.Read(
            "-init_hw_device vaapi=va:,driver=iHD -filter_hw_device va -i file:\"/media/b.mkv\" -codec:v:0 h264_vaapi "
            + "-vf \"setparams=color_primaries=bt709,scale=1920:-2,format=nv12,hwupload=extra_hw_frames=64\" -codec:a:0 copy");
        Assert.Equal("software", parts.Decode);
        Assert.Equal("hardware", parts.Encode);
        Assert.Null(parts.ToneMap);
        Assert.Equal("copy", parts.SoundEncoder);
    }

    [Fact]
    public void AllOnTheProcessorWithBurnedInSubtitles()
    {
        var parts = ConversionReader.Read(
            "-i file:\"/media/c.mkv\" -codec:v:0 libx264 -preset veryfast "
            + "-filter_complex \"[0:3]scale=s=1920x1080:flags=fast_bilinear[sub];[0:0]setparams=color_primaries=bt2020,tonemapx=tonemap=bt2390:desat=0:peak=100:t=bt709:m=bt709:p=bt709:format=yuv420p[main];[main][sub]overlay=eof_action=pass:repeatlast=0\" "
            + "-codec:a:0 ac3 -ac 6");
        Assert.Equal("software", parts.Decode);
        Assert.Equal("software", parts.Encode);
        Assert.Equal("libx264", parts.Encoder);
        Assert.Equal("software", parts.ToneMap);
        Assert.Equal("tonemapx", parts.ToneMapWith);
        Assert.True(parts.SubtitlesBurnedIn);
        Assert.Equal("ac3", parts.SoundEncoder);
    }

    [Fact]
    public void NvidiaAndTextSubtitles()
    {
        var parts = ConversionReader.Read(
            "-init_hw_device cuda=cu:0 -filter_hw_device cu -hwaccel cuda -hwaccel_output_format cuda -threads 1 -i file:\"/media/d.mkv\" "
            + "-codec:v:0 hevc_nvenc -vf \"setparams=color_primaries=bt2020,scale_cuda=w=3840:h=2160,tonemap_cuda=format=yuv420p:p=bt709:t=bt709:m=bt709,hwdownload,format=yuv420p,subtitles=f='/cache/d.ass'\" -codec:a:0 aac");
        Assert.Equal("hardware", parts.Decode);
        Assert.Equal("cuda", parts.DecodeWith);
        Assert.Equal("hevc_nvenc", parts.Encoder);
        Assert.Equal("hardware", parts.ToneMap);
        Assert.Equal("tonemap_cuda", parts.ToneMapWith);
        Assert.True(parts.SubtitlesBurnedIn);
    }

    [Fact]
    public void SoundOnlyLeavesThePictureCopied()
    {
        var parts = ConversionReader.Read("-i file:\"/media/e.mkv\" -map 0:0 -map 0:1 -codec:v:0 copy -codec:a:0 ac3 -ac 6 -f mp4");
        Assert.True(parts.PictureCopied);
        Assert.Null(parts.Decode);
        Assert.Equal("copy", parts.Encode);
        Assert.Null(parts.ToneMap);
        Assert.False(parts.SubtitlesBurnedIn);
        Assert.Equal("ac3", parts.SoundEncoder);
    }

    [Fact]
    public void AHardwareDecoderNamedBeforeTheInput()
    {
        var parts = ConversionReader.Read("-c:v h264_rkmpp -i file:\"/media/f.mkv\" -codec:v:0 h264_rkmpp -codec:a:0 copy");
        Assert.Equal("hardware", parts.Decode);
        Assert.Equal("h264_rkmpp", parts.DecodeWith);
        Assert.Equal("hardware", parts.Encode);
    }

    [Fact]
    public void EncodersSayWhereTheServerConvertsAndToneMaps()
    {
        var intel = ServerEncoders.From(new MediaBrowser.Model.Configuration.EncodingOptions
        {
            HardwareAccelerationType = MediaBrowser.Model.Entities.HardwareAccelerationType.qsv,
            EnableHardwareEncoding = true,
            HardwareDecodingCodecs = new[] { "H264", "hevc", "hevc" },
            EnableDecodingColorDepth10Hevc = true,
            AllowHevcEncoding = true,
            EnableTonemapping = false,
            EnableVppTonemapping = true,
            VaapiDevice = "/dev/dri/renderD128",
        });
        Assert.Equal("qsv", intel.Acceleration);
        Assert.True(intel.HardwareEncoding);
        Assert.Equal(new[] { "h264", "hevc" }, intel.HardwareDecodes);
        Assert.True(intel.Hevc);
        Assert.Equal("hardware", intel.ToneMapping);

        // No acceleration: the processor does it all, tone-mapping included, and no codecs are listed.
        var cpu = ServerEncoders.From(new MediaBrowser.Model.Configuration.EncodingOptions
        {
            HardwareAccelerationType = MediaBrowser.Model.Entities.HardwareAccelerationType.none,
            EnableHardwareEncoding = true,
            HardwareDecodingCodecs = new[] { "h264" },
            EnableTonemapping = true,
        });
        Assert.False(cpu.HardwareEncoding);
        Assert.Empty(cpu.HardwareDecodes);
        Assert.Equal("processor", cpu.ToneMapping);

        // On the processor Jellyfin tone-maps whatever the setting says; on a graphics chip the setting counts.
        var always = ServerEncoders.From(new MediaBrowser.Model.Configuration.EncodingOptions { EnableTonemapping = false, EnableVppTonemapping = false, EnableVideoToolboxTonemapping = false });
        Assert.Equal("processor", always.ToneMapping);

        var off = ServerEncoders.From(new MediaBrowser.Model.Configuration.EncodingOptions { HardwareAccelerationType = MediaBrowser.Model.Entities.HardwareAccelerationType.qsv, EnableTonemapping = false, EnableVppTonemapping = false, EnableVideoToolboxTonemapping = false });
        Assert.Equal("off", off.ToneMapping);
        Assert.Equal(string.Empty, off.ToneMapWith);
    }
}
