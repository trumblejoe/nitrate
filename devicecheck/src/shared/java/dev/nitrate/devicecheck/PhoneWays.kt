package dev.nitrate.devicecheck

/**
 * The ways through the phone app that more than one run takes, shared by the device checks and the phone's
 * baseline profile (baselineprofile/mobile), so a changed screen is put right once for both.
 */
class PhoneWays(private val touch: Touch) {
    /** Home, signed in first where the sign-in page shows, and past the first-run setup; true when it signed in. */
    fun home(server: String, user: String, password: String): Boolean {
        val fresh = touch.waitFor(5_000) { touch.exactly(PhoneWords.connect) }
        if (fresh) {
            touch.type(PhoneWords.address, server)
            touch.type(PhoneWords.username, user)
            touch.type(PhoneWords.password, password)
        }
        val before = listOf(PhoneWords.connect, PhoneWords.username, SETUP, PhoneWords.skipRest, PhoneWords.gettingReady)
        touch.await("Home") {
            // The first-run setup opens a moment after signing in, over Home; its way out may be below the screen.
            if (touch.shows(SETUP)) { Thread.sleep(1_500); touch.tap(PhoneWords.skipRest, patience = 0) }
            val here = { before.none(touch::shows) && atTabs() }
            here() && run { Thread.sleep(4_000); here() }
        }
        return fresh
    }

    /** One of the main pages, with the tabs along the foot. */
    fun atTabs() = touch.exactly(PhoneWords.home) && touch.exactly(PhoneWords.library)

    /** A library's page, from anywhere with the tabs showing. */
    fun library(name: String) {
        if (!touch.exactly(PhoneWords.arrange)) touch.tap(PhoneWords.library)
        touch.tap(name)
        touch.await("the $name library") { touch.exactly(PhoneWords.back) && !touch.exactly(PhoneWords.arrange) }
    }

    /** From a film or show library's page, which opens on its recommended rows, to its full list, chosen from the library's name. */
    fun allTitles(library: String) {
        touch.tap("$library, ${PhoneWords.recommended}")
        touch.tap(PhoneWords.all)
        touch.await("all of $library") { touch.exactly("$library, ${PhoneWords.all}") }
    }

    /** Back to a page with the tabs, however many pages that is. */
    fun backToTabs() {
        repeat(5) { if (!atTabs()) touch.back() }
        if (!atTabs()) touch.await("the main pages", 2_000, ::atTabs)
    }

    private companion object {
        const val SETUP = "Step 1 of"
    }
}
