package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Marks
import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.Scene
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.bookmarks

/**
 * Jump to (Ctrl+G): what a typed place means in a script. "p12" or "page 12" is a page (as the PDF
 * prints it), "l120" or "line 120" a line, "12" or "12A" a scene by its number (a heading's own
 * `#12A#`, else its place), and other words find scene headings and bookmarks. A number on its own
 * offers its scene, page and line; nothing typed lists the bookmarks.
 */
object JumpTo {
    enum class Kind { SCENE, PAGE, LINE, BOOKMARK }

    /**
     * A place to go: [label] is the scene's heading or the bookmark's name, [number] the scene,
     * page or line number; [offset] is where it starts in the text.
     */
    data class Target(val kind: Kind, val label: String, val number: String, val offset: Int)

    private val PAGE = Regex("""^(?:p|pg|page)\s*\.?\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val LINE = Regex("""^(?:l|ln|line)\s*\.?\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("""^\d+[A-Za-z]?$""")
    private const val MAX = 30

    fun find(text: String, query: String, story: Story, scenes: List<Scene> = Outline.scenes(text), pages: () -> IntArray = { ScreenplayPdf.pagesOf(text) }): List<Target> {
        val q = query.trim()
        if (q.isEmpty()) return bookmarks(text, story, scenes)
        PAGE.matchEntire(q)?.let { m -> return listOfNotNull(page(text, m.groupValues[1].toInt(), pages())) }
        LINE.matchEntire(q)?.let { m -> return listOfNotNull(line(text, m.groupValues[1].toInt())) }
        if (NUMBER.matches(q)) {
            val n = q.toIntOrNull()
            return listOfNotNull(
                scene(scenes, q),
                n?.let { page(text, it, pages()) },
                n?.let { line(text, it) },
            )
        }
        val words = q.lowercase()
        val marks = bookmarks(text, story, scenes).filter { words in it.label.lowercase() }
        val found = scenes.filter { words in it.heading.lowercase() }.map { sceneTarget(it) }
        return (marks + found).take(MAX)
    }

    /** A scene's number: its heading's own (`#12A#`), else its place counting from 1. */
    fun numberOf(scene: Scene): String = Fountain.SCENE_NUMBER.find(scene.heading)?.groupValues?.get(1) ?: (scene.index + 1).toString()

    private fun sceneTarget(s: Scene) = Target(Kind.SCENE, Fountain.SCENE_NUMBER.replace(s.heading, "").trim(), numberOf(s), s.start)

    private fun scene(scenes: List<Scene>, number: String): Target? =
        (scenes.firstOrNull { Fountain.SCENE_NUMBER.find(it.heading)?.groupValues?.get(1).equals(number, ignoreCase = true) }
            ?: number.toIntOrNull()?.let { n -> scenes.getOrNull(n - 1)?.takeIf { Fountain.SCENE_NUMBER.find(it.heading) == null } })
            ?.let(::sceneTarget)

    private fun page(text: String, n: Int, pages: IntArray): Target? {
        val line = pages.indexOfFirst { it == n }.takeIf { it >= 0 } ?: return null
        return Target(Kind.PAGE, "", n.toString(), lineStart(text, line))
    }

    private fun line(text: String, n: Int): Target? {
        val count = text.count { it == '\n' } + 1
        if (n < 1 || n > count) return null
        return Target(Kind.LINE, "", n.toString(), lineStart(text, n - 1))
    }

    private fun bookmarks(text: String, story: Story, scenes: List<Scene>): List<Target> = story.bookmarks().mapNotNull { b ->
        val at = Marks.offsetOf(text, b, scenes) ?: return@mapNotNull null
        Target(Kind.BOOKMARK, b.name, scenes.lastOrNull { it.start <= at }?.let(::numberOf).orEmpty(), at)
    }

    private fun lineStart(text: String, line: Int): Int {
        var at = 0
        repeat(line) { at = text.indexOf('\n', at).let { if (it < 0) return text.length else it + 1 } }
        return at
    }
}
