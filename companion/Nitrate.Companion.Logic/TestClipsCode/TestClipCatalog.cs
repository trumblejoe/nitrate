using System.Reflection;

namespace Nitrate.Companion.TestClipsCode;

/// <summary>What a check clip tests: the TV's picture or the receiver's sound.</summary>
public enum TestClipKind
{
    /// <summary>An HDR or Dolby Vision picture: does the TV switch?</summary>
    Picture,

    /// <summary>A sound format: does the receiver show it, and does every speaker play?</summary>
    Sound,

    /// <summary>For Nitrate's playback test, played by the app itself (not offered in the TV and receiver check).</summary>
    Playback,

    /// <summary>
    /// For the phone's audio sync check (tools/generate-sync-clips.sh): white flashes with a beep on
    /// the same instant, timed by a phone's camera and microphone while a TV plays it.
    /// </summary>
    Sync,

    /// <summary>
    /// A video or sound format to decode (tools/generate-decode-clips.sh): the TV check plays it as
    /// playback would and records whether it played, on what decoder and how smoothly.
    /// </summary>
    Decode,

    /// <summary>
    /// How the picture looks (tools/generate-look-clips.sh): the TV check plays it and asks what the
    /// person sees, e.g. whether the box and TV agree on the colour range (black level). Some are
    /// for a phone's camera to measure instead (HDR highlights, black steps, film motion).
    /// </summary>
    Look,
}

/// <summary>One check clip shipped inside the plugin.</summary>
/// <param name="Id">Its id (the file name without extension).</param>
/// <param name="Title">What it is, e.g. "HDR10 · 4K" (a Said: the apps word it from its code).</param>
/// <param name="Kind">Picture or sound.</param>
/// <param name="Format">The format a device would name it by: "HDR10", "HLG", "DOVI", "eac3", "truehd"…</param>
/// <param name="LookFor">What to look for on the TV or receiver.</param>
/// <param name="ContentType">Its MIME type.</param>
/// <param name="Size">Its size in bytes.</param>
public record TestClip(string Id, Said Title, TestClipKind Kind, string Format, Said LookFor, string ContentType, long Size);

/// <summary>
/// The TV and receiver check clips (tools/generate-badge-clips.sh), embedded in the plugin so any
/// household device can play them through the server and see whether its TV shows the HDR or
/// Dolby Vision badge, and its receiver the sound format, without needing a film that has them.
/// </summary>
public static class TestClipCatalog
{
    private const string Prefix = "Nitrate.Companion.TestClips.";

    private static readonly (string File, Said Title, TestClipKind Kind, string Format, Said LookFor)[] Known =
    [
        ("hdr10.mp4", Said.It("clip_hdr10", "HDR10 · 4K"), TestClipKind.Picture, "HDR10", Said.It("clip_hdr10_look", "The TV shows HDR (or HDR10), or switches to its HDR picture mode.")),
        ("dolby_vision_81.mp4", Said.It("clip_dolby_vision_81", "Dolby Vision 8.1 · 4K"), TestClipKind.Picture, "DOVI", Said.It("clip_dolby_vision_81_look", "A Dolby Vision TV shows Dolby Vision; other HDR TVs show HDR10.")),
        ("dolby_vision_5.mp4", Said.It("clip_dolby_vision_5", "Dolby Vision 5 · 4K"), TestClipKind.Picture, "DOVI", Said.It("clip_dolby_vision_5_look", "Dolby Vision with normal colours. Green or purple colours mean it is not processed as Dolby Vision.")),
        ("hlg.mp4", Said.It("clip_hlg", "HLG · 4K"), TestClipKind.Picture, "HLG", Said.It("clip_hlg_look", "The TV shows HLG (or HDR), or switches to its HDR picture mode.")),
        ("hdr10plus.mkv", Said.It("clip_hdr10plus", "HDR10+ · 4K"), TestClipKind.Picture, "HDR10Plus", Said.It("clip_hdr10plus_look", "The TV shows HDR10+ (in its badge or picture info). HDR10 alone means the HDR10+ data did not reach it.")),
        ("dolby_digital_51.mkv", Said.It("clip_dolby_digital_51", "Dolby Digital 5.1"), TestClipKind.Sound, "ac3", Said.It("clip_dolby_digital_51_look", "The receiver shows Dolby Digital, and each speaker plays when it is named.")),
        ("dolby_digital_plus_51.mkv", Said.It("clip_dolby_digital_plus_51", "Dolby Digital Plus 5.1"), TestClipKind.Sound, "eac3", Said.It("clip_dolby_digital_plus_51_look", "The receiver shows Dolby Digital Plus (DD+), and each speaker plays when it is named.")),
        ("dolby_truehd_51.mkv", Said.It("clip_dolby_truehd_51", "Dolby TrueHD 5.1"), TestClipKind.Sound, "truehd", Said.It("clip_dolby_truehd_51_look", "The receiver shows Dolby TrueHD, and each speaker plays when it is named.")),
        ("dts_51.mkv", Said.It("clip_dts_51", "DTS 5.1"), TestClipKind.Sound, "dts", Said.It("clip_dts_51_look", "The receiver shows DTS, and each speaker plays when it is named.")),
        ("pcm_71.mkv", Said.It("clip_pcm_71", "7.1 lossless (PCM)"), TestClipKind.Sound, "pcm", Said.It("clip_pcm_71_look", "The receiver shows multichannel PCM, and all eight speakers play when named.")),
        ("decode_av1.mkv", Said.It("clip_decode_av1", "AV1"), TestClipKind.Decode, "av1", Said.It("clip_decode_av1_look", "Plays smoothly.")),
        ("decode_vp9.mkv", Said.It("clip_decode_vp9", "VP9"), TestClipKind.Decode, "vp9", Said.It("clip_decode_vp9_look", "Plays smoothly.")),
        ("decode_h264_10bit.mkv", Said.It("clip_decode_h264_10bit", "H.264 10-bit"), TestClipKind.Decode, "h264-10bit", Said.It("clip_decode_h264_10bit_look", "Plays smoothly.")),
        ("decode_h264_422.mkv", Said.It("clip_decode_h264_422", "H.264 4:2:2"), TestClipKind.Decode, "h264-422", Said.It("clip_decode_h264_422_look", "Plays smoothly.")),
        ("decode_interlaced.mkv", Said.It("clip_decode_interlaced", "Interlaced 1080i"), TestClipKind.Decode, "interlaced", Said.It("clip_decode_interlaced_look", "The moving bars' edges are smooth, not combed.")),
        ("decode_mp2.ts", Said.It("clip_decode_mp2", "MP2 audio (TV recordings)"), TestClipKind.Decode, "mp2", Said.It("clip_decode_mp2_look", "Plays with audio.")),
        ("look_blacklevel.mkv", Said.It("clip_look_blacklevel", "Black level"), TestClipKind.Look, "blacklevel", Said.It("clip_look_blacklevel_look", "Bars 1 to 5 all show, and the space under × stays black (the × itself is just its label).")),
        ("look_grain.mkv", Said.It("clip_look_grain", "AV1 film grain"), TestClipKind.Look, "grain", Said.It("clip_look_grain_look", "Fine grain moves over the grey. A flat, smooth grey means the decoder leaves AV1's grain out.")),
        // Watched by a phone's camera (core PhoneWatch): the TV check plays them only while a phone watches.
        ("look_peaks_hdr10.mp4", Said.It("clip_look_peaks_hdr10", "HDR highlights · HDR10"), TestClipKind.Look, "peaks:HDR10", Said.It("clip_look_peaks_hdr10_look", "For the phone: two greys in turn. Shown in HDR, one is several times brighter than the other.")),
        ("look_peaks_hlg.mp4", Said.It("clip_look_peaks_hlg", "HDR highlights · HLG"), TestClipKind.Look, "peaks:HLG", Said.It("clip_look_peaks_hlg_look", "For the phone: two greys in turn. Shown in HDR, one is several times brighter than the other.")),
        ("look_black_steps.mkv", Said.It("clip_look_black_steps", "Black steps"), TestClipKind.Look, "blacksteps", Said.It("clip_look_black_steps_look", "For the phone: steps just above black, and one below it, in turn. Each step up shows; the step below black does not.")),
        ("look_cadence.mkv", Said.It("clip_look_cadence", "Film motion · 23.976"), TestClipKind.Look, "cadence", Said.It("clip_look_cadence_look", "For the phone: a bar stepping across. Every picture held as long as the last means the display matched the film.")),
        ("sync_pcm.mkv", Said.It("clip_sync_pcm", "Audio sync · PCM"), TestClipKind.Sync, "pcm", Said.It("clip_sync_pcm_look", "Flashes and beeps for the phone to time.")),
        ("sync_pcm51.mkv", Said.It("clip_sync_pcm51", "Audio sync · PCM 5.1"), TestClipKind.Sync, "pcm6", Said.It("clip_sync_pcm51_look", "Flashes and beeps for the phone to time.")),
        ("sync_pcm71.mkv", Said.It("clip_sync_pcm71", "Audio sync · PCM 7.1"), TestClipKind.Sync, "pcm8", Said.It("clip_sync_pcm71_look", "Flashes and beeps for the phone to time.")),
        ("sync_walk51.mkv", Said.It("clip_sync_walk51", "Speaker walk · 5.1"), TestClipKind.Sync, "walk6", Said.It("clip_sync_walk51_look", "One beep per speaker in turn, for the phone to hear each play.")),
        ("sync_walk71.mkv", Said.It("clip_sync_walk71", "Speaker walk · 7.1"), TestClipKind.Sync, "walk8", Said.It("clip_sync_walk71_look", "One beep per speaker in turn, for the phone to hear each play.")),
        ("sync_walk51_opus.mkv", Said.It("clip_sync_walk51_opus", "Speaker walk · Opus 5.1"), TestClipKind.Sync, "walk6:opus", Said.It("clip_sync_walk51_opus_look", "One beep per speaker in turn, in Opus (Nitrate decodes it), for the phone to hear each play.")),
        ("sync_60.mkv", Said.It("clip_sync_60", "Audio sync · 59.94 Hz"), TestClipKind.Sync, "picture:60", Said.It("clip_sync_60_look", "Flashes and beeps for the phone to time.")),
        ("sync_50.mkv", Said.It("clip_sync_50", "Audio sync · 50 Hz"), TestClipKind.Sync, "picture:50", Said.It("clip_sync_50_look", "Flashes and beeps for the phone to time.")),
        ("sync_2160.mkv", Said.It("clip_sync_2160", "Audio sync · 4K"), TestClipKind.Sync, "picture:2160", Said.It("clip_sync_2160_look", "Flashes and beeps for the phone to time.")),
        ("sync_hdr10.mkv", Said.It("clip_sync_hdr10", "Audio sync · HDR10"), TestClipKind.Sync, "picture:hdr10", Said.It("clip_sync_hdr10_look", "Flashes and beeps for the phone to time.")),
        ("sync_hlg.mkv", Said.It("clip_sync_hlg", "Audio sync · HLG"), TestClipKind.Sync, "picture:hlg", Said.It("clip_sync_hlg_look", "Flashes and beeps for the phone to time.")),
        ("sync_hdr10plus.mkv", Said.It("clip_sync_hdr10plus", "Audio sync · HDR10+"), TestClipKind.Sync, "picture:hdr10plus", Said.It("clip_sync_hdr10plus_look", "Flashes and beeps for the phone to time.")),
        ("sync_dovi.mkv", Said.It("clip_sync_dovi", "Audio sync · Dolby Vision"), TestClipKind.Sync, "picture:dovi", Said.It("clip_sync_dovi_look", "Flashes and beeps for the phone to time.")),
        ("sync_dovi7.mkv", Said.It("clip_sync_dovi7", "Audio sync · Dolby Vision 7"), TestClipKind.Sync, "picture:dovi7", Said.It("clip_sync_dovi7_look", "Flashes and beeps for the phone to time.")),
        ("sync_ac3.mkv", Said.It("clip_sync_ac3", "Audio sync · Dolby Digital"), TestClipKind.Sync, "ac3", Said.It("clip_sync_ac3_look", "Flashes and beeps for the phone to time.")),
        ("sync_eac3.mkv", Said.It("clip_sync_eac3", "Audio sync · Dolby Digital Plus"), TestClipKind.Sync, "eac3", Said.It("clip_sync_eac3_look", "Flashes and beeps for the phone to time.")),
        ("sync_truehd.mkv", Said.It("clip_sync_truehd", "Audio sync · Dolby TrueHD"), TestClipKind.Sync, "truehd", Said.It("clip_sync_truehd_look", "Flashes and beeps for the phone to time.")),
        ("sync_dts.mkv", Said.It("clip_sync_dts", "Audio sync · DTS"), TestClipKind.Sync, "dts", Said.It("clip_sync_dts_look", "Flashes and beeps for the phone to time.")),
        ("dolby_vision_7_fel_heavy.mkv", Said.It("clip_dolby_vision_7_fel_heavy", "Dolby Vision 7 FEL · 4K, disc-like"), TestClipKind.Playback, "DOVI",
            Said.It("clip_dolby_vision_7_fel_heavy_look", "Played by Nitrate's playback test: dual-layer Dolby Vision at disc-like bitrate, converted and as its base layer.")),
    ];

    // The clips are embedded in the shell (they never change, so logic updates stay small).
    private static Assembly Assembly => typeof(Plugin).Assembly;

    /// <summary>The clips this build carries.</summary>
    public static IReadOnlyList<TestClip> All()
    {
        var names = Assembly.GetManifestResourceNames().ToHashSet(StringComparer.Ordinal);
        var clips = new List<TestClip>();
        foreach (var (file, title, kind, format, lookFor) in Known)
        {
            if (!names.Contains(Prefix + file))
            {
                continue;
            }

            using var stream = Assembly.GetManifestResourceStream(Prefix + file);
            clips.Add(new TestClip(Path.GetFileNameWithoutExtension(file), title, kind, format, lookFor, ContentTypeOf(file), stream?.Length ?? 0));
        }

        return clips;
    }

    /// <summary>Opens a clip by its id, or null when there's no such clip.</summary>
    public static (Stream Stream, string ContentType)? Open(string id)
    {
        var file = Known.Select(k => k.File).FirstOrDefault(f => Path.GetFileNameWithoutExtension(f) == id);
        if (file is null)
        {
            return null;
        }

        var stream = Assembly.GetManifestResourceStream(Prefix + file);
        return stream is null ? null : (stream, ContentTypeOf(file));
    }

    private static string ContentTypeOf(string file) =>
        file.EndsWith(".mkv", StringComparison.Ordinal) ? "video/x-matroska" : file.EndsWith(".ts", StringComparison.Ordinal) ? "video/mp2t" : "video/mp4";
}
