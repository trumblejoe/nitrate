package dev.nitrate.core.playback

/**
 * How much of a film the player may hold ahead in memory, sized to what the app may use on this
 * device. Media3's own limit (about 140 MB at most for picture and sound) is more than a 1 GB box
 * (older Fire TV Sticks) gives an app in all, so a high-bitrate remux could run it out of memory
 * or into stalls while it collects the excess; a roomy device can hold more, which carries
 * high-bitrate films through network dips. Time still bounds it too (Media3's 50 seconds).
 */
object ReadAhead {
    const val MB = 1024 * 1024

    /** Never less: enough for several seconds of a 100 Mbps remux. */
    const val FLOOR = 32 * MB

    /** Never more: past this, more memory buys little. */
    const val CEILING = 256 * MB

    /** The share of the app's memory the read-ahead may take (pictures, pages and the player itself need the rest). */
    private const val SHARE = 0.35

    /** The bytes to hold ahead, from the most memory the app may use ([heapBytes]) and whether Android calls this a low-memory device. */
    fun targetBytes(heapBytes: Long, lowRam: Boolean): Int {
        val share = if (lowRam) SHARE / 2 else SHARE
        return (heapBytes * share).toLong().coerceIn(FLOOR.toLong(), CEILING.toLong()).toInt()
    }

    /** "Up to 90 MB ahead (of 256 MB the app may use)", for the playback log. */
    fun describe(target: Int, heapBytes: Long): String = "Read-ahead: up to ${target / MB} MB (of ${heapBytes / MB} MB the app may use)"
}
