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
/// <param name="Title">What it is, e.g. "HDR10 · 4K".</param>
/// <param name="Kind">Picture or sound.</param>
/// <param name="Format">The format a device would name it by: "HDR10", "HLG", "DOVI", "eac3", "truehd"…</param>
/// <param name="LookFor">What to look for on the TV or receiver.</param>
/// <param name="ContentType">Its MIME type.</param>
/// <param name="Size">Its size in bytes.</param>
public record TestClip(string Id, string Title, TestClipKind Kind, string Format, string LookFor, string ContentType, long Size);

/// <summary>
/// The TV and receiver check clips (tools/generate-badge-clips.sh), embedded in the plugin so any
/// household device can play them through the server and see whether its TV shows the HDR or
/// Dolby Vision badge, and its receiver the sound format, without needing a film that has them.
/// </summary>
public static class TestClipCatalog
{
    private const string Prefix = "Nitrate.Companion.TestClips.";

    private static readonly (string File, string Title, TestClipKind Kind, string Format, string LookFor)[] Known =
    [
        ("hdr10.mp4", "HDR10 · 4K", TestClipKind.Picture, "HDR10", "The TV shows HDR (or HDR10), or switches to its HDR picture mode."),
        ("dolby_vision_81.mp4", "Dolby Vision 8.1 · 4K", TestClipKind.Picture, "DOVI", "A Dolby Vision TV shows Dolby Vision; other HDR TVs show HDR10."),
        ("dolby_vision_5.mp4", "Dolby Vision 5 · 4K", TestClipKind.Picture, "DOVI", "Dolby Vision with normal colours. Green or purple colours mean it is not processed as Dolby Vision."),
        ("hlg.mp4", "HLG · 4K", TestClipKind.Picture, "HLG", "The TV shows HLG (or HDR), or switches to its HDR picture mode."),
        ("hdr10plus.mkv", "HDR10+ · 4K", TestClipKind.Picture, "HDR10Plus", "The TV shows HDR10+ (in its badge or picture info). HDR10 alone means the HDR10+ data did not reach it."),
        ("dolby_digital_51.mkv", "Dolby Digital 5.1", TestClipKind.Sound, "ac3", "The receiver shows Dolby Digital, and each speaker plays when it is named."),
        ("dolby_digital_plus_51.mkv", "Dolby Digital Plus 5.1", TestClipKind.Sound, "eac3", "The receiver shows Dolby Digital Plus (DD+), and each speaker plays when it is named."),
        ("dolby_truehd_51.mkv", "Dolby TrueHD 5.1", TestClipKind.Sound, "truehd", "The receiver shows Dolby TrueHD, and each speaker plays when it is named."),
        ("dts_51.mkv", "DTS 5.1", TestClipKind.Sound, "dts", "The receiver shows DTS, and each speaker plays when it is named."),
        ("pcm_71.mkv", "7.1 lossless (PCM)", TestClipKind.Sound, "pcm", "The receiver shows multichannel PCM, and all eight speakers play when named."),
        ("decode_av1.mkv", "AV1", TestClipKind.Decode, "av1", "Plays smoothly."),
        ("decode_vp9.mkv", "VP9", TestClipKind.Decode, "vp9", "Plays smoothly."),
        ("decode_h264_10bit.mkv", "H.264 10-bit", TestClipKind.Decode, "h264-10bit", "Plays smoothly."),
        ("decode_h264_422.mkv", "H.264 4:2:2", TestClipKind.Decode, "h264-422", "Plays smoothly."),
        ("decode_interlaced.mkv", "Interlaced 1080i", TestClipKind.Decode, "interlaced", "The moving bars' edges are smooth, not combed."),
        ("decode_mp2.ts", "MP2 audio (TV recordings)", TestClipKind.Decode, "mp2", "Plays with audio."),
        ("look_blacklevel.mkv", "Black level", TestClipKind.Look, "blacklevel", "Bars 1 to 5 all show, and the space under × stays black (the × itself is just its label)."),
        ("look_grain.mkv", "AV1 film grain", TestClipKind.Look, "grain", "Fine grain moves over the grey. A flat, smooth grey means the decoder leaves AV1's grain out."),
        // Watched by a phone's camera (core PhoneWatch): the TV check plays them only while a phone watches.
        ("look_peaks_hdr10.mp4", "HDR highlights · HDR10", TestClipKind.Look, "peaks:HDR10", "For the phone: two greys in turn. Shown in HDR, one is several times brighter than the other."),
        ("look_peaks_hlg.mp4", "HDR highlights · HLG", TestClipKind.Look, "peaks:HLG", "For the phone: two greys in turn. Shown in HDR, one is several times brighter than the other."),
        ("look_black_steps.mkv", "Black steps", TestClipKind.Look, "blacksteps", "For the phone: steps just above black, and one below it, in turn. Each step up shows; the step below black does not."),
        ("look_cadence.mkv", "Film motion · 23.976", TestClipKind.Look, "cadence", "For the phone: a bar stepping across. Every picture held as long as the last means the display matched the film."),
        ("sync_pcm.mkv", "Audio sync · PCM", TestClipKind.Sync, "pcm", "Flashes and beeps for the phone to time."),
        ("sync_pcm51.mkv", "Audio sync · PCM 5.1", TestClipKind.Sync, "pcm6", "Flashes and beeps for the phone to time."),
        ("sync_pcm71.mkv", "Audio sync · PCM 7.1", TestClipKind.Sync, "pcm8", "Flashes and beeps for the phone to time."),
        ("sync_walk51.mkv", "Speaker walk · 5.1", TestClipKind.Sync, "walk6", "One beep per speaker in turn, for the phone to hear each play."),
        ("sync_walk71.mkv", "Speaker walk · 7.1", TestClipKind.Sync, "walk8", "One beep per speaker in turn, for the phone to hear each play."),
        ("sync_walk51_opus.mkv", "Speaker walk · Opus 5.1", TestClipKind.Sync, "walk6:opus", "One beep per speaker in turn, in Opus (Nitrate decodes it), for the phone to hear each play."),
        ("sync_60.mkv", "Audio sync · 59.94 Hz", TestClipKind.Sync, "picture:60", "Flashes and beeps for the phone to time."),
        ("sync_50.mkv", "Audio sync · 50 Hz", TestClipKind.Sync, "picture:50", "Flashes and beeps for the phone to time."),
        ("sync_2160.mkv", "Audio sync · 4K", TestClipKind.Sync, "picture:2160", "Flashes and beeps for the phone to time."),
        ("sync_hdr10.mkv", "Audio sync · HDR10", TestClipKind.Sync, "picture:hdr10", "Flashes and beeps for the phone to time."),
        ("sync_hlg.mkv", "Audio sync · HLG", TestClipKind.Sync, "picture:hlg", "Flashes and beeps for the phone to time."),
        ("sync_hdr10plus.mkv", "Audio sync · HDR10+", TestClipKind.Sync, "picture:hdr10plus", "Flashes and beeps for the phone to time."),
        ("sync_dovi.mkv", "Audio sync · Dolby Vision", TestClipKind.Sync, "picture:dovi", "Flashes and beeps for the phone to time."),
        ("sync_dovi7.mkv", "Audio sync · Dolby Vision 7", TestClipKind.Sync, "picture:dovi7", "Flashes and beeps for the phone to time."),
        ("sync_ac3.mkv", "Audio sync · Dolby Digital", TestClipKind.Sync, "ac3", "Flashes and beeps for the phone to time."),
        ("sync_eac3.mkv", "Audio sync · Dolby Digital Plus", TestClipKind.Sync, "eac3", "Flashes and beeps for the phone to time."),
        ("sync_truehd.mkv", "Audio sync · Dolby TrueHD", TestClipKind.Sync, "truehd", "Flashes and beeps for the phone to time."),
        ("sync_dts.mkv", "Audio sync · DTS", TestClipKind.Sync, "dts", "Flashes and beeps for the phone to time."),
        ("dolby_vision_7_fel_heavy.mkv", "Dolby Vision 7 FEL · 4K, disc-like", TestClipKind.Playback, "DOVI",
            "Played by Nitrate's playback test: dual-layer Dolby Vision at disc-like bitrate, converted and as its base layer."),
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
