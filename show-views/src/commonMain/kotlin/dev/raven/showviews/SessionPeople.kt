package dev.raven.showviews

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.raven.android.nowMs
import dev.raven.android.partners.SessionPlayback
import dev.raven.android.words.text
import dev.raven.core.companion.TimelineChat
import dev.raven.core.model.MediaSegment
import dev.raven.core.partners.SessionGreeting
import dev.raven.core.partners.SessionPerson
import dev.raven.core.partners.SessionReaction
import dev.raven.core.partners.SessionReactions
import dev.raven.core.words.Words
import dev.raven.core.words.listed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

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
 * Who is in the Live Group Session, by picture and name: while [controlsUp], for a few seconds as it
 * starts and at the credits, and whoever reacts as they do, with what they reacted with. Nothing here
 * takes focus or a touch. Place it where the names go.
 */
@Composable
fun SessionPeople(scene: SessionScene, controlsUp: () -> Boolean, pictureOf: (SessionPerson) -> String?, style: SessionPeopleStyle, modifier: Modifier = Modifier) {
    val shown = controlsUp() || scene.greeting
    val reacting = scene.reactions.filter { scene.nowMs - it.atMs < SessionReactions.SHOW_MS }.flatMap { it.people }.map { it.id }.toSet()
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        scene.reactions.forEach { r ->
            key(r.emoji) {
                val there = remember { MutableTransitionState(false) }
                there.targetState = scene.nowMs - r.atMs < SessionReactions.SHOW_MS
                AnimatedVisibility(there, enter = fadeIn(), exit = fadeOut(tween(FADE_MS))) {
                    val size by animateFloatAsState(if (r.big) maxOf(r.size, 1.6f) else r.size, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow), label = "joined")
                    Chip {
                        r.people.take(MOST).forEach { Picture(it, pictureOf(it), style) }
                        BasicText(listed(r.people.map { Words.plain(it.name) }).text(), Modifier.widthIn(max = NAMES_WIDTH), style = style.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(r.emoji, style = TextStyle(fontSize = (style.emojiSp * size).sp))
                    }
                }
            }
        }
        scene.people.forEach { p ->
            key(p.id) {
                AnimatedVisibility(shown && p.id !in reacting, enter = fadeIn(), exit = fadeOut()) {
                    Chip {
                        Picture(p, pictureOf(p), style)
                        BasicText(p.name, Modifier.widthIn(max = NAMES_WIDTH), style = style.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(content: @Composable () -> Unit) {
    Row(
        Modifier.padding(end = 10.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** Their picture in a circle, over their initial (which shows without one). */
@Composable
private fun Picture(person: SessionPerson, url: String?, style: SessionPeopleStyle) {
    Box(Modifier.size(style.picture).clip(CircleShape).background(personColour(person.name)), contentAlignment = Alignment.Center) {
        BasicText(person.name.take(1).uppercase(), style = style.name.copy(color = PersonInk, fontWeight = FontWeight.Bold))
        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/**
 * The reactions that fill the screen, rising over the video for a moment. Without [moves] (Reduce
 * motion, effects off, Easy mode) nothing rises: the reaction beside the name is larger instead.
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

private class Riser(val x: Float, val start: Float, val scale: Float, val sway: Float, val turns: Float)

@Composable
private fun Burst(burst: SessionBurst, modifier: Modifier, onOver: () -> Unit) {
    val measurer = rememberTextMeasurer()
    // Measured once and moved in the draw phase only: a Fire TV has little to spare while it plays.
    val glyph = remember(burst.emoji) { measurer.measure(burst.emoji, TextStyle(fontSize = 44.sp)) }
    val risers = remember(burst.id) {
        val random = Random(burst.id)
        List(RISERS) { i -> Riser((i + random.nextFloat()) / RISERS, random.nextFloat() * 0.4f, 0.6f + random.nextFloat() * 0.8f, random.nextFloat() * 2f - 1f, 1f + random.nextFloat()) }
    }
    val time = remember { Animatable(0f) }
    val over by rememberUpdatedState(onOver)
    LaunchedEffect(Unit) {
        time.animateTo(1f, tween(SessionReactions.BURST_MS, easing = LinearEasing))
        over()
    }
    Canvas(modifier) {
        val t = time.value
        risers.forEach { r ->
            val along = ((t - r.start) / 0.6f).takeIf { it in 0f..1f } ?: return@forEach
            val x = r.x * size.width + sin(along * r.turns * 2 * PI).toFloat() * r.sway * 24.dp.toPx() - glyph.size.width / 2f
            val y = size.height - along * size.height * 0.95f
            withTransform({ translate(x, y); scale(r.scale, r.scale, Offset.Zero) }) {
                drawText(glyph, alpha = (minOf(along / 0.12f, (1f - along) / 0.35f)).coerceIn(0f, 1f) * 0.9f)
            }
        }
    }
}

private const val RISERS = 22
private const val FADE_MS = 600
private const val MOST = 4
private val NAMES_WIDTH = 220.dp
