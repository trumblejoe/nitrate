package dev.nitrate.core.diagnostics

import dev.nitrate.core.words.english
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals

class TrackFixesTest {
    private fun audio(index: Int, language: String?, default: Boolean = false) = MediaStream(index, StreamKind.AUDIO, language = language, isDefault = default)
    private fun sub(index: Int, language: String?) = MediaStream(index, StreamKind.SUBTITLE, language = language)

    @Test fun `a forced track goes with the audio in its subtitles' language unless another is picked`() {
        val anime = MediaSource("s", "mkv", null, listOf(audio(1, "jpn", default = true), audio(2, "eng"), audio(3, "en", default = true), sub(4, "eng"), sub(5, "fre")))
        // English subtitles: the English audio, the default one first; codes compare in any form.
        assertEquals(3, TrackFixes.audioFor(anime, 4))
        // No French audio: the default audio.
        assertEquals(1, TrackFixes.audioFor(anime, 5))
        assertEquals(null, TrackFixes.audioFor(MediaSource("s", "mkv", null, listOf(sub(4, "eng"))), 4))
    }

    @Test fun `the lines not kept are left out by their places in the preview`() {
        val preview = TrackPreview("p", List(4) { TrackPreviewLine(it * 1000L, it * 1000L + 500, "line $it", emptyList(), "foreign") })
        assertEquals(listOf(0, 2), TrackFixes.leftOut(preview, setOf(1, 3)))
        assertEquals(emptyList(), TrackFixes.leftOut(preview, setOf(0, 1, 2, 3)))
        assertEquals(PreviewGroup.FOREIGN, preview.lines.first().kind)
        assertEquals(null, TrackPreviewLine(0, 1, "", emptyList(), "").kind)
    }

    @Test fun `a line's reasons and the notes read as words`() {
        val line = TrackPreviewLine(0, 1, "", listOf(dev.nitrate.core.companion.SaidDto("pick_reads_like_sign", "reads like a sign"), dev.nitrate.core.companion.SaidDto("pick_no_voice", "no voice under it")))
        assertEquals("reads like a sign, no voice under it", line.reason.english())
        val notes = TrackPreview("p", notes = listOf(dev.nitrate.core.companion.SaidDto("pick_note_songs", "2 song lines…", listOf("2")), dev.nitrate.core.companion.SaidDto("pick_note_not_listened", "The audio was not listened to.")))
        assertEquals("2 song lines were left out: they are sung in the audio's language. The audio was not listened to.", notes.note!!.english())
        assertEquals(null, TrackPreview("p").note)
    }
}
