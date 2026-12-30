package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.raven.core.companion.Emojis
import dev.raven.core.companion.QuickPicks
import dev.raven.android.words.text
import dev.raven.core.partners.SessionReactions
import dev.raven.core.remote.RemoteChatDo
import dev.raven.core.remote.RemoteChatState
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.group_page_byline
import dev.raven.mobile.ui.res.group_page_you
import dev.raven.mobile.ui.res.remote_chat_close_emoji
import dev.raven.mobile.ui.res.remote_chat_emoji
import dev.raven.mobile.ui.res.remote_chat_message
import dev.raven.mobile.ui.res.remote_chat_no_messages
import dev.raven.mobile.ui.res.remote_chat_off
import dev.raven.mobile.ui.res.remote_chat_off_on_device
import dev.raven.mobile.ui.res.remote_chat_send
import dev.raven.mobile.ui.res.remote_chat_title
import dev.raven.mobile.ui.res.remote_chat_turn_off
import dev.raven.mobile.ui.res.remote_chat_turn_on
import org.jetbrains.compose.resources.stringResource

/**
 * The remote's Chat card, while the TV ([deviceName]) plays something with group chat: what it
 * shows (which conversation, the last few messages), the quick lines, the emoji button with the full
 * list and a message box with this phone's keyboard, and Turn off (or on) for that playback. Which
 * conversation is chosen before playing; here it's talked in. Everything goes through the TV
 * ([send]): it posts at its own position, in the group's conversation, and the card shows it once
 * the TV says so (nothing here changes before then).
 */
@Composable
fun RemoteChatCard(chat: RemoteChatState, deviceName: String, send: (RemoteChatDo) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    val closeEmojiLabel = stringResource(Res.string.remote_chat_close_emoji)
    val emojiLabel = stringResource(Res.string.remote_chat_emoji)
    fun sendText() {
        val text = draft.trim()
        if (text.isEmpty()) return
        send(RemoteChatDo(RemoteChatDo.Kind.TEXT, text = text.take(500)))
        draft = ""
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.08f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.remote_chat_title, deviceName), style = MaterialTheme.typography.labelLarge, color = accentColor())
        // Which conversation (chosen before playing), and Turn off for this playback.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (chat.on) chat.line else stringResource(Res.string.remote_chat_off), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (chat.on) androidx.compose.material3.TextButton(onClick = { send(RemoteChatDo(RemoteChatDo.Kind.TURN, on = false)) }) { Text(stringResource(Res.string.remote_chat_turn_off)) }
        }
        if (!chat.on) {
            Text(stringResource(Res.string.remote_chat_off_on_device, deviceName), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { send(RemoteChatDo(RemoteChatDo.Kind.TURN, on = true)) }) { Text(stringResource(Res.string.remote_chat_turn_on)) }
            return@Column
        }
        if (chat.recent.isEmpty()) Text(stringResource(Res.string.remote_chat_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        val server = LocalAppContainer.current?.server
        val me = server?.userId
        val today = remember { "${dev.raven.android.nowMs() / 86_400_000}" }
        val you = stringResource(Res.string.group_page_you)
        androidx.compose.runtime.CompositionLocalProvider(
            dev.raven.showviews.LocalFaceUrl provides { id -> server?.userImageUrl(id, today) },
            dev.raven.showviews.LocalPeopleColours provides remember(chat.recent) { dev.raven.showviews.coloursFor(chat.recent.map { it.name }) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                chat.recent.forEachIndexed { i, m ->
                    fun joins(a: RemoteChatState.Line?, b: RemoteChatState.Line?) = a != null && b != null && a.name == b.name && a.userId == b.userId
                    val mine = m.userId.isNotEmpty() && m.userId == me
                    dev.raven.showviews.ChatBubble(
                        dev.raven.core.partners.SessionPerson(m.userId, m.name),
                        byline = stringResource(Res.string.group_page_byline, if (mine) you else m.name, m.at),
                        text = m.text, reaction = m.reaction, mine = mine,
                        first = !joins(chat.recent.getOrNull(i - 1), m), last = !joins(m, chat.recent.getOrNull(i + 1)),
                        style = chatBubbleStyle(),
                    )
                }
            }
        }
        // Watching live together: one press each, without opening the list.
        if (chat.session) {
            ReactionRow(null, chat.emojis) { send(RemoteChatDo(RemoteChatDo.Kind.REACTION, text = it)) }
            ReactionRow(dev.raven.core.words.words("emoji_fill_screen").text(), SessionReactions.BIG) { send(RemoteChatDo(RemoteChatDo.Kind.REACTION, text = SessionReactions.big(it))) }
        }
        if (chat.lines.isNotEmpty()) ChatLines(chat.lines) { send(RemoteChatDo(RemoteChatDo.Kind.TEXT, text = it)) }
        ChatMessageBox(
            draft, { draft = it.take(500) }, stringResource(Res.string.remote_chat_message), stringResource(Res.string.remote_chat_send), onSend = { sendText() },
            leading = {
                IconButton(onClick = { picking = !picking }) {
                    Text(if (picking) "⌨️" else "🙂", fontSize = 24.sp, modifier = Modifier.semantics { contentDescription = if (picking) closeEmojiLabel else emojiLabel })
                }
            },
        )
        if (picking) EmojiList(Emojis.groupsFor(QuickPicks(chat.emojis, chat.lines.map(dev.raven.core.words.Words::plain)), chat.session)) { emoji -> send(RemoteChatDo(RemoteChatDo.Kind.REACTION, text = emoji)); picking = false }
    }
}

/** Reactions sent with one press each, under what they do ([title]) when that needs saying. */
@Composable
private fun ReactionRow(title: String?, emojis: List<String>, onPick: (String) -> Unit) {
    val sendLabel = stringResource(Res.string.remote_chat_send)
    title?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(emojis) { emoji ->
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).clickable(role = Role.Button, onClickLabel = sendLabel) { onPick(emoji) },
                contentAlignment = Alignment.Center,
            ) { Text(emoji, fontSize = 24.sp) }
        }
    }
}
