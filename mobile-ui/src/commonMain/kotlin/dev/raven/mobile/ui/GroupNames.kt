package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.raven.android.words.text
import dev.raven.core.partners.TogetherTab
import dev.raven.showviews.PersonInk
import dev.raven.showviews.personColour

/**
 * The Watching together row's groups by name, each with its one status, and who is in the one shown: a
 * tap shows that group's cards under them, a tap on the one shown opens its page, and a long press (a
 * right-click) offers the group's (or watchlist's) own choices. Its people are only there to read (each card says where they are).
 */
@Composable
internal fun GroupNames(tabs: List<TogetherTab>, shown: TogetherTab, onChoose: (TogetherTab) -> Unit, onOpen: (TogetherTab) -> Unit, onHold: ((TogetherTab) -> Unit)?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val state = rememberLazyListState()
        val at = tabs.indexOfFirst { it.id == shown.id }
        // The chosen name scrolled into sight.
        LaunchedEffect(at) {
            val seen = state.layoutInfo
            val whole = seen.visibleItemsInfo.any { it.index == at && it.offset >= 0 && it.offset + it.size <= seen.viewportEndOffset }
            if (at >= 0 && !whole) state.animateScrollToItem(at)
        }
        LazyRow(state = state, modifier = Modifier.selectableGroup(), contentPadding = PaddingValues(horizontal = ScreenPadding - NamePad), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(tabs, key = { it.id }) { tab ->
                val chosen = tab.id == shown.id
                Column(
                    Modifier.clip(MaterialTheme.shapes.small).pressable({ if (chosen) onOpen(tab) else onChoose(tab) }, Role.Tab, onLongClick = onHold?.let { hold -> { hold(tab) } }).semantics { selected = chosen }
                        .heightIn(min = 48.dp).width(IntrinsicSize.Max).widthIn(max = 220.dp).padding(horizontal = NamePad, vertical = 5.dp),
                ) {
                    Text(tab.name.text(), fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = onPage().copy(alpha = if (chosen) 1f else 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        tab.status.text(), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (tab.bright) accentColor() else onPage().copy(alpha = if (chosen) 0.85f else 0.66f),
                    )
                    Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(2.dp).background(if (chosen) onPage() else Color.Transparent, CircleShape))
                }
            }
        }
        if (tabs.any { it.people.isNotEmpty() }) LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(shown.people.size) { i ->
                val name = shown.people[i].name
                Row(
                    Modifier.height(30.dp).background(pageWash(0.12f), CircleShape).padding(start = 4.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(22.dp).background(personColour(name), CircleShape).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                        Text(name.take(1).uppercase(), color = PersonInk, fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Text(name, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = onPage(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                }
            }
        }
    }
}

private val NamePad = 8.dp
