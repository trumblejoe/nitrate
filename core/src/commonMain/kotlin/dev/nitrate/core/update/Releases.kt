package dev.nitrate.core.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** A published build of one app (phone or TV) that can be installed over this one. */
data class AppRelease(
    val tag: String,
    val title: String,
    val versionCode: Int,
    val prerelease: Boolean,
    val apkName: String,
    val apkUrl: String,
    /** The release's SHA256SUMS file, if it has one. */
    val sumsUrl: String?,
    /** What's new, as plain lines. */
    val notes: List<String>,
    /** Beta (a GitHub pre-release) or stable. */
    val channel: UpdateChannel = if (prerelease) UpdateChannel.BETA else UpdateChannel.STABLE,
)

/**
 * Stable or beta, as most apps outside the stores do it: a release is a beta when GitHub marks it
 * a pre-release (tags `v0.1.152` stable, `v0.1.153-beta` beta; the older `dev-<run>` builds were all
 * pre-releases), and each install chooses in Settings → Updates whether it takes betas ("Get beta
 * updates", by default as its own build). A beta install takes whichever is newer, beta or stable.
 * Both are built with the same key and app ids and version codes rise with every build, so turning
 * betas off waits for the next stable release newer than this build (none is ever installed backwards).
 */
enum class UpdateChannel {
    STABLE,
    BETA,

    /** Local debug builds and the device-check build: never updated from releases. */
    NONE;

    companion object {
        /** The end of the app id of the build the device checks install beside the real one (docs/features/device-tests.md). */
        const val CHECK_SUFFIX = ".check"

        /** The channel a build came from: its version name says (`0.1.153-beta`; the older `0.0.0-dev.147`); debug and device-check builds none. */
        fun builtFor(appId: String, versionName: String): UpdateChannel = when {
            appId.endsWith(".debug") || appId.endsWith(CHECK_SUFFIX) || versionName.isBlank() -> NONE
            versionName.contains("-beta") || versionName.contains("-dev.") || versionName.contains("-test.") -> BETA
            else -> STABLE
        }

        /** A stored choice by its name, or null. */
        fun named(name: String?): UpdateChannel? = listOf(STABLE, BETA).firstOrNull { it.name == name }
    }
}

/**
 * Reads GitHub's release list. Releases name each app's APK "nitrate-<app>-<version>.apk" and
 * carry their version code in a hidden note ("nitrate-version-code: 1012"); the older dev builds,
 * tagged dev-<run>, also give it by their tag (1000 + run).
 */
object Releases {
    const val REPO = "trumblejoe/nitrate"
    /** Releases a page holds; GitHub lists them by tag name as text (dev-9 before dev-14), so read every page. */
    const val PAGE_SIZE = 100

    fun listUrl(page: Int) = "https://api.github.com/repos/$REPO/releases?per_page=$PAGE_SIZE&page=$page"

    /** How many releases a page of the list held, drafts and other apps included. */
    fun pageCount(body: String): Int = runCatching { (json.parseToJsonElement(body) as? JsonArray)?.size }.getOrNull() ?: 0

    private val json = Json { ignoreUnknownKeys = true }
    private val codeNote = Regex("""nitrate-version-code:\s*(\d+)""")

    /**
     * Releases with a build for [app] ("mobile" or "tv" APKs; "desktop" with [suffix] ".msi" or
     * ".zip" for the Windows installer or portable copy), newest first.
     */
    fun parse(body: String, app: String, suffix: String = ".apk"): List<AppRelease> {
        val list = runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return emptyList()
        return list.mapNotNull { it as? JsonObject }.mapNotNull { r ->
            if (r.bool("draft")) return@mapNotNull null
            val tag = r.str("tag_name") ?: return@mapNotNull null
            val notesText = r.str("body").orEmpty()
            val code = versionCode(tag, notesText) ?: return@mapNotNull null
            val assets = (r["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val apk = assets.firstOrNull { a -> a.str("name")?.let { it.startsWith("nitrate-$app-") && it.endsWith(suffix) } == true } ?: return@mapNotNull null
            AppRelease(
                tag = tag,
                title = r.str("name") ?: tag,
                versionCode = code,
                prerelease = r.bool("prerelease"),
                apkName = apk.str("name")!!,
                apkUrl = apk.str("browser_download_url") ?: return@mapNotNull null,
                sumsUrl = assets.firstOrNull { it.str("name") == "SHA256SUMS" }?.str("browser_download_url"),
                notes = notes(notesText),
            )
        }.sortedByDescending { it.versionCode }
    }

    /** The release to update to, newer than [currentCode]: the newest stable one, or with [UpdateChannel.BETA] the newest of all. */
    fun newest(releases: List<AppRelease>, currentCode: Int, channel: UpdateChannel): AppRelease? = when (channel) {
        UpdateChannel.NONE -> null
        UpdateChannel.BETA -> releases.maxByOrNull { it.versionCode }
        UpdateChannel.STABLE -> releases.filter { it.channel == UpdateChannel.STABLE }.maxByOrNull { it.versionCode }
    }?.takeIf { it.versionCode > currentCode }

    fun versionCode(tag: String, notes: String): Int? =
        codeNote.find(notes)?.groupValues?.get(1)?.toIntOrNull()
            ?: tag.removePrefix("dev-").takeIf { tag.startsWith("dev-") }?.toIntOrNull()?.let { 1000 + it }

    /** The expected SHA-256 (hex) of [fileName] in a SHA256SUMS file. */
    fun checksum(sums: String, fileName: String): String? = sums.lineSequence()
        .map { it.trim().split(Regex("\\s+"), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].trimStart('*') == fileName }
        ?.get(0)?.lowercase()

    /** The "What's new" lines of release notes (list items), without the hidden markers. */
    private fun notes(body: String): List<String> = body.lines()
        .map { it.trim() }
        .filter { it.startsWith("- ") || it.startsWith("* ") }
        .map { it.drop(2).trim() }
        .filter { it.isNotEmpty() }
        .take(12)

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonArray?.orEmpty() = this ?: emptyList()
}
