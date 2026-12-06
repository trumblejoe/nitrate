namespace Nitrate.Companion.TrackFixes;

/// <summary>
/// Keeps only the stretches of a decoded audio stream that are wanted (the moments under subtitle
/// lines), side by side in one array, as the samples go past once from start to end. Pure.
/// </summary>
public sealed class AudioCollector
{
    private readonly (int Start, int End)[] _wanted;
    private readonly int[] _offsets;
    private readonly int _last;

    private AudioCollector((int Start, int End)[] wanted)
    {
        _wanted = wanted;
        _offsets = new int[wanted.Length];
        var total = 0;
        for (var i = 0; i < wanted.Length; i++)
        {
            _offsets[i] = total;
            total += wanted[i].End - wanted[i].Start;
        }

        Samples = new float[total];
        _last = wanted.Length == 0 ? 0 : wanted.Max(w => w.End);
    }

    /// <summary>Gets the wanted stretches' samples, one after another in the order asked for.</summary>
    public float[] Samples { get; }

    /// <summary>Gets where each wanted stretch now sits in <see cref="Samples"/> (start and end offsets), in the order asked for.</summary>
    public IReadOnlyList<(int Start, int End)> Stretches => _wanted.Select((w, i) => (_offsets[i], _offsets[i] + (w.End - w.Start))).ToList();

    /// <summary>A collector for these stretches (sample offsets in the stream; empty or backwards ones count as empty).</summary>
    public static AudioCollector For(IReadOnlyList<(int Start, int End)> wanted) =>
        new(wanted.Select(w => (Math.Max(0, w.Start), Math.Max(Math.Max(0, w.Start), w.End))).ToArray());

    /// <summary>Takes the samples starting at stream offset <paramref name="position"/>.</summary>
    public void Add(long position, ReadOnlySpan<float> samples)
    {
        var end = position + samples.Length;
        for (var i = 0; i < _wanted.Length; i++)
        {
            var (start, stop) = _wanted[i];
            var from = Math.Max(start, position);
            var to = Math.Min(stop, end);
            if (to <= from)
            {
                continue;
            }

            samples.Slice((int)(from - position), (int)(to - from)).CopyTo(Samples.AsSpan(_offsets[i] + (int)(from - start)));
        }
    }

    /// <summary>Whether every wanted stretch has gone past by stream offset <paramref name="position"/>.</summary>
    public bool Done(long position) => position >= _last;
}
