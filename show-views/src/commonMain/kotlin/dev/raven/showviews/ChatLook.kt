package dev.raven.showviews

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.MediaServer
import dev.raven.core.model.ImageKind
import dev.raven.core.partners.SessionPerson

/** A person's profile picture by their user id, for the faces in a chat (null, or a picture they haven't set: their initial). */
val LocalFaceUrl = staticCompositionLocalOf<(userId: String) -> String?> { { null } }

/** Someone's picture in a circle with a light edge, over their initial on their own colour (which shows without one). */
@Composable
fun PersonFace(person: SessionPerson, url: String?, size: Dp, modifier: Modifier = Modifier) {
    val colour = colourOf(person.name)
    Box(
        modifier.size(size).clip(CircleShape).background(Brush.verticalGradient(listOf(lerp(colour, Color.White, 0.25f), colour))),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(person.name.take(1).uppercase(), style = initial(size))
        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape))
    }
}

/** The initial, sized to its circle whatever the text size. */
@Composable
private fun initial(size: Dp): TextStyle = with(LocalDensity.current) { TextStyle(color = PersonInk, fontWeight = FontWeight.Bold, fontSize = (size * 0.44f).toSp()) }

/** Several faces overlapping, the first [most] of them and how many more there are ("+7"). */
@Composable
fun Faces(people: List<SessionPerson>, pictureOf: (SessionPerson) -> String?, size: Dp, modifier: Modifier = Modifier, most: Int = 5) {
    // One more than fits is shown rather than counted.
    val shown = if (people.size <= most + 1) people else people.take(most)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(-size * 0.3f)) {
        shown.forEach { PersonFace(it, pictureOf(it), size) }
        val more = people.size - shown.size
        if (more > 0) Box(Modifier.size(size).clip(CircleShape).background(Color(0xFF2A2F3D)).border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) {
            BasicText("+$more", style = initial(size * 0.8f).copy(color = Color.White))
        }
    }
}

/** The picture behind a title's chat: its backdrop, an episode's always its show's (never a frame of the episode). */
fun chatArtUrl(server: MediaServer, item: MediaItem?): String? {
    item ?: return null
    val safe = if (item.kind == ItemKind.EPISODE) item.copy(images = item.images.copy(primary = null, thumb = null, backdrops = emptyList())) else item
    return server.imageUrl(safe, ImageKind.BACKDROP, 480)
}

/** The title's artwork at the top of its chat, fading out behind the first messages. */
@Composable
fun ChatArt(url: String?, modifier: Modifier = Modifier) {
    if (url == null) return
    AsyncImage(
        url, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = 0.55f }.drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.75f), 0.35f to Color.Black.copy(alpha = 0.6f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        },
    )
}

/** How a chat's messages are sized and coloured by each app. */
data class ChatBubbleStyle(
    val name: TextStyle,
    val text: TextStyle,
    val emojiSp: Float,
    val face: Dp,
    /** The theme's corner (0: square). */
    val corner: Dp,
    /** The user's own messages. */
    val accent: Color,
    val maxWidth: Dp,
    /** On a light page, names are drawn deeper. */
    val light: Boolean = false,
    val maxLines: Int = Int.MAX_VALUE,
)

/**
 * One message: others' at the left in their own colour with their face, the user's own at the right
 * in the accent; a reaction is its emoji alone, large. Messages in a run ([first], [last]) are named
 * once at the top and pictured once at the bottom. [byline] ("Will · at 0:04") is spoken with every one.
 * [choose] makes it pressable; [frame] is the focus mark.
 */
@Composable
fun ChatBubble(
    person: SessionPerson,
    byline: String,
    text: String,
    reaction: Boolean,
    mine: Boolean,
    first: Boolean,
    last: Boolean,
    style: ChatBubbleStyle,
    modifier: Modifier = Modifier,
    new: Boolean = false,
    choose: Modifier = Modifier,
    frame: BorderStroke? = null,
    reply: (@Composable () -> Unit)? = null,
    reactions: (@Composable () -> Unit)? = null,
) {
    val colour = colourOf(person.name)
    val shape = bubbleShape(style.corner, mine, first, last)
    val fill = if (mine) Brush.linearGradient(listOf(lerp(style.accent, Color.Black, 0.38f), lerp(style.accent, Color.Black, 0.58f)))
    else Brush.linearGradient(listOf(lerp(colour, Color.Black, 0.5f), lerp(colour, Color.Black, 0.62f)))
    Row(modifier.fillMaxWidth().padding(top = if (first) 6.dp else 0.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
        if (!mine) Box(Modifier.padding(end = 8.dp).size(style.face)) { if (last) PersonFace(person, LocalFaceUrl.current(person.id), style.face) }
        Column(Modifier.widthIn(max = style.maxWidth), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Column(choose, horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                if (first) BasicText(
                    buildAnnotatedString {
                        append(byline)
                        val at = byline.indexOf(person.name)
                        if (!mine && at >= 0) addStyle(SpanStyle(color = if (style.light) lerp(colour, Color.Black, 0.5f) else colour, fontWeight = FontWeight.Bold), at, at + person.name.length)
                    },
                    style = if (new) style.name.copy(color = style.accent) else style.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 3.dp),
                )
                val spoken = if (first) Modifier else Modifier.semantics { contentDescription = byline }
                val framed = if (frame != null) Modifier.border(frame, shape) else Modifier
                if (reaction) Column(spoken.then(framed).padding(horizontal = 6.dp)) {
                    reply?.invoke()
                    BasicText(text, style = TextStyle(fontSize = style.emojiSp.sp))
                } else Column(spoken.background(fill, shape).then(framed).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    reply?.invoke()
                    BasicText(text, style = style.text.copy(color = Color.White), maxLines = style.maxLines, overflow = TextOverflow.Ellipsis)
                }
            }
            // Pinned to the bubble's edge.
            if (reactions != null) Box(Modifier.offset(y = (-5).dp).padding(horizontal = 6.dp)) { reactions() }
        }
    }
}

/** Round, with the corners inside a run drawn in, and a tail towards whoever wrote it. */
private fun bubbleShape(corner: Dp, mine: Boolean, first: Boolean, last: Boolean): RoundedCornerShape {
    val round = minOf(corner, 18.dp)
    val tight = minOf(corner, 5.dp)
    val top = if (first) round else tight
    val bottom = if (last) minOf(corner, 3.dp) else tight
    return if (mine) RoundedCornerShape(round, top, bottom, round) else RoundedCornerShape(top, round, round, bottom)
}
