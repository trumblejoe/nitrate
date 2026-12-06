package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.allPluralStringResources
import dev.nitrate.mobile.ui.res.allStringResources
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/** What [readEveryString] found: how many entries were read, and the names of those that could not be. */
data class StringsCheck(val read: Int, val unreadable: List<String>)

/**
 * Reads every string and plural in the strings files once, as a screen would. For the apps'
 * tests: a strings file left out of a build (or not packaged on a platform) shows up here as
 * unreadable names, rather than as a screen that fails when someone opens it.
 */
suspend fun readEveryString(): StringsCheck {
    val unreadable = mutableListOf<String>()
    Res.allStringResources.forEach { (name, r) -> if (runCatching { getString(r) }.getOrNull().isNullOrEmpty()) unreadable += name }
    Res.allPluralStringResources.forEach { (name, r) -> if (runCatching { getPluralString(r, 2) }.getOrNull().isNullOrEmpty()) unreadable += name }
    return StringsCheck(Res.allStringResources.size + Res.allPluralStringResources.size, unreadable)
}
