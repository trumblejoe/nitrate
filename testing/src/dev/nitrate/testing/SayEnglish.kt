package dev.nitrate.testing

import dev.nitrate.core.words.Words
import java.io.File

/**
 * Words written in English from the shared strings file, for tests that build what a screen is handed
 * outside composition (the TV menu's section names), as the app's `rememberSay` would.
 */
val sayEnglish: (Words) -> String = { it.inEnglish() }

private val shared: Map<String, String> by lazy {
    val file = listOf("../app-core", "app-core").map { File(it, "src/commonMain/composeResources/values/strings_shared.xml") }.first { it.exists() }
    Regex("<string name=\"([a-z0-9_]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(file.readText())
        .associate { m -> m.groupValues[1] to m.groupValues[2].replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">") }
}

private val placeholder = Regex("%(\\d+)\\$[sd]")

private fun Words.inEnglish(): String {
    val parts = args.map { if (it is Words) it.inEnglish() else it.toString() }
    if (key.isEmpty()) return parts.joinToString("")
    val pattern = shared[key] ?: return key
    return placeholder.replace(pattern) { m -> parts.getOrNull(m.groupValues[1].toInt() - 1) ?: m.value }
}
