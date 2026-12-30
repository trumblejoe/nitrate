package dev.raven.showviews

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.raven.android.nowMs
import dev.raven.core.partners.KeepUp
import dev.raven.core.partners.PartnersInfo
import dev.raven.core.partners.TogetherTab
import dev.raven.core.partners.TogetherTabs
import dev.raven.core.rows.MediaRow

/**
 * Which group the page's Watching together row shows (`TogetherTab.id`): the one chosen, or the one
 * whose card was last used, so the row never changes group under the user. Kept with the page, and let
 * go of after half a day, when the row opens on the most pressing group again.
 */
class GroupChoice internal constructor(id: String?, private var atMs: Long) {
    private var kept by mutableStateOf(id)

    val id: String? get() = kept?.takeIf { nowMs() - atMs < HELD_MS }

    fun choose(id: String) {
        atMs = nowMs()
        kept = id
    }

    internal companion object {
        const val HELD_MS = 12 * 3_600_000L
        val Kept = Saver<GroupChoice, String>(
            save = { c -> c.kept?.let { "${c.atMs}|$it" } ?: "" },
            restore = { v -> if (v.isEmpty()) GroupChoice(null, 0) else GroupChoice(v.substringAfter('|'), v.substringBefore('|').toLongOrNull() ?: 0) },
        )
    }
}

@Composable
fun rememberGroupChoice(): GroupChoice = rememberSaveable(saver = GroupChoice.Kept) { GroupChoice(null, 0) }

/** The groups of the Watching together row among [rows] ([TogetherTabs.of]), what they say brought up to date each minute the page is drawn. */
@Composable
fun rememberTogetherTabs(rows: List<MediaRow>, info: PartnersInfo?, standings: Map<String, KeepUp>): List<TogetherTab> {
    val row = rows.firstOrNull { it.key in dev.raven.core.partners.TogetherRow.ROW_KEYS } ?: return emptyList()
    val now = nowMs()
    return remember(row, info, standings, now / 60_000) { TogetherTabs.of(row, info, standings, now) }
}

/** The colour behind a person's initial, the same wherever they're shown. */
fun personColour(name: String): Color = PersonColours[(name.hashCode() and 0x7fffffff) % PersonColours.size]

/**
 * A colour each for people shown together: [personColour] where it's free, else the next one, so no
 * two share one until there are more people than colours. The same whatever order they come in.
 */
fun coloursFor(names: Collection<String>): Map<String, Color> {
    val taken = HashSet<Int>()
    return names.distinct().sorted().associateWith { name ->
        if (taken.size == PersonColours.size) taken.clear()
        var i = (name.hashCode() and 0x7fffffff) % PersonColours.size
        while (!taken.add(i)) i = (i + 1) % PersonColours.size
        PersonColours[i]
    }
}

/** The colours of the people shown together here ([coloursFor]); anyone else has their usual one. */
val LocalPeopleColours = androidx.compose.runtime.staticCompositionLocalOf<Map<String, Color>> { emptyMap() }

@androidx.compose.runtime.Composable
fun colourOf(name: String): Color = LocalPeopleColours.current[name] ?: personColour(name)

/** The initial on [personColour]. */
val PersonInk = Color(0xFF10131C)

private val PersonColours = listOf(Color(0xFFE0A25B), Color(0xFF6FC3B2), Color(0xFF7C9CFF), Color(0xFFC98BE0), Color(0xFFE07A7A), Color(0xFF9AD07A),
    // A dozen, so a large group rarely shares one.
    Color(0xFFF2C94C), Color(0xFF5BC0EB), Color(0xFFF29AB2), Color(0xFFB8A9FF), Color(0xFF7ADBA0), Color(0xFFF08A5D))
