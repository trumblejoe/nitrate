using System.Text.RegularExpressions;

namespace Nitrate.Companion.TrackFixes;

/// <summary>
/// Which language a subtitle line is written in, told from its common words and letters, for the
/// main subtitle languages. Used to keep only translated foreign lines: a forced track helps when the
/// full track gives a translation the viewer would otherwise miss ("We ride at dawn" under Spanish
/// speech), not when it shows the foreign words as spoken or only describes them (meant to be
/// understood by no one). Pure.
/// </summary>
public static partial class SubtitleLanguage
{
    /// <summary>Common short words, chosen so each mostly belongs to one of these languages (ISO 639-2).</summary>
    private static readonly Dictionary<string, HashSet<string>> Common = new()
    {
        ["eng"] = Words("the and you your what that this with have has was were are is it's i'm don't can't won't we he she they them there here where when why how who would should could will just know want going not but from my me our us his her him been about"),
        ["spa"] = Words("el la los las que qué es está estás y un una por para con pero muy sí yo tú usted nosotros ellos esto eso aquí allí cómo dónde cuándo porque también señor amigo bueno vamos tengo tiene hay del al"),
        ["fra"] = Words("le la les et est je tu vous nous ils elle une des du pas que qui quoi mais avec pour dans sur c'est ce cette oui non très bien ici où comment pourquoi monsieur madame suis sont avez"),
        ["deu"] = Words("der die das und ist ich du sie wir nicht ein eine mit auf für was wie warum hier dort ja nein sehr gut aber auch noch schon mein dein haben habe bin sind"),
        ["ita"] = Words("il lo la gli le che è sono io tu lui lei noi voi loro non una per con ma molto sì bene qui dove come perché anche questo quello ciao grazie signore"),
        ["por"] = Words("o os as que é não sim eu tu ele ela nós eles uma um com para mas muito bem aqui onde como porque também isso isto obrigado senhor você vocês"),
        ["nld"] = Words("de het een en is ik je jij wij zij niet met op voor wat hoe waarom hier daar ja nee heel goed maar ook nog mijn jouw hebben ben zijn"),
    };

    /// <summary>Letters and marks that belong to a language rather than to English.</summary>
    private static readonly Dictionary<string, string> Marks = new()
    {
        ["spa"] = "ñ¿¡",
        ["fra"] = "çœæ",
        ["deu"] = "ßäöü",
        ["por"] = "ãõ",
    };

    /// <summary>
    /// Whether <paramref name="text"/> reads as <paramref name="language"/> (ISO 639-2, "eng"):
    /// true, false (it reads as another of the known languages, or holds no words at all, only a
    /// description like "[speaking Spanish]"), or null when it can't be told (an unknown language, or
    /// a line with none of the common words of any).
    /// </summary>
    public static bool? ReadsAs(string text, string? language)
    {
        var plain = Bracketed().Replace(TrackPicking.Plain(text).Replace('\u2019', '\''), " ");
        var words = Word().Matches(plain.ToLowerInvariant()).Select(m => m.Value).ToList();
        if (words.Count == 0)
        {
            return false;
        }

        if (language == null || !Common.TryGetValue(language, out var own))
        {
            return null;
        }

        var ownHits = words.Count(own.Contains);
        var otherHits = Common.Where(c => c.Key != language).Select(c => words.Count(c.Value.Contains)).DefaultIfEmpty(0).Max();
        var marks = Marks.Where(m => m.Key != language).Sum(m => plain.Count(ch => m.Value.Contains(char.ToLowerInvariant(ch))));
        otherHits = Math.Max(otherHits, marks);
        if (ownHits == 0 && otherHits == 0)
        {
            return null;
        }

        return ownHits >= otherHits;
    }

    private static HashSet<string> Words(string list) => list.Split(' ', StringSplitOptions.RemoveEmptyEntries).ToHashSet(StringComparer.Ordinal);

    [GeneratedRegex(@"\[[^\]]*\]|\([^)]*\)")]
    private static partial Regex Bracketed();

    [GeneratedRegex(@"[\p{L}']+")]
    private static partial Regex Word();
}
