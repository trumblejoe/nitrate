package dev.raven.android.admin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.raven.android.words.said
import dev.raven.core.MediaServer
import dev.raven.core.admin.ImageProvidersCheck
import dev.raven.core.admin.ShrunkKind
import dev.raven.core.admin.ShrunkLogo
import dev.raven.core.words.Words
import dev.raven.core.words.plural
import dev.raven.core.words.words
import kotlinx.coroutines.CancellationException

/**
 * The image providers' part of the Library images overview (admins, Companion feature
 * `imageproviders`), the same in every app: the check, a kind set back to full size, and the logos
 * saved shrunken, replaced one title at a time when asked.
 */
class ImageSourcesModel(private val server: MediaServer) {
    var check by mutableStateOf<ImageProvidersCheck?>(null)
        private set
    /** Kinds set back to full size since the page opened: their lines stay, saying so. */
    var restored by mutableStateOf<List<ShrunkKind>>(emptyList())
        private set
    var logos by mutableStateOf<List<ShrunkLogo>>(emptyList())
        private set
    /** Looking, changing a size or replacing: one thing at a time. */
    var busy by mutableStateOf(false)
        private set
    /** How far replacing has got, or how it ended. */
    var status by mutableStateOf<Words?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val canReplace: Boolean get() = !busy && logos.isNotEmpty() && check?.logosShrunk == false

    suspend fun look() = working { check = server.imageProvidersCheck() }

    suspend fun readLogos(libraryId: String?) {
        try {
            logos = server.shrunkLogos(libraryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.said()
        }
    }

    suspend fun useFullSize(kind: ShrunkKind) = working {
        server.fetchFullSize(kind.wire)
        check = check?.let { c -> c.copy(shrunk = c.shrunk - kind) }
        restored = restored + kind
    }

    /** Every logo listed, one after another; those replaced leave the list, those without a matching original stay on it. */
    suspend fun replaceLogos() = working {
        val all = logos
        var replaced = 0
        all.forEachIndexed { n, logo ->
            status = words("img_replacing_logos", n + 1, all.size)
            val done = try {
                server.restoreLogo(logo.itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.said()
                false
            }
            if (done) { replaced++; logos = logos - logo }
        }
        status = plural("img_logos_replaced", replaced, replaced, all.size)
    }

    private suspend fun working(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.said()
        } finally {
            busy = false
        }
    }
}
