namespace Nitrate.Companion.Mix;

/// <summary>
/// One 100 ms block of a title's sound: the voice (the centre channel of surround, the part both
/// sides share in stereo, the whole of mono) measured as the apps' Fuller dialogue measures it, and
/// loudness per ITU-R BS.1770 (K-weighted mean square) of the voice, of everything else and of the whole.
/// </summary>
/// <param name="VoiceMs">The voice's plain mean square.</param>
/// <param name="SpeechShare">How much of the voice lies in the speech band (a 1 kHz band-pass).</param>
/// <param name="LowMs">The voice's 100–250 Hz (a 160 Hz band-pass), mean square.</param>
/// <param name="MidMs">The voice's 500 Hz–2 kHz (a 1 kHz band-pass), mean square.</param>
/// <param name="VoiceK">The voice's loudness power (K-weighted, as the speakers play it).</param>
/// <param name="OthersK">Everything else's loudness power (fronts and surrounds with BS.1770's weights; stereo: the sides' difference).</param>
/// <param name="AllK">The whole sound's loudness power (the LFE left out, as BS.1770 does).</param>
public readonly record struct MixBlock(double VoiceMs, double SpeechShare, double LowMs, double MidMs, double VoiceK, double OthersK, double AllK);

/// <summary>
/// Measures decoded sound (48 kHz float, interleaved in FFmpeg's channel order: FL FR FC LFE, then
/// the surrounds) into <see cref="MixBlock"/>s, one per <see cref="BlockSeconds"/>. The filters are
/// the apps' own (core <c>FullerDialogue</c>), so what's measured here is what Fuller dialogue aims for.
/// </summary>
public sealed class MixMeter
{
    /// <summary>The rate the sound is decoded at.</summary>
    public const int Rate = 48_000;

    /// <summary>One block's length.</summary>
    public const double BlockSeconds = 0.1;

    private const int Centre = 2;
    private const int Lfe = 3;
    private readonly int _channels;
    private readonly int _blockFrames = (int)(Rate * BlockSeconds);
    private readonly Biquad _speech = Biquad.BandPass(Rate, 1_000, 0.7);
    private readonly Biquad _low = Biquad.BandPass(Rate, 160, 1.1);
    private readonly Biquad _mid = Biquad.BandPass(Rate, 1_000, 0.7);
    private readonly Biquad[] _shelf;
    private readonly Biquad[] _highPass;
    private readonly Biquad _voiceShelf = Biquad.KShelf();
    private readonly Biquad _voiceHighPass = Biquad.KHighPass();
    private readonly Biquad _sideShelf = Biquad.KShelf();
    private readonly Biquad _sideHighPass = Biquad.KHighPass();
    private int _frames;
    private double _voice, _speechSum, _lowSum, _midSum, _voiceK, _othersK, _allK;

    /// <summary>Initializes a new instance of the <see cref="MixMeter"/> class for sound of [channels] channels.</summary>
    public MixMeter(int channels)
    {
        _channels = Math.Max(1, channels);
        _shelf = Enumerable.Range(0, _channels).Select(_ => Biquad.KShelf()).ToArray();
        _highPass = Enumerable.Range(0, _channels).Select(_ => Biquad.KHighPass()).ToArray();
    }

    /// <summary>The blocks measured so far.</summary>
    public List<MixBlock> Blocks { get; } = new();

    /// <summary>The channel count measured.</summary>
    public int Channels => _channels;

    /// <summary>Measures whole frames of [samples]; a part frame at the end is ignored.</summary>
    public void Add(ReadOnlySpan<float> samples)
    {
        var frames = samples.Length / _channels;
        for (var f = 0; f < frames; f++)
        {
            var frame = samples.Slice(f * _channels, _channels);
            double voice;
            double side = 0;
            if (_channels >= 6)
            {
                voice = frame[Centre];
            }
            else if (_channels >= 2)
            {
                voice = (frame[0] + frame[1]) / 2.0;
                side = (frame[0] - frame[1]) / 2.0;
            }
            else
            {
                voice = frame[0];
            }

            var s = _speech.Run(voice);
            var lo = _low.Run(voice);
            var mid = _mid.Run(voice);
            _voice += voice * voice;
            _speechSum += s * s;
            _lowSum += lo * lo;
            _midSum += mid * mid;

            var all = 0.0;
            var others = 0.0;
            for (var c = 0; c < _channels; c++)
            {
                if (_channels >= 6 && c == Lfe)
                {
                    continue;
                }

                var k = _highPass[c].Run(_shelf[c].Run(frame[c]));
                var weight = _channels >= 6 && c > Lfe ? 1.41 : 1.0;
                all += weight * k * k;
                if (_channels >= 6 && c != Centre)
                {
                    others += weight * k * k;
                }
            }

            var kv = _voiceHighPass.Run(_voiceShelf.Run(voice));
            var ks = _sideHighPass.Run(_sideShelf.Run(side));
            // Stereo's voice and sides each sound from both speakers.
            var voiceK = _channels >= 6 || _channels == 1 ? kv * kv : 2 * kv * kv;
            if (_channels < 6)
            {
                others = 2 * ks * ks;
            }

            _voiceK += voiceK;
            _othersK += others;
            _allK += all;
            if (++_frames >= _blockFrames)
            {
                var n = (double)_frames;
                Blocks.Add(new MixBlock(_voice / n, _voice > 0 ? _speechSum / _voice : 0, _lowSum / n, _midSum / n, _voiceK / n, _othersK / n, _allK / n));
                _frames = 0;
                _voice = _speechSum = _lowSum = _midSum = _voiceK = _othersK = _allK = 0;
            }
        }
    }
}

/// <summary>A second-order filter (RBJ cookbook, and BS.1770's K-weighting at 48 kHz), one sample at a time.</summary>
internal sealed class Biquad
{
    private double _b0 = 1, _b1, _b2, _a1, _a2, _x1, _x2, _y1, _y2;

    /// <summary>A band-pass at [hz] of quality [q] (0 dB peak), as the apps' Fuller dialogue uses.</summary>
    public static Biquad BandPass(double rate, double hz, double q)
    {
        var w0 = 2 * Math.PI * hz / rate;
        var alpha = Math.Sin(w0) / (2 * q);
        var a0 = 1 + alpha;
        return new Biquad { _b0 = alpha / a0, _b1 = 0, _b2 = -alpha / a0, _a1 = -2 * Math.Cos(w0) / a0, _a2 = (1 - alpha) / a0 };
    }

    /// <summary>BS.1770's first stage at 48 kHz: the head's high shelf.</summary>
    public static Biquad KShelf() => new()
    {
        _b0 = 1.53512485958697, _b1 = -2.69169618940638, _b2 = 1.19839281085285, _a1 = -1.69065929318241, _a2 = 0.73248077421585,
    };

    /// <summary>BS.1770's second stage at 48 kHz: the low cut.</summary>
    public static Biquad KHighPass() => new()
    {
        _b0 = 1, _b1 = -2, _b2 = 1, _a1 = -1.99004745483398, _a2 = 0.99007225036621,
    };

    /// <summary>Filters one sample.</summary>
    public double Run(double x)
    {
        var y = (_b0 * x) + (_b1 * _x1) + (_b2 * _x2) - (_a1 * _y1) - (_a2 * _y2);
        _x2 = _x1;
        _x1 = x;
        _y2 = _y1;
        _y1 = y;
        return y;
    }
}
