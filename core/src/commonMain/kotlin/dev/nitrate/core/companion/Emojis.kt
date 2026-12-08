package dev.nitrate.core.companion

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/** One heading of the chat's emoji list and its emojis. */
data class EmojiGroup(val name: Words, val emojis: List<String>)

/**
 * The chat's full emoji list, opened from its one emoji button (as chat apps do): the title's own
 * and the usual reactions first ("For this", [QuickPicks.emojis]), then the rest by kind, each emoji
 * once. Picking one sends it as a reaction.
 */
object Emojis {
    val GROUPS = listOf(
        EmojiGroup(
            words("emoji_faces"),
            listOf(
                "😀", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "😉", "😊", "😇", "🥰", "😍", "🤩", "😘", "😋",
                "😜", "🤪", "🤔", "🤨", "😐", "😑", "😶", "🙄", "😏", "😬", "😌", "😴", "🥱", "🤯", "🥳", "😎",
                "🤓", "🧐", "😕", "😟", "🙁", "😮", "😯", "😲", "😳", "🥺", "😦", "😧", "😨", "😰", "😥", "😢",
                "😭", "😱", "😖", "😣", "😞", "😓", "😩", "😫", "😤", "😡", "😠", "🤬", "💀", "👻", "🤡", "🤖",
            ),
        ),
        EmojiGroup(
            words("emoji_hands_hearts"),
            listOf(
                "👏", "🙌", "👍", "👎", "👊", "✊", "🤞", "✌️", "🤘", "👌", "🤌", "👀", "🙈", "🙉", "🙊", "🫣",
                "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "💔", "💕", "💯", "💥", "✨", "💫", "💤", "💬", "❗",
                "❓", "‼️",
            ),
        ),
        EmojiGroup(
            words("emoji_things"),
            listOf(
                "🍿", "🔥", "🎬", "🎥", "📺", "🎵", "🎶", "🎉", "🏆", "⭐", "🌟", "⚡", "🌈", "☔", "❄️", "🌙",
                "🍕", "🍔", "🍩", "🍫", "☕", "🍷", "🍻", "🥂", "🔪", "🩸", "⚰️", "🔍", "🕵️", "💡", "💣", "🚀",
            ),
        ),
    )

    /** "For this" ([picks]' emojis) then every group, without repeating one already shown above it. */
    fun groupsFor(picks: QuickPicks): List<EmojiGroup> {
        val seen = picks.emojis.toMutableSet()
        return listOf(EmojiGroup(words("emoji_for_this"), picks.emojis)) +
            GROUPS.map { g -> EmojiGroup(g.name, g.emojis.filter { seen.add(it) }) }.filter { it.emojis.isNotEmpty() }
    }
}
