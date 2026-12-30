package dev.raven.core.jellyfin

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import dev.raven.core.admin.AccountInfo
import dev.raven.core.admin.ActivityEntry
import dev.raven.core.admin.ImageType
import dev.raven.core.admin.ItemImage
import dev.raven.core.admin.ItemMetadata
import dev.raven.core.admin.PersonCredit
import dev.raven.core.admin.RefreshMode
import dev.raven.core.admin.RemoteImage
import dev.raven.core.admin.RemoteMatch
import dev.raven.core.admin.ServerSession
import dev.raven.core.admin.ServerTask
import dev.raven.core.admin.SessionCommand
import dev.raven.core.admin.TaskState
import dev.raven.core.admin.TaskTrigger
import dev.raven.core.admin.TriggerKind
import dev.raven.core.admin.UserAccount
import dev.raven.core.admin.UserPermissions
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.admin.MetadataEdit
import dev.raven.core.admin.MetadataEditKind
import dev.raven.core.admin.MetadataEditRefused
import dev.raven.core.admin.MetadataEditor
import dev.raven.core.admin.MetadataEditorScope
import dev.raven.core.admin.MetadataEditors
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Server administration for [JellyfinClient]. Item metadata and user policies are edited by
 * changing the server's own JSON and sending it back whole, so fields Raven doesn't know about
 * are kept as they were.
 */
internal class JellyfinAdmin(private val c: JellyfinClient) {
    private suspend fun json(vararg segments: String, query: Map<String, Any?> = emptyMap()): JsonElement =
        JellyfinJson.parseToJsonElement(c.get(*segments, query = query).bodyAsText())

    private suspend fun send(method: String, segments: Array<out String>, body: JsonElement? = null, query: Map<String, Any?> = emptyMap()): HttpResponse {
        val url = c.url(*segments, query = query)
        return with(c) {
            when (method) {
                "DELETE" -> http.delete(url) { auth() }
                else -> http.post(url) {
                    auth()
                    if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
                }
            }
        }
    }

    private suspend fun post(vararg segments: String, body: JsonElement? = null, query: Map<String, Any?> = emptyMap()) = send("POST", segments, body, query)
    private suspend fun delete(vararg segments: String) = send("DELETE", segments)

    // ---- Account ----

    /** The account last read, with the account it belongs to: metadata calls choose their route by it. */
    private var known: Pair<String, AccountInfo>? = null

    private fun accountKey() = c.accountKey ?: "${c.baseUrl}|${c.userId}"

    suspend fun account(): AccountInfo {
        val key = accountKey()
        val me = json("Users", "Me").jsonObject
        val policy = me["Policy"]?.jsonObject
        val admin = policy?.bool("IsAdministrator") == true
        return AccountInfo(
            id = normalizeId(me.str("Id").orEmpty()),
            name = me.str("Name").orEmpty(),
            isAdmin = admin,
            canDelete = policy?.bool("EnableContentDeletion") == true || admin,
            canManageCollections = policy?.bool("EnableCollectionManagement") == true || admin,
            // Admins edit everything through Jellyfin itself: nothing to ask.
            metadataEditor = if (admin) MetadataEditorScope.NONE else editorScope(),
        ).also { known = key to it }
    }

    /** The account's metadata editor scope from the Companion; none without it (or when it can't say). */
    private suspend fun editorScope(): MetadataEditorScope {
        if (!c.companionHas(MetadataEditors.FEATURE)) return MetadataEditorScope.NONE
        return runCatching {
            val o = JellyfinJson.parseToJsonElement(c.get("Raven", "Metadata", "Me").bodyAsText()).jsonObject
            MetadataEditorScope(
                isEditor = o.ci("isEditor")?.jsonPrimitive?.booleanOrNull == true,
                allLibraries = o.ci("allLibraries")?.jsonPrimitive?.booleanOrNull == true,
                libraryIds = o.ci("libraryIds")?.strings().orEmpty().map(::normalizeId),
            )
        }.getOrDefault(MetadataEditorScope.NONE)
    }

    /** The signed-in account, as last read (asked when not yet known for this account). */
    private suspend fun me(): AccountInfo = known?.takeIf { it.first == accountKey() }?.second ?: account()

    /**
     * Whether metadata changes go through the Companion: every account that isn't an admin, where
     * the Companion offers metadata editors (it checks the scope itself and says why not).
     */
    private suspend fun viaCompanion(): Boolean = !me().isAdmin && c.companionHas(MetadataEditors.FEATURE)

    /** The file path for an editor who may edit [itemId] (asked straight; null for anyone else or without the Companion). */
    private suspend fun editorPath(itemId: String): String? {
        if (!viaCompanion() || !me().metadataEditor.isEditor) return null
        return runCatching {
            val o = JellyfinJson.parseToJsonElement(c.get("Raven", "Metadata", "Items", dashless(itemId), "Access").bodyAsText()).jsonObject
            o.ci("path")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /** Admins: true without asking; editors: the Companion's answer for that title, kept briefly; anyone else false. */
    suspend fun canEditMetadata(itemId: String): Boolean {
        val account = me()
        if (account.isAdmin) return true
        if (!account.metadataEditor.isEditor || !c.companionHas(MetadataEditors.FEATURE)) return false
        val segments = arrayOf("Raven", "Metadata", "Items", dashless(itemId), "Access")
        return c.shared(dev.raven.core.cache.AnswerKind.COMPANION, segments) {
            try {
                val o = JellyfinJson.parseToJsonElement(c.get(*segments).bodyAsText()).jsonObject
                o.ci("canEdit")?.jsonPrimitive?.booleanOrNull == true
            } catch (e: ClientRequestException) {
                // Not visible to the caller (404) or refused: not editable.
                if (e.response.status.value in 400..499) false else throw e
            }
        }
    }

    /**
     * A call to the Companion's metadata editor routes (`/Raven/Metadata/…`); a refusal becomes
     * [MetadataEditRefused] with the server's own message.
     */
    private suspend fun editor(method: String, vararg segments: String, body: OutgoingContent? = null, query: Map<String, Any?> = emptyMap()): HttpResponse {
        val url = c.url("Raven", "Metadata", *segments, query = query)
        return try {
            with(c) {
                when (method) {
                    "GET" -> http.get(url) { auth() }
                    "DELETE" -> http.delete(url) { auth() }
                    else -> http.post(url) {
                        auth()
                        if (body != null) setBody(body)
                    }
                }
            }
        } catch (e: ClientRequestException) {
            throw refusal(e.response)
        }
    }

    private suspend fun refusal(response: HttpResponse): MetadataEditRefused {
        val status = response.status.value
        val said = runCatching { dev.raven.core.companion.CompanionSaid.said(response.bodyAsText()) }.getOrNull()
        return MetadataEditRefused(said ?: MetadataEditRefused.defaultMessage(status), status)
    }

    private fun jsonBody(e: JsonElement) = TextContent(e.toString(), ContentType.Application.Json)

    /** Item paths: the Companion's for editors, Jellyfin's own for admins. */
    private fun item(itemId: String) = dashless(itemId)

    // ---- Metadata ----

    suspend fun metadata(itemId: String): ItemMetadata {
        val o = json("Items", itemId).jsonObject
        return ItemMetadata(
            id = normalizeId(o.str("Id") ?: itemId),
            name = o.str("Name").orEmpty(),
            originalTitle = o.str("OriginalTitle"),
            originalLanguage = o.str("OriginalLanguage")?.takeIf { it.isNotBlank() },
            sortName = o.str("ForcedSortName") ?: o.str("SortName"),
            overview = o.str("Overview"),
            tagline = o["Taglines"]?.strings()?.firstOrNull(),
            productionYear = o.int("ProductionYear"),
            premiereDate = o.str("PremiereDate")?.take(10),
            endDate = o.str("EndDate")?.take(10),
            status = o.str("Status")?.takeIf { it.isNotBlank() },
            displayOrder = o.str("DisplayOrder")?.takeIf { it.isNotBlank() },
            metadataLanguage = o.str("PreferredMetadataLanguage")?.takeIf { it.isNotBlank() },
            metadataCountry = o.str("PreferredMetadataCountryCode")?.takeIf { it.isNotBlank() },
            officialRating = o.str("OfficialRating"),
            communityRating = o.double("CommunityRating")?.toFloat(),
            criticRating = o.double("CriticRating")?.toFloat(),
            genres = o["Genres"]?.strings().orEmpty(),
            tags = o["Tags"]?.strings().orEmpty(),
            studios = (o["Studios"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("Name") },
            people = (o["People"] as? JsonArray).orEmpty().mapNotNull { p ->
                (p as? JsonObject)?.let { PersonCredit(it.str("Name") ?: return@let null, it.str("Role"), it.str("Type") ?: "Actor") }
            },
            indexNumber = o.int("IndexNumber"),
            parentIndexNumber = o.int("ParentIndexNumber"),
            airsBeforeSeason = o.int("AirsBeforeSeasonNumber"),
            airsBeforeEpisode = o.int("AirsBeforeEpisodeNumber"),
            airsAfterSeason = o.int("AirsAfterSeasonNumber"),
            providerIds = (o["ProviderIds"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap(),
            links = (o["ExternalUrls"] as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.let { u -> (u.str("Name") ?: return@let null) to (u.str("Url") ?: return@let null) } },
            lockData = o.bool("LockData") == true,
            lockedFields = o["LockedFields"]?.strings().orEmpty(),
            // Jellyfin gives the path to admins; an editor gets it from the Companion for titles they may edit.
            path = o.str("Path")?.takeIf { it.isNotBlank() } ?: editorPath(itemId),
        )
    }

    suspend fun saveMetadata(m: ItemMetadata) {
        // Read-only parts the server doesn't take back (12.4 even fails to parse its own Trickplay).
        val current = JsonObject(json("Items", m.id).jsonObject - READ_ONLY_ITEM_FIELDS)
        val existingPeople = (current["People"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val updated = JsonObject(
            current + mapOf(
                "Name" to JsonPrimitive(m.name),
                "OriginalTitle" to m.originalTitle.json(),
                "OriginalLanguage" to m.originalLanguage.json(),
                "ForcedSortName" to m.sortName.json(),
                "Overview" to m.overview.json(),
                "Taglines" to JsonArray(listOfNotNull(m.tagline?.takeIf { it.isNotBlank() }).map(::JsonPrimitive)),
                "ProductionYear" to (m.productionYear?.let(::JsonPrimitive) ?: JsonNull),
                "PremiereDate" to (m.premiereDate?.takeIf { it.isNotBlank() }?.let { JsonPrimitive("${it}T00:00:00.0000000Z") } ?: JsonNull),
                "EndDate" to (m.endDate?.takeIf { it.isNotBlank() }?.let { JsonPrimitive("${it}T00:00:00.0000000Z") } ?: JsonNull),
                "Status" to m.status.json(),
                "DisplayOrder" to m.displayOrder.json(),
                "PreferredMetadataLanguage" to m.metadataLanguage.json(),
                "PreferredMetadataCountryCode" to m.metadataCountry.json(),
                "OfficialRating" to m.officialRating.json(),
                "CommunityRating" to (m.communityRating?.let(::JsonPrimitive) ?: JsonNull),
                "CriticRating" to (m.criticRating?.let(::JsonPrimitive) ?: JsonNull),
                "Genres" to JsonArray(m.genres.map(::JsonPrimitive)),
                "Tags" to JsonArray(m.tags.map(::JsonPrimitive)),
                "Studios" to JsonArray(m.studios.map { buildJsonObject { put("Name", it) } }),
                // Keep the server's person ids where the name is unchanged.
                "People" to JsonArray(m.people.map { p ->
                    val old = existingPeople.firstOrNull { it.str("Name") == p.name }
                    JsonObject((old ?: JsonObject(emptyMap())) + mapOf("Name" to JsonPrimitive(p.name), "Role" to p.role.json(), "Type" to JsonPrimitive(p.type)))
                }),
                "IndexNumber" to (m.indexNumber?.let(::JsonPrimitive) ?: JsonNull),
                "ParentIndexNumber" to (m.parentIndexNumber?.let(::JsonPrimitive) ?: JsonNull),
                "AirsBeforeSeasonNumber" to (m.airsBeforeSeason?.let(::JsonPrimitive) ?: JsonNull),
                "AirsBeforeEpisodeNumber" to (m.airsBeforeEpisode?.let(::JsonPrimitive) ?: JsonNull),
                "AirsAfterSeasonNumber" to (m.airsAfterSeason?.let(::JsonPrimitive) ?: JsonNull),
                "ProviderIds" to JsonObject(m.providerIds.mapValues { JsonPrimitive(it.value) }),
                "LockData" to JsonPrimitive(m.lockData),
                // Only names Jellyfin knows: anything else would make it refuse the whole save.
                "LockedFields" to JsonArray(m.lockedFields.mapNotNull { dev.raven.core.admin.LockableField.of(it)?.wire }.distinct().map(::JsonPrimitive)),
            ),
        )
        if (viaCompanion()) editor("POST", "Items", item(m.id), body = jsonBody(updated))
        else post("Items", m.id, body = updated)
    }

    // ---- Identify and refresh ----

    suspend fun remoteSearch(item: MediaItem, name: String, year: Int?, providerIds: Map<String, String> = emptyMap()): List<RemoteMatch> {
        val kind = when (item.kind) {
            ItemKind.MOVIE -> "Movie"
            ItemKind.SERIES -> "Series"
            ItemKind.BOX_SET -> "BoxSet"
            ItemKind.MUSIC_VIDEO -> "MusicVideo"
            ItemKind.PERSON -> "Person"
            else -> throw dev.raven.core.words.WordsException(dev.raven.core.words.words("admin_identify_kinds"))
        }
        val body = buildJsonObject {
            put("SearchInfo", buildJsonObject {
                put("Name", name)
                year?.let { put("Year", it) }
                put("ProviderIds", JsonObject(providerIds.filterValues { it.isNotBlank() }.mapValues { JsonPrimitive(it.value.trim()) }))
            })
            put("ItemId", item.id.replace("-", ""))
            put("IncludeDisabledProviders", true)
        }
        val results = JellyfinJson.parseToJsonElement(post("Items", "RemoteSearch", kind, body = body).bodyAsText()).jsonArray
        return results.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            RemoteMatch(
                name = o.str("Name").orEmpty(),
                year = o.int("ProductionYear"),
                overview = o.str("Overview"),
                imageUrl = o.str("ImageUrl"),
                providerName = o.str("SearchProviderName"),
                providerIds = (o["ProviderIds"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap(),
                raw = o.toString(),
            )
        }
    }

    /**
     * The Raven Metadata DB plugin's values for a title (its own route, open to anyone who can see
     * the title). Only a hint for the Details tab: without the plugin (404) or on any refusal, none.
     */
    suspend fun databaseValues(itemId: String): dev.raven.core.admin.DatabaseValues {
        val o = try {
            JellyfinJson.parseToJsonElement(c.get("RavenMetadataDb", "Items", dashless(itemId), "Values").bodyAsText()) as? JsonObject
        } catch (e: ClientRequestException) {
            if (e.response.status.value in 400..499) null else throw e
        } ?: return dev.raven.core.admin.DatabaseValues.NONE
        val entry = o.ci("entryId")?.jsonPrimitive?.contentOrNull ?: return dev.raven.core.admin.DatabaseValues.NONE
        val fields = dev.raven.core.admin.DbField.entries
        val sources = o.ci("sources") as? JsonObject ?: JsonObject(emptyMap())
        return dev.raven.core.admin.DatabaseValues(
            entryId = entry,
            values = fields.filter { !it.isList }.mapNotNull { f -> (o.ci(f.wire) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { f to it } }.toMap(),
            lists = fields.filter { it.isList }.associateWith { f -> o.ci(f.wire)?.strings().orEmpty() },
            sources = fields.mapNotNull { f ->
                val s = sources.ci(f.wire) as? JsonObject ?: return@mapNotNull null
                f to dev.raven.core.admin.FieldSource(s.ci("source")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null, s.ci("aiGenerated")?.jsonPrimitive?.booleanOrNull == true)
            }.toMap(),
        )
    }

    /**
     * The versions of a show the Raven Metadata DB plugin has (admins only: any refusal is none). One
     * from a plugin too old to say each season's episodes is left out: it also lost episode numbers
     * when a change of order fetched the show again.
     */
    suspend fun episodeVersions(entryId: String): List<dev.raven.core.admin.EpisodeVersion> {
        val list = try {
            JellyfinJson.parseToJsonElement(c.get("RavenMetadataDb", "Series", entryId, "Orderings").bodyAsText()) as? JsonArray
        } catch (e: ClientRequestException) {
            if (e.response.status.value in 400..499) null else throw e
        }
        fun JsonObject.texts(name: String) = (ci(name) as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap()
        fun JsonObject.number(name: String) = (ci(name) as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        return list.orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            dev.raven.core.admin.EpisodeVersion(
                key = (o.ci("key") as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null,
                type = (o.ci("type") as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null,
                isDefault = (o.ci("isDefault") as? JsonPrimitive)?.booleanOrNull == true,
                names = o.texts("name"), descriptions = o.texts("description"),
                madeBy = o.ci("madeBy")?.strings().orEmpty(),
                seasons = (o.ci("seasons") as? JsonArray).orEmpty().mapNotNull { s -> (s as? JsonObject)?.let { (it.number("number") ?: return@let null) to (it.number("episodes") ?: return@let null) } },
            )
        }.filter { it.seasons.isNotEmpty() }
    }

    suspend fun externalIdFields(itemId: String): List<dev.raven.core.admin.ExternalIdField> =
        (if (viaCompanion()) JellyfinJson.parseToJsonElement(editor("GET", "Items", item(itemId), "ExternalIdInfos").bodyAsText()) else json("Items", itemId, "ExternalIdInfos")).jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            dev.raven.core.admin.ExternalIdField(o.str("Key") ?: return@mapNotNull null, o.str("Name") ?: o.str("Key")!!, o.str("Type"))
        }

    suspend fun applyMatch(itemId: String, match: RemoteMatch, replaceImages: Boolean) {
        val body = JellyfinJson.parseToJsonElement(match.raw)
        val query = mapOf("replaceAllImages" to replaceImages)
        if (viaCompanion()) editor("POST", "Items", item(itemId), "Apply", body = jsonBody(body), query = query)
        else post("Items", "RemoteSearch", "Apply", itemId, body = body, query = query)
    }

    suspend fun refreshItem(itemId: String, mode: RefreshMode, replaceImages: Boolean, regenerateTrickplay: Boolean) {
        val full = if (mode == RefreshMode.NEW_FILES) "Default" else "FullRefresh"
        val query = mapOf(
            "metadataRefreshMode" to full,
            "imageRefreshMode" to if (replaceImages) "FullRefresh" else full,
            "replaceAllMetadata" to (mode == RefreshMode.REPLACE_ALL),
            "replaceAllImages" to replaceImages,
            "regenerateTrickplay" to regenerateTrickplay,
        )
        if (viaCompanion()) editor("POST", "Items", item(itemId), "Refresh", query = query)
        else post("Items", itemId, "Refresh", query = query)
    }

    // ---- Images ----

    suspend fun itemImages(itemId: String): List<ItemImage> = json("Items", itemId, "Images").jsonArray.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val type = ImageType.entries.firstOrNull { it.wire == o.str("ImageType") } ?: return@mapNotNull null
        val index = o.int("ImageIndex")
        ItemImage(type, index, o.int("Width"), o.int("Height"), c.image(itemId, type.wire, o.str("ImageTag").orEmpty(), index.takeIf { type == ImageType.BACKDROP }, maxWidth = 800))
    }

    suspend fun remoteImages(itemId: String, type: ImageType, provider: String?, allLanguages: Boolean): List<RemoteImage> =
        (json("Items", itemId, "RemoteImages", query = mapOf("type" to type.wire, "providerName" to provider, "includeAllLanguages" to allLanguages, "limit" to dev.raven.core.admin.RemoteImages.LIMIT)).jsonObject["Images"] as? JsonArray).orEmpty()
            .mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                // Always the original, whatever size the server's TMDb plugin is set to fetch.
                val url = dev.raven.core.admin.RemoteImages.original(o.str("Url") ?: return@mapNotNull null)
                RemoteImage(url, o.str("ThumbnailUrl"), o.str("ProviderName"), o.int("Width"), o.int("Height"), o.str("Language"), o.double("CommunityRating"))
            }

    suspend fun imageProviders(itemId: String): List<dev.raven.core.admin.ImageProvider> =
        json("Items", itemId, "RemoteImages", "Providers").jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            dev.raven.core.admin.ImageProvider(
                o.str("Name") ?: return@mapNotNull null,
                o["SupportedImages"]?.strings().orEmpty().mapNotNull { t -> ImageType.entries.firstOrNull { it.wire == t } }.toSet(),
            )
        }

    // ---- Library metadata settings ----

    suspend fun libraryMetadataSettings(): List<dev.raven.core.admin.LibraryMetadataSettings> = coroutineScope {
        val folders = json("Library", "VirtualFolders").jsonArray.mapNotNull { it as? JsonObject }
        // What the server offers, once per kind of library.
        val offered = folders.map { it.str("CollectionType") }.distinct().associateWith { type ->
            async { runCatching { json("Libraries", "AvailableOptions", query = mapOf("libraryContentType" to type)).jsonObject }.getOrNull() }
        }
        folders.mapNotNull { f ->
            val id = f.str("ItemId") ?: return@mapNotNull null
            val options = f["LibraryOptions"] as? JsonObject ?: JsonObject(emptyMap())
            val available = offered[f.str("CollectionType")]?.await()
            val savers = (available?.get("MetadataSavers") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("Name") }
            val current = (options["TypeOptions"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val types = (available?.get("TypeOptions") as? JsonArray).orEmpty().mapNotNull { t ->
                val o = t as? JsonObject ?: return@mapNotNull null
                val type = o.str("Type") ?: return@mapNotNull null
                fun offeredOf(key: String) = (o[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { p -> dev.raven.core.admin.LibraryMetadata.Offered(p.str("Name") ?: return@let null, p.bool("DefaultEnabled") == true) } }
                val mine = current.firstOrNull { it.str("Type") == type }
                dev.raven.core.admin.LibraryTypeSettings(
                    type,
                    dev.raven.core.admin.LibraryMetadata.merge(offeredOf("MetadataFetchers"), mine?.get("MetadataFetchers")?.strings(), mine?.get("MetadataFetcherOrder")?.strings()),
                    dev.raven.core.admin.LibraryMetadata.merge(offeredOf("ImageFetchers"), mine?.get("ImageFetchers")?.strings(), mine?.get("ImageFetcherOrder")?.strings()),
                )
            }
            dev.raven.core.admin.LibraryMetadataSettings(
                libraryId = normalizeId(id),
                name = f.str("Name").orEmpty(),
                collectionType = f.str("CollectionType"),
                language = options.str("PreferredMetadataLanguage"),
                country = options.str("MetadataCountryCode"),
                saveLocal = options.bool("SaveLocalMetadata") == true,
                nfo = if (savers.any { it.equals("Nfo", true) }) options["MetadataSavers"]?.strings().orEmpty().any { it.equals("Nfo", true) } else null,
                refreshDays = options.int("AutomaticRefreshIntervalDays") ?: 0,
                types = types,
                raw = options.toString(),
            )
        }
    }

    suspend fun saveLibraryMetadataSettings(s: dev.raven.core.admin.LibraryMetadataSettings) {
        val options = JellyfinJson.parseToJsonElement(s.raw).jsonObject
        val oldTypes = (options["TypeOptions"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val types = s.types.map { t ->
            val old = oldTypes.firstOrNull { it.str("Type") == t.type } ?: JsonObject(emptyMap())
            JsonObject(
                old + mapOf(
                    "Type" to JsonPrimitive(t.type),
                    "MetadataFetchers" to JsonArray(t.metadata.filter { it.enabled }.map { JsonPrimitive(it.name) }),
                    "MetadataFetcherOrder" to JsonArray(t.metadata.map { JsonPrimitive(it.name) }),
                    "ImageFetchers" to JsonArray(t.images.filter { it.enabled }.map { JsonPrimitive(it.name) }),
                    "ImageFetcherOrder" to JsonArray(t.images.map { JsonPrimitive(it.name) }),
                ),
            )
        } + oldTypes.filter { o -> s.types.none { it.type == o.str("Type") } }
        val savers = options["MetadataSavers"]?.strings().orEmpty().filterNot { it.equals("Nfo", true) } + listOfNotNull("Nfo".takeIf { s.nfo == true })
        val updated = JsonObject(
            options + mapOf(
                "PreferredMetadataLanguage" to s.language.json(),
                "MetadataCountryCode" to s.country.json(),
                "SaveLocalMetadata" to JsonPrimitive(s.saveLocal),
                "MetadataSavers" to JsonArray(savers.map(::JsonPrimitive)),
                "AutomaticRefreshIntervalDays" to JsonPrimitive(s.refreshDays),
                "TypeOptions" to JsonArray(types),
            ),
        )
        post("Library", "VirtualFolders", "LibraryOptions", body = buildJsonObject {
            put("Id", s.libraryId.replace("-", ""))
            put("LibraryOptions", updated)
        })
    }

    suspend fun metadataLanguages(): List<dev.raven.core.admin.MetadataPlace> =
        json("Localization", "Cultures").jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            dev.raven.core.admin.MetadataPlace(o.str("TwoLetterISOLanguageName") ?: return@mapNotNull null, o.str("DisplayName") ?: o.str("Name").orEmpty())
        }.distinctBy { it.code }.sortedBy { it.name }

    suspend fun metadataCountries(): List<dev.raven.core.admin.MetadataPlace> =
        json("Localization", "Countries").jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            dev.raven.core.admin.MetadataPlace(o.str("TwoLetterISORegionName") ?: return@mapNotNull null, o.str("DisplayName") ?: o.str("Name").orEmpty())
        }.distinctBy { it.code }.sortedBy { it.name }

    suspend fun moveImage(itemId: String, type: ImageType, index: Int, newIndex: Int) {
        val query = mapOf("newIndex" to newIndex)
        if (viaCompanion()) editor("POST", "Items", item(itemId), "Images", type.wire, index.toString(), "Index", query = query)
        else post("Items", itemId, "Images", type.wire, index.toString(), "Index", query = query)
    }

    suspend fun downloadRemoteImage(itemId: String, type: ImageType, url: String) {
        val query = mapOf("type" to type.wire, "imageUrl" to url)
        if (viaCompanion()) editor("POST", "Items", item(itemId), "RemoteImages", "Download", query = query)
        else post("Items", itemId, "RemoteImages", "Download", query = query)
    }

    suspend fun deleteImage(itemId: String, type: ImageType, index: Int?) {
        val path = listOfNotNull("Images", type.wire, index?.toString()).toTypedArray()
        if (viaCompanion()) editor("DELETE", "Items", item(itemId), *path)
        else delete("Items", itemId, *path)
    }

    /** Jellyfin (and the Companion) take uploaded images as base64 text with the image's own content type. */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun uploadImage(itemId: String, type: ImageType, bytes: ByteArray, mimeType: String) {
        val body = TextContent(Base64.encode(bytes), ContentType.parse(mimeType))
        if (viaCompanion()) { editor("POST", "Items", item(itemId), "Images", type.wire, body = body); return }
        val url = c.url("Items", itemId, "Images", type.wire)
        with(c) {
            http.post(url) {
                auth()
                setBody(body)
            }
        }
    }

    // ---- Metadata editors (admins) ----

    suspend fun metadataEditors(): List<MetadataEditor> =
        JellyfinJson.parseToJsonElement(editor("GET", "Editors").bodyAsText()).jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            MetadataEditor(
                userId = normalizeId(o.ci("userId")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null),
                userName = o.ci("userName")?.jsonPrimitive?.contentOrNull.orEmpty(),
                allLibraries = o.ci("allLibraries")?.jsonPrimitive?.booleanOrNull == true,
                libraryIds = o.ci("libraryIds")?.strings().orEmpty().map(::normalizeId),
            )
        }

    suspend fun setMetadataEditor(userId: String, scope: MetadataEditorScope) {
        editor("POST", "Editors", dashless(userId), body = jsonBody(buildJsonObject {
            put("isEditor", scope.isEditor)
            put("allLibraries", scope.isEditor && scope.allLibraries)
            put("libraryIds", JsonArray(if (scope.isEditor && !scope.allLibraries) scope.libraryIds.map { JsonPrimitive(dashless(it)) } else emptyList()))
        }))
    }

    suspend fun metadataEdits(limit: Int, before: String?): List<MetadataEdit> =
        JellyfinJson.parseToJsonElement(editor("GET", "Edits", query = mapOf("limit" to limit, "before" to before)).bodyAsText()).jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(key: String) = o.ci(key)?.jsonPrimitive?.contentOrNull
            MetadataEdit(
                id = s("id") ?: return@mapNotNull null,
                atMs = o.ci("atMs")?.jsonPrimitive?.longOrNull ?: 0L,
                userId = s("userId")?.let(::normalizeId).orEmpty(),
                userName = s("userName").orEmpty(),
                itemId = s("itemId")?.let(::normalizeId).orEmpty(),
                itemName = s("itemName").orEmpty(),
                kind = MetadataEditKind.of(s("kind")),
                summary = s("summary").orEmpty(),
                canUndo = o.ci("canUndo")?.jsonPrimitive?.booleanOrNull == true,
            )
        }

    suspend fun undoMetadataEdit(editId: String) {
        editor("POST", "Edits", editId, "Undo")
    }

    // ---- Server ----

    suspend fun scanAll() {
        post("Library", "Refresh")
    }

    suspend fun tasks(): List<ServerTask> = json("ScheduledTasks", query = mapOf("isHidden" to false)).jsonArray.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val last = o["LastExecutionResult"] as? JsonObject
        ServerTask(
            id = o.str("Id") ?: return@mapNotNull null,
            name = o.str("Name").orEmpty(),
            category = o.str("Category"),
            description = o.str("Description"),
            state = when (o.str("State")) {
                "Running" -> TaskState.RUNNING
                "Cancelling" -> TaskState.CANCELLING
                else -> TaskState.IDLE
            },
            progress = o.double("CurrentProgressPercentage"),
            lastResult = last?.str("Status"),
            lastError = last?.str("ErrorMessage"),
            lastRunEnded = last?.str("EndTimeUtc"),
            key = o.str("Key").orEmpty(),
            triggers = (o["Triggers"] as? JsonArray).orEmpty().mapNotNull { t -> (t as? JsonObject)?.let(::trigger) },
        )
    }.sortedWith(compareBy({ it.category }, { it.name }))

    private fun trigger(o: JsonObject): TaskTrigger? = TaskTrigger(
        kind = TriggerKind.entries.firstOrNull { it.wire == o.str("Type") } ?: return null,
        minuteOfDay = ((o.long("TimeOfDayTicks") ?: 0).ticksToMs() / 60_000).toInt(),
        day = WEEK.indexOf(o.str("DayOfWeek")).coerceAtLeast(0),
        everyMinutes = ((o.long("IntervalTicks") ?: 0).ticksToMs() / 60_000).toInt().coerceAtLeast(1),
        longestMs = o.long("MaxRuntimeTicks")?.ticksToMs(),
    )

    /** Replaces the whole schedule of a task. */
    suspend fun setTaskTriggers(id: String, triggers: List<TaskTrigger>) {
        post("ScheduledTasks", id, "Triggers", body = buildJsonArray {
            triggers.forEach { t ->
                add(buildJsonObject {
                    put("Type", t.kind.wire)
                    if (t.kind == TriggerKind.DAILY || t.kind == TriggerKind.WEEKLY) put("TimeOfDayTicks", (t.minuteOfDay * 60_000L).msToTicks())
                    if (t.kind == TriggerKind.WEEKLY) put("DayOfWeek", WEEK[t.day])
                    if (t.kind == TriggerKind.INTERVAL) put("IntervalTicks", (t.everyMinutes * 60_000L).msToTicks())
                    t.longestMs?.let { put("MaxRuntimeTicks", it.msToTicks()) }
                })
            }
        })
    }

    suspend fun startTask(id: String) {
        post("ScheduledTasks", "Running", id)
    }

    /** Stops a running task; one that finished just before is fine (the server would say 500). */
    suspend fun stopTask(id: String) {
        try {
            delete("ScheduledTasks", "Running", id)
        } catch (e: io.ktor.client.plugins.ServerResponseException) {
            if (tasks().firstOrNull { it.id == id }?.state == TaskState.RUNNING) throw e
        }
    }

    suspend fun activity(limit: Int): List<ActivityEntry> =
        (json("System", "ActivityLog", "Entries", query = mapOf("startIndex" to 0, "limit" to limit)).jsonObject["Items"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            ActivityEntry(o.long("Id") ?: 0, o.str("Name").orEmpty(), o.str("ShortOverview") ?: o.str("Overview"), o.str("Type"), o.str("Date").orEmpty(), o.str("Severity"))
        }

    /** Recent sessions; [controllableBy] (a user id) narrows them to ones that user may control. */
    suspend fun sessions(controllableBy: String? = null): List<ServerSession> = json(
        "Sessions", query = mapOf("activeWithinSeconds" to 960, "controllableByUserId" to controllableBy),
    ).jsonArray.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val play = o["PlayState"] as? JsonObject
        ServerSession(
            id = o.str("Id") ?: return@mapNotNull null,
            userName = o.str("UserName"),
            client = o.str("Client"),
            deviceName = o.str("DeviceName"),
            deviceId = o.str("DeviceId"),
            nowPlaying = (o["NowPlayingItem"] as? JsonObject)?.let { runCatching { JellyfinJson.decodeFromJsonElement(ItemDto.serializer(), it).toMediaItem() }.getOrNull() },
            positionMs = play?.long("PositionTicks")?.ticksToMs(),
            isPaused = play?.bool("IsPaused") == true,
            playMethod = play?.str("PlayMethod"),
            remoteAddress = o.str("RemoteEndPoint"),
            lastActivity = o.str("LastActivityDate"),
            supportsRemoteControl = o.bool("SupportsRemoteControl") == true,
            supportsMediaControl = o.bool("SupportsMediaControl") == true,
            userId = o.str("UserId")?.let(::normalizeId),
            audioIndex = play?.long("AudioStreamIndex")?.toInt(),
            subtitleIndex = play?.long("SubtitleStreamIndex")?.toInt(),
            volume = play?.long("VolumeLevel")?.toInt(),
            isMuted = play?.bool("IsMuted") == true,
            supportedCommands = ((o["SupportedCommands"] ?: (o["Capabilities"] as? JsonObject)?.get("SupportedCommands")) as? kotlinx.serialization.json.JsonArray)
                .orEmpty().mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content },
        )
    }

    suspend fun sendMessage(sessionId: String, header: String, text: String) {
        post("Sessions", sessionId, "Message", body = buildJsonObject {
            put("Header", header)
            put("Text", text)
            put("TimeoutMs", 10_000)
        })
    }

    suspend fun sessionCommand(sessionId: String, command: SessionCommand) {
        post("Sessions", sessionId, "Playing", command.wire)
    }

    // ---- Users ----

    suspend fun users(): List<UserAccount> = json("Users").jsonArray.mapNotNull { (it as? JsonObject)?.toAccount() }

    private fun JsonObject.toAccount(): UserAccount? {
        val p = this["Policy"] as? JsonObject ?: JsonObject(emptyMap())
        return UserAccount(
            id = normalizeId(str("Id") ?: return null),
            name = str("Name").orEmpty(),
            hasPassword = bool("HasPassword") != false,
            lastLogin = str("LastLoginDate"),
            lastActivity = str("LastActivityDate"),
            permissions = UserPermissions(
                isAdministrator = p.bool("IsAdministrator") == true,
                isDisabled = p.bool("IsDisabled") == true,
                isHidden = p.bool("IsHidden") == true,
                enableRemoteAccess = p.bool("EnableRemoteAccess") != false,
                enableMediaPlayback = p.bool("EnableMediaPlayback") != false,
                enableVideoTranscoding = p.bool("EnableVideoPlaybackTranscoding") != false,
                enableAudioTranscoding = p.bool("EnableAudioPlaybackTranscoding") != false,
                enableRemuxing = p.bool("EnablePlaybackRemuxing") != false,
                enableContentDownloading = p.bool("EnableContentDownloading") != false,
                enableContentDeletion = p.bool("EnableContentDeletion") == true,
                enableLiveTvAccess = p.bool("EnableLiveTvAccess") != false,
                enableCollectionManagement = p.bool("EnableCollectionManagement") == true,
                enableSubtitleManagement = p.bool("EnableSubtitleManagement") == true,
                enableRemoteControlOfOtherUsers = p.bool("EnableRemoteControlOfOtherUsers") == true,
                enableAllFolders = p.bool("EnableAllFolders") != false,
            ),
        )
    }

    suspend fun setPermissions(userId: String, perms: UserPermissions) {
        val policy = json("Users", userId).jsonObject["Policy"] as? JsonObject ?: JsonObject(emptyMap())
        val updated = JsonObject(
            policy + mapOf(
                "IsAdministrator" to JsonPrimitive(perms.isAdministrator),
                "IsDisabled" to JsonPrimitive(perms.isDisabled),
                "IsHidden" to JsonPrimitive(perms.isHidden),
                "EnableRemoteAccess" to JsonPrimitive(perms.enableRemoteAccess),
                "EnableMediaPlayback" to JsonPrimitive(perms.enableMediaPlayback),
                "EnableVideoPlaybackTranscoding" to JsonPrimitive(perms.enableVideoTranscoding),
                "EnableAudioPlaybackTranscoding" to JsonPrimitive(perms.enableAudioTranscoding),
                "EnablePlaybackRemuxing" to JsonPrimitive(perms.enableRemuxing),
                "EnableContentDownloading" to JsonPrimitive(perms.enableContentDownloading),
                "EnableContentDeletion" to JsonPrimitive(perms.enableContentDeletion),
                "EnableLiveTvAccess" to JsonPrimitive(perms.enableLiveTvAccess),
                "EnableCollectionManagement" to JsonPrimitive(perms.enableCollectionManagement),
                "EnableSubtitleManagement" to JsonPrimitive(perms.enableSubtitleManagement),
                "EnableRemoteControlOfOtherUsers" to JsonPrimitive(perms.enableRemoteControlOfOtherUsers),
                "EnableAllFolders" to JsonPrimitive(perms.enableAllFolders),
            ),
        )
        post("Users", userId, "Policy", body = updated)
    }

    suspend fun createUser(name: String, password: String): UserAccount {
        val created = post("Users", "New", body = buildJsonObject {
            put("Name", name)
            put("Password", password)
        })
        return JellyfinJson.parseToJsonElement(created.bodyAsText()).jsonObject.toAccount() ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("admin_no_user_returned"))
    }

    suspend fun deleteUser(userId: String) {
        delete("Users", userId)
    }

    suspend fun setPassword(userId: String, newPassword: String) {
        post("Users", "Password", body = buildJsonObject {
            put("NewPw", newPassword)
            put("ResetPassword", false)
        }, query = mapOf("userId" to userId))
    }
}

/** The Companion answers in either casing (Jellyfin's PascalCase when asked for it): a key whatever its case. */
private fun JsonObject.ci(key: String): JsonElement? = this[key] ?: entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
private fun dashless(id: String) = id.replace("-", "")

private val READ_ONLY_ITEM_FIELDS = setOf("Trickplay", "MediaSources", "MediaStreams", "Chapters", "UserData", "ImageBlurHashes", "MediaSegments")

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonElement.strings(): List<String> = (this as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
private fun String?.json(): JsonElement = this?.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull
private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
private fun JsonObject?.orEmpty(): Map<String, JsonElement> = this ?: emptyMap()

/** Jellyfin's days of the week, 0 = Sunday. */
private val WEEK = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
