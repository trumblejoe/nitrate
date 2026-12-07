package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals

class SameLookingTracksTest {
    private fun ext(index: Int, file: String, title: String? = "English") =
        MediaStream(index, StreamKind.SUBTITLE, codec = "ass", language = "eng", fileTitle = title, isExternal = true, fileName = file)

    @Test fun `two fansub groups' files with the same title are told apart by their file names`() {
        val source = MediaSource("s", "mkv", null, listOf(ext(3, "Episode 01.en.Commie.ass"), ext(4, "Episode 01.en.Erai.ass")))
        val names = source.subtitleChoices().drop(1).map { it.name }
        assertEquals(listOf("English · Commie", "English · Erai"), names)
    }

    @Test fun `untitled files get their own words, and one with nothing extra its last shared word`() {
        val source = MediaSource("s", "mkv", null, listOf(ext(3, "Episode 01.en.ass", null), ext(4, "Episode 01.en.Commie.ass", null)))
        assertEquals(listOf("en", "Commie"), source.subtitleChoices().drop(1).map { it.name })
    }

    @Test fun `tracks that already look different are left as they are`() {
        val source = MediaSource("s", "mkv", null, listOf(ext(3, "Episode 01.en.Commie.ass", "English (Commie)"), ext(4, "Episode 01.en.Erai.ass", "English (Erai)")))
        assertEquals(listOf("English (Commie)", "English (Erai)"), source.subtitleChoices().drop(1).map { it.name })
        // Embedded tracks have no file name: two alike stay alike.
        val inside = MediaSource("s", "mkv", null, listOf(MediaStream(3, StreamKind.SUBTITLE, codec = "ass", language = "eng", fileTitle = "English"), MediaStream(4, StreamKind.SUBTITLE, codec = "ass", language = "eng", fileTitle = "English")))
        assertEquals(listOf("English", "English"), inside.subtitleChoices().drop(1).map { it.name })
    }

    @Test fun `the labelled list tells them apart too`() {
        val source = MediaSource("s", "mkv", null, listOf(ext(3, "Episode 01.en.Commie.ass"), ext(4, "Episode 01.en.Erai.ass")))
        val labels = TrackLabels(TrackKinds.subtitles(source, null, "ja"), "ja")
        assertEquals(listOf("English · Commie", "English · Erai"), source.subtitleChoices(labels).drop(1).map { it.name })
    }
}

class AlikeInsideTheFileTest {
    private fun inside(index: Int, title: String?) = MediaStream(index, StreamKind.SUBTITLE, codec = "ass", language = "eng", fileTitle = title)

    @Test fun `tracks inside the file that look alike are numbered in file order`() {
        val source = MediaSource("s", "mkv", null, listOf(inside(3, "English"), inside(4, "English"), inside(5, "Signs"), inside(6, null), inside(7, null)))
        val choices = source.subtitleChoices().drop(1)
        assertEquals(listOf(1, 2, null, 1, 2), choices.map { it.alike })
        // Their titles stay as they are; the apps put the number after the title, or the language.
        assertEquals(listOf("English", "English", "Signs", null, null), choices.map { it.name })
    }

    @Test fun `files told apart by name aren't numbered`() {
        val a = MediaStream(3, StreamKind.SUBTITLE, codec = "ass", language = "eng", fileTitle = "English", isExternal = true, fileName = "Episode 01.en.Commie.ass")
        val b = MediaStream(4, StreamKind.SUBTITLE, codec = "ass", language = "eng", fileTitle = "English", isExternal = true, fileName = "Episode 01.en.Erai.ass")
        assertEquals(listOf(null, null), MediaSource("s", "mkv", null, listOf(a, b)).subtitleChoices().drop(1).map { it.alike })
    }
}
