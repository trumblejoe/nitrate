package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.allPluralStringResources
import dev.nitrate.mobile.ui.res.allStringResources
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/** What [readEveryString] found: how many entries were read, and the names of those that could not be (or would show an escape). */
data class StringsCheck(val read: Int, val unreadable: List<String>)

/**
 * Reads every string and plural in the strings files once, as a screen would. For the apps'
 * tests: a strings file left out of a build (or not packaged on a platform) shows up here as
 * unreadable names, rather than as a screen that fails when someone opens it. Android-style escapes
 * count too: Compose resources keep `\'`, `\"` and `%%` as they are, so they would show on screen.
 */
suspend fun readEveryString(): StringsCheck {
    val unreadable = mutableListOf<String>()
    fun bad(text: String?) = text.isNullOrEmpty() || "\\'" in text || "\\\"" in text || "%%" in text
    Res.allStringResources.forEach { (name, r) -> if (bad(runCatching { getString(r) }.getOrNull())) unreadable += name }
    Res.allPluralStringResources.forEach { (name, r) -> if (bad(runCatching { getPluralString(r, 2) }.getOrNull())) unreadable += name }
    return StringsCheck(Res.allStringResources.size + Res.allPluralStringResources.size, unreadable)
}
