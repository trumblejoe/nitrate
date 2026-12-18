using System.Text.Json;

namespace Nitrate.Companion.Clips;

/// <summary>What a frame shows, as the clip pipeline judges it.</summary>
/// <param name="KeptOut">Whether it may not appear in any clip or cutout (violence or nudity).</param>
/// <param name="Total">How likely it shows any of what's kept out (0 to 1).</param>
/// <param name="Kinds">That by kind: blood, weapon, fight, nudity.</param>
/// <param name="Good">How much it looks like a moment worth showing (0 to 1), against black frames, credits and blur.</param>
public sealed record FrameVerdict(bool KeptOut, double Total, IReadOnlyDictionary<string, double> Kinds, double Good)
{
    /// <summary>Whether it's calm enough for a child's profile (the apps ask for calm clips there).</summary>
    public bool Calm => !KeptOut && Total < FrameJudge.CalmLimit;
}

/// <summary>
/// The clip pipeline's judge: compares a frame's CLIP vector (the shell's <see cref="Hosting.ISeeing"/>)
/// with written descriptions turned into vectors once by <c>tools/clip-prompts.py</c>
/// (<c>Clips/prompts.json</c>): what keeps a frame out of every clip and cutout (blood, weapons
/// used against someone, fights, nudity) against what ordinary frames look like (and, for weapons
/// alone, a weapon held, aimed or fired with no one hit: an archer drawing a bow is fine), and what a good moment
/// looks like against black frames, credits and blur. Strict: a frame is kept out when any kind is
/// likely, or all of them together are; a tense but harmless frame is sometimes kept out too.
/// </summary>
public sealed class FrameJudge
{
    /// <summary>A kind (blood, weapon, fight) this likely keeps a frame out.</summary>
    public const double KindLimit = 0.4;

    /// <summary>Nudity this likely keeps a frame out (stricter than the others).</summary>
    public const double NudityLimit = 0.35;

    /// <summary>All kinds together this likely keep a frame out.</summary>
    public const double TotalLimit = 0.65;

    /// <summary>A clip whose frames all stay under this is calm enough for a child's profile.</summary>
    public const double CalmLimit = 0.45;

    // CLIP's own scale for comparing a picture with descriptions.
    private const float Scale = 100f;

    private static readonly Lazy<FrameJudge> Loaded = new(() =>
    {
        using var stream = typeof(FrameJudge).Assembly.GetManifestResourceStream("Nitrate.Companion.Clips.prompts.json")
            ?? throw new InvalidOperationException("The clip pipeline's descriptions are missing from the logic."); // English on purpose: a build fault, for the log
        return new FrameJudge(stream);
    });

    private readonly List<(string Group, float[] Vector)> _filter = new();
    private readonly List<(bool Good, float[] Vector)> _moments = new();

    /// <summary>Initializes a new instance of the <see cref="FrameJudge"/> class from a descriptions file (<c>prompts.json</c>).</summary>
    public FrameJudge(Stream prompts)
    {
        using var doc = JsonDocument.Parse(prompts);
        foreach (var group in doc.RootElement.GetProperty("groups").EnumerateObject())
        {
            foreach (var item in group.Value.EnumerateArray())
            {
                var bytes = Convert.FromBase64String(item.GetProperty("vector").GetString() ?? string.Empty);
                var vector = new float[bytes.Length / 4];
                Buffer.BlockCopy(bytes, 0, vector, 0, vector.Length * 4);
                if (group.Name.StartsWith("unsafe:", StringComparison.Ordinal) || group.Name == "safe" || group.Name.StartsWith("safe:", StringComparison.Ordinal))
                {
                    _filter.Add((group.Name, vector));
                }
                else if (group.Name is "good" or "bad")
                {
                    _moments.Add((group.Name == "good", vector));
                }
            }
        }
    }

    /// <summary>The descriptions shipped with the logic.</summary>
    public static FrameJudge Shared => Loaded.Value;

    /// <summary>The kinds kept out, by name.</summary>
    public IReadOnlyList<string> Kinds => _filter.Select(f => f.Group).Where(g => g.StartsWith("unsafe:", StringComparison.Ordinal)).Distinct().Select(g => g["unsafe:".Length..]).ToList();

    /// <summary>Judges a frame by its CLIP vector (unit length).</summary>
    public FrameVerdict Judge(float[] picture)
    {
        var scores = _filter.Select(f => Dot(f.Vector, picture)).ToArray();
        var kinds = new Dictionary<string, double>();
        foreach (var kind in Kinds)
        {
            // Each kind weighed against every description, except nudity, which leaves out what's said about
            // weapons: a bow in the picture must never lessen what's said about a naked person holding it.
            var counted = Enumerable.Range(0, _filter.Count)
                .Where(i => kind != "nudity" || !_filter[i].Group.EndsWith(":weapon", StringComparison.Ordinal))
                .ToList();
            var odds = Softmax(counted.Select(i => scores[i]).ToArray());
            kinds[kind] = counted.Select((i, n) => _filter[i].Group == "unsafe:" + kind ? odds[n] : 0).Sum();
        }

        var total = kinds.Values.Sum();
        var keptOut = total >= TotalLimit || kinds.Any(k => k.Value >= (k.Key == "nudity" ? NudityLimit : KindLimit));
        var moments = Softmax(_moments.Select(m => Dot(m.Vector, picture)).ToArray());
        var good = _moments.Select((m, i) => m.Good ? moments[i] : 0).Sum();
        return new FrameVerdict(keptOut, total, kinds, good);
    }

    private static float Dot(float[] a, float[] b)
    {
        var sum = 0f;
        for (var i = 0; i < Math.Min(a.Length, b.Length); i++)
        {
            sum += a[i] * b[i];
        }

        return sum * Scale;
    }

    private static double[] Softmax(float[] logits)
    {
        if (logits.Length == 0)
        {
            return Array.Empty<double>();
        }

        var max = logits.Max();
        var e = logits.Select(l => Math.Exp(l - max)).ToArray();
        var sum = e.Sum();
        return e.Select(x => x / sum).ToArray();
    }
}
