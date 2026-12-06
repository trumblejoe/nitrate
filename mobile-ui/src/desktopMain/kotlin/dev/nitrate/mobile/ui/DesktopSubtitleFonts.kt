package dev.nitrate.mobile.ui

import java.io.File

/**
 * The subtitle fonts shipped with the app (SIL Open Font License; core-android's
 * `assets/subtitle-fonts/`, among the Windows app's resources), copied once into a folder mpv reads
 * them from (its `sub-fonts-dir`) for smart styling and the typeface in Settings.
 */
object DesktopSubtitleFonts {
    @Volatile private var folder: String? = null

    /** The folder holding the fonts, made on first use; null when they can't be copied. */
    fun dir(): String? {
        folder?.let { return it }
        return synchronized(this) {
            folder ?: runCatching {
                val target = File(System.getProperty("java.io.tmpdir"), "nitrate-subtitle-fonts").apply { mkdirs() }
                dev.nitrate.core.playback.SubtitleFont.allFiles.forEach { name ->
                    val out = File(target, name)
                    if (!out.exists() || out.length() == 0L) {
                        DesktopSubtitleFonts::class.java.classLoader.getResourceAsStream("${dev.nitrate.core.playback.SubtitleFont.FOLDER}/$name")?.use { input ->
                            out.outputStream().use { input.copyTo(it) }
                        }
                    }
                }
                target.absolutePath
            }.getOrNull().also { folder = it }
        }
    }
}
