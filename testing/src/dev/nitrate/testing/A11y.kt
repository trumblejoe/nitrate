package dev.nitrate.testing

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.isRoot

/**
 * Accessibility check for screenshot tests: everything a person can land on (focus with a D-pad,
 * tap, or reach with a screen reader) has something to say, its own words or the words inside it.
 * Returns a line per thing that would be read out as nothing ("unlabelled button").
 */
object A11y {
    fun silent(compose: SemanticsNodeInteractionsProvider): List<String> {
        val out = mutableListOf<String>()
        compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().forEach { root -> walk(root, out) }
        return out
    }

    /**
     * Words shown before they were read from the strings file: a core `Words` put straight into
     * text shows as "Words(key=…)". Returns each such text.
     */
    fun unread(compose: SemanticsNodeInteractionsProvider): List<String> {
        val out = mutableListOf<String>()
        fun walk(n: SemanticsNode) {
            val c = n.config
            (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
                .filter { "Words(key=" in it }.forEach { out += it }
            n.children.forEach(::walk)
        }
        compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().forEach(::walk)
        return out
    }

    /**
     * The dialog in front, when it has things to focus and none of them is: on a TV the remote's OK
     * would then do nothing. Returns what it offers, or nothing when all is well.
     */
    fun unfocusedDialog(compose: SemanticsNodeInteractionsProvider): List<String> {
        fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
        val front = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().map(::all)
            .lastOrNull { nodes -> nodes.any { it.config.contains(SemanticsProperties.IsDialog) } } ?: return emptyList()
        val focusable = front.filter { it.config.contains(SemanticsProperties.Focused) }
        if (focusable.any { it.config[SemanticsProperties.Focused] }) return emptyList()
        return focusable.map { n -> all(n).flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString(" ") { it.text }.ifBlank { "(no words)" } }
    }

    private fun actionable(n: SemanticsNode) =
        n.config.contains(SemanticsActions.OnClick) || n.config.contains(SemanticsProperties.Focused)

    private fun words(n: SemanticsNode): Boolean {
        val c = n.config
        if (c.getOrNull(SemanticsProperties.ContentDescription)?.any { it.isNotBlank() } == true) return true
        if (c.getOrNull(SemanticsProperties.Text)?.any { it.text.isNotBlank() } == true) return true
        if (c.getOrNull(SemanticsProperties.EditableText)?.text?.isNotBlank() == true) return true
        if (c.getOrNull(SemanticsProperties.StateDescription)?.isNotBlank() == true) return true
        if (c.contains(SemanticsProperties.EditableText)) return true // a text field, even when empty (its label is separate)
        return n.children.any { words(it) }
    }

    private fun walk(n: SemanticsNode, out: MutableList<String>) {
        if (actionable(n) && !words(n) && n.boundsInRoot.width > 1f && n.boundsInRoot.height > 1f) {
            val b = n.boundsInRoot
            out += "unlabelled ${if (n.config.contains(SemanticsActions.OnClick)) "button" else "focusable"} at (${b.left.toInt()}, ${b.top.toInt()}) ${b.width.toInt()}×${b.height.toInt()}"
        }
        n.children.forEach { walk(it, out) }
    }
}
