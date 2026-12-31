package dev.raven.android.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldUpByTest {
    @Test fun whatWasSeenMostComesFirstAndPlumbingIsLeftOut() {
        val busy = listOf("a.b.c(SourceFile:1)", "d.e.f(SourceFile:2)", "android.os.Looper.loop(Looper.java:9)")
        val said = HeldUpBy.summary(listOf(listOf("x.y.z(SourceFile:3)"), busy, busy, emptyList()))
        assertEquals(listOf("2 of 4 looks: a.b.c(SourceFile:1) < d.e.f(SourceFile:2)", "1 of 4 looks: x.y.z(SourceFile:3)"), said)
    }

    @Test fun aThreadThatDoesNotAnswerIsLookedAt() {
        val by = HeldUpBy(overdueMs = 20, everyMs = 5, main = Thread.currentThread(), now = { System.nanoTime() / 1_000_000 })
        by.answered()
        Thread.sleep(400)
        val said = by.taken()
        by.stop()
        assertTrue("$said", said.any { "aThreadThatDoesNotAnswerIsLookedAt" in it })
    }
}
