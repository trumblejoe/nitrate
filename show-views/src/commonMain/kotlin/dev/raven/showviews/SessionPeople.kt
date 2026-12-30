package dev.raven.showviews

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.raven.android.nowMs
import dev.raven.android.partners.SessionPlayback
import dev.raven.android.words.text
import dev.raven.core.companion.TimelineChat
import dev.raven.core.model.MediaSegment
import dev.raven.core.partners.SessionGreeting
import dev.raven.core.partners.SessionPerson
import dev.raven.core.partners.SessionReaction
import dev.raven.core.partners.SessionReactions
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One reaction filling the screen, until it's over. */
class SessionBurst(val id: Int, val emoji: String)

/** Who is in the player's Live Group Session and what they've just reacted with, for [SessionPeople] to draw. */
class SessionScene {
    /** Everyone in it but the user. */
    var people by mutableStateOf<List<SessionPerson>>(emptyList())

    /** They show by themselves now: as it starts, and at the credits. */
    var greeting by mutableStateOf(false)

    var reactions by mutableStateOf<List<SessionReaction>>(emptyList())

    /** This device's clock, moved on only while there are reactions to fade. */
    var nowMs by mutableStateOf(0L)

    val bursts = mutableStateListOf<SessionBurst>()
    private var burstId = 0

    fun react(person: SessionPerson, text: String, atMs: Long) {
        nowMs = atMs
        reactions = SessionReactions.add(reactions, person, text, atMs)
        SessionReactions.bigOf(text)?.let {
            bursts += SessionBurst(burstId++, it)
            while (bursts.size > MAX_BURSTS) bursts.removeAt(0)
        }
    }

    /** Moves the clock on; reactions go once they've faded. */
    fun tick(atMs: Long) {
        if (reactions.isEmpty()) return
        nowMs = atMs
        reactions = reactions.filter { atMs - it.atMs < SessionReactions.SHOW_MS + FADE_MS }
    }

    private companion object {
        const val MAX_BURSTS = 2
    }
}

/** The scene of [playback]'s session, followed for as long as this player is in it; null outside one. */
@Composable
fun rememberSessionScene(playback: SessionPlayback?, chat: TimelineChat?, positionMs: () -> Long, durationMs: () -> Long, segments: () -> List<MediaSegment>): SessionScene? {
    if (playback == null) return null
    val scene = remember(playback) { SessionScene() }
    val position by rememberUpdatedState(positionMs)
    val duration by rememberUpdatedState(durationMs)
    val marks by rememberUpdatedState(segments)
    LaunchedEffect(playback) {
        launch { playback.session.collect { s -> s?.let { scene.people = it.others.map { m -> SessionPerson(m.id, m.name) } } } }
        val greeting = SessionGreeting()
        while (true) {
            scene.greeting = greeting.showing(nowMs(), position(), duration(), marks(), held = playback.waiting.value || playback.countdown.value != null)
            scene.tick(nowMs())
            delay(250)
        }
    }
    LaunchedEffect(playback, chat) {
        chat?.sessionReactions?.collect { n -> scene.react(SessionPerson(n.userId, n.userName), n.text, nowMs()) }
    }
    return scene
}

/** How [SessionPeople] is sized: a TV is read from the sofa. */
data class SessionPeopleStyle(val name: TextStyle, val picture: Dp, val emojiSp: Float)

/**
 * Who is in the Live Group Session, each a face with their name under it: everyone while
 * [controlsUp] and for a few seconds as it starts and at the credits; while a reaction shows, only
 * whoever left it, with what they reacted with. A dozen people take one line on a TV and wrap on a
 * narrow phone. Nothing here takes focus or a touch. Place it where the names go.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionPeople(scene: SessionScene, controlsUp: () -> Boolean, pictureOf: (SessionPerson) -> String?, style: SessionPeopleStyle, modifier: Modifier = Modifier, moves: Boolean = true) {
    val everyone = (controlsUp() || scene.greeting) && scene.reactions.isEmpty()
    // Read over any picture without a slab behind them.
    val name = style.name.copy(shadow = Shadow(Color.Black, Offset(0f, 1f), 8f), textAlign = TextAlign.Center)
    val cell = style.picture * 1.55f
    val colours = remember(scene.people) { coloursFor(scene.people.map { it.name }) }
    CompositionLocalProvider(LocalPeopleColours provides colours) { Box(modifier, contentAlignment = Alignment.BottomStart) {
        AnimatedVisibility(everyone, enter = fadeIn(), exit = fadeOut()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                scene.people.forEach { p ->
                    key(p.id) {
                        Column(Modifier.width(cell), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            PersonFace(p, pictureOf(p), style.picture)
                            BasicText(p.name, style = name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.Bottom) {
            scene.reactions.forEach { r ->
                key(r.emoji) {
                    val there = remember { MutableTransitionState(false) }
                    there.targetState = scene.nowMs - r.atMs < SessionReactions.SHOW_MS
                    AnimatedVisibility(there, enter = fadeIn(), exit = fadeOut(tween(FADE_MS))) { Reacted(r, pictureOf, style, name, cell, moves) }
                }
            }
        }
    } }
}

/** One reaction: the faces of whoever left it, overlapping, the emoji popping out beside them, and their names. */
@Composable
private fun Reacted(r: SessionReaction, pictureOf: (SessionPerson) -> String?, style: SessionPeopleStyle, name: TextStyle, cell: Dp, moves: Boolean) {
    val full = if (r.big) maxOf(r.size, 1.6f) else r.size
    val size = remember { Animatable(if (moves) 0.3f else full) }
    LaunchedEffect(full, r.atMs) {
        if (!moves) { size.snapTo(full); return@LaunchedEffect }
        // It jumps each time someone joins in.
        size.animateTo(full, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow), initialVelocity = 4f)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(-style.picture * 0.22f)) {
            Faces(r.people, { pictureOf(it) }, style.picture)
            // Laid out at its full size and scaled as it's drawn, so nothing beside it shifts while it bounces.
            BasicText(
                r.emoji, style = TextStyle(fontSize = (style.emojiSp * full).sp, shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 10f)),
                modifier = Modifier.graphicsLayer { val s = size.value / full; scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0.2f, 0.9f) },
            )
        }
        BasicText(SessionReactions.names(r.people).text(), Modifier.widthIn(min = cell, max = NAMES_WIDTH), style = name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The reactions that fill the screen, each in its own way for a moment. Without [moves] (Reduce
 * motion, effects off, Easy mode) nothing moves: the reaction beside the name is larger instead.
 */
@Composable
fun SessionBursts(scene: SessionScene, moves: Boolean, modifier: Modifier = Modifier) {
    scene.bursts.forEach { b ->
        key(b.id) {
            if (moves) Burst(b, modifier) { scene.bursts.remove(b) }
            else LaunchedEffect(Unit) { scene.bursts.remove(b) }
        }
    }
}

/** How each fills the screen: hearts float up beating, hands clap where they appear, faces roll up laughing, confetti falls, flames lick up from the bottom. */
private enum class BurstKind(val glow: Color) {
    FLOAT(Color(0xFFFF3B5C)), CLAP(Color(0xFFFFC24B)), ROLL(Color(0xFFFFD84B)), CONFETTI(Color(0xFF9B6BFF)), FLAMES(Color(0xFFFF6A1F));

    companion object {
        fun of(emoji: String) = when (emoji) {
            "👏" -> CLAP
            "😂" -> ROLL
            "🎉" -> CONFETTI
            "🔥" -> FLAMES
            else -> FLOAT
        }
    }
}

/** One piece of a burst: where across, when it starts (0..1), and what sets it apart from its neighbours (0..1 each). */
private class Piece(val x: Float, val start: Float, val a: Float, val b: Float, val c: Float)

@Composable
private fun Burst(burst: SessionBurst, modifier: Modifier, onOver: () -> Unit) {
    val measurer = rememberTextMeasurer()
    val kind = remember(burst.emoji) { BurstKind.of(burst.emoji) }
    // Measured once and moved in the draw phase only: a Fire TV has little to spare while it plays.
    val glyph = remember(burst.emoji) { measurer.measure(burst.emoji, TextStyle(fontSize = 44.sp)) }
    fun pieces(count: Int, seed: Int): List<Piece> {
        val random = Random(seed)
        return List(count) { i -> Piece((i + random.nextFloat()) / count, random.nextFloat() * 0.4f, random.nextFloat(), random.nextFloat(), random.nextFloat()) }
    }
    val glyphs = remember(burst.id) { pieces(if (kind == BurstKind.CONFETTI) 8 else GLYPHS, burst.id) }
    val paper = remember(burst.id) { if (kind == BurstKind.CONFETTI) pieces(PAPER, burst.id + 1) else emptyList() }
    val time = remember { Animatable(0f) }
    val over by rememberUpdatedState(onOver)
    LaunchedEffect(Unit) {
        time.animateTo(1f, tween(SessionReactions.BURST_MS, easing = LinearEasing))
        over()
    }
    Canvas(modifier) {
        val t = time.value
        // A breath of its colour from the bottom edge.
        drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to kind.glow.copy(alpha = 0.3f * sin(t * PI).toFloat())))
        paper.forEach { p ->
            val along = ((t - p.start) / 0.6f).takeIf { it in 0f..1f } ?: return@forEach
            val x = p.x * size.width + sin((along * 2 + p.a) * 2 * PI).toFloat() * 18.dp.toPx()
            val y = -20.dp.toPx() + along * size.height * (0.7f + 0.35f * p.b)
            withTransform({ translate(x, y); rotate(along * 720f * (p.c - 0.5f) * 2f, Offset.Zero); scale(1f, 0.35f + 0.65f * abs(sin((along * 3 + p.b) * PI)).toFloat(), Offset.Zero) }) {
                drawRect(PAPER_COLOURS[(p.c * 97).toInt() % PAPER_COLOURS.size], Offset(-5.dp.toPx(), -8.dp.toPx()), Size(10.dp.toPx(), 16.dp.toPx()), alpha = ((1f - along) / 0.3f).coerceIn(0f, 1f))
            }
        }
        glyphs.forEach { p ->
            val along = ((t - p.start) / 0.6f).takeIf { it in 0f..1f } ?: return@forEach
            var x = p.x * size.width
            var y = size.height - along * size.height * 0.95f
            var scale = 0.6f + p.a * 0.8f
            var turn = 0f
            var alpha = minOf(along / 0.12f, (1f - along) / 0.35f)
            when (kind) {
                BurstKind.FLOAT -> {
                    x += sin(along * (1f + p.b) * 2 * PI).toFloat() * (p.c * 2f - 1f) * 28.dp.toPx()
                    scale *= 1f + 0.12f * sin(along * 10 * PI).toFloat()
                    turn = (p.c - 0.5f) * 30f
                }
                BurstKind.CLAP -> {
                    y = size.height * (0.3f + 0.6f * p.b) - along * 40.dp.toPx()
                    // In with a bounce, then clapping.
                    scale *= if (along < 0.2f) along / 0.2f * 1.25f else 1f + 0.2f * abs(sin(along * 7 * PI)).toFloat()
                    turn = sin(along * 14 * PI).toFloat() * 10f
                    alpha = minOf(along / 0.08f, (1f - along) / 0.25f)
                }
                BurstKind.ROLL -> turn = (p.b - 0.5f) * 60f + sin(along * 6 * PI).toFloat() * 28f
                BurstKind.CONFETTI -> {
                    // Thrown up from both bottom corners, falling back.
                    val left = p.x < 0.5f
                    x = if (left) along * size.width * (0.15f + 0.3f * p.b) else size.width - along * size.width * (0.15f + 0.3f * p.b)
                    y = size.height * (1f - (0.5f + 0.35f * p.a) * 4f * along * (1f - along))
                    turn = along * if (left) 200f else -200f
                }
                BurstKind.FLAMES -> {
                    val rise = along * along
                    y = size.height * (1.02f - rise * (0.3f + 0.35f * p.b))
                    x += sin((along * 5 + p.c) * PI).toFloat() * 10.dp.toPx()
                    scale = (1.1f + p.a) * (1f - 0.6f * rise) * (1f + 0.08f * sin((along * 16 + p.b) * PI).toFloat())
                    alpha = minOf(along / 0.1f, (1f - along) / 0.5f)
                }
            }
            val centre = Offset(glyph.size.width / 2f, glyph.size.height / 2f)
            withTransform({ translate(x - centre.x, y - centre.y); rotate(turn, centre); scale(scale, scale, centre) }) {
                drawText(glyph, alpha = alpha.coerceIn(0f, 1f) * 0.92f)
            }
        }
    }
}

private const val GLYPHS = 24
private const val PAPER = 60
private val PAPER_COLOURS = listOf(Color(0xFFFF5C7A), Color(0xFFFFC24B), Color(0xFF5CD6A0), Color(0xFF5CA8FF), Color(0xFFB07CFF), Color.White)
private const val FADE_MS = 600
private val NAMES_WIDTH = 240.dp
