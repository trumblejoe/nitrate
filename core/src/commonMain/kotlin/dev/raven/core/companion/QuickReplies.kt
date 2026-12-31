package dev.raven.core.companion

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem

/**
 * The chat's one-press chips for one title: [emojis] sent as reactions (the title's own first, then
 * the usual [QUICK_REACTIONS]) and [lines] sent as messages (its main characters' names, then
 * [QuickReplies.PHRASES]); [replies] is the whole list the replies button opens, by kind.
 */
data class QuickPicks(val emojis: List<String>, val lines: List<Words>, val replies: List<ReplyGroup> = QuickReplies.GROUPS) {
    companion object {
        /** Nothing known about the title: the usual reactions and phrases. */
        val PLAIN = QuickPicks(QUICK_REACTIONS, QuickReplies.PHRASES)
    }
}

/** How often the user has sent a quick reply, and when last. */
@kotlinx.serialization.Serializable
data class ReplyUse(val count: Int, val atMs: Long)

/** A page of the replies list, by its tab's name, and its lines, each sent as a message with one press. */
data class ReplyGroup(val name: Words, val lines: List<Words>)

/**
 * Quick replies for group chat, worked out on the device from what the server already said about
 * the title (cast roles, genres, tags, overview); nothing is sent anywhere to choose them.
 */
object QuickReplies {
    /** Short things people say while watching, one press each (original wording). */
    val PHRASES = listOf(
        words("quick_no_way"), words("quick_called_it"), words("quick_whos_that"), words("quick_wait_what"),
        words("quick_love_this"), words("quick_pause"), words("quick_ha"), words("quick_so_good"),
    )

    /**
     * What anyone says while watching, by kind, in the order offered (original wording). Every line is
     * about the story, its characters or the people watching, never how it was made (acting, casting,
     * stunts, effects, filming, sequels) or a verdict on it as a show (pacing, best scene, underrated):
     * that breaks the spell. The same goes for [SUITED].
     */
    val GROUPS: List<ReplyGroup> = listOf(
        ReplyGroup(words("quick_group_reactions"), listOf(
            words("quick_no_way"), words("quick_wait_what"), words("quick_called_it"),
            words("quick_ha"), words("quick_so_good"), words("quick_oh_no"),
            words("quick_finally"), words("quick_not_coming"), words("quick_close_one"),
            words("quick_wow"), words("quick_yes"), words("quick_ouch"),
            words("quick_cant_watch"),
            words("quick_whoa"), words("quick_no_no_no"), words("quick_unbelievable"),
            words("quick_goosebumps"), words("quick_speechless"), words("quick_about_time"),
            words("quick_that_hurt"), words("quick_hilarious"), words("quick_incredible"),
            words("quick_beautiful"),
        )),
        ReplyGroup(words("quick_group_answers"), listOf(
            words("quick_answer_yes"), words("quick_answer_no"), words("quick_maybe"),
            words("quick_same"), words("quick_me_too"), words("quick_exactly"),
            words("quick_youre_right"), words("quick_think_so"), words("quick_dont_think_so"),
            words("quick_no_idea"), words("quick_not_yet"), words("quick_wait_for_it"),
            words("quick_good_point"), words("quick_fair"), words("quick_thank_you"),
            words("quick_sorry"),
        )),
        ReplyGroup(words("quick_group_screen"), listOf(
            words("quick_run"), words("quick_look_out"), words("quick_dont_do_it"),
            words("quick_turn_around"), words("quick_hide"), words("quick_get_them"),
            words("quick_lets_go"), words("quick_fight_back"), words("quick_tell_them"),
            words("quick_pick_up_phone"), words("quick_say_something"), words("quick_leave"),
            words("quick_listen"), words("quick_you_can_do_it"),
        )),
        ReplyGroup(words("quick_group_questions"), listOf(
            words("quick_whos_that"), words("quick_what_happened"), words("quick_what_said"),
            words("quick_see_that"), words("quick_rooting_for"),
            words("quick_miss_something"), words("quick_what_next"),
            words("quick_which_one"), words("quick_why_do_that"), words("quick_where_is_this"),
            words("quick_is_it_a_dream"), words("quick_who_did_it"), words("quick_how_long_left"),
            words("quick_seen_before"), words("quick_are_they_ok"),
        )),
        ReplyGroup(words("quick_group_opinions"), listOf(
            words("quick_love_this"),
            words("quick_love_song"), words("quick_end_well"), words("quick_deserve_better"),
            words("quick_dont_trust_them"), words("quick_new_favorite"),

            words("quick_worst_plan"), words("quick_smart_move"),
            words("quick_best_character"), words("quick_suspicious"), words("quick_too_good"),
            words("quick_not_buying_it"),
        )),
        ReplyGroup(words("quick_group_teasing"), listOf(
            words("quick_you_jumped"), words("quick_told_you"), words("quick_nice_try"),
            words("quick_you_were_wrong"), words("quick_wrong_again"), words("quick_are_you_asleep"),
            words("quick_are_you_crying"), words("quick_stop_guessing"), words("quick_no_spoilers"),
            words("quick_put_phone_down"), words("quick_you_picked_this"), words("quick_my_pick_next"),
            words("quick_dont_look_away"), words("quick_thats_so_you"),
        )),
        ReplyGroup(words("quick_group_together"), listOf(
            words("quick_pause"), words("quick_back_in_a_minute"), words("quick_im_back"),
            words("quick_snacks"), words("quick_rewind"), words("quick_still_there"),
            words("quick_glad"),
            words("quick_ready"), words("quick_ready_when_you_are"), words("quick_one_second"),
            words("quick_volume"), words("quick_drink"), words("quick_phone_call"),
            words("quick_keep_going"), words("quick_subtitles"), words("quick_popcorn"),
            words("quick_wish_here"), words("quick_this_is_fun"),
        )),
        ReplyGroup(words("quick_group_ending"), listOf(
            words("quick_what_an_ending"), words("quick_cant_be_the_end"), words("quick_need_a_minute"),
            words("quick_what_did_you_think"), words("quick_ready_for_next"), words("quick_watch_again"),
            words("quick_good_night"),
            words("quick_ten_out_of_ten"), words("quick_one_more"), words("quick_same_time"),
            words("quick_loved_it"), words("quick_not_for_me"), words("quick_better_than_expected"),
            words("quick_so_sad"), words("quick_happy_ending"), words("quick_theories"),
            words("quick_too_late"),
        )),
    )

    /** What suits a kind of title: any of [genres] (its genres and tags, whole) brings [lines]. */
    internal class Suited(val genres: Set<String>, val lines: List<Words>)

    /** The most telling first: nearly everything is a drama. */
    internal val SUITED: List<Suited> = listOf(
        Suited(setOf("horror", "slasher", "haunted", "ghost", "zombie"), listOf(words("quick_go_in_there"), words("quick_behind_you"), words("quick_nope"), words("quick_not_looking"), words("quick_dont_split_up"), words("quick_lights_on"), words("quick_lights_off"), words("quick_no_sleep"))),
        Suited(setOf("mystery", "crime", "detective", "whodunit"), listOf(words("quick_know_who"), words("quick_thats_a_clue"), words("quick_all_along"), words("quick_lying"), words("quick_red_herring"), words("quick_motive"), words("quick_remember_that"), words("quick_too_obvious"))),
        Suited(setOf("romance", "romantic comedy", "love story"), listOf(words("quick_just_kiss"), words("quick_perfect_together"), words("quick_my_heart"), words("quick_dont_let_go"), words("quick_so_romantic"), words("quick_swoon"))),
        Suited(setOf("comedy", "sitcom", "parody", "stand-up"), listOf(words("quick_crying_laughing"), words("quick_that_got_me"), words("quick_classic"), words("quick_too_real"), words("quick_quoting_that"), words("quick_so_awkward"), words("quick_stealing_that"))),
        Suited(setOf("thriller", "suspense"), listOf(words("quick_so_tense"), words("quick_trust_nobody"), words("quick_hurry"), words("quick_heart_racing"), words("quick_holding_breath"), words("quick_double_cross"), words("quick_its_a_trap"))),
        Suited(setOf("action", "action & adventure", "adventure", "superhero", "martial arts", "war", "western"), listOf(words("quick_what_a_fight"), words("quick_survive_that"), words("quick_what_an_entrance"), words("quick_epic"), words("quick_right_behind_them"), words("quick_bad_day"))),
        Suited(setOf("science fiction", "sci-fi", "sci-fi & fantasy", "fantasy"), listOf(words("quick_brain_hurts"), words("quick_explain"), words("quick_want_one"), words("quick_would_you_go"), words("quick_what_a_world"))),
        Suited(setOf("family", "animation", "anime", "kids", "children"), listOf(words("quick_so_cute"), words("quick_grew_up"), words("quick_want_to_hug_it"), words("quick_favorite_song"), words("quick_so_wholesome"))),
        Suited(setOf("music", "musical", "concert"), listOf(words("quick_turn_it_up"), words("quick_sing_along"), words("quick_stuck_in_head"), words("quick_what_a_voice"), words("quick_dancing"), words("quick_see_live"))),
        Suited(setOf("sport", "sports"), listOf(words("quick_what_a_play"), words("quick_come_on"), words("quick_robbed"), words("quick_what_a_comeback"), words("quick_bad_call"), words("quick_underdogs"))),
        Suited(setOf("documentary", "history", "biography"), listOf(words("quick_didnt_know"), words("quick_really_true"), words("quick_look_up"), words("quick_fascinating"), words("quick_should_be_taught"))),
        Suited(setOf("drama"), listOf(words("quick_not_crying"), words("quick_hug_them"), words("quick_heavy"), words("quick_so_real"), words("quick_talk_to_each_other"), words("quick_pass_the_tissues"))),
    )

    /** How many kinds of title one draws its lines from. */
    const val MAX_SUITED = 3

    /** After how many of [GROUPS] the characters come. */
    private const val CHARACTERS_AFTER = 4

    /** How many characters have lines of their own. */
    private const val NAMED = 3

    /** The lines that suit [item] by its genres and tags (an episode's: its show's too). */
    fun suited(item: MediaItem, show: MediaItem? = null): List<Words> {
        val about = (item.genres + show?.genres.orEmpty() + item.tags + show?.tags.orEmpty()).map { it.trim().lowercase() }.toSet()
        return SUITED.filter { s -> s.genres.any { it in about } }.take(MAX_SUITED).flatMap { it.lines }
    }

    /**
     * Everything the replies list offers for [item]: "For this" (its leads' names, then what suits
     * its kind), then the usual ones by kind, with lines about its characters among them.
     */
    fun repliesFor(item: MediaItem, show: MediaItem? = null): List<ReplyGroup> {
        val names = names(item, show)
        val own = names.map { words("quick_name", it) } + suited(item, show)
        val about = names.take(NAMED).flatMap {
            listOf(words("quick_love_name", it), words("quick_dont_trust_name", it), words("quick_poor_name", it), words("quick_team_name", it), words("quick_careful_name", it),
                words("quick_go_name", it), words("quick_what_name_doing", it), words("quick_classic_name", it), words("quick_name_knows", it))
        }
        return (listOf(ReplyGroup(words("emoji_for_this"), own)) + GROUPS.take(CHARACTERS_AFTER) + ReplyGroup(words("quick_group_characters"), about) + GROUPS.drop(CHARACTERS_AFTER)).filter { it.lines.isNotEmpty() }
    }

    /** How many of the user's most used are offered: about what a TV shows without scrolling. */
    const val MAX_USED = 12

    /** A line as it's counted: its key, with whoever it names. */
    fun idOf(line: Words): String = (listOf(line.key) + line.args.map { it.toString() }).joinToString("|")

    private val EVERY: List<Words> by lazy { GROUPS.flatMap { it.lines } + SUITED.flatMap { it.lines } }

    /**
     * [picks] with the user's most used replies as the first page. One that suits another kind of
     * title is still theirs; one naming a character only comes up where that character is offered.
     */
    fun withMostUsed(picks: QuickPicks, used: Map<String, ReplyUse>): QuickPicks {
        if (used.isEmpty()) return picks
        val lines = (picks.replies.flatMap { it.lines } + EVERY).associateBy(::idOf)
        val most = used.entries.filter { it.key in lines }
            .sortedWith(compareByDescending<Map.Entry<String, ReplyUse>> { it.value.count }.thenByDescending { it.value.atMs })
            .take(MAX_USED).map { lines.getValue(it.key) }
        return if (most.isEmpty()) picks else picks.copy(replies = listOf(ReplyGroup(words("quick_group_most_used"), most)) + picks.replies)
    }

    /** [used] with [line] sent once more. At [HALVE_AT] every count is halved, so new favourites can overtake old ones. */
    fun used(used: Map<String, ReplyUse>, line: Words, nowMs: Long): Map<String, ReplyUse> {
        val id = idOf(line)
        val counted = used + (id to ReplyUse((used[id]?.count ?: 0) + 1, nowMs))
        return if (counted.getValue(id).count < HALVE_AT) counted
        else counted.mapValues { (_, u) -> u.copy(count = u.count / 2) }.filterValues { it.count > 0 }
    }

    private const val HALVE_AT = 40

    /** How many emojis the title adds at most, before the usual ones. */
    const val MAX_TITLE_EMOJIS = 4

    /** How many emojis show in all. */
    const val MAX_EMOJIS = 10

    /** How many of the cast count as the main cast (the server lists the leads first). */
    const val MAIN_CAST = 6

    /** How many characters' names are offered. */
    const val MAX_NAMES = 3

    /**
     * The chips for [item] ([show]: an episode's show, when loaded, for its cast, genres and tags;
     * an episode often has none of its own). Never on the thread that draws: screens show
     * [QuickPicks.PLAIN] until `AppContainer.quickPicksFlow` has them.
     */
    fun forTitle(item: MediaItem?, show: MediaItem? = null): QuickPicks {
        if (item == null) return QuickPicks.PLAIN
        val own = emojis(item, show)
        return QuickPicks(
            (own + QUICK_REACTIONS).distinct().take(MAX_EMOJIS),
            (names(item, show).map { words("quick_name", it) } + PHRASES).distinct(),
            repliesFor(item, show),
        )
    }

    /** The main characters' names, from the leads' roles ("Katniss Everdeen" → "Katniss"), at most [MAX_NAMES]. */
    fun names(item: MediaItem, show: MediaItem? = null): List<String> {
        val people = if (item.kind == ItemKind.EPISODE) show?.people.orEmpty() + item.people else item.people + show?.people.orEmpty()
        return people
            .filter { p -> p.type == null || p.type.equals("Actor", ignoreCase = true) }
            .filter { !it.role.isNullOrBlank() }
            .distinctBy { it.name }
            .take(MAIN_CAST)
            .mapNotNull { it.role?.let(::characterName) }
            .distinct()
            .take(MAX_NAMES)
    }

    private val SKIP_ROLES = setOf(
        "self", "himself", "herself", "themselves", "themself", "narrator", "voice", "voices", "host", "various", "additional voices",
        "extra", "cameo", "director", "writer", "producer", "unknown", "n/a", "na", "none", "guest", "presenter", "uncredited",
    )

    private val TITLES = setOf(
        "dr", "dr.", "doctor", "mr", "mr.", "mrs", "mrs.", "ms", "ms.", "miss", "captain", "capt", "capt.", "sir", "lady", "lord", "agent",
        "detective", "det", "det.", "officer", "sgt", "sgt.", "sergeant", "professor", "prof", "prof.", "uncle", "aunt", "auntie", "lt", "lt.",
        "lieutenant", "general", "gen.", "colonel", "col.", "major", "father", "sister", "brother", "mother", "judge", "coach", "nurse",
        "young", "old", "little", "older", "younger", "adult", "teen", "king", "queen", "prince", "princess", "chief", "commander", "special",
    )

    /**
     * What people would call a character from a credited role: its quoted nickname, else its first
     * name after any title ("Dr. Gregory House" → "Gregory", "Theodore 'Ted' Lasso" → "Ted"); a role
     * starting "The" stays whole when short ("The Doctor"). Null for no character: empty,
     * uncredited, "Himself", "Narrator", a numbered extra ("Guard #2").
     */
    fun characterName(role: String): String? {
        if (role.contains("uncredited", ignoreCase = true)) return null
        val bare = role.replace(IN_BRACKETS, " ").split('/', ',', ';', '|').first().split(" and ", " & ").first().trim()
        if (bare.isEmpty() || bare.any { it.isDigit() || it == '#' }) return null
        if (bare.lowercase() in SKIP_ROLES) return null
        NICKNAME.find(bare)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && ' ' !in it }?.let { return it }
        val words = bare.split(SPACES).map { it.trim('"', '“', '”', '\'', '’', '‘', ',', '.', ':', '-').ifEmpty { it } }.filter { it.isNotBlank() }
        if (words.isEmpty() || words.first().lowercase() in setOf("self", "himself", "herself")) return null
        if (words.first().lowercase() in setOf("the", "a") ) return bare.takeIf { words.size <= 3 && bare.length <= MAX_NAME }
        val rest = words.dropWhile { it.lowercase() in TITLES || it.lowercase().trimEnd('.') in TITLES }
        val name = (rest.firstOrNull() ?: words.joinToString(" ")).trimEnd('.', ',', '!', '?')
        return name.takeIf { n -> n.length in 2..MAX_NAME && n.any { it.isLetter() } && n.lowercase() !in SKIP_ROLES }
    }

    private val IN_BRACKETS by lazy { Regex("\\([^)]*\\)|\\[[^]]*]") }
    private val NICKNAME by lazy { Regex("[\"“”‘’']([^\"“”‘’']{2,})[\"“”‘’']") }
    private val SPACES by lazy { Regex("\\s+") }

    private const val MAX_NAME = 20

    /**
     * One row of the emoji table: any of [words] (a word, its plural with s/es, or several words in
     * a row) brings [emoji]; [genreOnly] words count only in genres and tags, never in the overview
     * ("action", "drama" are everywhere in overviews).
     */
    internal class Entry(val emoji: String, val words: List<String>, val genreOnly: Boolean = false) {
        /** [words] ready to look for, prepared once: doing it for every title held the TV's player up. */
        val phrases: List<Phrase> by lazy { words.map { Phrase(tokens(it)) } }
    }

    /** Words in a row, the last also as its plural. */
    internal class Phrase(private val parts: List<String>) {
        private val last = parts.last()
        private val plurals = setOf(last, last + "s", last + "es")

        /** Where in [words] it first appears, else null. */
        fun firstIn(words: List<String>): Int? = (0..words.size - parts.size).firstOrNull { i ->
            words[i + parts.lastIndex] in plurals && (0 until parts.lastIndex).all { words[i + it] == parts[it] }
        }
    }

    /** Curated: a title's words to an emoji that fits (original pairing, a few dozen). */
    internal val TABLE: List<Entry> = listOf(
        Entry("🏹", listOf("archery", "archer", "bow and arrow", "arrow", "crossbow")),
        Entry("🐉", listOf("dragon")),
        Entry("🚀", listOf("science fiction", "sci fi", "space", "spaceship", "starship", "astronaut", "galaxy", "planet", "rocket")),
        Entry("👽", listOf("alien", "extraterrestrial", "ufo")),
        Entry("👻", listOf("horror", "ghost", "haunted", "haunting", "poltergeist", "demon", "possessed")),
        Entry("🧟", listOf("zombie", "undead")),
        Entry("🧛", listOf("vampire", "dracula")),
        Entry("🪄", listOf("magic", "magical", "wizard", "witch", "sorcerer", "sorceress", "spell", "magician", "witchcraft")),
        Entry("💍", listOf("wedding", "bride", "groom", "marriage", "engagement", "proposal")),
        Entry("⚽", listOf("football", "soccer")),
        Entry("🏀", listOf("basketball")),
        Entry("⚾", listOf("baseball")),
        Entry("🥊", listOf("boxing", "boxer", "prizefight")),
        Entry("🦈", listOf("shark", "ocean", "underwater", "submarine", "sea")),
        Entry("🍳", listOf("cooking", "chef", "kitchen", "restaurant", "baking", "bakery", "cook")),
        Entry("🏎️", listOf("car race", "racing", "racer", "race car", "formula one", "nascar", "street race", "car")),
        Entry("💰", listOf("heist", "robbery", "bank robber", "thief", "thieves", "fortune", "money")),
        Entry("🔍", listOf("mystery", "detective", "murder", "investigation", "investigates", "sleuth", "whodunit")),
        Entry("🚓", listOf("police", "cop", "sheriff")),
        Entry("🎄", listOf("christmas", "santa", "xmas")),
        Entry("🎃", listOf("halloween", "pumpkin")),
        Entry("🐶", listOf("dog", "puppy")),
        Entry("🐱", listOf("cat", "kitten")),
        Entry("🦖", listOf("dinosaur", "jurassic", "t rex")),
        Entry("🤖", listOf("robot", "android", "cyborg", "artificial intelligence")),
        Entry("🏴‍☠️", listOf("pirate")),
        Entry("👑", listOf("king", "queen", "kingdom", "throne", "royal", "prince", "princess", "crown")),
        Entry("🎸", listOf("musical", "music", "band", "singer", "concert", "musician", "rock star", "song")),
        Entry("💃", listOf("dance", "dancer", "dancing", "ballet")),
        Entry("🎒", listOf("high school", "school", "college", "student", "teacher")),
        Entry("💕", listOf("romance", "romantic", "love story", "falls in love", "love")),
        Entry("🎖️", listOf("war", "soldier", "army", "military", "battlefield")),
        Entry("⚔️", listOf("sword", "samurai", "ninja", "knight", "swordsman")),
        Entry("🤠", listOf("western", "cowboy", "ranch", "outlaw", "horse")),
        Entry("🚂", listOf("train", "railway")),
        Entry("✈️", listOf("plane", "pilot", "airplane", "aircraft", "flight")),
        Entry("🦸", listOf("superhero", "superpowers", "superpower", "hero")),
        Entry("🕶️", listOf("spy", "spies", "espionage", "secret agent")),
        Entry("❄️", listOf("snow", "winter", "frozen", "arctic", "ice")),
        Entry("🏝️", listOf("island", "beach", "tropical")),
        Entry("👶", listOf("baby", "pregnant", "pregnancy")),
        Entry("💀", listOf("death", "skeleton", "killer", "serial killer")),
        Entry("💎", listOf("treasure", "diamond", "jewel")),
        Entry("🧪", listOf("scientist", "experiment", "laboratory", "chemistry")),
        Entry("🏥", listOf("hospital", "surgeon", "doctor", "medical")),
        Entry("⚖️", listOf("lawyer", "courtroom", "trial", "attorney", "legal")),
        Entry("🔒", listOf("prison", "jail", "inmate", "escape")),
        Entry("👹", listOf("monster", "creature", "beast")),
        Entry("🕷️", listOf("spider")),
        Entry("⏳", listOf("time travel", "time machine", "time loop")),
        Entry("🏕️", listOf("survival", "wilderness", "camping", "forest")),
        Entry("🎉", listOf("party", "birthday", "celebration")),
        Entry("🏔️", listOf("mountain", "climbing", "climber")),
        Entry("🌪️", listOf("tornado", "storm", "hurricane", "earthquake", "volcano", "disaster")),
        Entry("🏆", listOf("sport", "championship", "tournament", "olympics", "competition")),
        Entry("🗺️", listOf("adventure", "quest", "expedition")),
        Entry("💥", listOf("action"), genreOnly = true),
        Entry("📜", listOf("history", "historical"), genreOnly = true),
        Entry("🎥", listOf("documentary"), genreOnly = true),
        Entry("😬", listOf("thriller", "suspense"), genreOnly = true),
    )

    private val NOT_WORDS by lazy { Regex("[^\\p{L}\\p{N}]+") }

    private fun tokens(text: String): List<String> = text.lowercase().split(NOT_WORDS).filter { it.isNotEmpty() }

    /** Where in [words] any of [entry]'s words first appear (a word, or its plural), else null. */
    private fun firstAt(words: List<String>, entry: Entry): Int? =
        entry.phrases.mapNotNull { it.firstIn(words) }.minOrNull()

    /**
     * The title's own emojis (at most [MAX_TITLE_EMOJIS], none of the usual ones): from its tags
     * first (the most particular), then what its overview says, then its genres; each in the order
     * its words appear.
     */
    fun emojis(item: MediaItem, show: MediaItem? = null): List<String> {
        val sources = listOf(
            (item.tags + show?.tags.orEmpty()).joinToString(" . ") to true,
            listOfNotNull(item.overview, show?.overview).joinToString(" . ") to false,
            (item.genres + show?.genres.orEmpty()).joinToString(" . ") to true,
        )
        val found = mutableListOf<String>()
        for ((text, genreLike) in sources) {
            val words = tokens(text)
            if (words.isEmpty()) continue
            TABLE.filter { genreLike || !it.genreOnly }
                .mapNotNull { e -> firstAt(words, e)?.let { it to e.emoji } }
                .sortedBy { it.first }
                .forEach { (_, emoji) -> if (emoji !in found && emoji !in QUICK_REACTIONS) found += emoji }
        }
        return found.take(MAX_TITLE_EMOJIS)
    }
}
