using System.Text;
using System.Text.RegularExpressions;

namespace Nitrate.Companion.Playback;

/// <summary>
/// What a server conversion does with each part, read from the FFmpeg command Jellyfin started for
/// it: how the picture is decoded and encoded (graphics hardware or the processor), whether HDR is
/// tone-mapped to SDR and where, whether subtitles are burned into the picture, and what the sound
/// becomes. Jellyfin's own session info gives only the server's hardware setting, which a single
/// stream may not follow (an AV1 file on a GPU without AV1 decoding is decoded by the processor).
/// </summary>
/// <param name="PictureCopied">The picture is copied untouched (only repackaged or the sound converted).</param>
/// <param name="Decode">"hardware" or "software"; null when the picture is copied.</param>
/// <param name="DecodeWith">The hardware's FFmpeg name ("qsv", "vaapi", "cuda"…) or the software decoder ("libdav1d"), when named.</param>
/// <param name="Encode">"hardware", "software" or "copy".</param>
/// <param name="Encoder">FFmpeg's encoder ("h264_qsv", "libx264"), or "copy".</param>
/// <param name="ToneMap">"hardware" or "software" when HDR is turned into SDR; null when it isn't.</param>
/// <param name="ToneMapWith">The tone-mapping filter ("tonemap_opencl", "tonemapx").</param>
/// <param name="SubtitlesBurnedIn">Subtitles drawn into the picture.</param>
/// <param name="SoundEncoder">FFmpeg's sound encoder ("ac3", "aac"), or "copy".</param>
public record ConversionParts(
    bool PictureCopied,
    string? Decode,
    string? DecodeWith,
    string? Encode,
    string? Encoder,
    string? ToneMap,
    string? ToneMapWith,
    bool SubtitlesBurnedIn,
    string? SoundEncoder);

/// <summary>Reads <see cref="ConversionParts"/> from a Jellyfin FFmpeg command line.</summary>
public static class ConversionReader
{
    // Hardware decoders named on their own (Jellyfin's QSV, RKMPP, V4L2 and older NVDEC paths).
    private static readonly string[] HardwareSuffixes = ["_qsv", "_cuvid", "_v4l2m2m", "_rkmpp", "_mediacodec", "_vaapi", "_nvenc", "_amf", "_videotoolbox", "_mf", "_vulkan"];

    private static readonly Regex HardwareToneMap = new(@"tonemap_(opencl|cuda|vaapi|videotoolbox|vulkan)|libplacebo|vpp_qsv=[^,;\[]*tonemap|vpp_rkrga=[^,;\[]*tonemap|scale_vt=[^,;\[]*tonemap", RegexOptions.IgnoreCase);
    private static readonly Regex SoftwareToneMap = new(@"tonemapx|(^|[,;\]\s])tonemap=", RegexOptions.IgnoreCase);
    private static readonly Regex SubtitleFilter = new(@"(^|[,;\]\s])(subtitles|ass)=|overlay", RegexOptions.IgnoreCase);

    /// <summary>The parts of the conversion [arguments] (FFmpeg's, without the program itself) describe.</summary>
    public static ConversionParts Read(string arguments)
    {
        var tokens = Tokens(arguments);
        var firstInput = tokens.IndexOf("-i");
        if (firstInput < 0)
        {
            firstInput = tokens.Count;
        }

        string? Option(int from, int to, params string[] names)
        {
            string? found = null;
            for (var i = from; i < to - 1; i++)
            {
                if (names.Contains(tokens[i], StringComparer.Ordinal))
                {
                    found = tokens[i + 1];
                }
            }

            return found;
        }

        var encoder = Option(firstInput, tokens.Count, "-codec:v:0", "-codec:v", "-c:v:0", "-c:v", "-vcodec");
        var sound = Option(firstInput, tokens.Count, "-codec:a:0", "-codec:a", "-c:a:0", "-c:a", "-acodec");
        var copied = string.Equals(encoder, "copy", StringComparison.OrdinalIgnoreCase);

        // Decoding: -hwaccel (VAAPI, CUDA, QSV, D3D11VA, VideoToolbox) or a hardware decoder named before the input.
        var hwaccel = Option(0, firstInput, "-hwaccel");
        var inputDecoder = Option(0, firstInput, "-codec:v:0", "-codec:v", "-c:v:0", "-c:v", "-vcodec");
        string? decode = null;
        string? decodeWith = null;
        if (!copied)
        {
            if (hwaccel is not null && !string.Equals(hwaccel, "none", StringComparison.OrdinalIgnoreCase))
            {
                decode = "hardware";
                decodeWith = hwaccel;
            }
            else if (inputDecoder is not null && IsHardware(inputDecoder))
            {
                decode = "hardware";
                decodeWith = inputDecoder;
            }
            else
            {
                decode = "software";
                decodeWith = inputDecoder;
            }
        }

        var filters = string.Join(';', Enumerable.Range(0, Math.Max(0, tokens.Count - 1))
            .Where(i => tokens[i] is "-vf" or "-filter_complex" or "-filter:v" or "-filter:v:0" or "-lavfi")
            .Select(i => tokens[i + 1]));
        string? toneMap = null;
        string? toneMapWith = null;
        if (!copied)
        {
            var hw = HardwareToneMap.Match(filters);
            var sw = SoftwareToneMap.Match(filters);
            if (hw.Success)
            {
                toneMap = "hardware";
                toneMapWith = hw.Value.Split('=')[0];
            }
            else if (sw.Success)
            {
                toneMap = "software";
                toneMapWith = sw.Value.Trim(',', ';', ']', ' ').Split('=')[0];
            }
        }

        return new ConversionParts(
            copied,
            decode,
            decodeWith,
            encoder is null ? null : copied ? "copy" : IsHardware(encoder) ? "hardware" : "software",
            encoder,
            toneMap,
            toneMapWith,
            !copied && SubtitleFilter.IsMatch(filters),
            sound);
    }

    private static bool IsHardware(string codec) => HardwareSuffixes.Any(s => codec.EndsWith(s, StringComparison.OrdinalIgnoreCase));

    // Splits a command line as a shell would: spaces outside double quotes, quotes removed.
    private static List<string> Tokens(string arguments)
    {
        var tokens = new List<string>();
        var current = new StringBuilder();
        var quoted = false;
        var any = false;
        foreach (var c in arguments)
        {
            if (c == '"')
            {
                quoted = !quoted;
                any = true;
            }
            else if (char.IsWhiteSpace(c) && !quoted)
            {
                if (any)
                {
                    tokens.Add(current.ToString());
                    current.Clear();
                    any = false;
                }
            }
            else
            {
                current.Append(c);
                any = true;
            }
        }

        if (any)
        {
            tokens.Add(current.ToString());
        }

        return tokens;
    }
}
