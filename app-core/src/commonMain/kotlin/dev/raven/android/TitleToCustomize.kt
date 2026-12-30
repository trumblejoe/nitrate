package dev.raven.android

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.ItemQuery

/** A title to show Customize on when it's opened from elsewhere: the newest film, else show, this profile may see; null without one. */
suspend fun titleToCustomize(container: AppContainer): MediaItem? =
    listOf(ItemKind.MOVIE, ItemKind.SERIES).firstNotNullOfOrNull { kind ->
        runCatching { container.server.queryItems(ItemQuery(types = listOf(kind), limit = 12)) }.getOrDefault(emptyList())
            .firstOrNull { !container.family.isLocked(it) }
    }
