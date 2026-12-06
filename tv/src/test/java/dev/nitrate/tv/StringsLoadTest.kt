package dev.nitrate.tv

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Every string and plural in the TV's strings files loads and formats with its placeholders
 * (a `%1$d` given a whole number, a `%1$.1f` a decimal, a `%1$s` text), so no screen fails on a bad entry when someone opens it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class StringsLoadTest {
    private val placeholder = Regex("%(\\d+)\\$[-#+ 0,(]*\\d*(?:\\.\\d+)?([sdf])")

    private fun argsFor(raw: String): Array<Any> {
        val found = placeholder.findAll(raw).associate { it.groupValues[1].toInt() to it.groupValues[2] }
        val count = found.keys.maxOrNull() ?: 0
        return Array(count) { i -> when (found[i + 1]) { "d" -> 2; "f" -> 2.5; else -> "x" } }
    }

    @Test fun everyStringLoadsAndFormats() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bad = mutableListOf<String>()
        var read = 0
        R.string::class.java.fields.forEach { f ->
            val id = f.getInt(null)
            read++
            runCatching {
                val raw = context.resources.getString(id)
                check(raw.isNotEmpty()) { "empty" }
                // A string without placeholders is shown as written (formatted="false" ones may hold a plain %).
                val args = argsFor(raw)
                if (args.isNotEmpty()) context.getString(id, *args)
            }.onFailure { bad += "${f.name}: ${it.message}" }
        }
        R.plurals::class.java.fields.forEach { f ->
            val id = f.getInt(null)
            read++
            runCatching {
                val raw = context.resources.getQuantityString(id, 2)
                context.resources.getQuantityString(id, 2, *argsFor(raw))
            }.onFailure { bad += "${f.name}: ${it.message}" }
        }
        assertTrue("no strings were found at all", read > 0)
        assertEquals("strings that can't be read or formatted", emptyList<String>(), bad)
    }
}
