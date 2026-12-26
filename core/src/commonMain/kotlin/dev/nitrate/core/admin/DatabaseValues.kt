package dev.nitrate.core.admin

/**
 * What the Nitrate Metadata DB plugin would fill for a title on a refresh
 * (`GET /NitrateMetadataDb/Items/{id}/Values`), for marking which of the title's values in Manage →
 * Details are the database's. Jellyfin keeps no record of which provider gave which value, so this is
 * a comparison: a value that is the database's is marked so, with where the database got it; one
 * that differs shows the database's, which the editor can use instead.
 */
data class DatabaseValues(
    /** The entry the title matches, or null when it matches none (then nothing is marked). */
    val entryId: String?,
    val values: Map<DbField, String> = emptyMap(),
    val lists: Map<DbField, List<String>> = emptyMap(),
    val sources: Map<DbField, FieldSource> = emptyMap(),
) {
    /** How [field] of [meta] stands against the database, or null when the database has nothing for it. */
    fun mark(field: DbField, meta: ItemMetadata): DbMark? {
        if (entryId == null) return null
        if (field.isList) {
            val ours = lists[field].orEmpty().ifEmpty { return null }
            val theirs = field.list(meta)
            val same = if (field.combined) ours.all { o -> theirs.any { it.equals(o, ignoreCase = true) } }
            else ours.size == theirs.size && ours.all { o -> theirs.any { it.equals(o, ignoreCase = true) } }
            return if (same) DbMark.Same(sources[field]) else DbMark.Differs(ours.joinToString(", "))
        }
        val ours = values[field] ?: return null
        val theirs = field.value(meta)?.trim().orEmpty()
        val same = when (field) {
            DbField.OFFICIAL_RATING -> theirs.equals(ours, ignoreCase = true)
            // "en" and "eng" are one language.
            DbField.ORIGINAL_LANGUAGE -> dev.nitrate.core.playback.Languages.same(theirs, ours)
            else -> theirs == ours.trim()
        }
        return if (same) DbMark.Same(sources[field]) else DbMark.Differs(ours)
    }

    /**
     * [meta] with the database's value for [field]. Tags and studios add the database's to the
     * title's (Jellyfin combines them from every provider); everything else is replaced.
     */
    fun use(field: DbField, meta: ItemMetadata): ItemMetadata {
        if (field.isList) {
            val ours = lists[field].orEmpty()
            val theirs = field.list(meta)
            val next = if (field.combined) theirs + ours.filter { o -> theirs.none { it.equals(o, ignoreCase = true) } } else ours
            return when (field) {
                DbField.GENRES -> meta.copy(genres = next)
                DbField.TAGS -> meta.copy(tags = next)
                else -> meta.copy(studios = next)
            }
        }
        val v = values[field] ?: return meta
        return when (field) {
            DbField.NAME -> meta.copy(name = v)
            DbField.ORIGINAL_TITLE -> meta.copy(originalTitle = v)
            DbField.ORIGINAL_LANGUAGE -> meta.copy(originalLanguage = v)
            DbField.TAGLINE -> meta.copy(tagline = v)
            DbField.OVERVIEW -> meta.copy(overview = v)
            DbField.YEAR -> meta.copy(productionYear = v.toIntOrNull())
            DbField.PREMIERE_DATE -> meta.copy(premiereDate = v)
            DbField.END_DATE -> meta.copy(endDate = v)
            DbField.OFFICIAL_RATING -> meta.copy(officialRating = v)
            DbField.SEASON -> meta.copy(parentIndexNumber = v.toIntOrNull())
            DbField.NUMBER -> meta.copy(indexNumber = v.toIntOrNull())
            DbField.AIRS_BEFORE_SEASON -> meta.copy(airsBeforeSeason = v.toIntOrNull())
            DbField.AIRS_BEFORE_EPISODE -> meta.copy(airsBeforeEpisode = v.toIntOrNull())
            DbField.AIRS_AFTER_SEASON -> meta.copy(airsAfterSeason = v.toIntOrNull())
            else -> meta
        }
    }

    companion object {
        /** The plugin isn't on the server, or the title matches no entry. */
        val NONE = DatabaseValues(null)
    }
}

/** The fields compared, by the plugin's names (Jellyfin's item JSON in camelCase). */
enum class DbField(val wire: String, val isList: Boolean = false, val combined: Boolean = false) {
    NAME("name"), ORIGINAL_TITLE("originalTitle"), ORIGINAL_LANGUAGE("originalLanguage"), TAGLINE("tagline"), OVERVIEW("overview"),
    YEAR("productionYear"), PREMIERE_DATE("premiereDate"), END_DATE("endDate"), OFFICIAL_RATING("officialRating"),
    SEASON("parentIndexNumber"), NUMBER("indexNumber"),
    AIRS_BEFORE_SEASON("airsBeforeSeason"), AIRS_BEFORE_EPISODE("airsBeforeEpisode"), AIRS_AFTER_SEASON("airsAfterSeason"),
    GENRES("genres", isList = true),
    TAGS("tags", isList = true, combined = true),
    STUDIOS("studios", isList = true, combined = true);

    internal fun value(m: ItemMetadata): String? = when (this) {
        NAME -> m.name
        ORIGINAL_TITLE -> m.originalTitle
        ORIGINAL_LANGUAGE -> m.originalLanguage
        TAGLINE -> m.tagline
        OVERVIEW -> m.overview
        YEAR -> m.productionYear?.toString()
        PREMIERE_DATE -> m.premiereDate?.take(10)
        END_DATE -> m.endDate?.take(10)
        OFFICIAL_RATING -> m.officialRating
        SEASON -> m.parentIndexNumber?.toString()
        NUMBER -> m.indexNumber?.toString()
        AIRS_BEFORE_SEASON -> m.airsBeforeSeason?.toString()
        AIRS_BEFORE_EPISODE -> m.airsBeforeEpisode?.toString()
        AIRS_AFTER_SEASON -> m.airsAfterSeason?.toString()
        else -> null
    }

    internal fun list(m: ItemMetadata): List<String> = when (this) {
        GENRES -> m.genres
        TAGS -> m.tags
        STUDIOS -> m.studios
        else -> emptyList()
    }
}

/** Where the database got a value: [source] such as `wikidata` or `wikipedia:en`, or `contributor`. */
data class FieldSource(val source: String, val aiGenerated: Boolean = false) {
    /** Added by a person rather than taken from a source. */
    val byContributor: Boolean get() = source == "contributor"

    /** The source's name for showing (a product name, so the same in every language), or null for a contributor. */
    val name: String?
        get() = when {
            byContributor -> null
            source == "wikidata" -> "Wikidata" // English on purpose: a product name
            source.startsWith("wikipedia:") -> "Wikipedia (${source.substringAfter(':')})" // English on purpose: a product name and a language code
            else -> source
        }
}

/** How one of a title's values stands against the database. */
sealed interface DbMark {
    /** The title's value is the database's; [source] says where the database got it. */
    data class Same(val source: FieldSource?) : DbMark

    /** The database has [theirs] instead. */
    data class Differs(val theirs: String) : DbMark
}
