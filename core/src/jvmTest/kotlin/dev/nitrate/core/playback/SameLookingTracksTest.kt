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
