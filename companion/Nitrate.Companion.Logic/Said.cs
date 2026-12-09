using System.Globalization;

namespace Nitrate.Companion;

/// <summary>
/// Why the Companion refused something, as the apps put it into their own language: a
/// <see cref="Code"/> (the apps' shared strings entry <c>srv_&lt;code&gt;</c>), the values that go
/// into its placeholders (<see cref="Args"/>, in order), and the same in English
/// (<see cref="English"/>) for logs, the Companion's own pages and apps that don't know the code.
/// Codes are kept in step with the apps' strings by core's <c>CompanionRefusalsTest</c>.
/// </summary>
public sealed record Said(string Code, string English, IReadOnlyList<string> Args)
{
    /// <summary>Gets sentences that follow this one (each a Said), shown after it; empty for most.</summary>
    public IReadOnlyList<Said> More { get; init; } = [];

    /// <summary>This, followed by <paramref name="more"/> (its English too).</summary>
    /// <param name="more">The sentences that follow.</param>
    /// <returns>The longer Said.</returns>
    public Said Then(IReadOnlyList<Said> more) =>
        more.Count == 0 ? this : this with { English = string.Join(" ", new[] { English }.Concat(more.Select(m => m.English))), More = More.Concat(more).ToList() };

    /// <summary>A refusal with code <paramref name="code"/>, its English, and the values for its placeholders.</summary>
    /// <param name="code">The apps' strings entry, without its <c>srv_</c> prefix.</param>
    /// <param name="english">The sentence in English, values already in it.</param>
    /// <param name="args">The values for the entry's placeholders, in order (names and numbers, never English).</param>
    /// <returns>The refusal.</returns>
    public static Said It(string code, string english, params object?[] args) =>
        new(code, english, args.Select(a => Convert.ToString(a, CultureInfo.InvariantCulture) ?? string.Empty).ToList());

    /// <summary>Gets the body sent to the apps when this is a refusal (a Said inside an answer is sent as itself).</summary>
    [System.Text.Json.Serialization.JsonIgnore]
    public Refusal Body => new(Code, Args, English) { More = More };

    /// <inheritdoc/>
    public override string ToString() => English;
}

/// <summary>A refusal as the apps receive it (the body of a 4xx/5xx answer).</summary>
/// <param name="Code">The apps' strings entry, without its <c>srv_</c> prefix.</param>
/// <param name="Args">The values for its placeholders.</param>
/// <param name="Message">The same in English.</param>
public sealed record Refusal(string Code, IReadOnlyList<string> Args, string Message)
{
    /// <summary>Gets sentences that follow it (<see cref="Said.More"/>).</summary>
    public IReadOnlyList<Said> More { get; init; } = [];
}

/// <summary>A refusal that says why in <see cref="Said"/>; its message is the English.</summary>
public class SaidException : Exception
{
    /// <summary>Initializes a new instance of the <see cref="SaidException"/> class.</summary>
    /// <param name="said">Why.</param>
    public SaidException(Said said)
        : base(said.English) => Said = said;

    /// <summary>Gets why, for the apps.</summary>
    public Said Said { get; }
}
