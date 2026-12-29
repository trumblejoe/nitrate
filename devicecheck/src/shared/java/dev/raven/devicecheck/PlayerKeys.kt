package dev.raven.devicecheck

/**
 * The player worked with the remote's keys, each key's effect read from the player itself (the door's
 * `player`) and not only from the screen. The rules checked: docs/features/tv-ui.md, "Player controls and focus".
 * It plays for real, so what it plays counts as watched.
 */
class PlayerKeys(private val remote: Remote, private val door: Door) {
    private fun now() = PlayerState(door.ask("player"))
    private fun expect(what: String, ms: Long = 5_000, ready: () -> Boolean) {
        if (!remote.waitFor(ms, ready)) error("$what (focus is on \"${remote.focus(0) ?: "nothing"}\")")
    }

    private fun controlsUp() = remote.shows(ScreenWords.position)

    fun starts(id: String) {
        remote.open("raven://play/$id")
        expect("The episode didn't start playing", 40_000) { now().let { it.id == id && it.playing && it.at > 1_000 } }
    }

    /** The controls up. While it plays they hide by themselves, and the OK that brings them back does nothing else. */
    private fun controls() {
        if (now().playing) {
            expect("The controls didn't hide by themselves while playing", 12_000) { !controlsUp() }
            remote.ok()
            expect("OK didn't bring the controls back") { controlsUp() }
            if (now().paused) error("The OK that brings the controls back also paused")
            // Not looked for again: on a slow emulator they may have hidden by themselves by now, and the next key brings them back.
        } else {
            expect("The controls aren't showing") { controlsUp() }
        }
    }

    /** Focus moved along the controls to the button [words]. */
    private fun button(words: String) {
        controls()
        val leftFirst = words == ScreenWords.play || words == ScreenWords.pause
        for (step in if (leftFirst) listOf(remote::left, remote::right) else listOf(remote::right, remote::left)) {
            repeat(10) { if (remote.focus() == words) return; step() }
        }
        if (remote.focus() != words) error("\"$words\" couldn't be reached in the controls (focus is on \"${remote.focus(0) ?: "nothing"}\")")
    }

    /**
     * OK on the button [words], until it has [worked]. While it plays, the controls hide 5 seconds after a key, and on a slow
     * emulator finding the button can take that long: that OK only brought them back, so it's pressed again, three times at most.
     * An OK that came in time and did nothing fails at once.
     */
    private fun okOn(words: String, what: String, worked: () -> Boolean) {
        repeat(3) { attempt ->
            val paused = now().paused
            button(words)
            remote.ok()
            if (remote.waitFor(5_000, worked)) return
            if (paused || remote.gap < CONTROLS_HIDE_MS || attempt == 2) error("$what (focus is on \"${remote.focus(0) ?: "nothing"}\")")
        }
    }

    private fun pause() {
        okOn(ScreenWords.pause, "OK on Pause didn't pause") { now().paused }
        expect("Focus didn't stay on the button once paused") { remote.focus(0) == ScreenWords.play }
        val at = now().at
        Thread.sleep(1_500)
        if (now().let { it.playing || it.at != at }) error("It played on while paused")
    }

    /** From the seek bar, paused: down to the buttons and Play. */
    fun playsOn() {
        remote.down()
        play()
    }

    private fun play() {
        button(ScreenWords.play)
        remote.ok()
        expect("OK on Play didn't play on", 10_000) { now().playing }
    }

    private fun seekBar() {
        remote.up()
        expect("Up from the buttons didn't reach the seek bar") { remote.focus(0) == ScreenWords.position }
    }

    /** Leaves it paused, on the seek bar. */
    fun pausesAndSkips(): String {
        pause()
        seekBar()
        val from = now().at
        // OK plays from the spot picked, where the server has pictures along the title (without them each press skips, and OK does nothing).
        remote.right(); remote.ok()
        expect("Right on the seek bar didn't skip 30 seconds ahead") { now().at - from in 28_000..32_000 }
        remote.left(); remote.ok()
        expect("Left on the seek bar didn't skip 10 seconds back") { now().at - from in 18_000..22_000 }
        return remote.picture("player seek bar")
    }

    /** From the seek bar, paused: to just before the end, where Up Next is offered and OK plays it. */
    fun upNext(): String {
        val first = now()
        if (first.length < 200_000) error("The episode is too short for this check (${first.length / 1000} s)")
        val offered = first.upNextAt
        repeat(60) { if (offered - now().at > 32_000) { remote.right(); remote.ok() } }
        if (now().at >= offered) error("Skipping ahead went past where Up Next comes")
        remote.down()
        play()
        expect("Up Next didn't appear with focus on \"${ScreenWords.playNow}\"", 50_000) { remote.focus(0) == ScreenWords.playNow }
        val picture = remote.picture("player up next")
        remote.ok()
        // Sooner than its own countdown would have done it.
        expect("OK on Up Next didn't play the next episode", 10_000) { now().let { it.open && it.id.isNotEmpty() && it.id != first.id } }
        expect("The next episode didn't start playing", 30_000) { now().let { it.id != first.id && it.playing && it.at > 1_000 } }
        return picture
    }

    /** Another track chosen in each list: it changes, playing goes on, and focus is back on the list's button. */
    fun tracks(): String {
        var picture = ""
        for ((name, chosen) in listOf<Pair<String, (PlayerState) -> Int>>(ScreenWords.audio to { it.audio }, ScreenWords.subtitles to { it.subtitle })) {
            val before = chosen(now())
            openList(name)
            picture = remote.picture("player $name")
            // The list opens on the track in use, and the test episode always has another below it.
            remote.down()
            remote.ok()
            // Focus first: it plays on, so the controls hide by themselves after 5 seconds, which a slow emulator spends on a few looks.
            expect("Focus didn't go back to $name once a track was chosen") { remote.focus(0) == name }
            expect("The list under $name didn't close once a track was chosen") { !listOpen() }
            expect("Choosing another track under $name changed nothing") { chosen(now()) != before }
            val at = now().at
            expect("It didn't play on after a track was chosen under $name", 15_000) { now().let { it.playing && it.at > at + 1_000 } }
        }
        return picture
    }

    private fun openList(name: String) {
        okOn(name, "$name didn't open its list") { listOpen() }
        Thread.sleep(700) // Focus settling in its window.
    }

    private fun listOpen() = remote.shows(OTHER_LANGUAGE)

    /** Info read to its end, along More's tabs, then the subtitles' list, whatever is in it: for the baseline profile, so they open fast. */
    fun menus() {
        okOn(ScreenWords.playerMore, "More didn't open") { remote.shows(ScreenWords.moreOpen) }
        // Info is the first of More's tools, where Down from the tabs lands.
        remote.down()
        expect("Down in More didn't reach Info") { remote.focus(0) == ScreenWords.info }
        remote.ok()
        expect("Info didn't open") { remote.shows(ScreenWords.infoOpen) }
        repeat(24) { remote.down() }
        remote.back()
        expect("Back didn't close Info") { !remote.shows(ScreenWords.infoOpen) }
        okOn(ScreenWords.playerMore, "More didn't open") { remote.shows(ScreenWords.moreOpen) }
        repeat(5) { remote.right(); Thread.sleep(500) }
        remote.down()
        remote.back()
        expect("Back didn't close More") { !remote.shows(ScreenWords.moreOpen) }
        okOn(ScreenWords.subtitles, "Subtitles didn't open its list") { remote.focus(0).let { it != null && it != ScreenWords.subtitles } }
        remote.down()
        remote.back()
    }

    /** Back closes the list, then hides the controls, then leaves. Paused, so the controls don't hide by themselves. */
    fun backs() {
        pause()
        openList(ScreenWords.subtitles)
        remote.back()
        expect("Back didn't close only the list") { !listOpen() && controlsUp() && remote.focus(0) == ScreenWords.subtitles }
        remote.back()
        expect("Back didn't hide the controls") { !controlsUp() }
        if (!now().open) error("Back left the player instead of only hiding the controls")
        remote.back()
        expect("Back with the controls hidden didn't leave the player") { !now().open }
        if (remote.focus(10_000) == null) error("Nothing had focus after leaving the player")
    }

    /** Out of the player however the checks ended. */
    fun close() = repeat(4) { if (now().open) remote.back() }

    private companion object {
        /** A little under the player's own 5 seconds (`CONTROLS_TIMEOUT_MS`), as a key takes a moment to arrive. */
        const val CONTROLS_HIDE_MS = 4_500L
    }
}
