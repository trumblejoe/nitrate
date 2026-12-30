package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.raven.android.viewmodel.RowsState
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.model.ItemKind
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.MobileHome
import dev.raven.core.pages.PageComposer
import dev.raven.core.pages.PageKeys
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.words.Words
import dev.raven.mobile.platform.rememberArtworkColor
import dev.raven.mobile.platform.windowSizeDp
import kotlinx.coroutines.flow.first

/** Home's first rows for pictures of it, each with the look it comes with. */
internal class HomeSample(val rows: List<MediaRow>)

/** A row's look on Home with [prefs], for a [row] with the look it comes with. */
internal fun homeLook(prefs: DisplayPrefs, row: MediaRow): RowDisplay = (prefs.rowLook ?: prefs.mobileHome.display(row)).normalized()

/** Home's rows as they are ([vm], Home's own), else as last loaded, else a few films; null while they're read, or with nothing to show. */
@Composable
internal fun rememberHomeSample(actions: AppActions, vm: RowsViewModel?): HomeSample? {
    val live = vm?.takeIf { it.pageKey == PageKeys.HOME }
    if (live != null) {
        val state by live.state.collectAsStateWithLifecycle()
        val rows = (state as? RowsState.Loaded)?.rows.orEmpty().filter { it.items.isNotEmpty() }
        if (rows.isNotEmpty()) return remember(rows) { HomeSample(rows.take(ROWS).map { it.copy(defaultDisplay = live.comesAs(it)) }) }
    }
    val container = actions.container
    val kept by produceState<HomeSample?>(null, container.server.userId) {
        val server = container.server
        val user = server.userId ?: return@produceState
        val rows = runCatching {
            val page = container.dataCache.read(server.currentAccountKey ?: "${server.serverUrl}|$user", PageKeys.HOME)
            val layout = container.displaySettings.layout(user, PageKeys.HOME).first()
            page?.let { PageComposer.rows(PageComposer.entries(it.builtIn.map { r -> r.key }, layout), it.builtIn, it.custom) }
        }.getOrNull().orEmpty().filter { it.items.isNotEmpty() }
        value = HomeSample(rows.take(ROWS).ifEmpty {
            val films = runCatching { server.queryItems(dev.raven.core.pages.ItemQuery(types = listOf(ItemKind.MOVIE), limit = 12)) }.getOrDefault(emptyList())
            if (films.isEmpty()) return@produceState
            // Not a real row: never named after one, nor with one's See all.
            List(3) { MediaRow("sample/$it", Words.plain(""), films.drop(it * 3) + films.take(it * 3), RowDisplay()) }
        })
    }
    return kept
}

/**
 * Home with [prefs], as a picture: the page's own large title and rows with the user's titles, in the look's theme, laid
 * out at the window's size and shown as small as there's room for. [own]: rows with a look of their own, where the
 * picture is to have them. It answers nothing and says nothing: what it's in does.
 */
@Composable
internal fun HomePicture(actions: AppActions, prefs: DisplayPrefs, sample: HomeSample, own: Map<String, RowDisplay> = emptyMap()) = Pictured(prefs) {
    val window = windowSizeDp()
    val server = actions.server
    val looks = sample.rows.associate { it.key to (own[it.key]?.normalized() ?: homeLook(prefs, it)) }
    val lead = sample.rows.firstOrNull { !it.key.endsWith("my_media") }?.items?.firstOrNull()
    val tint by rememberArtworkColor(lead?.let { server.backdropUrl(it, 320) ?: server.imageUrl(it) })
    val heroes = remember(sample) { heroTitles(sample.rows) }
    val beside = window.width >= HERO_WIDTH && window.width > window.height && heroes.isNotEmpty()
    val above = !beside && prefs.mobileHome == MobileHome.LARGE_TITLE && looks[sample.rows.firstOrNull()?.key]?.cardsHidden != true
    // One is enough: nobody turns them here.
    val large = if (beside || above) heroes.ifEmpty { newestTitles(sample.rows) }.take(1) else emptyList()
    val rows = remember(sample, large) { large.firstOrNull()?.takeIf { heroes.isNotEmpty() }?.let { without(sample.rows, it) } ?: sample.rows }
    PlainBackdrop(tint) {
        Row(Modifier.fillMaxSize()) {
            if (beside) HomeHero(large, actions, Modifier.width((window.width * 0.3f).coerceIn(320.dp, 440.dp)).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight().wrapContentHeight(Alignment.Top, unbounded = true), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                if (above && large.isNotEmpty()) LargeTitle(large, actions, largeTitleHeight(window.width, window.height)) else Box(Modifier.height(66.dp))
                rows.forEach { CinematicRow(it, looks.getValue(it.key), actions) }
            }
        }
        val bar: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 16.dp, top = 24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { if (!beside) Wordmark() }
                Icon(RavenIcons.Tune, null, tint = onPage())
                Icon(Icons.Default.Search, null, tint = onPage())
            }
        }
        if (above && large.isNotEmpty()) AlwaysDark(bar) else bar()
    }
}

/** What's written about a title with [prefs], as a picture: its artwork, name, facts, tagline and description as pages have them. */
@Composable
internal fun WordsPicture(actions: AppActions, prefs: DisplayPrefs, sample: HomeSample) = Pictured(prefs) {
    val all = sample.rows.flatMap { it.items }
    val item = spoilerSafe(listOf(all.firstOrNull { it.kind == ItemKind.MOVIE && !it.overview.isNullOrBlank() } ?: all.firstOrNull { !it.overview.isNullOrBlank() } ?: all.first())).first()
    val ground = pageGround()
    val window = windowSizeDp()
    Box(Modifier.fillMaxSize().background(ground)) {
        AsyncImage(actions.server.largeTitleImage(item), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(window.height * 0.52f).spoilerBlur(item))
        Box(Modifier.fillMaxWidth().height(window.height * 0.52f + 1.dp).background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to ground)))
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = window.height * 0.43f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(item.displayTitle, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, color = onPage(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Larger than on the page, so how much there is can be told this small.
            val facts = factsOf(item) + item.genres.take(2).filter { prefs.genres }
            Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.titleLarge, color = onPage().copy(alpha = 0.9f), maxLines = 4, overflow = TextOverflow.Ellipsis)
            item.tagline?.takeIf { prefs.tagline && it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleLarge, fontStyle = FontStyle.Italic, color = onPage().copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            plotOf(item)?.let { Text(it, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Normal, color = onPage().copy(alpha = 0.8f), maxLines = 6, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** [content] at the window's size, drawn to fit, with [prefs] and their theme; nothing in it answers, takes focus or is read out. */
@Composable
private fun Pictured(prefs: DisplayPrefs, content: @Composable () -> Unit) {
    val window = windowSizeDp()
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(window.width / window.height).clipToBounds().clearAndSetSemantics { }.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()) {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density * (maxWidth / window.width), density.fontScale), LocalDisplayPrefs provides prefs,
            // Not the page itself: no part in its transitions, its Customize or the color it gives Drench.
            LocalNavAnimatedScope provides null, LocalCustomize provides null, LocalPagePanel provides null,
            dev.raven.showviews.look.LocalDrench provides remember { dev.raven.showviews.look.DrenchState() },
        ) {
            RavenTheme { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { Box(Modifier.requiredSize(window.width, window.height)) { content() } } }
        }
        // Over it all, so touches reach what holds the picture and never what's in it.
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

/** How many of Home's rows a picture has: the first few, as many as a tall window shows. */
private const val ROWS = 5
