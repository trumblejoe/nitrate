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
    fun keyboardHelpIsForAccessOnly() {
        assertEquals(true, FadeInAccess.isAccess("https://www.fadeinpro.com/access/#x"))
        assertEquals(false, FadeInAccess.isAccess("https://accounts.google.com/?u=https://www.fadeinpro.com/access/"))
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

    @Test fun googlesSignInIsKnown() {
        assertTrue(FadeInAccess.isGoogleSignIn("https://accounts.google.com/o/oauth2/auth?x=1"))
        assertFalse(FadeInAccess.isGoogleSignIn("https://login.microsoftonline.com/?next=accounts.google.com"))
        assertFalse(FadeInAccess.isGoogleSignIn("https://accounts.google.com.example.org/"))
    }
}
