package dev.nitrate.ios

import dev.nitrate.android.comics.EpubReaderHost
import dev.nitrate.android.comics.OpenedBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the Swift app implements over Readium's Swift toolkit: an EPUB reader presented full screen
 * (iosApp/Nitrate/ReadiumReader.swift, set at start through [useBookReader]). Without it
 * [IosPlatform.epubReader] is null and books open in Nitrate's own `EpubScreen`.
 */
interface NitrateBookReader {
    /**
     * Shows the book at [path] from [locator] (Readium's locator JSON saved last time on this device),
     * else from [progression] (0–1). [opened] is told once: null when the reader is on screen, else
     * why it couldn't open. [place] is told each settled place (locator JSON, and 0–1, or -1 when
     * Readium doesn't know how far through the book it is).
     */
    fun open(path: String, title: String, locator: String?, progression: Double, opened: (error: String?) -> Unit, place: (locator: String, progression: Double) -> Unit)
}

internal object BookReaders {
    var reader: NitrateBookReader? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun host(): EpubReaderHost? = reader?.let { r ->
        object : EpubReaderHost {
            override suspend fun open(book: OpenedBook.Epub) {
                // Waits for the Swift side to say the reader is up, or why not (as Android's throws).
                val error = withContext(Dispatchers.Main) {
                    kotlinx.coroutines.suspendCancellableCoroutine<String?> { done ->
                        r.open(book.path, book.title, book.locator, book.progression, { e -> if (done.isActive) done.resumeWith(Result.success(e)) }) { locator, progression ->
                            scope.launch { runCatching { book.save(locator, progression) } }
                        }
                    }
                }
                if (error != null) throw dev.nitrate.android.comics.ComicException(dev.nitrate.core.words.Words.plain(error))
            }
        }
    }
}

/** Called once by the Swift app at start, when it ships Readium: EPUBs open in [reader]. */
fun useBookReader(reader: NitrateBookReader) {
    BookReaders.reader = reader
}
