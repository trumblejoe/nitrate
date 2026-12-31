using System.Text.RegularExpressions;

namespace Raven.Companion.Replies;

/// <summary>What a title's quick replies are chosen from, besides its people.</summary>
public sealed record TitleWords(string? Overview, IReadOnlyList<string> Tags, IReadOnlyList<string> Genres);

/// <summary>A credited person: their name, what they did (Jellyfin's kind) and whom they play.</summary>
public sealed record Credited(string Name, string Kind, string? Role);

/// <summary>
/// How a title's own quick replies are chosen for its chat (the apps word and show them, core
/// <c>companion/QuickReplies</c>): emojis from its words, its main characters' names, and the kinds
/// of title it is. Pure; <see cref="TitleReplies"/> keeps what comes of it.
/// </summary>
public static partial class ReplyRules
{
    /// <summary>Raise it when anything here changes, so every title is worked out again.</summary>
    public const int Version = 1;

    /// <summary>How many emojis are kept for a title: more than the apps show, as they leave out their usual ones.</summary>
    public const int MaxEmojis = 8;

    /// <summary>How many of the cast count as the main cast (the leads come first).</summary>
    public const int MainCast = 6;

    /// <summary>How many characters' names are offered.</summary>
    public const int MaxNames = 3;

    private const int MaxName = 20;

    /// <summary>
    /// The title's emojis: from its tags first (the most particular), then what its overview says,
    /// then its genres; each in the order its words appear. An <paramref name="episode"/>'s overview
    /// leads, and never brings one that gives its story away (a death, a birth).
    /// </summary>
    public static IReadOnlyList<string> Emojis(TitleWords title, bool episode)
    {
        var overview = Found(Tokens(title.Overview), e => !e.GenreOnly && !(episode && e.Tells));
        var tags = Found(Tokens(string.Join(" . ", title.Tags)), _ => true);
        var genres = Found(Tokens(string.Join(" . ", title.Genres)), _ => true);
        return (episode ? overview.Concat(tags) : tags.Concat(overview)).Concat(genres).Distinct().Take(MaxEmojis).ToList();
    }

    /// <summary>The kinds of title it is, by its genres and tags, the most telling first (the apps have lines for each).</summary>
    public static IReadOnlyList<string> Kinds(TitleWords title)
    {
        var about = title.Genres.Concat(title.Tags).Select(g => g.Trim().ToLowerInvariant()).ToHashSet();
        return Suited.Where(s => s.Genres.Any(about.Contains)).Select(s => s.Kind).ToList();
    }

    /// <summary>The main characters' names, from the leads' roles ("Katniss Everdeen": "Katniss"); guest stars and crew left out.</summary>
    public static IReadOnlyList<string> Names(IEnumerable<Credited> people) => people
        .Where(p => p.Kind.Equals("Actor", StringComparison.OrdinalIgnoreCase) && !string.IsNullOrWhiteSpace(p.Role))
        .DistinctBy(p => p.Name).Take(MainCast)
        .Select(p => CharacterName(p.Role!)).OfType<string>().Distinct().Take(MaxNames).ToList();

    /// <summary>
    /// What people would call a character from a credited role: its quoted nickname, else its first
    /// name after any title ("Dr. Gregory House": "Gregory", "Theodore 'Ted' Lasso": "Ted"); a role
    /// starting "The" stays whole when short ("The Doctor"). Null for no character: empty,
    /// uncredited, "Himself", "Narrator", a numbered extra ("Guard #2").
    /// </summary>
    public static string? CharacterName(string role)
    {
        if (role.Contains("uncredited", StringComparison.OrdinalIgnoreCase))
        {
            return null;
        }

        var bare = InBrackets().Replace(role, " ").Split('/', ',', ';', '|')[0].Split([" and ", " & "], StringSplitOptions.None)[0].Trim();
        if (bare.Length == 0 || bare.Any(c => char.IsDigit(c) || c == '#') || SkipRoles.Contains(bare.ToLowerInvariant()))
        {
            return null;
        }

        if (Nickname().Match(bare) is { Success: true } nick && nick.Groups[1].Value.Trim() is { Length: > 0 } called && !called.Contains(' ', StringComparison.Ordinal))
        {
            return called;
        }

        var words = bare.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries)
            .Select(w => w.Trim('"', '“', '”', '\'', '’', '‘', ',', '.', ':', '-') is { Length: > 0 } trimmed ? trimmed : w).ToList();
        if (words.Count == 0 || words[0].ToLowerInvariant() is "self" or "himself" or "herself")
        {
            return null;
        }

        if (words[0].ToLowerInvariant() is "the" or "a")
        {
            return words.Count <= 3 && bare.Length <= MaxName ? bare : null;
        }

        var name = (words.SkipWhile(w => Titles.Contains(w.ToLowerInvariant())).FirstOrDefault() ?? string.Join(' ', words)).TrimEnd('.', ',', '!', '?');
        return name.Length is >= 2 and <= MaxName && name.Any(char.IsLetter) && !SkipRoles.Contains(name.ToLowerInvariant()) ? name : null;
    }

    private static List<string> Tokens(string? text) => string.IsNullOrEmpty(text) ? [] : NotWords().Split(text.ToLowerInvariant()).Where(w => w.Length > 0).ToList();

    private static IEnumerable<string> Found(List<string> words, Func<Entry, bool> counts) => words.Count == 0 ? [] : Table
        .Where(counts).Select(e => (e.Emoji, At: e.FirstIn(words))).Where(f => f.At >= 0).OrderBy(f => f.At).Select(f => f.Emoji).ToList();

    [GeneratedRegex(@"[^\p{L}\p{N}]+")]
    private static partial Regex NotWords();

    [GeneratedRegex(@"\([^)]*\)|\[[^\]]*\]")]
    private static partial Regex InBrackets();

    [GeneratedRegex("[\"“”‘’']([^\"“”‘’']{2,})[\"“”‘’']")]
    private static partial Regex Nickname();

    /// <summary>
    /// One row of the table: any of <paramref name="Words"/> (a word, its plural with s/es, or several
    /// words in a row) brings <paramref name="Emoji"/>. <paramref name="GenreOnly"/> words count only in
    /// genres and tags ("action", "drama" are everywhere in overviews); one that <paramref name="Tells"/>
    /// is never taken from an episode's overview, where it could give the story away.
    /// </summary>
    public sealed record Entry(string Emoji, string[] Words, bool GenreOnly = false, bool Tells = false)
    {
        private readonly string[][] _phrases = Words.Select(w => w.Split(' ')).ToArray();

        /// <summary>Where in <paramref name="said"/> any of its words first appear, or -1.</summary>
        public int FirstIn(List<string> said)
        {
            var first = -1;
            foreach (var parts in _phrases)
            {
                for (var i = 0; i <= said.Count - parts.Length && (first < 0 || i < first); i++)
                {
                    if (Here(said, i, parts))
                    {
                        first = i;
                    }
                }
            }

            return first;
        }

        private static bool Here(List<string> said, int at, string[] parts)
        {
            for (var j = 0; j < parts.Length - 1; j++)
            {
                if (said[at + j] != parts[j])
                {
                    return false;
                }
            }

            var (last, w) = (parts[^1], said[at + parts.Length - 1]);
            return w.StartsWith(last, StringComparison.Ordinal) && w[last.Length..] is "" or "s" or "es";
        }
    }

    private static readonly HashSet<string> SkipRoles =
    [
        "self", "himself", "herself", "themselves", "themself", "narrator", "voice", "voices", "host", "various", "additional voices",
        "extra", "cameo", "director", "writer", "producer", "unknown", "n/a", "na", "none", "guest", "presenter", "uncredited",
    ];

    private static readonly HashSet<string> Titles =
    [
        "dr", "dr.", "doctor", "mr", "mr.", "mrs", "mrs.", "ms", "ms.", "miss", "captain", "capt", "capt.", "sir", "lady", "lord", "agent",
        "detective", "det", "det.", "officer", "sgt", "sgt.", "sergeant", "professor", "prof", "prof.", "uncle", "aunt", "auntie", "lt", "lt.",
        "lieutenant", "general", "gen.", "colonel", "col.", "major", "father", "sister", "brother", "mother", "judge", "coach", "nurse",
        "young", "old", "little", "older", "younger", "adult", "teen", "king", "queen", "prince", "princess", "chief", "commander", "special",
    ];

    /// <summary>The most telling first: nearly everything is a drama. The apps know the kinds by these names: never change one.</summary>
    private static readonly (string Kind, string[] Genres)[] Suited =
    [
        ("horror", ["horror", "slasher", "haunted", "ghost", "zombie"]),
        ("mystery", ["mystery", "crime", "detective", "whodunit"]),
        ("romance", ["romance", "romantic comedy", "love story"]),
        ("comedy", ["comedy", "sitcom", "parody", "stand-up"]),
        ("thriller", ["thriller", "suspense"]),
        ("action", ["action", "action & adventure", "adventure", "superhero", "martial arts", "war", "western"]),
        ("scifi", ["science fiction", "sci-fi", "sci-fi & fantasy", "fantasy"]),
        ("family", ["family", "animation", "anime", "kids", "children"]),
        ("music", ["music", "musical", "concert"]),
        ("sport", ["sport", "sports"]),
        ("documentary", ["documentary", "history", "biography"]),
        ("drama", ["drama"]),
    ];

    /// <summary>Curated: a title's words to an emoji that fits (original pairing, a few dozen).</summary>
    public static readonly IReadOnlyList<Entry> Table =
    [
        new("🏹", ["archery", "archer", "bow and arrow", "arrow", "crossbow"]),
        new("🐉", ["dragon"]),
        new("🚀", ["science fiction", "sci fi", "space", "spaceship", "starship", "astronaut", "galaxy", "planet", "rocket"]),
        new("👽", ["alien", "extraterrestrial", "ufo"]),
        new("👻", ["horror", "ghost", "haunted", "haunting", "poltergeist", "demon", "possessed"]),
        new("🧟", ["zombie", "undead"]),
        new("🧛", ["vampire", "dracula"]),
        new("🪄", ["magic", "magical", "wizard", "witch", "sorcerer", "sorceress", "spell", "magician", "witchcraft"]),
        new("💍", ["wedding", "bride", "groom", "marriage", "engagement", "proposal"]),
        new("⚽", ["football", "soccer"]),
        new("🏀", ["basketball"]),
        new("⚾", ["baseball"]),
        new("🥊", ["boxing", "boxer", "prizefight"]),
        new("🦈", ["shark", "ocean", "underwater", "submarine", "sea"]),
        new("🍳", ["cooking", "chef", "kitchen", "restaurant", "baking", "bakery", "cook"]),
        new("🏎️", ["car race", "racing", "racer", "race car", "formula one", "nascar", "street race", "car"]),
        new("💰", ["heist", "robbery", "bank robber", "thief", "thieves", "fortune", "money"]),
        new("🔍", ["mystery", "detective", "murder", "investigation", "investigates", "sleuth", "whodunit"]),
        new("🚓", ["police", "cop", "sheriff"]),
        new("🎄", ["christmas", "santa", "xmas"]),
        new("🎃", ["halloween", "pumpkin"]),
        new("🐶", ["dog", "puppy"]),
        new("🐱", ["cat", "kitten"]),
        new("🦖", ["dinosaur", "jurassic", "t rex"]),
        new("🤖", ["robot", "android", "cyborg", "artificial intelligence"]),
        new("🏴‍☠️", ["pirate"]),
        new("👑", ["king", "queen", "kingdom", "throne", "royal", "prince", "princess", "crown"]),
        new("🎸", ["musical", "music", "band", "singer", "concert", "musician", "rock star", "song"]),
        new("💃", ["dance", "dancer", "dancing", "ballet"]),
        new("🎒", ["high school", "school", "college", "student", "teacher"]),
        new("💕", ["romance", "romantic", "love story", "falls in love", "love"]),
        new("🎖️", ["war", "soldier", "army", "military", "battlefield"]),
        new("⚔️", ["sword", "samurai", "ninja", "knight", "swordsman"]),
        new("🤠", ["western", "cowboy", "ranch", "outlaw", "horse"]),
        new("🚂", ["train", "railway"]),
        new("✈️", ["plane", "pilot", "airplane", "aircraft", "flight"]),
        new("🦸", ["superhero", "superpowers", "superpower", "hero"]),
        new("🕶️", ["spy", "spies", "espionage", "secret agent"]),
        new("❄️", ["snow", "winter", "frozen", "arctic", "ice"]),
        new("🏝️", ["island", "beach", "tropical"]),
        new("👶", ["baby", "pregnant", "pregnancy"], Tells: true),
        new("💀", ["death", "skeleton", "killer", "serial killer"], Tells: true),
        new("💎", ["treasure", "diamond", "jewel"]),
        new("🧪", ["scientist", "experiment", "laboratory", "chemistry"]),
        new("🏥", ["hospital", "surgeon", "doctor", "medical"]),
        new("⚖️", ["lawyer", "courtroom", "trial", "attorney", "legal"]),
        new("🔒", ["prison", "jail", "inmate", "escape"]),
        new("👹", ["monster", "creature", "beast"]),
        new("🕷️", ["spider"]),
        new("⏳", ["time travel", "time machine", "time loop"]),
        new("🏕️", ["survival", "wilderness", "camping", "forest"]),
        new("🎉", ["party", "birthday", "celebration"]),
        new("🏔️", ["mountain", "climbing", "climber"]),
        new("🌪️", ["tornado", "storm", "hurricane", "earthquake", "volcano", "disaster"]),
        new("🏆", ["sport", "championship", "tournament", "olympics", "competition"]),
        new("🗺️", ["adventure", "quest", "expedition"]),
        new("💥", ["action"], GenreOnly: true),
        new("📜", ["history", "historical"], GenreOnly: true),
        new("🎥", ["documentary"], GenreOnly: true),
        new("😬", ["thriller", "suspense"], GenreOnly: true),
    ];
}
