using MediaBrowser.Model.Configuration;
using MediaBrowser.Model.Entities;

namespace Nitrate.Companion.Playback;

/// <summary>
/// How this server converts, as set in Jellyfin (Dashboard → Playback → Transcoding), for every
/// signed-in person's apps to say before playing whether a conversion runs on the graphics chip or
/// the processor, what it may encode to and how HDR is turned into SDR. Only the settings
/// themselves: no paths, devices or anything about the server's machine.
/// </summary>
/// <param name="Acceleration">Jellyfin's acceleration: "none", "vaapi", "qsv", "nvenc", "amf", "videotoolbox", "v4l2m2m", "rkmpp".</param>
/// <param name="HardwareEncoding">The picture is encoded on the graphics chip (an acceleration set and hardware encoding on).</param>
/// <param name="HardwareDecodes">The codecs Jellyfin decodes on the graphics chip (lowercase); empty without acceleration.</param>
/// <param name="Hevc10Decode">10-bit HEVC is decoded on the graphics chip too.</param>
/// <param name="Hevc">HEVC may be encoded ("Allow encoding in HEVC format").</param>
/// <param name="Av1">AV1 may be encoded.</param>
/// <param name="ToneMapping">How HDR is turned into SDR: "hardware" (on the graphics chip), "processor", or "off" (colours come out washed out).</param>
/// <param name="ToneMapWith">The tone-mapping algorithm ("bt2390", "hable"…); empty when off.</param>
/// <param name="Preset">The encoder preset ("auto", "veryfast"…).</param>
public sealed record ServerEncoders(
    string Acceleration,
    bool HardwareEncoding,
    IReadOnlyList<string> HardwareDecodes,
    bool Hevc10Decode,
    bool Hevc,
    bool Av1,
    string ToneMapping,
    string ToneMapWith,
    string Preset)
{
    /// <summary>Jellyfin's encoding options as the apps need them.</summary>
    public static ServerEncoders From(EncodingOptions options)
    {
        var acceleration = options.HardwareAccelerationType;
        var hardware = acceleration != HardwareAccelerationType.none;
        // Jellyfin tone-maps on the graphics chip (OpenCL/CUDA, or Intel's VPP, or VideoToolbox) when
        // there's acceleration and it's turned on; without acceleration its processor filter always runs,
        // whatever "Enable tone mapping" says (12.4's IsSwTonemapAvailable never reads it).
        var chip = (options.EnableVppTonemapping && acceleration is HardwareAccelerationType.qsv or HardwareAccelerationType.vaapi)
            || (options.EnableVideoToolboxTonemapping && acceleration == HardwareAccelerationType.videotoolbox);
        var toneMapping = chip ? "hardware"
            : !hardware ? "processor"
            : options.EnableTonemapping ? "hardware"
            : "off";
        return new ServerEncoders(
            acceleration.ToString().ToLowerInvariant(),
            hardware && options.EnableHardwareEncoding,
            hardware ? (options.HardwareDecodingCodecs ?? Array.Empty<string>()).Select(c => c.ToLowerInvariant()).Distinct().ToList() : Array.Empty<string>(),
            hardware && options.EnableDecodingColorDepth10Hevc,
            options.AllowHevcEncoding,
            options.AllowAv1Encoding,
            toneMapping,
            toneMapping == "off" ? string.Empty : options.TonemappingAlgorithm.ToString().ToLowerInvariant(),
            options.EncoderPreset.ToString().ToLowerInvariant());
    }
}
