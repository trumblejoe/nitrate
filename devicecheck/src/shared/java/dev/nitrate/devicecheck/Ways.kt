package dev.nitrate.devicecheck

/**
 * The ways through Nitrate that more than one run takes: signing in, reaching Home, opening a page from
 * the menu. Shared by the device checks and the TV's baseline profile (baselineprofile/tv), which
 * compiles this folder too, so a changed screen is put right once for both.
 */
class Ways(private val remote: Remote) {
    /** From the first page of a fresh install to the sign-in sent off. */
    fun signIn(server: String, user: String, password: String) {
        remote.type(ScreenWords.address, server)
        submitted(ScreenWords.connectButton, ScreenWords.connect)
        if (!remote.waitFor(30_000) { remote.shows(ScreenWords.username) }) error("The sign-in page didn't appear for $server")
        remote.type(ScreenWords.username, user)
        remote.type(ScreenWords.password, password)
        submitted(ScreenWords.signIn, ScreenWords.password)
    }

    /** The keyboard's Enter sends a page off by itself; where [page] is still there after it, its [button] is pressed. */
    private fun submitted(button: String, page: String) {
        if (!remote.waitFor(8_000) { !remote.shows(page) }) remote.choose(button)
    }

    /** Waits for Home, past the first-run setup where [answerSetup] says it may be skipped (else it's an error). */
    fun home(answerSetup: Boolean) {
        val before = listOf(ScreenWords.connect, ScreenWords.username, ScreenWords.gettingReady)
        fun setup() = listOf(ScreenWords.skipRest, ScreenWords.later, ScreenWords.startWatching).firstOrNull(remote::shows)
            .takeIf { it == ScreenWords.skipRest || remote.shows(ScreenWords.yourSetup) }
        var asking = false
        // The setup opens a moment after signing in, over Home, with its last page after "Skip the rest" or alone.
        val settled = remote.waitFor(90_000) {
            setup()?.let { way ->
                if (!answerSetup) asking = true else { remote.choose(way); Thread.sleep(1_500) }
            }
            val here = { before.none(remote::shows) && setup() == null && remote.focus(0) != null }
            asking || here() && run { Thread.sleep(4_000); here() }
        }
        if (asking) error("Nitrate's setup is open on the TV. Finish it there, then start the checks again")
        if (!settled) error("Home didn't appear within a minute and a half")
    }

    /** From an open library's page to its full list: up to the line of its sections, along that to All, and down into the list. */
    fun allTitles(library: String) {
        fun here() = remote.focus().orEmpty()
        repeat(6) { if (!here().startsWith("$library, ")) remote.up() }
        if (!here().startsWith("$library, ")) error("$library's sections couldn't be reached (focus is on \"${here()}\")")
        val all = "$library, All"
        repeat(4) { if (here() != all) remote.right() }
        if (here() != all) error("$library has no section All (focus is on \"${here()}\")")
        Thread.sleep(1_500)
        remote.down()
    }

    /**
     * Opens a page from the menu: up its list, down it, then in More. Null once it's open; else what focus
     * ended on, with [missing] called while the menu is still up.
     */
    fun fromMenu(label: String, again: Boolean = true, missing: () -> Unit = {}): String? {
        val page = remote.focus()
        // Moving up off a page has opened a menu along the top already: the Menu key would close it.
        if (!onBar()) {
            remote.menu()
            remote.waitFor(6_000) { remote.focus(0).let { it != null && it != page } }
        }
        if (remote.waitFor(1_000, ::onBar)) return fromBar(label, missing)
        // The menu may open on a page's section, beside its line: over to the list.
        along(remote::left, 4) { false }
        fun found() = remote.focus()?.let { MenuNames.says(it, label) } == true
        fun along(step: () -> Unit, times: Int) = along(step, times, ::found)
        if (!along(remote::up, 14) && !along(remote::down, 22)) {
            // Settings is in the account panel where the menu has one: the button beside Search, at the top. (OK only
            // there, and in the panel only on Settings: Sign out is in it too.)
            val inAccount = label == ScreenWords.settings && along(remote::up, 22) { remote.focus() == ScreenWords.search } && settingsInAccount()
            // Else focus is at the foot of the list, where More is.
            val inMore = !inAccount && remote.focus()?.startsWith(ScreenWords.more) == true && run { remote.ok(); along(remote::right, 3) || along(remote::down, 3) || along(remote::left, 3) }
            if (!inAccount && !inMore) {
                missing()
                val at = remote.focus()
                remote.closeMenu()
                // Moving up off a page opens the menu, and the Menu key then closed it: from the page this time.
                return if (again) fromMenu(label, again = false, missing) else at ?: "nothing"
            }
        }
        return open()
    }

    /** Whether focus is in the menu along the top of the screen: on the line that ends in Search and the account. */
    private fun onBar() = remote.onTopLineWith(ScreenWords.search)

    /**
     * [fromMenu] where the menu is a bar: along its stops first, then in its groups, then in More. Down leaves the
     * bar for the page from anywhere on it; Back never does, as on Home it closes Nitrate.
     */
    private fun fromBar(label: String, missing: () -> Unit): String? {
        fun here() = remote.focus().orEmpty()
        along(remote::left, 30) { false }
        val closed = mutableListOf<String>()
        var more = false
        var group: String? = null // The page's own group is open already, its stops among the others.
        var found = false
        along(remote::right, 40) {
            val stop = here()
            MenuNames.openGroup(stop)?.let { group = it }
            if (MenuNames.closedGroup(stop) != null && stop !in closed) closed += stop
            if (stop == ScreenWords.more) more = true
            found = MenuNames.isStop(stop, label, group)
            found || stop == ScreenWords.search
        }
        if (found) return open()
        if (label == ScreenWords.settings && here() == ScreenWords.search && settingsInAccount()) return open()
        // Focus is past the last stop, so the last group comes first.
        if (onBar()) for (stop in closed.reversed()) {
            if (!along(remote::left, 40) { here() == stop }) continue
            val name = MenuNames.closedGroup(stop)!!
            remote.ok()
            Thread.sleep(500)
            // Moving off its last stop folds the group again.
            along(remote::right, 20) {
                found = MenuNames.isStop(here(), label, name)
                found || !remote.shows(name + MenuNames.OPEN)
            }
            if (found) return open()
        }
        if (more && onBar()) {
            along(remote::right, 40) { here() == ScreenWords.search }
            if (along(remote::left, 40) { here() == ScreenWords.more }) {
                remote.ok()
                Thread.sleep(700)
                fun found() = MenuNames.says(here(), label)
                if (along(remote::right, 3, ::found) || along(remote::down, 3, ::found) || along(remote::left, 3, ::found)) return open()
            }
        }
        missing()
        val at = here()
        if (onBar()) remote.down() else remote.closeMenu()
        return at.ifEmpty { "nothing" }
    }

    /** From Search, into the account panel beside it, to its Settings. */
    private fun settingsInAccount(): Boolean {
        remote.right()
        return remote.focus() != ScreenWords.search && run { remote.ok(); Thread.sleep(1_500); remote.reach(ScreenWords.settings) }
    }

    /** OK on the stop found; null, as [fromMenu] says it. */
    private fun open(): String? {
        remote.ok()
        Thread.sleep(3_000)
        return null
    }

    /** Presses [step] until [stop], or until it no longer moves anything. */
    private fun along(step: () -> Unit, times: Int, stop: () -> Boolean): Boolean {
        var still = 0
        repeat(times) {
            if (stop()) return true
            val before = remote.focus()
            step()
            still = if (remote.focus() == before) still + 1 else 0
            if (still == 2) return stop()
        }
        return stop()
    }
}

/** How the menu's stops say their names: a group with an arrow, a library in one without the group's own words. */
object MenuNames {
    const val OPEN = "  ▾"
    private const val CLOSED = "  ▸"

    /** The name of the group [stop] is, when it's folded; null for any other stop. */
    fun closedGroup(stop: String) = stop.takeIf { it.endsWith(CLOSED) }?.removeSuffix(CLOSED)
    fun openGroup(stop: String) = stop.takeIf { it.endsWith(OPEN) }?.removeSuffix(OPEN)

    fun says(stop: String, label: String) = stop == label || stop.startsWith("$label ") || stop.startsWith("$label,")

    /** Whether [stop] is the page [label], as itself or as it shows in [group] ("Movies" in "Anime" is Anime Movies). */
    fun isStop(stop: String, label: String, group: String?) = closedGroup(stop) == null && openGroup(stop) == null &&
        (says(stop, label) || group != null && "$group $stop".equals(label, ignoreCase = true))
}
