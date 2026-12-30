package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.raven.android.words.text
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.GuidedLook
import dev.raven.core.pages.InformationLevel
import dev.raven.core.pages.MobileHome
import dev.raven.core.pages.PhoneGuide
import dev.raven.core.pages.PhoneQuestion
import dev.raven.core.pages.RowsAnswer
import dev.raven.core.rows.RowPick
import dev.raven.mobile.platform.windowSizeDp
import dev.raven.mobile.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Help me choose, while it's open: the question showing and the answers so far (`docs/features/phone-ui.md`). */
class LookGuide {
    /** The question showing; null: the look they make. */
    var at by mutableStateOf<PhoneQuestion?>(PhoneQuestion.STYLE)
        private set
    var answers by mutableStateOf(PhoneGuide())
        private set
    /** Whether dark themes are drawn light here (the device set to light), and the settings the answers go on: kept for [back], as last drawn. */
    var lightMode by mutableStateOf(false)
    internal var stored = DisplayPrefs()
    /** Opened again from the result, which it goes back to. */
    private var returning = false

    private fun asked() = PhoneQuestion.asked(answers.on(stored), lightMode)

    fun answer(with: PhoneGuide) {
        val was = at
        answers = with
        at = if (returning) null else asked().let { it.getOrNull(it.indexOf(was) + 1) }
        returning = false
    }

    fun finish() { returning = false; at = null }

    fun again(question: PhoneQuestion) { returning = true; at = question }

    /** One question back; false on the first, where Back leaves. */
    fun back(): Boolean {
        val asked = asked()
        at = when {
            returning -> null
            at == null -> asked.last()
            asked.indexOf(at) <= 0 -> return false
            else -> asked[asked.indexOf(at) - 1]
        }
        returning = false
        return true
    }
}

internal val PhoneQuestion.label: StringResource get() = when (this) {
    PhoneQuestion.STYLE -> Res.string.style_title
    PhoneQuestion.HOME -> Res.string.customize_layout
    PhoneQuestion.ROWS -> Res.string.customize_rows
    PhoneQuestion.INFORMATION -> Res.string.customize_information
    PhoneQuestion.BACKGROUND -> Res.string.customize_atmosphere
}

private val PhoneQuestion.asks: StringResource get() = when (this) {
    PhoneQuestion.STYLE -> Res.string.guide_style
    PhoneQuestion.HOME -> Res.string.guide_home
    PhoneQuestion.ROWS -> Res.string.guide_rows
    PhoneQuestion.INFORMATION -> Res.string.guide_information
    PhoneQuestion.BACKGROUND -> Res.string.guide_background
}

/** One picture to choose: what it's called, a line about it, and the answers with it chosen. */
private class Pick(val name: String, val detail: String, val inUse: Boolean, val with: PhoneGuide)

/** The choices, those worth seeing first in front; with settings of the user's own that are none of them ([base], without this answer), those come first of all. */
@Composable
private fun picks(question: PhoneQuestion, answers: PhoneGuide, base: DisplayPrefs, draft: DisplayPrefs): List<Pick> {
    val without = answers.without(question)
    val own = stringResource(Res.string.style_your_own)
    val ownDetail = stringResource(Res.string.guide_own_kept)
    @Composable fun kept(unnamed: Boolean, name: String = own) = if (unnamed) listOf(Pick(name, ownDetail, draft == base, without)) else emptyList()
    return when (question) {
        PhoneQuestion.STYLE -> {
            // No style ever picked and nothing changed either: that's Glass, so not a choice of its own.
            fun plain(p: DisplayPrefs) = p.style == null && dev.raven.core.pages.Styles.pick(p, AppStyle.GLASS).copy(style = null) == p
            kept(base.style == null && !plain(base)) + (AppStyle.RECOMMENDED + (AppStyle.entries - AppStyle.RECOMMENDED.toSet()))
            .map { Pick(styleName(it), it.detail.text(), draft.style == it || it == AppStyle.GLASS && plain(draft), answers.copy(style = it)) }
        }
        PhoneQuestion.HOME -> MobileHome.entries.map { Pick(it.label.text(), it.detail.text(), draft.mobileHome == it, answers.copy(home = it)) }
        PhoneQuestion.ROWS -> {
            // Each row as it comes first here: that's what a style brings.
            val all = listOf(RowsAnswer(null)) + (GuidedLook.ROWS - RowsAnswer(null))
            val now = draft.rowLook?.let { RowPick.matching(it) }
            kept(base.rowLook?.let { l -> all.none { it.pick == RowPick.matching(l) } || RowPick.matching(l) == null } == true, rowsCalled(base)) + all.map { r ->
                Pick(
                    r.pick?.label?.text() ?: stringResource(Res.string.customize_rows_as_they_come), r.pick?.detail?.text() ?: stringResource(Res.string.customize_rows_as_they_come_detail),
                    if (r.pick == null) draft.rowLook == null else now == r.pick, answers.copy(rows = r),
                )
            }
        }
        PhoneQuestion.INFORMATION -> kept(InformationLevel.matching(base) == null) + InformationLevel.entries.map { Pick(it.label.text(), it.detail.text(), InformationLevel.matching(draft) == it, answers.copy(information = it)) }
        PhoneQuestion.BACKGROUND -> listOf(false, true).map { black ->
            Pick(
                stringResource(if (black) Res.string.customize_ground_black else Res.string.customize_ground_near_black), stringResource(if (black) Res.string.guide_black_detail else Res.string.guide_near_black_detail),
                draft.trueBlack == black, answers.copy(trueBlack = black),
            )
        }
    }
}

/** One question over the whole screen: large pictures to swipe through and tap, and ways back and past it. */
@Composable
internal fun GuideQuestion(state: CustomizeState, guide: LookGuide, request: CustomizeRequest, actions: AppActions, stored: DisplayPrefs) {
    val question = guide.at ?: return
    val light = !(LocalForcedDark.current ?: isSystemInDarkTheme())
    SideEffect { guide.stored = stored; guide.lightMode = light }
    val sample = rememberHomeSample(actions, request.panel?.vm)
    val answers = guide.answers
    val draft = answers.on(stored)
    val picks = picks(question, answers, answers.without(question).on(stored), draft)
    val asked = PhoneQuestion.asked(draft, light)
    val window = windowSizeDp()
    // A phone on its side: everything but the pictures in one line.
    val short = window.height < 520.dp
    val buttons: @Composable (Modifier) -> Unit = { m ->
        Row(m, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val each = if (short) Modifier else Modifier.weight(1f)
            OutlinedButton(onClick = { state.back() }, each.heightIn(min = 48.dp)) { Text(stringResource(Res.string.library_screens_back), textAlign = TextAlign.Center) }
            OutlinedButton(onClick = { guide.finish() }, each.heightIn(min = 48.dp)) { Text(stringResource(Res.string.guide_finish), textAlign = TextAlign.Center) }
        }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(vertical = if (short) 8.dp else 16.dp)) {
        val step = stringResource(Res.string.guide_step, asked.indexOf(question) + 1, asked.size)
        Row(Modifier.padding(horizontal = EDGE).semantics { contentDescription = step }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            asked.forEach { q -> Box(Modifier.size(width = if (q == question) 28.dp else 10.dp, height = 6.dp).background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (q <= question) 1f else 0.25f), CircleShape)) }
        }
        Row(Modifier.fillMaxWidth().padding(start = EDGE, end = EDGE, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(question.asks), style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
                Text(stringResource(Res.string.guide_how), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
            if (short) buttons(Modifier)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 16.dp)) {
            // The pictures as tall as there's room for over their words, and never so wide that the next one is out of sight.
            val tall = minOf(maxHeight - (if (short) 34.dp else 96.dp) * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f), maxWidth * 0.78f * (window.height / window.width)).coerceAtLeast(80.dp)
            val wide = tall * (window.width / window.height)
            if (sample == null) return@BoxWithConstraints Box(Modifier.fillMaxWidth().height(tall), Alignment.Center) { CircularProgressIndicator() }
            key(question) {
                val pager = rememberPagerState(picks.indexOfFirst { it.inUse }.coerceAtLeast(0)) { picks.size }
                HorizontalPager(pager, Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = EDGE), pageSize = PageSize.Fixed(wide), pageSpacing = 18.dp, verticalAlignment = Alignment.Top, key = { it }) { i ->
                    val p = picks[i]
                    Choice(p, short, onClick = { guide.answer(p.with) }) {
                        // Drawn with this answer among the others.
                        val prefs = remember(stored, p.with) { p.with.on(stored) }
                        if (question == PhoneQuestion.INFORMATION) WordsPicture(actions, prefs, sample) else HomePicture(actions, prefs, sample)
                    }
                }
            }
        }
        if (!short) buttons(Modifier.fillMaxWidth().padding(horizontal = EDGE))
    }
}

@Composable
private fun Choice(pick: Pick, short: Boolean, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val inUse = stringResource(Res.string.guide_in_use)
    Column(
        Modifier.clip(shape).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {
            contentDescription = "${pick.name}. ${pick.detail}"
            if (pick.inUse) stateDescription = inUse
        },
    ) {
        val line = MaterialTheme.colorScheme.onBackground
        Box(Modifier.clip(shape).border(if (pick.inUse) 3.dp else 1.dp, if (pick.inUse) MaterialTheme.colorScheme.primary else line.copy(alpha = 0.28f), shape)) { picture() }
        Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp).clearAndSetSemantics { }) {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pick.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = line, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (pick.inUse) Text(inUse, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            }
            if (!short) Text(pick.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val EDGE = 20.dp
