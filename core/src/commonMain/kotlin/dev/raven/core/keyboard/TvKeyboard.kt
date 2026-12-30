package dev.raven.core.keyboard

/** What a text box takes, which decides the keys Raven's own TV keyboard offers for it. */
enum class KeyboardKind { TEXT, ADDRESS, PASSWORD }

/** The keys in view. */
enum class KeyPage { LETTERS, SYMBOLS, ACCENTS }

/** Capitals: for one letter, or until switched off. */
enum class Shift {
    OFF, ONCE, LOCKED;

    /** What a press of the Shift key makes of it. */
    fun next(): Shift = entries[(ordinal + 1) % entries.size]

    /** After a character: capitals for one letter are used up. */
    fun used(): Shift = if (this == ONCE) OFF else this
}

/** When a box starts words with capitals by itself. */
enum class Capitals {
    NONE, WORDS, SENTENCES;

    /** Whether what's typed after [before] starts with a capital. */
    fun dueAfter(before: String): Boolean = when (this) {
        NONE -> false
        WORDS -> before.isEmpty() || before.last().isWhitespace()
        SENTENCES -> before.isBlank() || before.last().isWhitespace() && before.trimEnd().last() in ".!?"
    }
}

/** What's in the box and where the next character goes ([caret], from 0 to the text's length). */
data class Typed(val text: String, val caret: Int = text.length) {
    val before: String get() = text.substring(0, caret)

    fun insert(s: String) = Typed(before + s + text.substring(caret), caret + s.length)

    /** The character before the caret goes (both halves of one outside the basic plane). */
    fun delete(): Typed {
        val by = step(-1)
        return if (by == 0) this else Typed(text.removeRange(caret - by, caret), caret - by)
    }

    fun left() = copy(caret = caret - step(-1))
    fun right() = copy(caret = caret + step(1))
    fun start() = copy(caret = 0)
    fun end() = copy(caret = text.length)

    /**
     * The same box after its page kept [now] instead of what was typed: cut to its length, the caret
     * stays; replaced (typed on a phone's remote), it goes to the end.
     */
    fun became(now: String): Typed = if (now == text) this else if (text.startsWith(now)) Typed(now, minOf(caret, now.length)) else Typed(now)

    private fun step(way: Int): Int = when {
        way < 0 && caret == 0 || way > 0 && caret == text.length -> 0
        way < 0 && caret > 1 && text[caret - 1].isLowSurrogate() && text[caret - 2].isHighSurrogate() -> 2
        way > 0 && caret + 1 < text.length && text[caret].isHighSurrogate() && text[caret + 1].isLowSurrogate() -> 2
        else -> 1
    }
}

/** One key: what it does, and how wide it is beside the others in its row (a letter is 1). */
sealed interface TvKey {
    val width: Float get() = 1f

    data class Type(val text: String, override val width: Float = 1f) : TvKey
    data class Space(override val width: Float) : TvKey
    data class Delete(override val width: Float) : TvKey
    data class Done(override val width: Float) : TvKey
    data class Show(override val width: Float) : TvKey

    /** To [to], or back to the letters when it's open. */
    data class Page(val to: KeyPage, override val width: Float = 1f) : TvKey
    data object Shift : TvKey
    data object Left : TvKey
    data object Right : TvKey
}

/**
 * Raven's own keyboard on TV, in place of the system's (which covers the page and can't be restyled):
 * a panel of four short rows with the numbers beside the letters, and on Search a single line of
 * letters. Only what the keys are; the TV app draws them (`ui/keyboard`).
 */
object TvKeyboard {
    /** Every row of the panel is this wide, so the keys stand in columns. */
    const val COLUMNS = 13f

    private val DIGITS = listOf("123", "456", "789")
    private val LETTERS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val SYMBOLS = listOf("!@#$%&*()_", "-+=/\\:;\"?~", "[]{}<>|^`€")
    private val ACCENTS = listOf("àáâäãåæçèé", "êëìíîïñòóô", "öõøœùúûüß")

    /** The panel's rows, top to bottom. Every page has as many keys in each place, so focus stays where it is as they change. */
    fun rows(kind: KeyboardKind, page: KeyPage, shift: Shift = Shift.OFF): List<List<TvKey>> {
        fun keys(s: String) = s.map { TvKey.Type(if (shift == Shift.OFF) it.toString() else capital(it)) }
        fun plain(s: String) = s.map { TvKey.Type(it.toString()) }
        val address = kind == KeyboardKind.ADDRESS
        val main: List<List<TvKey>> = when (page) {
            KeyPage.LETTERS -> listOf(
                keys(LETTERS[0]),
                keys(LETTERS[1]) + plain(if (address) "-" else "'"),
                // An address has no capitals: its colon is there instead.
                (if (address) plain(":") else listOf(TvKey.Shift)) + keys(LETTERS[2]) + plain(if (address) "/." else ",."),
            )
            KeyPage.SYMBOLS -> SYMBOLS.map(::plain)
            KeyPage.ACCENTS -> listOf(keys(ACCENTS[0]), keys(ACCENTS[1]), listOf(TvKey.Shift) + keys(ACCENTS[2]))
        }
        val middle: List<TvKey> = when (kind) {
            KeyboardKind.TEXT -> listOf(TvKey.Space(4f))
            KeyboardKind.PASSWORD -> listOf(TvKey.Space(2f), TvKey.Show(2f))
            KeyboardKind.ADDRESS -> listOf(TvKey.Type("http://", 2f), TvKey.Type("https://", 2f))
        }
        val foot = listOf(TvKey.Page(KeyPage.SYMBOLS), TvKey.Page(KeyPage.ACCENTS)) + middle +
            listOf(TvKey.Left, TvKey.Right, TvKey.Delete(2f), TvKey.Type("0"), TvKey.Done(2f))
        return main.mapIndexed { i, row -> row + plain(DIGITS[i]) } + listOf(foot)
    }

    /** Where focus starts: the middle of the letters, so nothing is far. */
    const val START_ROW = 1
    const val START_KEY = 4

    /** Search's single line: the alphabet in order (capitals to read, small letters typed: searching ignores case), or numbers, marks and accents. */
    fun strip(page: KeyPage): List<TvKey> =
        (if (page == KeyPage.LETTERS) ('a'..'z').joinToString("") else STRIP_OTHERS).map { TvKey.Type(it.toString()) } +
            listOf(TvKey.Space(1.8f), TvKey.Delete(1.8f), TvKey.Page(KeyPage.SYMBOLS, 1.8f))

    private const val STRIP_OTHERS = "0123456789'&-:.!?éáàäñóöüç"

    /** One capital for one letter ("ß" would become two). */
    private fun capital(c: Char): String = if (c == 'ß') "ẞ" else c.uppercaseChar().toString()
}
