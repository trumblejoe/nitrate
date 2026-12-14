package dev.nitrate.core.playback

/**
 * The file's track order from Media3's track group ids. Media3 lists tracks by the decoder that
 * will play them, not by the file (a Dolby Digital Plus track the device decodes comes before a DTS
 * track Nitrate's decoder takes), while Nitrate matches the server's streams by their order in the
 * file. A progressive group's id is its place in the file ("2"); beside side-loaded subtitles it is
 * prefixed with the source ("0:2").
 */
object TrackOrder {
    /** The positions of [ids] in file order, or as given when any id isn't a place in the file (HLS). */
    fun inFileOrder(ids: List<String>): List<Int> {
        val places = ids.map { id -> id.split(':').map { it.toIntOrNull() } }
        if (places.any { p -> p.any { it == null } }) return ids.indices.toList()
        val order = Comparator<List<Int?>> { a, b ->
            a.zip(b).map { (x, y) -> x!!.compareTo(y!!) }.firstOrNull { it != 0 } ?: a.size.compareTo(b.size)
        }
        return ids.indices.sortedWith { i, j -> order.compare(places[i], places[j]) }
    }
}
