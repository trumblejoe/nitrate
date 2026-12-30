package dev.raven.core.admin

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.plural
import dev.raven.core.words.joined
import dev.raven.core.model.ItemKind

/** What's wrong with an image (or that one is missing), as the overview lists it. */
enum class ImageFlawKind(val wire: String, val label: Words) {
    MISSING("missing", words("img_flaw_kind_missing")),
    SMALL("small", words("img_flaw_kind_small")),
    SHAPE("shape", words("img_flaw_kind_shape")),
    GONE("gone", words("img_flaw_kind_gone")),
    OPAQUE("opaque", words("img_flaw_kind_opaque")),
    ;

    companion object {
        fun of(wire: String): ImageFlawKind? = entries.firstOrNull { it.wire.equals(wire, ignoreCase = true) }
    }
}

/** One image type's totals: how many, their files' size, and how many are small, misshapen, unknown, not saved or gone. */
data class ImageTypeTotals(
    val type: ImageType?,
    val typeName: String,
    val count: Int,
    val bytes: Long,
    val small: Int,
    val misshapen: Int,
    val unknownSize: Int,
    val notSaved: Int,
    val gone: Int,
    /** Should be see-through (logos, clear art, discs) but isn't. */
    val opaque: Int = 0,
) {
    val label: Words get() = type?.label ?: Words.plain(typeName)

    /** "404 images · 760 MB · 1 small · 1 file gone". */
    val detail: Words get() = listOfNotNull(
        plural("img_count", count, count),
        bytesLabel(bytes),
        words("img_detail_small", small).takeIf { small > 0 },
        words("img_detail_shape", misshapen).takeIf { misshapen > 0 },
        words("img_detail_gone", gone).takeIf { gone > 0 },
        words("img_detail_opaque", opaque).takeIf { opaque > 0 },
        words("img_detail_not_saved", notSaved).takeIf { notSaved > 0 },
        words("img_detail_unknown", unknownSize).takeIf { unknownSize > 0 },
    ).joined()
}

/** One kind of item's totals: how many, how many have every expected image and nothing wrong, and how many lack each. */
data class ImageKindTotals(val kind: ItemKind, val kindName: String, val items: Int, val complete: Int, val bytes: Long, val missing: Map<ImageType, Int>) {
    val label: Words get() = ImageGuide.kindLabel(kind, kindName)

    /** "62 · 59 complete · 1.6 GB". */
    val detail: Words get() = words("img_kind_detail", items, complete, bytesLabel(bytes))

    /** "Logo missing: 2 · Backdrop missing: 1", or null when nothing's missing. */
    val missingLine: Words? get() = missing.filterValues { it > 0 }.entries
        .map { (t, n) -> words("img_kind_missing", ImageGuide.label(t, t.wire, kind), n) }
        .takeIf { it.isNotEmpty() }?.joined()
}

/** Something wrong with one of an item's images. */
data class ImageFlaw(val type: ImageType?, val typeName: String, val index: Int, val width: Int?, val height: Int?, val kind: ImageFlawKind) {
    /** "Poster small: 600×900", "Backdrop 2 wrong shape: 2000×2000", "Still: file gone" (an episode's, [of]). */
    fun line(of: ItemKind? = null): Words {
        val label = ImageGuide.label(type, typeName, of)
        val name = if (index > 0) words("img_numbered", label, index + 1) else label
        val size = RemoteImages.size(width, height)
        return when (kind) {
            ImageFlawKind.GONE -> words("img_flaw_gone", name)
            ImageFlawKind.OPAQUE -> words("img_flaw_opaque", name)
            ImageFlawKind.MISSING -> words("img_flaw_missing", name)
            ImageFlawKind.SMALL -> if (size == null) words("img_flaw_small", name) else words("img_flaw_small_size", name, size)
            ImageFlawKind.SHAPE -> if (size == null) words("img_flaw_shape", name) else words("img_flaw_shape_size", name, size)
        }
    }
}

/** An item with something missing or wrong. */
data class ImageProblem(
    val itemId: String,
    val name: String,
    val kind: ItemKind,
    val seriesName: String?,
    val season: Int?,
    val episode: Int?,
    val missing: List<ImageType>,
    val flaws: List<ImageFlaw>,
) {
    /** What to call it: [ImageGuide.title]. */
    val title: Words get() = ImageGuide.title(name, kind, seriesName, season, episode)

    /** "Missing: Logo · Poster small: 600×900". */
    val line: Words get() = (
        listOfNotNull(missing.takeIf { it.isNotEmpty() }?.let { m -> words("img_missing_list", m.map { ImageGuide.label(it, it.wire, kind) }.joined(words("words_comma"))) }) +
            flaws.map { it.line(kind) }
        ).joined()
}

/** One of the biggest image files; [title] as [ImageGuide.title] gives it. */
data class BigImageFile(val itemId: String, val title: Words, val kind: ItemKind, val type: ImageType?, val typeName: String, val index: Int, val bytes: Long, val width: Int?, val height: Int?) {
    /** "Backdrop 3 · 3840×2160 · 12 MB". */
    val detail: Words get() = listOfNotNull(
        ImageGuide.label(type, typeName, kind).let { if (index > 0) words("img_numbered", it, index + 1) else it },
        RemoteImages.size(width, height)?.let(Words::plain),
        bytesLabel(bytes),
    ).joined()
}

/** The Library images overview (Companion feature `imagesurvey`). */
data class ImageOverview(
    val items: Int,
    val images: Int,
    val bytes: Long,
    val types: List<ImageTypeTotals>,
    val kinds: List<ImageKindTotals>,
    val problems: List<ImageProblem>,
    val problemsTotal: Int,
    val largest: List<BigImageFile>,
) {
    val complete: Int get() = kinds.sumOf { it.complete }
    val missing: Int get() = kinds.sumOf { k -> k.missing.values.sum() }
    val small: Int get() = types.sumOf { it.small }
    val misshapen: Int get() = types.sumOf { it.misshapen }
    val gone: Int get() = types.sumOf { it.gone }
    val opaque: Int get() = types.sumOf { it.opaque }

    /** "412 items · 1,186 images · 2.5 GB in all". */
    val summary: Words get() = words("img_overview_summary", plural("img_items", items, items), plural("img_count", images, images), bytesLabel(bytes))
}

/** "2.5 GB", "760 MB", "820 KB". */
fun bytesLabel(bytes: Long): Words = dev.raven.core.downloads.DownloadSizing.formatBytes(bytes)

/** What to ask the overview for: a library (null for all) and which problems to list. */
data class ImageOverviewAsk(val libraryId: String?, val only: ImageFlawKind? = null, val onlyType: ImageType? = null, val limit: Int = 300)

/**
 * The rules the overview applies, sent to the Companion with each ask so they live here: what each
 * kind of item should have, and the size guide (`RemoteImages.spec`).
 */
object ImageGuide {
    /** The Companion lists this when it has the overview. */
    const val FEATURE = "imagesurvey"

    /** What each kind should have. Other kinds' images are counted, never "missing". */
    val expected: Map<ItemKind, List<ImageType>> = mapOf(
        ItemKind.MOVIE to listOf(ImageType.PRIMARY, ImageType.BACKDROP, ImageType.LOGO),
        ItemKind.SERIES to listOf(ImageType.PRIMARY, ImageType.BACKDROP, ImageType.LOGO),
        ItemKind.SEASON to listOf(ImageType.PRIMARY),
        ItemKind.EPISODE to listOf(ImageType.PRIMARY),
        ItemKind.BOX_SET to listOf(ImageType.PRIMARY),
    )

    /** Jellyfin's name for a kind. */
    fun wire(kind: ItemKind): String = when (kind) {
        ItemKind.MOVIE -> "Movie"
        ItemKind.SERIES -> "Series"
        ItemKind.SEASON -> "Season"
        ItemKind.EPISODE -> "Episode"
        ItemKind.BOX_SET -> "BoxSet"
        ItemKind.MUSIC_VIDEO -> "MusicVideo"
        ItemKind.VIDEO -> "Video"
        else -> kind.name
    }

    /**
     * An item as the overview names it: an episode by its show and number only ("Show · S1E2", never
     * its name: no spoilers), a season with its show ("Show · Season 1"), anything else by its name.
     */
    fun title(name: String, kind: ItemKind, seriesName: String?, season: Int?, episode: Int?): Words = when {
        kind == ItemKind.EPISODE && seriesName != null ->
            if (season != null && episode != null) words("img_title_episode", seriesName, season, episode) else words("img_title_an_episode", seriesName)
        kind == ItemKind.SEASON && seriesName != null -> words("img_title_season", seriesName, name)
        else -> Words.plain(name)
    }

    /** One picture of a kind: "Poster", "Backdrop", an episode's main picture "Still". */
    fun label(type: ImageType?, wire: String, of: ItemKind? = null): Words = when {
        type == ImageType.PRIMARY && of == ItemKind.EPISODE -> words("img_still")
        type == ImageType.BACKDROP -> words("img_backdrop")
        else -> type?.label ?: Words.plain(wire)
    }

    fun kindLabel(kind: ItemKind, wire: String): Words = when (kind) {
        ItemKind.MOVIE -> words("img_kind_films")
        ItemKind.SERIES -> words("img_kind_shows")
        ItemKind.SEASON -> words("img_kind_seasons")
        ItemKind.EPISODE -> words("img_kind_episodes")
        ItemKind.BOX_SET -> words("img_kind_collections")
        ItemKind.MUSIC_VIDEO -> words("img_kind_music_videos")
        ItemKind.VIDEO -> words("img_kind_other_videos")
        else -> Words.plain(wire)
    }

    /** The size guide as rules: each type for any kind, and an episode's main image as a 16:9 still. */
    data class Rule(val type: ImageType, val itemKind: ItemKind?, val minWidth: Int, val ratio: Double?, val transparent: Boolean = false)

    val rules: List<Rule> = ImageType.entries.map { t -> RemoteImages.spec(t).let { Rule(t, null, it.goodWidth, it.ratio, it.transparent) } } +
        RemoteImages.spec(ImageType.PRIMARY, episode = true).let { Rule(ImageType.PRIMARY, ItemKind.EPISODE, it.goodWidth, it.ratio) }
}

/** A kind of picture the server's TMDb plugin shrinks: [wire] ("Logo", "Still", "Profile"), fetched at [size] ("w45"). */
data class ShrunkKind(val wire: String, val size: String) {
    private val label: Words get() = when (wire) {
        "Primary" -> words("img_many_posters")
        "Backdrop" -> words("img_many_backdrops")
        "Logo" -> words("img_many_logos")
        "Still" -> words("img_many_stills")
        "Profile" -> words("img_many_people")
        else -> Words.plain(wire)
    }

    /** "Logos from TMDb are now fetched at full size". */
    val restoredLine: Words get() = words("img_shrunk_restored", label)

    /** "Logos from TMDb are limited to 45 pixels wide". */
    val line: Words get() {
        val pixels = size.drop(1).toIntOrNull() ?: return words("img_shrunk_other", label, size)
        return if (size.startsWith("h")) words("img_shrunk_high", label, pixels) else words("img_shrunk_wide", label, pixels)
    }
}

/** How an image provider answered for a few of the library's own titles. */
enum class ProviderAnswer(val wire: String) { ANSWERS("ok"), NOTHING("nothing"), FAILS("failed"), OFF("off") }

data class ProviderCheck(val name: String, val answer: ProviderAnswer) {
    /** What to say of it when it isn't simply answering. */
    val line: Words? get() = when (answer) {
        ProviderAnswer.ANSWERS -> null
        ProviderAnswer.NOTHING -> words("img_provider_nothing", name)
        ProviderAnswer.FAILS -> words("img_provider_fails", name)
        ProviderAnswer.OFF -> words("img_provider_off", name)
    }
    val warns: Boolean get() = answer == ProviderAnswer.FAILS
}

/** The Companion's check of the server's image providers (feature [FEATURE]); it changes nothing by itself. */
data class ImageProvidersCheck(val shrunk: List<ShrunkKind>, val providers: List<ProviderCheck>, val tried: Int) {
    val logosShrunk: Boolean get() = shrunk.any { it.wire == ImageType.LOGO.wire }

    /** "TheMovieDb and Fanart are answering." */
    val answering: Words? get() = providers.filter { it.answer == ProviderAnswer.ANSWERS }.map { it.name }.takeIf { it.isNotEmpty() }
        ?.let { plural("img_providers_answering", it.size, dev.raven.core.words.listed(it)) }

    /** Fanart.tv, the other large source of logos, has a plugin of its own that Jellyfin doesn't come with. */
    val fanartMissing: Boolean get() = tried > 0 && providers.none { it.name.equals("Fanart", ignoreCase = true) }

    companion object {
        /** The Companion lists this when it can check the providers and replace shrunken logos. */
        const val FEATURE = "imageproviders"
    }
}

/** A saved logo as small as one of TMDb's shrunken sizes. */
data class ShrunkLogo(val itemId: String, val name: String, val width: Int, val height: Int) {
    val size: Words get() = Words.plain("$width×$height")
}

/** One title in a fix run: which picture to find for it. */
data class FixStep(val itemId: String, val type: ImageType, val title: dev.raven.core.words.Words)

/**
 * The overview's "Fix these": the titles listed, one after another, each opened on Images with the
 * found pictures of the kind it needs (the kind filtered by, else the first missing, else the
 * first flawed); picking one moves on to the next.
 */
object ImageFixRun {
    fun steps(problems: List<ImageProblem>, onlyType: ImageType? = null): List<FixStep> = problems.mapNotNull { p ->
        val type = onlyType?.takeIf { t -> t in p.missing || p.flaws.any { it.type == t } }
            ?: p.missing.firstOrNull()
            ?: p.flaws.firstNotNullOfOrNull { it.type }
            ?: return@mapNotNull null
        FixStep(p.itemId, type, p.title)
    }

    /** "Find missing" asks only for titles missing something. */
    fun missingIds(problems: List<ImageProblem>): List<String> = problems.filter { it.missing.isNotEmpty() }.map { it.itemId }
}
