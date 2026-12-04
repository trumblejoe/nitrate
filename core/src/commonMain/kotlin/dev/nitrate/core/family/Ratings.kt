package dev.nitrate.core.family

import kotlinx.serialization.Serializable

/** One rating the server knows (`/Localization/ParentalRatings`): its name and the age it stands for. */
@Serializable
data class ParentalRatingInfo(val name: String, val age: Int?)

/**
 * Puts age ratings from every country on one scale: the age each is meant for ("TV-14" 14, "15" 15,
 * "FSK 16" 16, "PG-13" 13). The server's own list (the ratings of the country its metadata uses)
 * comes first; Nitrate's table fills in the common ones it leaves out, so a title rated in another
 * country still compares. A rating nothing knows reads as unrated (null), never as "all ages".
 */
class RatingScale(private val ages: Map<String, Int?>) {

    /** The age [rating] is meant for, or null when it's unrated or unknown. */
    fun ageOf(rating: String?): Int? {
        val key = key(rating ?: return null) ?: return null
        if (key in ages) return ages[key]
        // "GB-15", "DE/16", "US:PG-13": a country prefix the server sometimes adds.
        val stripped = COUNTRY.matchEntire(key)?.groupValues?.get(1)
        if (stripped != null && stripped in ages) return ages[stripped]
        val plain = stripped ?: key
        if (plain in UNRATED) return null
        // A bare age, as many countries use: "12", "16+", "-12", "12A", "FSK16", "K-16".
        return AGE.matchEntire(plain)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..21 }
    }

    companion object {
        private val COUNTRY = Regex("^[A-Z]{2}[-/: ](.+)$")
        private val AGE = Regex("^[A-Z]{0,4}[- ]?(\\d{1,2})[+A-Z]?$")
        private val UNRATED = setOf("NR", "NOT RATED", "UNRATED", "UR", "APPROVED", "PASSED", "NONE", "E")

        /** How a rating is compared: case and spacing never matter. */
        fun key(rating: String): String? =
            rating.trim().uppercase().replace(Regex("\\s+"), " ").ifEmpty { null }

        /** Common ratings and the age each is meant for, used where the server has nothing. */
        val TABLE: Map<String, Int?> = buildMap {
            // United States: films, then television.
            put("G", 0); put("PG", 10); put("PG-13", 13); put("R", 17); put("NC-17", 18); put("X", 18)
            put("TV-Y", 0); put("TV-Y7", 7); put("TV-Y7-FV", 7); put("TV-G", 0); put("TV-PG", 10); put("TV-14", 14); put("TV-MA", 17)
            // United Kingdom.
            put("U", 0); put("UC", 0); put("12A", 12); put("R18", 18)
            // Germany.
            for (age in listOf(0, 6, 12, 16, 18)) { put("FSK-$age", age); put("FSK $age", age); put("FSK$age", age) }
            // Australia and New Zealand.
            put("M", 15); put("MA15+", 15); put("R18+", 18); put("RP13", 13); put("RP16", 16); put("R13", 13); put("R16", 16)
            // Canada.
            put("14A", 14); put("18A", 18); put("C8", 8)
            // Unrated.
            for (u in UNRATED) put(u, null)
        }

        val BUILT_IN = RatingScale(TABLE)

        /** The server's list first, Nitrate's table for anything it leaves out. */
        fun of(server: List<ParentalRatingInfo>): RatingScale =
            RatingScale(TABLE + server.mapNotNull { r -> key(r.name)?.let { it to r.age } })
    }
}
