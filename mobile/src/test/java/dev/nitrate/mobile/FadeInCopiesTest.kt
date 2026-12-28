package dev.nitrate.mobile

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.android.writing.FadeInCopies
import dev.nitrate.android.writing.FadeInPages
import dev.nitrate.android.writing.WritingStore
import dev.nitrate.core.MediaServer
import dev.nitrate.core.writing.FadeIn
import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.drafts
import dev.nitrate.testing.FakeServer
import dev.nitrate.testing.en
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/** Nitrate's copies of Fade In's scripts: nothing written in either is ever lost. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class FadeInCopiesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val me = "http://home|joe"

    /** Fade In's own files, by key, each with how often it has been saved. */
    private class Pages : FadeInPages {
        val files = mutableMapOf<String, Triple<String, String, Int>>()
        val visits = mutableSetOf<String>()
        var downloads = 0
        var answer: FadeInPages.Fetched? = null
        override var open: String? = null
        fun write(key: String, text: String, name: String = "Low Water") { files[key] = Triple(name, text, (files[key]?.third ?: 0) + 1); open = key; visits += key }
        override fun visited(account: String) = visits.toSet()
        override fun seen(account: String, key: String) { visits -= key }
        override suspend fun fetch(account: String, key: String, known: String?): FadeInPages.Fetched {
            answer?.let { return it }
            val (name, text, saves) = files[key] ?: return FadeInPages.Fetched.Missing
            if (known == "$saves") return FadeInPages.Fetched.Same
            downloads++
            return FadeInPages.Fetched.File(name, "$saves", FadeIn.export(text))
        }
    }

    private val server = object : MediaServer by FakeServer() {
        override val currentAccountKey get() = me
        override val userId get() = "joe"
        private var prefs = emptyMap<String, String>()
        override suspend fun loadCustomPrefs(id: String, fresh: Boolean) = prefs
        override suspend fun saveCustomPrefs(prefs: Map<String, String>, id: String) { this.prefs = prefs }
    }
    private val pages = Pages()
    private lateinit var store: WritingStore
    private lateinit var copies: FadeInCopies
    private val work = kotlinx.coroutines.SupervisorJob()

    private fun device() = WritingStore(File(context.filesDir, UUID.randomUUID().toString()).apply { mkdirs() }.path, server).apply { account = me; author = { "joe" to "joe" } }
    private fun bring() = runBlocking { copies.bringOpen(backup = false) }
    private suspend fun leave() { copies.left(backup = false); work.children.forEach { it.join() } }
    private fun text(id: String) = runBlocking { Outline.stripMarkers(store.read(id)) }
    private val first = "INT. DINER - NIGHT\n\nSam waits.\n\nEXT. PIER - DAWN\n\nThe boat is gone.\n"

    @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
    @Before fun set() {
        org.jetbrains.compose.resources.setResourceReaderAndroidContext(context)
        store = device()
        copies = FadeInCopies(store, pages, CoroutineScope(work + Dispatchers.Unconfined)) { me }
    }

    @Test fun aScriptIsBroughtInOnceThenKeptUpToDate() {
        pages.write("f=1", first)
        val made = bring() as FadeInCopies.Outcome.Ready
        assertTrue(made.created)
        assertEquals("Low Water", store.docs.value.single().title)
        assertEquals("f=1", store.pairs.value.getValue(made.id).key)
        // Nothing new there: nothing is downloaded.
        assertEquals(FadeInCopies.Outcome.Ready(made.id), bring())
        assertEquals(1, pages.downloads)
        pages.write("f=1", first.replace("Sam waits.", "Sam waits by the door."))
        assertEquals(FadeInCopies.Outcome.Ready(made.id, updated = true), bring())
        assertTrue("Sam waits by the door." in text(made.id))
        assertEquals("Low Water", store.docs.value.single().title)
        // The version before is in Drafts, one however often it's updated.
        pages.write("f=1", first.replace("Sam waits.", "Sam is gone."))
        bring()
        val drafts = runBlocking { Story(store.readStory(made.id)).drafts() }
        assertTrue("by the door" in drafts.single().text)
    }

    @Test fun whatWasWrittenHereStaysAndBothChangedWaits() = runBlocking {
        pages.write("f=1", first)
        val id = (bring() as FadeInCopies.Outcome.Ready).id
        assertFalse(store.changedHere(id))
        store.save(id, store.read(id).replace("The boat is gone.", "The boat is sinking."))
        assertTrue(store.changedHere(id))
        // Different passages: both changes are in the script.
        pages.write("f=1", first.replace("Sam waits.", "Sam sleeps."))
        assertTrue((bring() as FadeInCopies.Outcome.Ready).updated)
        assertTrue("Sam sleeps." in text(id) && "The boat is sinking." in text(id))
        assertTrue(store.changedHere(id))
        // The same passage: nothing is touched, and Fade In's version waits, however often it's asked for.
        pages.write("f=1", first.replace("Sam waits.", "Sam sleeps.").replace("The boat is gone.", "The boat burns."))
        assertEquals(FadeInCopies.Outcome.Waiting(id), bring())
        assertEquals(FadeInCopies.Outcome.Waiting(id), bring())
        assertTrue("The boat is sinking." in text(id))
        assertTrue("The boat burns." in store.waiting.value.getValue(id))
        store.received(id, store.waiting.value.getValue(id))
        assertNull(store.waiting.value[id])
    }

    @Test fun anOpenScriptIsLeftToItsEditor() = runBlocking {
        pages.write("f=1", first)
        val id = (bring() as FadeInCopies.Outcome.Ready).id
        val before = store.openEditing(id)
        pages.write("f=1", first.replace("Sam waits.", "Sam sleeps."))
        assertEquals(FadeInCopies.Outcome.Waiting(id), bring())
        assertEquals(before, store.read(id))
        store.closeEditing(id)
        pages.write("f=1", first.replace("Sam waits.", "Sam wakes."))
        assertTrue((bring() as FadeInCopies.Outcome.Ready).updated)
        assertNull(store.waiting.value[id])
    }

    @Test fun aScriptAlreadyHereIsAskedAbout() = runBlocking {
        val here = store.create("Title: Old copy\n\n$first")
        store.create("Title: Other\n\nINT. SPACE - DAY\n\nStars.\n\nINT. SHIP - DAY\n\nMore stars.\n")
        pages.write("f=1", first + "\nINT. NET LOFT - NIGHT\n\nRain.\n")
        val which = bring() as FadeInCopies.Outcome.Which
        assertEquals("Old copy", which.title.en())
        assertTrue(store.pairs.value.isEmpty())
        copies.finish(which, new = false, backup = false)
        assertEquals("f=1", store.pairs.value.getValue(here).key)
        assertEquals(2, store.docs.value.size)
        assertTrue("Rain." in text(here))
    }

    @Test fun leavingBringsOnlyCopiesUpToDate() = runBlocking {
        pages.write("f=1", first)
        val id = (bring() as FadeInCopies.Outcome.Ready).id
        pages.write("f=1", first.replace("Sam waits.", "Sam sleeps."))
        pages.write("f=2", "INT. ELSEWHERE - DAY\n\nNobody.\n", "Another")
        leave()
        assertTrue("Sam sleeps." in text(id))
        assertEquals(1, store.docs.value.size)
        // One that failed is tried again the next time.
        pages.write("f=1", first.replace("Sam waits.", "Sam wakes."))
        pages.answer = FadeInPages.Fetched.Failed
        leave()
        assertTrue("f=1" in pages.visits)
        pages.answer = null
        leave()
        assertTrue("Sam wakes." in text(id))
    }

    @Test fun whatIsInTheWayIsSaid() {
        assertTrue(bring() is FadeInCopies.Outcome.Failed)
        pages.open = "sh=9"
        assertEquals("Fade In only lets you download scripts from your own file list, and this one is not there.", copies.said(bring())!!.en())
        pages.answer = FadeInPages.Fetched.File("x", "1", byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 1))
        assertTrue("password" in copies.said(bring())!!.en())
        assertTrue(store.docs.value.isEmpty())
    }

    /** The writer's other device has the same script paired, so it never makes a second copy. */
    @Test fun thePairTravelsWithTheBackup() = runBlocking {
        pages.write("f=1", first)
        val id = (copies.bringOpen(backup = true) as FadeInCopies.Outcome.Ready).id
        val other = device()
        other.restore()
        assertEquals("f=1", other.pairs.value.getValue(id).key)
        // Deleted and brought back, it's still a copy.
        store.delete(id, backup = false)
        assertTrue(store.pairs.value.isEmpty())
        val back = store.undelete(id, backup = false)!!
        assertEquals("f=1", store.pairs.value.getValue(back).key)
    }
}
