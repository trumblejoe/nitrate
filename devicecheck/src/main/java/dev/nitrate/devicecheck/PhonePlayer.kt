package dev.nitrate.devicecheck

import android.graphics.Point
import android.util.Log

/**
 * The phone's player worked by touch, each touch's effect read from the player itself and not only from the
 * screen. It plays for real, so what it plays counts as watched.
 */
class PhonePlayer(private val touch: Touch, private val door: Door) {
    private fun now() = PlayerState(door.ask("player"))
    private fun expect(what: String, ms: Long = 10_000, ready: () -> Boolean) { if (!touch.waitFor(ms, ready)) error(what) }
    private fun controlsUp() = touch.exactly(PhoneWords.audio)

    fun starts(id: String) {
        touch.play(id)
        expect("The episode didn't start playing", 40_000) { now().let { it.id == id && it.playing && it.at > 1_000 } }
        expect("The player didn't turn sideways", 10_000) { touch.width > touch.height }
    }

    /** Where each button was, once found: with the player sideways they stay where they are. */
    private val places = mutableMapOf<String, Point>()

    /** While it plays the controls hide by themselves, and the tap that brings them back does nothing else. */
    private fun bringControlsBack() {
        expect("The controls didn't hide by themselves while playing", 20_000) { !controlsUp() }
        touch.tapAt(touch.width / 2, touch.height / 2)
    }

    /**
     * The button [words], pressed until it [worked], four times at most. While it plays the controls hide again after
     * 5 seconds, and a slow emulator can need longer than that for one look at the screen: a button found too late is
     * pressed the next time where it was, without looking first. That is why what counts is that it worked.
     */
    private fun press(words: String, worked: () -> Boolean) {
        var found = false
        repeat(4) { round ->
            // An earlier press can work late, and controls slow to come look like hidden ones, which the next tap
            // would send away again: they are given time to come and go.
            if (round > 0) {
                Log.i("NitrateChecks", "Again: $words")
                if (touch.waitFor(7_000, worked)) return
            }
            val paused = now().paused
            if (paused) expect("The controls aren't showing") { controlsUp() } else bringControlsBack()
            val known = places[words]
            if (known != null && !paused) Thread.sleep(1_200) // For the controls to come up.
            val at = known ?: touch.find(words, 8_000)?.also { places[words] = it }
            if (at != null) {
                found = true
                Log.i("NitrateChecks", "Tap: $words")
                touch.tapAt(at.x, at.y)
                if (touch.waitFor(5_000, worked)) return
                if (known != null) places -= words // Perhaps no longer there: looked for again.
            }
        }
        error(if (found) "Pressing $words did nothing" else "Couldn't find $words among the player's controls")
    }

    /** Leaves it paused, the controls up. */
    fun pausesAndSkips(): String {
        press(PAUSE) { now().paused }
        expect("Pause didn't pause") { now().paused && touch.exactly(PLAY) }
        val from = now().at
        Thread.sleep(1_500)
        if (now().let { it.playing || it.at != from }) error("It played on while paused")
        touch.doubleTap(touch.width * 5 / 6, touch.height / 2)
        expect("A double tap on the right didn't skip 10 seconds ahead") { now().at - from in 9_000..11_000 }
        Thread.sleep(1_000) // Apart, so the next is a double tap of its own.
        touch.doubleTap(touch.width / 6, touch.height / 2)
        expect("A double tap on the left didn't skip 10 seconds back") { now().at - from in -1_000..1_000 }
        return touch.picture("player paused")
    }

    /** From paused: to just before the end on the seek bar, where Up Next is offered and a tap plays it. */
    fun upNext(): String {
        val first = now()
        if (first.length < 200_000) error("The episode is too short for this check (${first.length / 1000} s)")
        expect("The controls aren't showing") { controlsUp() }
        val bar = touch.boundsOf("android.widget.SeekBar") ?: error("The seek bar isn't on screen")
        val aim = first.upNextAt - 20_000
        touch.tapAt(bar.left + (bar.width() * aim / first.length).toInt(), bar.centerY())
        expect("A tap on the seek bar didn't go there") { now().at in aim - 15_000..aim + 15_000 }
        press(PLAY) { now().playing }
        expect("Up Next didn't appear", 50_000) { touch.exactly(PhoneWords.playNow) }
        val picture = touch.picture("player up next")
        touch.tap(PhoneWords.playNow, patience = 0, scroll = false)
        // Sooner than its own countdown would have done it.
        expect("Play now didn't play the next episode", 8_000) { now().let { it.open && it.id.isNotEmpty() && it.id != first.id } }
        expect("The next episode didn't start playing", 30_000) { now().let { it.id != first.id && it.playing && it.at > 1_000 } }
        return picture
    }

    /** Another track chosen in each list: it changes, the list closes and playing goes on. */
    fun tracks(): String {
        var picture = ""
        for ((name, chosen) in listOf<Pair<String, (PlayerState) -> Int>>(PhoneWords.audio to { it.audio }, PhoneWords.subtitles to { it.subtitle })) {
            val before = chosen(now())
            press(name) { listOpen() }
            picture = touch.picture("player $name")
            touch.tap(OTHER_LANGUAGE, patience = 0, scroll = false)
            expect("Choosing another track under $name changed nothing") { chosen(now()) != before }
            expect("The list under $name didn't close once a track was chosen") { !listOpen() }
            val at = now().at
            expect("It didn't play on after a track was chosen under $name", 15_000) { now().let { it.playing && it.at > at + 1_000 } }
        }
        return picture
    }

    private fun listOpen() = touch.shows(OTHER_LANGUAGE)

    /** Back closes an open list, then leaves, and the phone is upright again. */
    fun backs() {
        press(PhoneWords.subtitles) { listOpen() }
        touch.back()
        expect("Back didn't close the list") { !listOpen() }
        if (!now().open) error("Back left the player instead of only closing the list")
        touch.back()
        expect("Back didn't leave the player") { !now().open }
        expect("The phone wasn't turned upright again after the player", 10_000) { touch.width < touch.height }
        expect("Nothing of Nitrate's main pages showed after the player", 10_000) { touch.exactly(PhoneWords.home) || touch.exactly(PhoneWords.favourite) }
    }

    /** Out of the player however the checks ended. */
    fun close() = repeat(3) { if (now().open) touch.back() }

    private companion object {
        // Media3's own words for its button.
        const val PLAY = "Play"
        const val PAUSE = "Pause"
    }
}
