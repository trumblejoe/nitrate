package dev.raven.core.admin

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.joined
import dev.raven.core.model.MediaItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit

/** The signed-in account and what it may do on the server. */
data class AccountInfo(
    val id: String,
    val name: String,
    val isAdmin: Boolean,
    val canDelete: Boolean = isAdmin,
    /** May create and edit collections (playlists are anyone's). */
    val canManageCollections: Boolean = isAdmin,
    /**
     * A metadata editor's libraries (Companion feature `metadata`, `GET /Raven/Metadata/Me`);
     * [MetadataEditorScope.NONE] without the Companion, for admins too (they edit everything anyway).
     */
    val metadataEditor: MetadataEditorScope = MetadataEditorScope.NONE,
) {
    /** May edit metadata somewhere: an admin, or a metadata editor. */
    val editsMetadata: Boolean get() = isAdmin || metadataEditor.isEditor

    /** May edit the metadata of titles in [libraryId] (bulk editing on a library's list). */
    fun canEditMetadataIn(libraryId: String?): Boolean = isAdmin || metadataEditor.covers(libraryId)
}

/** Editable metadata of one item. Dates are "YYYY-MM-DD". [lockedFields] use Jellyfin's names (Name, Overview, Genres...). */
data class ItemMetadata(
    val id: String,
    val name: String = "",
    val originalTitle: String? = null,
    /** The language the title was made in, as the server has it ("en"); an episode usually leaves it to its show. */
    val originalLanguage: String? = null,
    val sortName: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val productionYear: Int? = null,
    val premiereDate: String? = null,
    val endDate: String? = null,
    /** A show's state ([SeriesState.wire]) and the order its files are numbered in ([EpisodeNumbering.wire]; null: as aired). */
    val status: String? = null,
    val displayOrder: String? = null,
    /** The language and country this title's metadata is fetched in, instead of its library's (episodes follow their show). */
    val metadataLanguage: String? = null,
    val metadataCountry: String? = null,
    val officialRating: String? = null,
    val communityRating: Float? = null,
    val criticRating: Float? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val people: List<PersonCredit> = emptyList(),
    /** Episode and season numbering (episodes: season in [parentIndexNumber]). */
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val airsBeforeSeason: Int? = null,
    val airsBeforeEpisode: Int? = null,
    val airsAfterSeason: Int? = null,
    val providerIds: Map<String, String> = emptyMap(),
    /** The title's pages on the providers' sites (Jellyfin's external links), name → address. */
    val links: List<Pair<String, String>> = emptyList(),
    /** Locks the whole item against metadata refreshes. */
    val lockData: Boolean = false,
    val lockedFields: List<String> = emptyList(),
    /** Where the file is on the server (read only): its folder and file names often say which film or edition it is. */
    val path: String? = null,
)

/** A cast or crew credit: [type] is Actor, Director, Writer, Producer, GuestStar... */
data class PersonCredit(val name: String, val role: String? = null, val type: String = "Actor")

/** A possible match from an online database, for "Identify". */
data class RemoteMatch(
    val name: String,
    val year: Int?,
    val overview: String?,
    val imageUrl: String?,
    val providerName: String?,
    val providerIds: Map<String, String>,
    /** The server's own JSON for this result, sent back unchanged to apply it. */
    internal val raw: String,
)

/**
 * An ID a provider on the server accepts for this kind of title (from Jellyfin's ExternalIdInfos):
 * [key] is what's stored ("Tmdb", "Imdb", "MusicBrainzAlbum"…), [name] the provider's own name.
 */
data class ExternalIdField(val key: String, val name: String, val type: String?) {
    /** "TheMovieDb", or "MusicBrainz (album)" when one provider has several kinds of ID. */
    val label get() = if (type.isNullOrBlank() || type == "Movie" || type == "Series") name else "$name ($type)"
}

/** The ID fields to show: what the providers accept, then any other IDs the title already has. */
object ExternalIds {
    fun fields(accepted: List<ExternalIdField>, existing: Map<String, String>): List<ExternalIdField> {
        val known = accepted.distinctBy { it.key }
        return known + existing.keys.filter { k -> known.none { it.key.equals(k, ignoreCase = true) } }.sorted().map { ExternalIdField(it, it, null) }
    }

    /**
     * What a pasted ID or link is: an IMDb "tt…" anywhere, a TMDb or TVDb page's number, else bare
     * digits as [digitsAre] (TMDb by default). Null when nothing recognisable is in it.
     */
    fun guess(text: String, digitsAre: String = "Tmdb"): Pair<String, String>? {
        val t = text.trim()
        Regex("tt\\d{5,}").find(t)?.let { return "Imdb" to it.value }
        Regex("themoviedb\\.org/(?:movie|tv|collection|person)/(\\d+)").find(t)?.let { return "Tmdb" to it.groupValues[1] }
        Regex("thetvdb\\.com/.*?[?&/](?:id=|series/|dereferrer/series/)(\\d+)").find(t)?.let { return "Tvdb" to it.groupValues[1] }
        return if (Regex("\\d+").matches(t)) digitsAre to t else null
    }
}

/** An image provider on the server and the kinds of image it has for this title. */
data class ImageProvider(val name: String, val types: Set<ImageType>)

/** Found images in the order worth picking from: biggest first, then best rated. */
/**
 * What a kind of image should be: its shape, and the size that looks good ([goodWidth]×[goodHeight],
 * below which it's "small": likely blocky on a TV) and the best worth having. Logos and clear art
 * are transparent PNGs of any height.
 */
/** [ratio]: width over height it should be near (the overview's "wrong shape" beyond 15%), null for any shape. */
data class ImageSpec(val shape: String, val goodWidth: Int, val goodHeight: Int, val bestWidth: Int, val bestHeight: Int, val ratio: Double? = null, val transparent: Boolean = false) {
    /** "2:3 · good 1000×1500, best 2000×3000". */
    val line: String get() = "$shape · good ${goodWidth}×$goodHeight, best ${bestWidth}×$bestHeight"
}

object RemoteImages {
    /** The most found images asked for at once. */
    const val LIMIT = 80

    private val tmdbSized = Regex("^(https?://(?:image\\.tmdb\\.org|media\\.themoviedb\\.org)/t/p/)[^/]+/", RegexOption.IGNORE_CASE)

    /**
     * [url] at the size it was uploaded. The server's TMDb plugin has a size to fetch for each kind,
     * and hands out shrunken files when one is set (a logo at "w45" is 45 pixels wide); someone
     * choosing a picture by hand is always offered the original. Other addresses stay as they are.
     */
    fun original(url: String): String = tmdbSized.replace(url) { it.groupValues[1] + "original/" }

    /**
     * The line naming the providers that gave nothing of what was asked of all of them ([offering]:
     * those that have this kind): the server answers the same for one that failed as for one with
     * nothing. Null when each gave something, or when the list was cut short at [LIMIT] (the rest
     * may only have been left out).
     */
    fun silent(offering: List<String>, images: List<RemoteImage>, allLanguages: Boolean): Words? {
        if (images.size >= LIMIT) return null
        val gave = images.mapNotNull { it.providerName?.lowercase() }.toSet()
        val none = offering.distinct().filter { it.lowercase() !in gave }
        if (none.isEmpty()) return null
        val names = dev.raven.core.words.listed(none)
        return if (allLanguages) words("img_nothing_from", names) else words("img_nothing_from_language", names)
    }

    fun best(images: List<RemoteImage>): List<RemoteImage> =
        images.sortedWith(compareByDescending<RemoteImage> { (it.width ?: 0).toLong() * (it.height ?: 0) }.thenByDescending { it.rating ?: 0.0 })

    /** The size guide for [type]; an episode's main image ([episode]) is a 16:9 still, not a poster. */
    fun spec(type: ImageType, episode: Boolean = false): ImageSpec = when (type) {
        ImageType.PRIMARY -> if (episode) ImageSpec("16:9", 1280, 720, 1920, 1080, 16.0 / 9) else ImageSpec("2:3", 1000, 1500, 2000, 3000, 2.0 / 3)
        ImageType.BACKDROP -> ImageSpec("16:9", 1920, 1080, 3840, 2160, 16.0 / 9)
        ImageType.THUMB -> ImageSpec("16:9", 1280, 720, 1920, 1080, 16.0 / 9)
        ImageType.LOGO -> ImageSpec("wide, transparent PNG", 800, 310, 1600, 620, transparent = true)
        ImageType.BANNER -> ImageSpec("about 5.4:1", 758, 140, 1000, 185, 758.0 / 140)
        ImageType.ART -> ImageSpec("16:9, transparent PNG", 1000, 562, 2000, 1124, 16.0 / 9, transparent = true)
        ImageType.DISC -> ImageSpec("1:1, transparent PNG", 1000, 1000, 1000, 1000, 1.0, transparent = true)
    }

    /** Small for its kind (narrower than the guide's "good" width): likely to look blocky on a TV. */
    fun isSmall(type: ImageType, width: Int?, height: Int?, episode: Boolean = false): Boolean {
        val w = width ?: return false
        return w < spec(type, episode).goodWidth
    }

    /** Why it's small: "under 1000×1500"; null when it isn't (or its size isn't known). */
    fun shortfall(type: ImageType, width: Int?, height: Int?, episode: Boolean = false): Words? =
        if (!isSmall(type, width, height, episode)) null else spec(type, episode).let { words("img_under", it.goodWidth, it.goodHeight) }

    /** No language: on TMDb (and the others) an image with no words on it. */
    fun isTextless(image: RemoteImage): Boolean = image.language.isNullOrBlank()

    /** A found image's band: "TheMovieDb · Textless · 2000×3000", "Fanart · EN · 600×900 · small: under 1000×1500". */
    fun band(type: ImageType, image: RemoteImage, episode: Boolean = false, source: Boolean = true): Words = listOfNotNull(
        image.providerName?.takeIf { source }?.let(Words::plain),
        (if (isTextless(image)) words("img_textless") else image.language?.uppercase()?.let(Words::plain))?.takeIf { source },
        size(image.width, image.height)?.let(Words::plain),
        shortfall(type, image.width, image.height, episode)?.let { words("img_small_under", it) },
        words("img_no_transparency_lower").takeIf { isOpaque(type, image) },
    ).joined()

    /** [image] with what was read from its file ([facts]): its size where the provider gave none, and whether it's see-through. */
    fun sized(image: RemoteImage, facts: ImageFacts?): RemoteImage {
        if (facts == null) return image
        val sized = if (!sizeMissing(image) || facts.width == null || facts.height == null) image else image.copy(width = facts.width, height = facts.height)
        return sized.copy(transparent = facts.transparent ?: sized.transparent)
    }

    /** Whether the provider left out [image]'s size (it's read from the file instead). */
    fun sizeMissing(image: RemoteImage): Boolean = image.width == null || image.width <= 0 || image.height == null || image.height <= 0

    /** Whether [image]'s file needs reading: no size, or a kind that should be see-through (logos, clear art, discs). */
    fun needsReading(type: ImageType, image: RemoteImage): Boolean = sizeMissing(image) || (spec(type).transparent && image.transparent == null)

    /**
     * Why [text] can't be used as an image's address ("From a link": sites with no Jellyfin
     * provider, such as MediUX or ThePosterDB), or null when it can. The server downloads it, and
     * the Companion refuses addresses inside the network for metadata editors.
     */
    fun linkProblem(text: String): Words? {
        val t = text.trim()
        if (t.isEmpty()) return words("img_link_empty")
        if (!t.startsWith("https://") && !t.startsWith("http://")) return words("img_link_https")
        val host = t.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
        if (host == "localhost" || host.endsWith(".local") || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.")) return words("img_link_local")
        if (host.isBlank() || '.' !in host) return words("img_link_not_web")
        return null
    }

    /** Kinds seen over the title's picture before they're picked (they're drawn over it on its pages). */
    val PREVIEWED = setOf(ImageType.LOGO, ImageType.ART)

    /** A kind that should be see-through whose file isn't (a logo on a solid background). */
    fun isOpaque(type: ImageType, image: RemoteImage): Boolean = spec(type).transparent && image.transparent == false

    /**
     * [images] with every file that needs it read ([needsReading]), [parallel] at a time, then
     * biggest first again: so sizes the provider left out count in the order and the small filter.
     */
    suspend fun measured(type: ImageType, images: List<RemoteImage>, read: suspend (String) -> ImageFacts?, parallel: Int = 6): List<RemoteImage> = kotlinx.coroutines.coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(parallel)
        val out = images.map { img ->
            async {
                if (!needsReading(type, img)) img
                else gate.withPermit { sized(img, runCatching { read(img.url) }.getOrNull()) }
            }
        }.awaitAll()
        best(out)
    }

    /** "2000×3000", or null when not known. */
    fun size(width: Int?, height: Int?): String? = if (width == null || height == null) null else "${width}×$height"
}

/** Where a new image goes among a kind that holds several (backdrops). */
enum class ImagePlacement(val label: Words, val note: Words) {
    REPLACE_MAIN(words("img_place_replace_main"), words("img_place_replace_main_note")),
    ADD_AS_MAIN(words("img_place_add_as_main"), words("img_place_add_as_main_note")),
    ADD(words("img_place_add"), words("img_place_add_note")),
}

/** Adding an image where it was asked to go (Jellyfin always adds a backdrop at the end). */
object ImagePlacing {
    /** Kinds Jellyfin keeps several of; any other kind holds one image, which a new one replaces. */
    fun holdsSeveral(type: ImageType) = type == ImageType.BACKDROP

    /**
     * Runs [add] (a download or upload of a [type] image), then moves the new image to the front
     * and drops the old main one as [placement] says. For kinds that hold one image, [add] alone
     * already replaces it.
     */
    suspend fun place(server: dev.raven.core.MediaServer, itemId: String, type: ImageType, placement: ImagePlacement, add: suspend () -> Unit) {
        if (!holdsSeveral(type)) return add()
        val before = server.itemImages(itemId).count { it.type == type }
        add()
        if (placement == ImagePlacement.ADD || before == 0) return
        val newest = server.itemImages(itemId).filter { it.type == type }.maxOfOrNull { it.index ?: 0 } ?: return
        if (newest > 0) server.moveImage(itemId, type, newest, 0)
        // The old main one is now second.
        if (placement == ImagePlacement.REPLACE_MAIN) server.deleteImage(itemId, type, 1)
    }
}

/** Image types an item can have: [label] as a heading ("Backdrops"), [one] for one image ("Backdrop"), [lower] inside a sentence ("backdrop"). */
enum class ImageType(val wire: String, val label: Words, val one: Words, val lower: Words) {
    PRIMARY("Primary", words("img_type_primary"), words("img_type_primary"), words("img_type_primary_lower")),
    BACKDROP("Backdrop", words("img_type_backdrop"), words("img_type_backdrop_one"), words("img_type_backdrop_lower")),
    LOGO("Logo", words("img_type_logo"), words("img_type_logo"), words("img_type_logo_lower")),
    THUMB("Thumb", words("img_type_thumb"), words("img_type_thumb"), words("img_type_thumb_lower")),
    BANNER("Banner", words("img_type_banner"), words("img_type_banner"), words("img_type_banner_lower")),
    ART("Art", words("img_type_art"), words("img_type_art"), words("img_type_art_lower")),
    DISC("Disc", words("img_type_disc"), words("img_type_disc"), words("img_type_disc_lower")),
}

/** An image the item has now. */
data class ItemImage(val type: ImageType, val index: Int?, val width: Int?, val height: Int?, val url: String)

/** An image the server can fetch from a provider. */
data class RemoteImage(
    val url: String,
    val thumbnailUrl: String?,
    val providerName: String?,
    val width: Int?,
    val height: Int?,
    val language: String?,
    val rating: Double?,
    /** Whether the file can be see-through, once read from it (providers don't say); null until then. */
    val transparent: Boolean? = null,
)

/** What reading the start of an image's file told: its size, and whether it can be see-through. */
data class ImageFacts(val width: Int?, val height: Int?, val transparent: Boolean?)

/** A scheduled task (library scan, trickplay, cleanup...). */
data class ServerTask(
    val id: String,
    val name: String,
    val category: String?,
    val description: String?,
    val state: TaskState,
    /** 0-100 while running. */
    val progress: Double?,
    val lastResult: String?,
    val lastError: String?,
    /** ISO-8601 end time of the last run. */
    val lastRunEnded: String?,
    /** What the task is known by, the same on every server ("RavenFindIntros"). */
    val key: String = "",
    /** When it runs by itself; empty: only when started. */
    val triggers: List<TaskTrigger> = emptyList(),
)

enum class TaskState { IDLE, RUNNING, CANCELLING }

data class ActivityEntry(
    val id: Long,
    val name: String,
    val overview: String?,
    val type: String?,
    /** ISO-8601. */
    val date: String,
    val severity: String?,
)

/** A connected client on the server. */
data class ServerSession(
    val id: String,
    val userName: String?,
    val client: String?,
    val deviceName: String?,
    val deviceId: String?,
    val nowPlaying: MediaItem?,
    val positionMs: Long?,
    val isPaused: Boolean,
    val playMethod: String?,
    val remoteAddress: String?,
    val lastActivity: String?,
    val supportsRemoteControl: Boolean,
    val supportsMediaControl: Boolean,
    /** Whose session it is (dashed id). */
    val userId: String? = null,
    /** The audio and subtitle streams playing there (-1: subtitles off), its volume (0–100). */
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
    val volume: Int? = null,
    val isMuted: Boolean = false,
    /** The general commands it says it takes ("MoveUp", "DisplayMessage"…). */
    val supportedCommands: List<String> = emptyList(),
) {
    /** It can be steered round its menus with arrows, OK, Back and Home. */
    val navigable: Boolean get() = GeneralCommand.NAVIGATION.all { it.wire in supportedCommands }

    /** The phone can open pages and titles there, and type into it (Raven on TV). */
    val choosable: Boolean get() = navigable && GeneralCommand.CHOOSING.all { it in supportedCommands }
}

/** An account on the server, with the permissions admins usually change. */
data class UserAccount(
    val id: String,
    val name: String,
    val hasPassword: Boolean,
    val lastLogin: String?,
    val lastActivity: String?,
    val permissions: UserPermissions,
)

data class UserPermissions(
    val isAdministrator: Boolean = false,
    val isDisabled: Boolean = false,
    val isHidden: Boolean = false,
    val enableRemoteAccess: Boolean = true,
    val enableMediaPlayback: Boolean = true,
    val enableVideoTranscoding: Boolean = true,
    val enableAudioTranscoding: Boolean = true,
    val enableRemuxing: Boolean = true,
    val enableContentDownloading: Boolean = true,
    val enableContentDeletion: Boolean = false,
    val enableLiveTvAccess: Boolean = true,
    val enableCollectionManagement: Boolean = false,
    val enableSubtitleManagement: Boolean = false,
    val enableRemoteControlOfOtherUsers: Boolean = false,
    val enableAllFolders: Boolean = true,
)

/** How much a refresh redoes: new files only, missing metadata, or everything. */
enum class RefreshMode(val label: Words) {
    NEW_FILES(words("refresh_new_files")),
    MISSING(words("refresh_missing")),
    REPLACE_ALL(words("refresh_replace_all")),
}

/**
 * The fields Jellyfin can lock one by one against refreshes (its MetadataField names in [wire]).
 * Other fields can only be kept by locking the whole item.
 */
enum class LockableField(val wire: String, val label: Words) {
    NAME("Name", words("lockable_name")),
    OVERVIEW("Overview", words("lockable_overview")),
    GENRES("Genres", words("lockable_genres")),
    TAGS("Tags", words("lockable_tags")),
    STUDIOS("Studios", words("lockable_studios")),
    CAST("Cast", words("lockable_cast")),
    OFFICIAL_RATING("OfficialRating", words("lockable_official_rating")),
    RUNTIME("Runtime", words("lockable_runtime")),
    PRODUCTION_LOCATIONS("ProductionLocations", words("lockable_production_locations")),
    ;

    companion object {
        fun of(wire: String) = entries.firstOrNull { it.wire.equals(wire, ignoreCase = true) }
    }
}

/** Playback commands an admin can send to another client. */
enum class SessionCommand(val wire: String, val label: String) {
    STOP("Stop", "Stop"),
    PAUSE("Pause", "Pause"),
    UNPAUSE("Unpause", "Resume"),
    PLAY_PAUSE("PlayPause", "Play/pause"),
    NEXT("NextTrack", "Next"),
    PREVIOUS("PreviousTrack", "Previous"),
}

/** Non-playback commands for another client (volume, messages...), by Jellyfin's names. */
enum class GeneralCommand(val wire: String) {
    VOLUME_UP("VolumeUp"), VOLUME_DOWN("VolumeDown"), TOGGLE_MUTE("ToggleMute"), GO_HOME("GoHome"),
    // Moving around another app's menus (Raven on TV takes these as remote keys).
    MOVE_UP("MoveUp"), MOVE_DOWN("MoveDown"), MOVE_LEFT("MoveLeft"), MOVE_RIGHT("MoveRight"), SELECT("Select"), BACK("Back"),
    // Straight to a page (Raven on TV).
    GO_TO_SEARCH("GoToSearch");

    companion object {
        /** What a device must say it takes to be steered round its menus. */
        val NAVIGATION = listOf(MOVE_UP, MOVE_DOWN, MOVE_LEFT, MOVE_RIGHT, SELECT, BACK, GO_HOME)

        /** Jellyfin's commands for opening a library or title (with arguments: `MediaServer.showOn`). */
        const val DISPLAY_CONTENT = "DisplayContent"

        /** Jellyfin's command for typing text into the field in use (`MediaServer.typeOn`). */
        const val SEND_STRING = "SendString"

        /**
         * What a device must say it takes for the phone to choose for it: go to a page, show a
         * title, type (Raven on TV reports these; other apps' TVs mostly ignore them).
         */
        val CHOOSING = listOf(GO_TO_SEARCH.wire, DISPLAY_CONTENT, SEND_STRING)
    }
}
