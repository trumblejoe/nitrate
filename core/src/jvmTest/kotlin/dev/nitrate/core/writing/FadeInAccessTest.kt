package dev.nitrate.core.writing

import kotlin.test.assertEquals
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FadeInAccessTest {
    @Test
    fun placesComeOnlyFromAPlace() {
        assertEquals(0.5f to 0.25f, FadeInAccess.place("[0.5,0.25]"))
        for (other in listOf(null, "null", "0", "1", "[]", "[0.5]", "[0.5,1.5]", "[NaN,0.1]", "\"x\"")) assertEquals(null, FadeInAccess.place(other), other)
    }

    @Test
    fun aSignInIsFilledInOnTheSignInPageOnly() {
        assertEquals(true, FadeInAccess.isSignIn("https://www.fadeinpro.com/access/signin?t=1"))
        for (other in listOf("https://www.fadeinpro.com/access/", "https://www.fadeinpro.com.example.net/access/signin", "http://www.fadeinpro.com/access/signin")) assertEquals(false, FadeInAccess.isSignIn(other), other)
        assertEquals(FadeInAccess.SignInStep.PASSWORD, FadeInAccess.signInStepOf("\"PASSWORD\""))
        assertEquals(FadeInAccess.SignInStep.WAIT, FadeInAccess.signInStepOf(null))
    }

    @Test
    fun aPasswordCannotEndItsOwnString() {
        val script = FadeInAccess.signInStep("a@b.c", "p\"\\'\n</script>\u2028é")
        assertEquals("(\"a\\u0040b\\u002ec\",\"p\\u0022\\u005c\\u0027\\u000a\\u003c\\u002fscript\\u003e\\u2028\\u00e9\")", script.substring(script.lastIndexOf('(')))
    }

    @Test
    fun keyboardHelpIsForAccessOnly() {
        assertEquals(true, FadeInAccess.isAccess("https://www.fadeinpro.com/access/#x"))
        assertEquals(false, FadeInAccess.isAccess("https://accounts.google.com/?u=https://www.fadeinpro.com/access/"))
    }

    /** It opens where it was left; signed out, at its sign-in page. */
    @Test
    fun itStartsAtTheScriptLastOpen() {
        val script = "https://www.fadeinpro.com/access/?content=editor&f=12"
        assertEquals(script, FadeInAccess.start(true, script))
        assertEquals("https://www.fadeinpro.com/access/?content=editor&sh=a1", FadeInAccess.script("https://www.fadeinpro.com/access/?content=editor&sh=a1#top"))
        for (other in listOf(null, FadeInAccess.URL, "https://www.fadeinpro.com/access/?content=editor", "https://www.fadeinpro.com/access/?content=viewer&f=12", "https://example.com/access/?content=editor&f=12"))
            assertEquals(FadeInAccess.URL, FadeInAccess.start(true, other), other)
        assertEquals(FadeInAccess.SIGN_IN, FadeInAccess.start(false, script))
        assertTrue(FadeInAccess.signedIn("fi-dev=x; fi-sid=abc"))
        for (none in listOf(null, "", "fi-dev=x", "fi-sid=", "not-fi-sid=1")) assertFalse(FadeInAccess.signedIn(none), none)
    }

    @Test fun aDownloadIsTheScript() {
        val file = FadeIn.export("INT. DINER - NIGHT\n\nSam waits.\n")
        val base64 = Base64.getEncoder().encodeToString(file)
        assertContentEquals(file, FadeInAccess.download("data:application/octet-stream;base64,$base64"))
        assertContentEquals(file, FadeInAccess.download("data:;base64," + base64.replace("+", "%2B").replace("/", "%2F").replace("=", "%3D")))
        assertTrue("Sam waits." in Scripts.importText(FadeInAccess.download("data:;base64,$base64")!!))
    }

    @Test fun anythingElseIsNot() {
        assertNull(FadeInAccess.download("https://www.fadeinpro.com/file"))
        assertNull(FadeInAccess.download("data:text/plain,hello"))
        assertNull(FadeInAccess.download("data:;base64,***"))
        assertNull(FadeInAccess.download("data:;base64,"))
    }

    @Test fun aScriptIsFetchedByWhichOneIsOpen() {
        assertEquals("f=ab12", FadeInAccess.key(FadeInAccess.URL + "?content=editor&f=ab12#x"))
        assertEquals("sh=9", FadeInAccess.key(FadeInAccess.URL + "?content=editor&sh=9"))
        assertNull(FadeInAccess.key(FadeInAccess.URL))
        assertEquals("f=ab12", FadeInAccess.key(FadeInAccess.address("f=ab12")))
        // Nothing in a key or stamp can end the script's own string.
        assertFalse("\");alert" in FadeInAccess.fetchStep("f=\");alert(1)", "\");alert"))
        assertEquals(FadeInAccess.FetchStep.Wait, FadeInAccess.fetchStepOf(null))
        assertEquals(FadeInAccess.FetchStep.Wait, FadeInAccess.fetchStepOf("[\"WAIT\"]"))
        assertEquals(FadeInAccess.FetchStep.Missing, FadeInAccess.fetchStepOf("[\"MISSING\"]"))
        assertEquals(FadeInAccess.FetchStep.Pressed("Low \"Water\"", "17.1200.3"), FadeInAccess.fetchStepOf("""["PRESSED","Low \"Water\"","17.1200.3"]"""))
    }

    @Test fun googlesSignInIsKnown() {
        assertTrue(FadeInAccess.isGoogleSignIn("https://accounts.google.com/o/oauth2/auth?x=1"))
        assertFalse(FadeInAccess.isGoogleSignIn("https://login.microsoftonline.com/?next=accounts.google.com"))
        assertFalse(FadeInAccess.isGoogleSignIn("https://accounts.google.com.example.org/"))
    }

    @Test fun sendingAnswersAreRead() {
        assertEquals(FadeInAccess.SendStep.Ready("Low Water.fadein"), FadeInAccess.sendStepOf("""["READY","Low Water.fadein"]"""))
        assertEquals(FadeInAccess.SendStep.Sent("f=7", "Low Water", "2.10.1"), FadeInAccess.sendStepOf("""["SENT","f=7","Low Water","2.10.1"]"""))
        assertEquals(FadeInAccess.SendStep.Refused("No."), FadeInAccess.sendStepOf("""["REFUSED","No."]"""))
        for ((word, step) in listOf("CHANGED" to FadeInAccess.SendStep.Changed, "LOCKED" to FadeInAccess.SendStep.Locked, "MISSING" to FadeInAccess.SendStep.Missing, "SIGNED_OUT" to FadeInAccess.SendStep.SignedOut))
            assertEquals(step, FadeInAccess.sendStepOf("""["$word"]"""))
        // Anything else, a page still loading included, is asked again.
        for (odd in listOf(null, "null", "", """["READY"]""", """["SENT","f=7"]""")) assertEquals(FadeInAccess.SendStep.Wait, FadeInAccess.sendStepOf(odd))
    }

    @Test fun aNameNeverEndsTheScriptItIsIn() {
        val step = FadeInAccess.sendStep(null, null, "A \"quoted\" </script> name\n")
        assertTrue("quoted\"" !in step && "</script>" !in step && '\n' !in step, step.takeLast(80))
        assertEquals("Night Shift", FadeInAccess.fileName("Night: Shift"))
        assertEquals("夜の海", FadeInAccess.fileName(" ..夜の海? "))
        assertEquals("Untitled", FadeInAccess.fileName("..."))
    }
}
