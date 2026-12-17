using System.Globalization;
using MediaBrowser.Controller.MediaEncoding;
using Nitrate.Companion.Hosting;

namespace Nitrate.Companion.Clips;

/// <summary>What looking through part of a file found.</summary>
/// <param name="Paused">Someone started playing: stopped part way (look again later).</param>
/// <param name="KeptOut">A frame in it may not appear in any clip.</param>
/// <param name="Calm">Every frame is calm enough for a child's profile.</param>
/// <param name="Good">How good a moment it looks, on average (0 to 1).</param>
/// <param name="Problem">Why it couldn't be looked at (no engine, no frames), for the log.</param>
public sealed record ClipLook(bool Paused, bool KeptOut, bool Calm, double Good, string? Problem = null, string? Why = null);

/// <summary>
/// The clip pipeline's eyes: reads frames with the server's ffmpeg (CLIP's 224 square, the middle of
/// the picture, HDR tone-mapped) and has the shell's <see cref="ISeeing"/> and the
/// <see cref="FrameJudge"/> say what each shows. Every clip and cutout the Companion makes is looked
/// at through this; without the engine nothing is made that would need it.
/// </summary>
public sealed class FrameLooker
{
    /// <summary>A clip is looked at every this often.</summary>
    public const long EveryMs = 2000;

    private const string Tonemap = "zscale=t=linear:npl=100,format=gbrpf32le,zscale=p=bt709,tonemap=tonemap=hable:desat=0,zscale=t=bt709:m=bt709:r=tv";

    private readonly IMediaEncoder? _encoder;
    private readonly ISeeing? _seeing;
    private readonly FrameJudge _judge;

    /// <summary>Initializes a new instance of the <see cref="FrameLooker"/> class.</summary>
    public FrameLooker(IMediaEncoder? encoder, ISeeing? seeing = null, FrameJudge? judge = null)
    {
        _encoder = encoder;
        _seeing = seeing;
        _judge = judge ?? FrameJudge.Shared;
    }

    /// <summary>The server's ffmpeg, when there is one.</summary>
    public string? Ffmpeg => _encoder?.EncoderPath;

    /// <summary>Gets the engine ready: null when it can look, else why not (for the log).</summary>
    public async Task<string?> PrepareAsync(CancellationToken token)
    {
        if (_seeing == null || _encoder == null)
        {
            return "the picture-reading engine isn't in this version of the plugin"; // English on purpose: the server's log and the admin's task log only
        }

        return await _seeing.PrepareAsync(token).ConfigureAwait(false);
    }

    /// <summary>ffmpeg's filter for a look: square pixels, the middle square at CLIP's size, tone-mapped when HDR.</summary>
    public static string Filter(int size, bool hdr) =>
        "scale=trunc(iw*sar/2)*2:ih,setsar=1,scale=" + size + ":" + size + ":force_original_aspect_ratio=increase:flags=bicubic,crop=" + size + ":" + size
        + (hdr ? "," + Tonemap : string.Empty);

    /// <summary>What the first frame of ffmpeg's <paramref name="input"/> shows; null when it can't be read. Call <see cref="PrepareAsync"/> first.</summary>
    public async Task<FrameVerdict?> LookAsync(string[] input, bool hdr, CancellationToken token)
    {
        if (_seeing == null || _encoder == null)
        {
            return null;
        }

        var size = _seeing.Size;
        if (await FrameReader.DecodeAsync(_encoder.EncoderPath, input, Filter(size, hdr), "rgb24", token).ConfigureAwait(false) is not { } frame
            || frame.Width != size || frame.Height != size)
        {
            return null;
        }

        return _judge.Judge(await _seeing.EmbedAsync(frame.Data, token).ConfigureAwait(false));
    }

    /// <summary>What [path] shows at [ms].</summary>
    public Task<FrameVerdict?> LookAtAsync(string path, long ms, bool hdr, CancellationToken token) =>
        LookAsync(new[] { "-ss", (ms / 1000.0).ToString("0.###", CultureInfo.InvariantCulture), "-i", path }, hdr, token);

    /// <summary>
    /// Looks through [path] from [startMs] to [endMs], a frame every <see cref="EveryMs"/>, each read
    /// under the file-reading gate, stopping at the first frame kept out, or when [playing] says
    /// someone started watching.
    /// </summary>
    public async Task<ClipLook> LookThroughAsync(string path, long startMs, long endMs, bool hdr, Func<bool> playing, CancellationToken token)
    {
        var why = await PrepareAsync(token).ConfigureAwait(false);
        if (why != null)
        {
            return new ClipLook(false, false, false, 0, why);
        }

        var calm = true;
        var good = new List<double>();
        for (var at = startMs; at < endMs; at += EveryMs)
        {
            token.ThrowIfCancellationRequested();
            if (playing())
            {
                return new ClipLook(true, false, false, 0);
            }

            FrameVerdict? verdict;
            using (await Nitrate.Companion.Scanning.FileReading.Gate.EnterAsync(token).ConfigureAwait(false))
            {
                verdict = await LookAtAsync(path, at, hdr, token).ConfigureAwait(false);
            }

            if (verdict == null)
            {
                continue;
            }

            if (verdict.KeptOut)
            {
                return new ClipLook(false, true, false, 0, Why: WhyOf(verdict, at));
            }

            calm &= verdict.Calm;
            good.Add(verdict.Good);
        }

        return good.Count == 0
            ? new ClipLook(false, false, false, 0, "no frames could be read") // English on purpose: the server's log and the admin's task log only
            : new ClipLook(false, false, calm, good.Average());
    }

    /// <summary>Why [verdict] kept a frame at [ms] out, for the admin's overview: its likeliest kind, how sure, and where ("blood 0.62 at 12:04").</summary>
    public static string WhyOf(FrameVerdict verdict, long ms)
    {
        var top = verdict.Kinds.OrderByDescending(k => k.Value).FirstOrDefault();
        var alone = top.Key != null && top.Value >= (top.Key == "nudity" ? FrameJudge.NudityLimit : FrameJudge.KindLimit);
        var (kind, score) = alone ? (top.Key!, top.Value) : ("all together", verdict.Total);
        var at = TimeSpan.FromMilliseconds(ms);
        var time = at.TotalHours >= 1 ? at.ToString(@"h\:mm\:ss", System.Globalization.CultureInfo.InvariantCulture) : at.ToString(@"m\:ss", System.Globalization.CultureInfo.InvariantCulture);
        return kind + " " + score.ToString("0.00", System.Globalization.CultureInfo.InvariantCulture) + " at " + time; // English on purpose: the filter's own words for the admin, like the task log
    }
}
