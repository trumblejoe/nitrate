package dev.nitrate.tv.plugins.writing

import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.border
import dev.nitrate.tv.plugins.core.PanelPicture
import dev.nitrate.android.words.string
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.ui.res.stringResource
import dev.nitrate.android.writing.asTransferDocs
import dev.nitrate.android.writing.RevisionPrint
import dev.nitrate.android.writing.ScriptExports
import dev.nitrate.android.writing.compareWithFile
import dev.nitrate.android.writing.noteExported
import dev.nitrate.android.writing.updateFromFile
import dev.nitrate.core.writing.story.revision
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.writing.AccessPage
import dev.nitrate.android.writing.WritingStore
import dev.nitrate.core.plugins.PlaybackControls
import dev.nitrate.core.writing.Element
import dev.nitrate.core.writing.ExportFormat
import dev.nitrate.core.writing.Fountain
import dev.nitrate.core.writing.ScriptPage
import dev.nitrate.core.writing.Scripts
import dev.nitrate.core.writing.TransferServer
import dev.nitrate.android.writing.lanAddress
import dev.nitrate.core.writing.WritingDoc
import dev.nitrate.tv.R
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private enum class Mode { EDIT, DOCUMENTS, HELP, SHARE, SCENES, LISTS, MAP, DRAFTS, REPORTS, ACTIVITY, TABLE_READ, JUMP, BOOKMARK, MOMENT, UPDATE, ACCESS }

private class ScriptPage(val mode: Mode, @androidx.annotation.StringRes val label: Int)

/** The script's pages by part, as the phone's tabs have them too: planning it, and reading it over. */
private val PLAN = listOf(ScriptPage(Mode.SCENES, R.string.writing_editor_scenes), ScriptPage(Mode.LISTS, R.string.writing_editor_lists), ScriptPage(Mode.MAP, R.string.writing_editor_map))
private val REVIEW = listOf(
    ScriptPage(Mode.TABLE_READ, R.string.writing_editor_table_read), ScriptPage(Mode.DRAFTS, R.string.writing_editor_drafts),
    ScriptPage(Mode.REPORTS, R.string.writing_editor_reports), ScriptPage(Mode.ACTIVITY, R.string.writing_editor_activity),
)

private val ELEMENT_KEYS = mapOf(
    Key.One to Element.SCENE_HEADING,
    Key.Two to Element.ACTION,
    Key.Three to Element.CHARACTER,
    Key.Four to Element.PARENTHETICAL,
    Key.Five to Element.DIALOGUE,
    Key.Six to Element.TRANSITION,
)

private const val BACKUP_MS = 5_000L
private const val RETRY_MS = 60_000L

/**
 * A keyboard-first Fountain editor. Used beside the video in the player ([playback] set) and
 * as a full-screen page. Saves as you type; [backup] also keeps a copy on the Jellyfin server.
 */
@Composable
fun WritingEditor(
    store: WritingStore,
    backup: Boolean,
    playback: PlaybackControls?,
    modifier: Modifier = Modifier,
    /** Shared screenplays (Companion plugin), when the app has them; also each script's story. */
    shared: dev.nitrate.android.writing.SharedWriting? = null,
    /** This user's name, on their comments and changes. */
    selfName: String? = null,
    /** Suggestions while typing, Enter leaving the blank lines, Tab changing the line (core `ScriptAssist`). */
    typingHelp: Boolean = true,
    /** The goal, days of writing and spelling words, synced across the writer's devices. */
    writingSync: dev.nitrate.android.writing.WritingSync? = null,
    /** Plays a title from a moment (a reference clip), through the guards; and finds a title by id. */
    playFrom: ((dev.nitrate.core.model.MediaItem, Long) -> Unit)? = null,
    findItem: (suspend (String) -> dev.nitrate.core.model.MediaItem?)? = null,
    /** The writing settings, for how exports print (paper, scene numbers, CONT'D). */
    settings: dev.nitrate.core.writing.WritingSettings = dev.nitrate.core.writing.WritingSettings(),
    /** The device's voices for table reads (null: none), and this user's id for reading together. */
    speech: dev.nitrate.android.writing.Speech? = null,
    userId: String? = null,
    /** The signed-in Nitrate account, whose sign-in to Fade In Access this is. */
    accountKey: String = "",
    /** Signing in to it from the phone. */
    fadeInSignIn: dev.nitrate.android.writing.FadeInSignIn? = null,
    /** Whether Writing opens in Fade In Access while signed in there and online; and changing that. */
    opensInFadeIn: suspend () -> Boolean = { false },
    onOpensInFadeIn: (Boolean) -> Unit = {},
    /** Nitrate's copies of Fade In's scripts; and changing whether they follow Fade In by themselves. */
    copies: dev.nitrate.android.writing.FadeInCopies? = null,
    onFollowsFadeIn: (Boolean) -> Unit = {},
) {
    val bringing by (copies?.working ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsState()
    val pairs by store.pairs.collectAsState()
    val waiting by store.waiting.collectAsState()
    // How bringing a script in went, over Fade In's page; and a question about which script it is.
    var accessNote by remember { mutableStateOf<dev.nitrate.core.words.Words?>(null) }
    var which by remember { mutableStateOf<dev.nitrate.android.writing.FadeInCopies.Outcome.Which?>(null) }
    val docs by store.docs.collectAsState()
    val deletedDocs by store.deleted.collectAsState()
    var docId by remember { mutableStateOf<String?>(null) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    var loaded by remember { mutableStateOf(false) }
    // Last text written to disk, so opening a document doesn't count as an edit.
    var savedText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(Mode.EDIT) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val editorFocus = remember { FocusRequester() }
    // Find and replace above the script; the editor keeps what's looked for, for F3 and Enter on a match.
    var finding by remember { mutableStateOf(false) }
    val find = remember { TvFindState() }
    val context = LocalContext.current

    // Open the most recent document, after sending anything written offline and pulling in
    // anything newer from the server.
    LaunchedEffect(Unit) {
        // Focus is the script's from the start, however long the server takes (nothing can be typed until it's open).
        runCatching { editorFocus.requestFocus() }
        // Fade In first, where the writer is signed in to it (or can be, with the sign-in kept here); without a network, Nitrate's own script.
        if (opensInFadeIn() && (AccessPage.signedIn(context, accountKey) || runCatching { fadeInSignIn?.kept(accountKey) }.getOrNull() != null)) {
            if (AccessPage.online(context)) mode = Mode.ACCESS else status = context.getString(R.string.writing_editor_offline)
        }
        if (backup) {
            store.flushPending()
            store.restore().takeIf { it > 0 }?.let { status = context.getString(R.string.writing_editor_restored, it) }
        }
        // Nothing is made here for someone who writes in Fade In.
        store.docs.value.firstOrNull()?.id?.let { id ->
            val text = store.openEditing(id)
            docId = id
            savedText = text
            // Beside a video, on where the script ends: writing carries on at once.
            value = TextFieldValue(text, if (playback != null) TextRange(text.length) else TextRange.Zero)
        }
        loaded = true
        runCatching { editorFocus.requestFocus() }
    }

    val timing = remember { dev.nitrate.core.writing.SaveTiming { System.currentTimeMillis() } }
    val live = remember { mutableStateOf(false) }

    /** Saves what's written now; false (and says so) when the TV couldn't. */
    suspend fun saveNow(id: String): Boolean {
        val text = value.text
        timing.saving()
        return runCatching { store.save(id, text, backup, live = live.value) }
            .onSuccess { if (docId == id) savedText = text }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                status = context.getString(R.string.writing_editor_save_failed)
            }.isSuccess
    }

    /** Focus to the script, once it's on screen (it may be coming back in place of a tool's page). */
    fun focusScript() {
        scope.launch { repeat(10) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { editorFocus.requestFocus() }.getOrDefault(false)) return@launch } }
    }

    // Fade In's version being chosen from, rather than a file; and one put off until the script is next opened.
    var fromFadeIn by remember(docId) { mutableStateOf(false) }
    var putOff by remember(docId) { mutableStateOf<String?>(null) }

    suspend fun openNow(id: String) {
        // What was just typed in the script being left is saved first.
        docId?.takeIf { loaded && value.text != savedText }?.let { if (!saveNow(it)) return }
        val text = store.openEditing(id)
        docId = id
        savedText = text
        value = TextFieldValue(text)
        putOff = null
        mode = Mode.EDIT
        focusScript()
    }
    fun open(id: String) { scope.launch { openNow(id) } }

    // The script itself is wanted and there is none yet: a new one.
    LaunchedEffect(loaded, mode, docId) { if (loaded && docId == null && mode != Mode.ACCESS && mode != Mode.DOCUMENTS) open(store.create()) }

    // A shared script (Companion plugin): everyone's changes merge as they type.
    val sharedOn by (shared?.available ?: kotlinx.coroutines.flow.flowOf(false)).collectAsState(false)
    val linkedId = docs.firstOrNull { it.id == docId }?.sharedId
    val session = remember(docId, linkedId, sharedOn) { docId?.takeIf { linkedId != null && sharedOn }?.let { shared?.session(it, scope) } }
    // The table read (and reading together, in a shared script): the voice starts only when it's opened.
    val reader = remember(docId, session) {
        dev.nitrate.android.writing.TableReader(speech, scope, session?.let { s -> userId?.let { dev.nitrate.android.writing.SessionReadingLink(s, it, scope) } })
    }
    DisposableEffect(reader) { onDispose { reader.close() } }
    LaunchedEffect(reader, value.text) { reader.setScript(value.text) }
    val readerState by reader.state.collectAsState()
    DisposableEffect(session) {
        live.value = session != null
        session?.start()
        onDispose { session?.close() }
    }
    val others by (session?.others ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())).collectAsState()
    val sessionStatus by (session?.status ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val sessionPending by (session?.pending ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    LaunchedEffect(session) {
        val s = session ?: return@LaunchedEffect
        if (value.text != s.text.value) {
            // Typed here since the last save (the server came back mid-line): the session takes it.
            if (value.text != savedText) s.edit(value.text, value.selection.start)
            else value = TextFieldValue(s.text.value, TextRange(s.text.value.length))
        }
        s.remote.collect { change ->
            val t = s.text.value
            val sel = value.selection
            value = TextFieldValue(t, TextRange(change.op.transformIndex(sel.start).coerceIn(0, t.length), change.op.transformIndex(sel.end).coerceIn(0, t.length)))
        }
    }
    LaunchedEffect(sessionStatus) {
        if (sessionStatus == dev.nitrate.core.writing.SharedScriptSession.Status.UNAVAILABLE) {
            docId?.let { shared?.lost(it) }
            status = context.getString(R.string.writing_editor_unshared)
        }
    }
    /**
     * Every change to the text goes through here, so a shared script hears of it. With typing
     * help, Enter alone leaves the blank lines a screenplay needs (core `ScriptAssist`).
     */
    // What the writer types counts towards the daily goal (not others' changes, moves or restores).
    var typedToday by remember { mutableStateOf(dev.nitrate.core.writing.Written.NONE) }
    fun change(v: TextFieldValue, typed: Boolean = false) {
        val old = value
        val smart = if (typingHelp && v.selection.collapsed) {
            dev.nitrate.core.writing.ScriptAssist.enterTyped(old.text, old.selection.start, !old.selection.collapsed, v.text, v.selection.start)
        } else null
        val next = smart?.let { TextFieldValue(it.text, TextRange(it.caret)) } ?: v
        if (typed && next.text != old.text) typedToday += dev.nitrate.core.writing.WritingGoals.measure(old.text, next.text)
        value = next
        session?.edit(next.text, next.selection.start)
    }

    fun applyTyped(edit: dev.nitrate.core.writing.TypedEdit) = change(TextFieldValue(edit.text, TextRange(edit.caret)), typed = true)

    fun today() = System.currentTimeMillis().let { dev.nitrate.core.writing.WritingGoals.dayOf(it + java.util.TimeZone.getDefault().getOffset(it)) }
    val goalSetting by remember(userId, writingSync) { writingSync?.goal(userId) ?: kotlinx.coroutines.flow.flowOf(dev.nitrate.core.writing.WritingGoal()) }.collectAsState(dev.nitrate.core.writing.WritingGoal())
    val goal = goalSetting.goal
    val goalUnit = goalSetting.unit
    val writtenAll by store.written.collectAsState()
    val allDays by remember(userId, writingSync) { writingSync?.days(userId) ?: kotlinx.coroutines.flow.flowOf(store.writtenDays()) }.collectAsState(store.writtenDays(writtenAll))
    val todayWritten = (allDays.lastOrNull { it.day == today() } ?: dev.nitrate.core.writing.WritingDay(today())) + typedToday
    val latestTyped by androidx.compose.runtime.rememberUpdatedState(typedToday)
    DisposableEffect(Unit) { onDispose { latestTyped.takeIf { !it.isEmpty }?.let { store.addWrittenLater(today(), it) } } }

    // Suggestions for the line being typed; Escape puts them away until the text changes.
    var dismissedAt by remember(docId) { mutableStateOf<String?>(null) }
    val completion = remember(value.text, value.selection, typingHelp, dismissedAt) {
        if (!typingHelp || !value.selection.collapsed || dismissedAt == value.text) null
        else dev.nitrate.core.writing.ScriptAssist.complete(value.text, value.selection.start)
    }

    fun applyOp(op: dev.nitrate.core.writing.TextOperation) {
        val sel = value.selection
        val t = op.apply(value.text)
        change(TextFieldValue(t, TextRange(op.transformIndex(sel.start).coerceIn(0, t.length), op.transformIndex(sel.end).coerceIn(0, t.length))))
    }

    // ---- Story: scenes, lists, map, activity ----
    val scriptStory = remember(docId, session) { docId?.let { id -> shared?.storyFor(id, session, scope) } }
    val story by (scriptStory?.story ?: kotlinx.coroutines.flow.MutableStateFlow(dev.nitrate.core.writing.story.Story())).collectAsState()
    val scenes = remember(value.text) { dev.nitrate.core.writing.story.Outline.scenes(value.text) }
    LaunchedEffect(value.text) {
        delay(1_500)
        dev.nitrate.core.writing.story.Outline.addIds(value.text, skipAt = value.selection.start)?.let(::applyOp)
    }
    val people by produceState(emptyList<dev.nitrate.core.writing.UserRef>(), docId, linkedId) {
        this.value = docId?.let { id -> shared?.let { s -> runCatching { s.writers(id, selfName) }.getOrNull() } }.orEmpty()
    }
    val history = remember(docId, linkedId) { docId?.let { id -> shared?.history(id) } }
    val storyCtx = dev.nitrate.android.writing.StoryContext(
        text = value.text, scenes = scenes, story = story, selfId = shared?.userId, selfName = selfName ?: stringResource(R.string.writing_editor_me), people = people,
        changeStory = { scriptStory?.change(it) }, applyText = ::applyOp,
        openInScript = { scene -> mode = Mode.EDIT; value = value.copy(selection = TextRange(scene.start)); focusScript() },
        history = history,
        playReference = if (playback != null || (playFrom != null && findItem != null)) { r: dev.nitrate.core.writing.story.Reference ->
            // Beside the same title: go to the moment; else play it from there.
            if (playback?.item?.id == r.itemId) playback.seekTo(r.positionMs)
            else if (playFrom != null && findItem != null) scope.launch { findItem(r.itemId)?.let { playFrom(it, r.positionMs) } }
        } else null,
    )
    // Spelling: checked a moment after typing stops, on the device; the script's names and the writer's own words are known.
    val dictionary by produceState<dev.nitrate.core.writing.SpellCheck?>(null, settings.spellCheck, writingSync) {
        this.value = if (settings.spellCheck) writingSync?.dictionary() else null
    }
    val ownWords by remember(userId, writingSync) { writingSync?.words(userId) ?: kotlinx.coroutines.flow.flowOf(emptySet()) }.collectAsState(emptySet())
    val known = remember(story, scenes, ownWords) { dev.nitrate.core.writing.SpellCheck.learned(story, scenes) + ownWords }
    val scriptText = value.text
    val spelling by produceState(Pair("", emptyList<IntRange>()), dictionary, scriptText, known) {
        val d = dictionary
        if (d == null) { this.value = "" to emptyList(); return@produceState }
        delay(350)
        this.value = scriptText to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { d.misspelled(scriptText, known) }
    }
    val misspelled = spelling.second.takeIf { spelling.first == value.text }.orEmpty()
    val misspeltHere = misspelled.firstOrNull { value.selection.collapsed && value.selection.start in it.first..(it.last + 1) }
    val spellingOptions = remember(misspeltHere, spelling) {
        misspeltHere?.let { r -> dictionary?.suggestions(value.text.substring(r.first, r.last + 1), known) }.orEmpty()
    }
    // Focus view: only the script, the line being written kept in the middle.
    var focusView by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = focusView) { focusView = false }
    /** A moment playing beside the script, being saved as a reference: (item, title, position). */
    var moment by remember { mutableStateOf<Triple<String, String, Long>?>(null) }
    var whoWrote by remember(docId) { mutableStateOf(false) }
    var authorship by remember(docId) { mutableStateOf<Pair<String, dev.nitrate.core.writing.story.Attribution>?>(null) }
    LaunchedEffect(whoWrote, docId) {
        while (whoWrote && docId != null) {
            authorship = runCatching { shared?.authorship(docId!!) }.getOrNull()
            delay(15_000)
        }
        if (!whoWrote) authorship = null
    }
    val writers = remember(authorship, value.text) {
        authorship?.let { (base, a) ->
            if (base == value.text) a else runCatching { a.apply(dev.nitrate.core.writing.TextOperation.diff(base, value.text), shared?.userId.orEmpty(), base) }.getOrNull()
        }
    }

    // Autosave shortly after typing stops; back up less often.
    LaunchedEffect(value.text, docId) {
        val id = docId ?: return@LaunchedEffect
        if (!loaded || value.text == savedText) return@LaunchedEffect
        delay(timing.changed())
        typedToday.takeIf { !it.isEmpty }?.let { w -> typedToday = dev.nitrate.core.writing.Written.NONE; store.addWritten(today(), w) }
        if (!saveNow(id)) return@LaunchedEffect
        status = context.getString(R.string.writing_editor_saved)
        if (backup) {
            delay(BACKUP_MS)
            status = if (store.backUp(id)) context.getString(R.string.writing_editor_saved_backed_up) else context.getString(R.string.writing_editor_saved_backup_waiting)
        }
    }

    // Leaving the editor, or the app going to the background: what's written is saved without waiting.
    val leaving by rememberUpdatedState {
        docId?.let { id -> if (loaded && (value.text != savedText || store.pendingCount > 0)) store.saveLater(id, value.text, backup, live = live.value) }
    }
    // Fade In left, for Nitrate or altogether: the copies here catch up with it.
    val access = mode == Mode.ACCESS
    val follow by rememberUpdatedState { if (settings.followsFadeIn) copies?.left(backup) }
    val inFadeIn by rememberUpdatedState(access)
    val openId by rememberUpdatedState(docId)
    LaunchedEffect(loaded, access) { if (loaded && !access) { follow(); accessNote = null } }
    DisposableEffect(Unit) { onDispose { leaving(); store.closeEditing(openId); if (inFadeIn) follow() } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { leaving(); if (inFadeIn) follow() }

    // Two devices changed the same script: say that both versions are here.
    val copiesKept by store.copiesKept.collectAsState()
    val copiesBefore = remember { copiesKept }
    LaunchedEffect(copiesKept) { if (copiesKept > copiesBefore) status = context.getString(R.string.writing_editor_copy_kept) }

    // Keep retrying queued backups while the editor is open, e.g. after working offline.
    LaunchedEffect(backup) {
        while (backup) {
            delay(RETRY_MS)
            if (store.pendingCount > 0 && store.flushPending()) status = context.getString(R.string.writing_editor_saved_backed_up)
        }
    }

    // The file being exported, made before the file picker opens (through core's exports, so
    // Nitrate's hidden scene ids never reach it), and written where the picker says.
    var exporting by remember { mutableStateOf<ByteArray?>(null) }
    fun writeTo(uri: Uri?) {
        val bytes = exporting
        exporting = null
        if (uri == null || bytes == null) return
        runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
            .onSuccess { status = context.getString(R.string.writing_editor_exported) }.onFailure { status = context.getString(R.string.writing_editor_export_failed, it.message.toString()) }
    }
    val exportFountain = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.FOUNTAIN.mime), ::writeTo)
    val exportFadeIn = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.FADE_IN.mime), ::writeTo)
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.PDF.mime), ::writeTo)
    val exportFinalDraft = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.FINAL_DRAFT.mime), ::writeTo)
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val text = runCatching { context.contentResolver.openInputStream(uri)?.use { Scripts.importText(it.readBytes()) } }.getOrNull()
                if (text != null) open(store.create(text)) else status = context.getString(R.string.writing_editor_could_not_read)
            }
        }
    }
    // Update from file: the file picked, or another script here, is compared with this one.
    var update by remember(docId) { mutableStateOf<ScriptUpdateTv?>(null) }
    val latestStory by rememberUpdatedState(storyCtx)
    // Sending to Fade In; [sendAfter] goes once what's new there is in the script, [sendNote] says how it went.
    val sending by (copies?.sending ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsState()
    var sendAfter by remember { mutableStateOf<String?>(null) }
    var sendNote by remember { mutableStateOf<dev.nitrate.core.words.Words?>(null) }
    var asNew by remember { mutableStateOf<dev.nitrate.android.writing.FadeInCopies.Outcome.AsNew?>(null) }
    suspend fun sendNow(id: String, new: Boolean = false) {
        if (copies == null) return
        sendAfter = null
        sendNote = null
        if (id == docId && value.text != savedText && !saveNow(id)) return
        when (val sent = copies.send(id, backup, new)) {
            is dev.nitrate.android.writing.FadeInCopies.Outcome.AsNew -> asNew = sent
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Waiting -> { 
                sendAfter = id
                // The choice may be on screen already: what arrived for the open script opens it.
                if (id != docId) openNow(id) else { putOff = null; if (mode != Mode.UPDATE) { mode = Mode.EDIT; focusScript() } }
            }
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Failed -> sendNote = copies.said(sent)
            else -> {
                // Its own line for a moment: saving, just after typing, would write over the status.
                val said = copies.said(sent)
                sendNote = said
                delay(SENT_NOTE_MS)
                if (sendNote == said) sendNote = null
            }
        }
    }
    LaunchedEffect(docId, mode) { sendNote = null }
    fun send(id: String, new: Boolean = false) { if (sending == null) scope.launch { sendNow(id, new) } }
    asNew?.let { w -> SendAsNewTv(w.why.text(), onSend = { asNew = null; send(w.id, new = true) }) { asNew = null } }
    // Fade In has something new of this script: in at once when only it changed, else the writer chooses.
    val arrived = docId?.let { waiting[it] }
    LaunchedEffect(arrived, mode == Mode.EDIT, docId, putOff) {
        val id = docId ?: return@LaunchedEffect
        if (arrived == null || arrived == putOff) return@LaunchedEffect
        scriptStory?.ready()
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        val choose = dev.nitrate.android.writing.bringFromFadeIn(arrived) { latestStory }
        if (choose == null) {
            // Not this effect's own: what waits is gone once it's received, which ends the effect.
            scope.launch { if (saveNow(id)) { store.received(id, arrived); if (sendAfter == id) sendNow(id) } }
            status = dev.nitrate.core.words.words("writing_fadein_updated").string()
        } else if (mode == Mode.EDIT) { fromFadeIn = true; update = ScriptUpdateTv(arrived, choose); mode = Mode.UPDATE }
    }
    /** How bringing a script in went: on to the copy, or what's in the way. */
    suspend fun brought(outcome: dev.nitrate.android.writing.FadeInCopies.Outcome) {
        val said = copies?.said(outcome)
        when (outcome) {
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Which -> which = outcome
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Failed -> accessNote = said
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Ready -> { openNow(outcome.id); said?.let { status = it.string() } }
            is dev.nitrate.android.writing.FadeInCopies.Outcome.AsNew, is dev.nitrate.android.writing.FadeInCopies.Outcome.Sent -> Unit // Sending's own answers.
            is dev.nitrate.android.writing.FadeInCopies.Outcome.Waiting -> openNow(outcome.id)
        }
    }
    which?.let { w ->
        fun finish(new: Boolean) { which = null; scope.launch { copies?.finish(w, new, backup)?.let { brought(it) } } }
        FromAccessTv(w.title.text(), onUpdate = { finish(false) }, onNew = { finish(true) }, title = stringResource(R.string.writing_fadein_which)) { which = null }
    }
    fun compare(read: suspend () -> String?) {
        scope.launch {
            val file = runCatching { read() }.getOrNull()
            if (file == null) status = context.getString(R.string.writing_editor_could_not_read) else update = ScriptUpdateTv(file, latestStory.compareWithFile(file))
        }
    }
    val updateFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) compare { context.contentResolver.openInputStream(uri)?.use { Scripts.importText(it.readBytes()) } }
    }
    // Downloaded on a computer from the transfer page: another app has this version now.
    LaunchedEffect(Unit) {
        store.downloads.collect { (id, text) -> if (id == docId) latestStory.noteExported(text) else store.noteExported(id, text) }
    }
    /** Exports [draft] (as it is, no revision marks) or else the script, its revision marked as [print] says. */
    fun exportNow(format: ExportFormat, draft: String? = null, print: RevisionPrint = RevisionPrint.MARKED) {
        val text = draft ?: value.text
        val name = Scripts.fileName(text, format)
        if (draft == null && format != ExportFormat.PDF) latestStory.noteExported(text)
        scope.launch {
            val bytes = ScriptExports.bytes(format, text, settings, if (draft != null) null else story, if (draft != null) RevisionPrint.CLEAN else print)
            exporting = bytes
            try {
                when (format) {
                    ExportFormat.FOUNTAIN -> exportFountain.launch(name)
                    ExportFormat.FADE_IN -> exportFadeIn.launch(name)
                    ExportFormat.PDF -> exportPdf.launch(name)
                    ExportFormat.FINAL_DRAFT -> exportFinalDraft.launch(name)
                }
            } catch (_: ActivityNotFoundException) {
                // Many TVs have no file picker: fall back to the shared Downloads folder.
                exporting = null
                status = exportToDownloads(context, name, format.mime, bytes)
            }
        }
    }
    fun importNow() {
        try {
            import.launch(arrayOf("text/*", "application/octet-stream", "application/zip", "application/xml"))
        } catch (_: ActivityNotFoundException) {
            status = context.getString(R.string.writing_editor_no_file_picker)
        }
    }

    fun convertCurrentLine(element: Element) = applyTyped(dev.nitrate.core.writing.ScriptAssist.convert(value.text, value.selection.start, element))

    // Computer transfer: off unless switched on here, and always off once the editor closes.
    val latestSettings by rememberUpdatedState(settings)
    val transfer = remember(store) { TransferServer(store.asTransferDocs { latestSettings }) { it.string() } }
    DisposableEffect(transfer) { onDispose { transfer.stop() } }
    val transferState by transfer.state.collectAsState()

    val colors = MaterialTheme.colorScheme
    val textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 17.sp, lineHeight = 24.sp, color = colors.onSurface)
    // How many characters fit across the script, for laying it out as a page.
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val characterWidth = remember(measurer, textStyle) { measurer.measure("0".repeat(20), textStyle).size.width / 20f }
    var columns by remember { mutableStateOf(0) }
    fun measured(l: androidx.compose.ui.text.TextLayoutResult) { columns = (l.layoutInput.constraints.maxWidth / characterWidth).toInt() }
    val highlight = remember(colors, others, writers, misspelled, columns) {
        FountainHighlight(colors.primary, colors.secondary, colors.onSurfaceVariant, others.map { it.cursor }, colors.primary.copy(alpha = 0.55f), writers, misspelled, colors.error, columns)
    }

    // Tools: everything there is to do with the script, behind one button.
    var tools by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    val toolsPlace = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
    fun toScript() {
        // Fade In's changes left unchosen wait until the script is next opened, rather than coming straight back.
        if (fromFadeIn) { fromFadeIn = false; putOff = update?.file; sendAfter = null }
        mode = Mode.EDIT
        focusScript()
    }
    fun toFadeIn() { leaving(); mode = Mode.ACCESS }
    // The switch's own focus, where Back goes from Fade In's page.
    val placeFocus = remember { FocusRequester() }
    if (tools) toolsPlace[0]?.let { at ->
        val groups = listOf(
            stringResource(R.string.writing_editor_tools_write) to listOfNotNull(
                ScriptTool(stringResource(R.string.writing_editor_find)) { finding = true; mode = Mode.EDIT },
                ScriptTool(stringResource(R.string.writing_editor_jump)) { mode = Mode.JUMP },
                ScriptTool(stringResource(R.string.writing_editor_bookmark)) { mode = Mode.BOOKMARK },
                ScriptTool(stringResource(R.string.writing_editor_focus_view)) { finding = false; focusView = true; toScript() },
                ScriptTool(stringResource(R.string.writing_editor_who_wrote), on = whoWrote) { whoWrote = !whoWrote }.takeIf { history != null },
                ScriptTool(stringResource(R.string.writing_editor_keys)) { mode = Mode.HELP },
            ),
            stringResource(R.string.writing_editor_tools_plan) to PLAN.map { page -> ScriptTool(stringResource(page.label), on = page.mode == mode) { mode = page.mode } },
            stringResource(R.string.writing_editor_tools_review) to REVIEW.filter { it.mode != Mode.ACTIVITY || history != null }.map { page -> ScriptTool(stringResource(page.label), on = page.mode == mode) { mode = page.mode } },
            stringResource(R.string.writing_editor_tools_share) to listOfNotNull(
                ScriptTool(stringResource(R.string.writing_fadein_send)) { toScript(); docId?.let { send(it) } }.takeIf { copies != null },
                ScriptTool(stringResource(if (linkedId != null) R.string.writing_editor_sharing else R.string.writing_editor_share)) { mode = Mode.SHARE }.takeIf { sharedOn },
                ScriptTool(stringResource(R.string.writing_editor_export)) { exportOpen = true },
                ScriptTool(stringResource(R.string.writing_update_tv_menu)) { update = null; fromFadeIn = false; mode = Mode.UPDATE },
            ),
        )
        // Run once the panel's window has gone, so what it opens can take focus.
        ToolsPanel(at, groups, onDismiss = { tools = false }) { tool -> tools = false; scope.launch { delay(60); tool.run() } }
    }
    if (exportOpen) toolsPlace[0]?.let { at ->
        val revising = story.revision() != null
        ToolsPanel(
            at, columns = 1, onDismiss = { exportOpen = false }, onPick = { exportOpen = false; it.run() },
            groups = listOf(
                stringResource(R.string.writing_editor_export_script, Scripts.shownTitle(value.text).text()) to listOfNotNull(
                    ScriptTool(stringResource(R.string.writing_export_pdf)) { exportNow(ExportFormat.PDF) },
                    ScriptTool(stringResource(R.string.writing_export_pdf_revised_pages)) { exportNow(ExportFormat.PDF, print = RevisionPrint.REVISED_PAGES) }.takeIf { revising },
                    ScriptTool(stringResource(R.string.writing_export_pdf_clean)) { exportNow(ExportFormat.PDF, print = RevisionPrint.CLEAN) }.takeIf { revising },
                    ScriptTool(stringResource(R.string.writing_export_fdx)) { exportNow(ExportFormat.FINAL_DRAFT) },
                    ScriptTool(stringResource(R.string.writing_export_fadein)) { exportNow(ExportFormat.FADE_IN) },
                    ScriptTool(stringResource(R.string.writing_export_fountain)) { exportNow(ExportFormat.FOUNTAIN) },
                ),
            ),
        )
    }

    // A script downloaded in Fade In Access: into this one, or a new one.
    var fromAccess by remember { mutableStateOf<ByteArray?>(null) }
    fromAccess?.let { bytes ->
        FromAccessTv(
            Scripts.shownTitle(value.text).text(),
            onUpdate = { fromAccess = null; update = null; mode = Mode.UPDATE; compare { Scripts.importText(bytes) } },
            onNew = {
                fromAccess = null
                scope.launch {
                    val text = runCatching { Scripts.importText(bytes) }.getOrNull()
                    if (text != null) open(store.create(text)) else status = context.getString(R.string.writing_editor_could_not_read)
                }
            },
        ) { fromAccess = null }
    }

    val beside = playback != null
    // Without a video too, Back is the script first (beside one, the keys below see to it).
    androidx.activity.compose.BackHandler(enabled = !beside && docId != null && mode != Mode.EDIT && mode != Mode.ACCESS) { toScript() }
    val smallPicture = dev.nitrate.tv.plugins.core.LocalPanelPicture.current
    Row(
        modifier.background(colors.surface)
            // Beside the video, Back steps back to the script before it closes writing.
            .onKeyEvent { event ->
                if (!beside || (event.key != Key.Back && event.key != Key.Escape) || (mode == Mode.EDIT && !focusView && !finding) || mode == Mode.ACCESS) return@onKeyEvent false
                if (event.type == KeyEventType.KeyUp) { focusView = false; finding = false; toScript() }
                true
            }
            .padding(start = if (beside) 32.dp else 20.dp, top = if (beside) PanelPicture.TOP else 20.dp, end = if (beside) PanelPicture.END else 20.dp, bottom = if (beside) 24.dp else 20.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // The switch between Fade In and Nitrate, and the scripts, in the same place on both.
        val places: @Composable () -> Unit = {
            PlaceSwitchTv(mode == Mode.ACCESS, placeFocus, onFadeIn = ::toFadeIn, onNitrate = {
                // From a script in Fade In to its own copy, where it has one.
                val copy = copies?.takeIf { access }?.copyOfOpen()?.takeIf { it != docId }
                if (copy == null) toScript() else open(copy)
            })
            OutlinedButton(
                onClick = { mode = Mode.DOCUMENTS },
                modifier = smallPicture?.takeIf { mode == Mode.ACCESS }?.let { p -> Modifier.focusProperties { right = p.picture } } ?: Modifier,
            ) { Text(stringResource(R.string.writing_editor_documents)) }
        }
        if (mode == Mode.ACCESS) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            // Never disabled: focus would be left nowhere while it works.
            if (copies != null) OutlinedButton(onClick = { if (!bringing) { accessNote = null; scope.launch { brought(copies.bringOpen(backup)) } } }) {
                Text(stringResource(if (bringing) R.string.writing_fadein_bringing else R.string.writing_fadein_bring), maxLines = 1)
            }
            places()
        }
        accessNote?.takeIf { access }?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium) }
        if (!focusView && mode != Mode.ACCESS) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                // The list of scripts isn't about the one open.
                Text(if (mode == Mode.DOCUMENTS) stringResource(R.string.writing_editor_documents) else Scripts.shownTitle(value.text).text(), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                val sharedNote = when {
                    session == null -> ""
                    sessionStatus == dev.nitrate.core.writing.SharedScriptSession.Status.OFFLINE -> stringResource(R.string.writing_editor_note_offline)
                    others.isNotEmpty() -> stringResource(R.string.writing_editor_note_with, others.joinToString { it.userName })
                    sessionPending -> stringResource(R.string.writing_editor_note_sending)
                    else -> docs.firstOrNull { it.id == docId }?.let { " · " + it.placeLabel.text() }.orEmpty()
                }
                val goalNote = if (goal > 0) stringResource(R.string.writing_editor_note_status, tvGoalProgress(todayWritten, goal, goalUnit)) else ""
                Text(
                    stringResource(R.string.writing_editor_counts, Fountain.wordCount(value.text), Fountain.estimatePages(value.text), goalNote + sharedNote, if (status.isNotEmpty()) stringResource(R.string.writing_editor_note_status, status) else "").let { if (mode == Mode.DOCUMENTS) status else it },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            // The button at the row's end, beside the small picture.
            val lastButton = smallPicture?.let { p -> Modifier.focusRequester(p.beside).focusProperties { right = p.picture } } ?: Modifier
            // Someone leading a table read of this script: one press to see it and join.
            readerState.offers.firstOrNull()?.takeIf { mode != Mode.TABLE_READ }?.let { o ->
                OutlinedButton(onClick = { mode = Mode.TABLE_READ }) { Text(stringResource(R.string.writing_editor_table_read_offer, o.name), maxLines = 1) }
            }
            // What's written here isn't in Fade In yet: sending it is a press away. It stays while the remote is on it.
            val changedHere by produceState(false, story, savedText, docId, pairs) { this.value = docId in pairs && dev.nitrate.android.writing.changedSinceFadeIn(story, savedText) }
            var onSend by remember { mutableStateOf(false) }
            if (copies != null && mode == Mode.EDIT && (changedHere || onSend || (sending != null && sending == docId))) {
                OutlinedButton(onClick = { docId?.let { send(it) } }, modifier = Modifier.onFocusChanged { onSend = it.isFocused }) {
                    Text(stringResource(if (sending != null && sending == docId) R.string.writing_fadein_sending else R.string.writing_fadein_send), maxLines = 1)
                }
            }
            if (mode == Mode.EDIT) places() else OutlinedButton(onClick = ::toScript, modifier = if (mode == Mode.DOCUMENTS) lastButton else Modifier) { Text(stringResource(R.string.writing_editor_to_script)) }
            if (mode != Mode.DOCUMENTS) OutlinedButton(onClick = { tools = true }, modifier = lastButton.onGloballyPositioned { toolsPlace[0] = it.boundsInRoot() }) { Text(stringResource(R.string.writing_editor_tools)) }
        }

        sendNote?.takeIf { !focusView && mode != Mode.ACCESS }?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium) }

        // The pages beside the one open, as Tools groups them.
        listOf(PLAN, REVIEW).firstOrNull { part -> part.any { it.mode == mode } }?.filter { it.mode != Mode.ACTIVITY || history != null }?.let { part ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                part.forEach { page ->
                    val chip = remember { FocusRequester() }
                    // The remote is on the open page's chip until the page takes it: one with nothing in it yet never does.
                    LaunchedEffect(page.mode == mode) { if (page.mode == mode) runCatching { chip.requestFocus() } }
                    androidx.tv.material3.FilterChip(page.mode == mode, { mode = page.mode }, modifier = Modifier.focusRequester(chip)) { Text(stringResource(page.label)) }
                }
            }
        }

        when (mode) {
            Mode.EDIT -> Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              fun showMatch(r: IntRange) {
                  value = value.copy(selection = TextRange(r.first, r.last + 1))
                  runCatching { editorFocus.requestFocus() }
              }
              if (finding) FindTv(
                  find, value.text, value.selection,
                  onSelect = ::showMatch,
                  onReplace = { t, caret -> change(TextFieldValue(t, TextRange(caret))) },
                  onClose = { finding = false; runCatching { editorFocus.requestFocus() } },
              )
              var scriptFocused by remember { mutableStateOf(false) }
              val editorKeys = (smallPicture?.let { Modifier.focusRequester(it.main) } ?: Modifier)
                    .focusRequester(editorFocus)
                    .onPreviewKeyEvent { event ->
                        // While finding: F3 (Shift+F3 back) goes on, Enter on a found match goes to the next.
                        if (finding && event.type == KeyEventType.KeyDown && !event.isCtrlPressed &&
                            (event.key == Key.F3 || (event.key == Key.Enter && find.onMatch(value.text, value.selection)))
                        ) {
                            find.step(value.text, value.selection, event.isShiftPressed)?.let(::showMatch)
                            return@onPreviewKeyEvent true
                        }
                        if (event.type == KeyEventType.KeyDown && !event.isCtrlPressed) {
                            when {
                                event.key == Key.F11 -> { focusView = !focusView; return@onPreviewKeyEvent true }
                                event.key == Key.Escape && focusView && completion == null -> { focusView = false; return@onPreviewKeyEvent true }
                            }
                        }
                        if (event.type == KeyEventType.KeyDown && typingHelp && !event.isCtrlPressed) {
                            when (event.key) {
                                // Tab takes the first suggestion, else changes what the line is (Shift+Tab the other way).
                                Key.Tab -> {
                                    val c = completion
                                    if (c != null && !event.isShiftPressed) { applyTyped(c.apply(value.text, c.options.first())); return@onPreviewKeyEvent true }
                                    val cycled = dev.nitrate.core.writing.ScriptAssist.cycle(value.text, value.selection.start, event.isShiftPressed)
                                    if (cycled != null) { applyTyped(cycled); return@onPreviewKeyEvent true }
                                    return@onPreviewKeyEvent false
                                }
                                Key.Escape -> if (completion != null) { dismissedAt = value.text; return@onPreviewKeyEvent true }
                                else -> Unit
                            }
                        }
                        if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return@onPreviewKeyEvent false
                        ELEMENT_KEYS[event.key]?.let { convertCurrentLine(it); return@onPreviewKeyEvent true }
                        when (event.key) {
                            Key.S -> { docId?.let { id -> scope.launch { if (saveNow(id)) status = context.getString(R.string.writing_editor_saved) } }; true }
                            Key.N -> { scope.launch { open(store.create()) }; true }
                            Key.O -> { mode = Mode.DOCUMENTS; true }
                            Key.Slash -> { mode = Mode.HELP; true }
                            Key.F, Key.H -> { finding = true; true }
                            Key.G -> { focusView = false; mode = Mode.JUMP; true }
                            Key.B -> { focusView = false; mode = Mode.BOOKMARK; true }
                            Key.K -> { playback?.togglePlay(); playback != null }
                            Key.J -> { playback?.seekBy(-10_000); playback != null }
                            Key.L -> { playback?.seekBy(30_000); playback != null }
                            else -> false
                        }
                    }
              if (focusView) FocusEditorTv(
                  value, { change(it, typed = true) }, highlight, textStyle, colors.primary, editorKeys,
                  progress = if (goal > 0) (todayWritten.amount(goalUnit) / goal).toFloat() else null,
                  onLeave = { focusView = false; runCatching { editorFocus.requestFocus() } },
                  modifier = Modifier.weight(1f),
                  onLayout = ::measured,
              ) else BasicTextField(
                value = value,
                onValueChange = { change(it, typed = true) },
                readOnly = !loaded,
                onTextLayout = ::measured,
                visualTransformation = highlight,
                textStyle = textStyle,
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onFocusChanged { scriptFocused = it.hasFocus }
                    .background(colors.background.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                    .border(2.dp, if (scriptFocused) colors.primary else Color.Transparent, MaterialTheme.shapes.medium)
                    .padding(horizontal = 24.dp, vertical = 18.dp)
                    .then(editorKeys),
              )
              // A misspelt word at the cursor: its corrections, or adding it to the writer's words.
              if (completion == null && misspeltHere != null) {
                  val word = value.text.substring(misspeltHere.first, misspeltHere.last + 1)
                  Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                      spellingOptions.take(4).forEach { option ->
                          OutlinedButton(onClick = {
                              change(TextFieldValue(value.text.replaceRange(misspeltHere.first, misspeltHere.last + 1, option), TextRange(misspeltHere.first + option.length)), typed = true)
                              runCatching { editorFocus.requestFocus() }
                          }) { Text(option, maxLines = 1) }
                      }
                      if (spellingOptions.isEmpty()) Text(stringResource(R.string.writing_editor_spelling_none), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                      OutlinedButton(onClick = { scope.launch { writingSync?.addWord(userId, word) }; runCatching { editorFocus.requestFocus() } }) {
                          Text(stringResource(R.string.writing_editor_spelling_add, word), maxLines = 1)
                      }
                  }
              }
              // Suggestions under the script: Tab takes the first, or Down from the last line reaches them.
              completion?.let { c ->
                  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                      c.options.take(4).forEach { option ->
                          OutlinedButton(onClick = { applyTyped(c.apply(value.text, option)); runCatching { editorFocus.requestFocus() } }) {
                              Text(option.removeSuffix(" - ").trim(), maxLines = 1)
                          }
                      }
                  }
              }
            }
            Mode.DOCUMENTS -> Documents(
                docs = docs,
                current = docId,
                onOpen = ::open,
                onNew = { scope.launch { open(store.create()) } },
                onDelete = { id ->
                    scope.launch {
                        store.delete(id, backup)
                        if (id == docId) open(store.docs.value.firstOrNull()?.id ?: store.create())
                    }
                },
                deleted = deletedDocs,
                onRestore = { id -> scope.launch { store.undelete(id, backup)?.let(::open) } },
                onDeleteForGood = { id -> scope.launch { store.deleteForGood(id) } },
                onSend = if (copies != null) ({ send(it) }) else null,
                onMove = { id, to ->
                    scope.launch {
                        runCatching { shared?.move(id, to) }
                            .onSuccess { status = if (to == null) context.getString(R.string.writing_editor_kept_here) else context.getString(R.string.writing_editor_moved); if (to != null && id == docId) open(store.docs.value.firstOrNull()?.id ?: store.create()) }
                            .onFailure { status = context.getString(R.string.writing_editor_failed, it.said().toString()) }
                    }
                },
                moveTargets = { runCatching { shared?.syncOptions() }.getOrNull().orEmpty().filter { it.account.key != shared?.accountKey } },
                fadeIn = { FadeInItems(accountKey, fadeInSignIn, opensInFadeIn, onOpensInFadeIn, settings.followsFadeIn, onFollowsFadeIn, onOpen = ::toFadeIn) },
                fadeInNote = { doc -> pairs[doc.id]?.let { pair -> FadeInNote(doc, pair, doc.id in waiting, story) { if (doc.id == docId) dev.nitrate.android.writing.changedSinceFadeIn(story, savedText) else store.changedHere(doc.id) } } },
                onImport = ::importNow,
                transfer = transferState,
                onTransfer = { on -> if (on) transfer.start(lanAddress(context)) else transfer.stop() },
                modifier = Modifier.weight(1f),
                sharedWithYou = if (shared != null && sharedOn) ({
                    SharedWithYouItems(shared, docs.mapNotNull { it.sharedId }.toSet()) { s ->
                        scope.launch { runCatching { open(shared.open(s.id)) }.onFailure { status = context.getString(R.string.writing_editor_could_not_open, it.said().toString()) } }
                    }
                }) else null,
            )
            Mode.UPDATE -> UpdateTv(
                update, others = docs.filter { it.id != docId },
                onChooseFile = {
                    try {
                        updateFrom.launch(arrayOf("text/*", "application/octet-stream", "application/zip", "application/xml"))
                    } catch (_: ActivityNotFoundException) {
                        status = context.getString(R.string.writing_editor_no_file_picker)
                    }
                },
                onChooseScript = { id -> compare { store.read(id) } },
                onUpdate = { u, choose ->
                    storyCtx.updateFromFile(u.merge, u.file, context.getString(R.string.writing_update_tv_draft_name), choose = choose)
                    if (fromFadeIn) {
                        fromFadeIn = false; putOff = u.file
                        docId?.let { id -> scope.launch { if (saveNow(id)) { store.received(id, u.file); if (sendAfter == id) sendNow(id) } } }
                    }
                    status = context.getString(if (u.merge.changes.isEmpty()) R.string.writing_update_tv_same else R.string.writing_update_tv_done)
                    toScript()
                },
                onCancel = ::toScript,
                modifier = Modifier.weight(1f),
                title = stringResource(if (fromFadeIn) R.string.writing_fadein_review else R.string.writing_update_tv_title),
            )
            Mode.ACCESS -> AccessTv(
                accountKey, playback, fadeInSignIn, onFile = { fromAccess = it },
                onBack = { runCatching { placeFocus.requestFocus() } }, onNitrate = ::toScript, modifier = Modifier.weight(1f),
            )
            Mode.HELP -> Help(playback != null, typingHelp, Modifier.weight(1f))
            Mode.TABLE_READ -> TableReadTv(
                reader, together = session != null && userId != null, modifier = Modifier.weight(1f),
                onNote = if (scenes.any { it.id != null }) { line, note ->
                    val scene = scenes.lastOrNull { it.start <= line.start && it.id != null }
                    val quote = dev.nitrate.core.writing.story.Marks.lineAt(value.text, line.start, scenes)?.second
                    if (scene != null) scriptStory?.change(listOf(dev.nitrate.core.writing.story.Story.comment("c-" + java.util.UUID.randomUUID().toString().take(12), "scene:${scene.id}", note, storyCtx.selfName, quote = quote?.takeIf { it.isNotEmpty() })))
                } else null,
                noted = remember(readerState.lines, story, value.text) {
                    val quotes = story.comments().mapNotNull { c -> c.quote?.takeIf { !c.resolved && c.parentId == null } }.toSet()
                    readerState.lines.indices.filter { i -> dev.nitrate.core.writing.story.Marks.lineAt(value.text, readerState.lines[i].start, scenes)?.second in quotes }.toSet()
                },
            )
            Mode.JUMP -> JumpTv(storyCtx, onGo = { at -> value = value.copy(selection = TextRange(at)); toScript() }, onCancel = { toScript() }, modifier = Modifier.weight(1f))
            Mode.BOOKMARK -> BookmarkTv(storyCtx, value.selection.start, onDone = { toScript() }, modifier = Modifier.weight(1f))
            Mode.MOMENT -> moment?.let { (item, title, at) ->
                MomentTv(storyCtx, item, title, at, value.selection.start, onDone = { moment = null; toScript() }, modifier = Modifier.weight(1f))
            }
            Mode.SCENES, Mode.LISTS, Mode.MAP, Mode.DRAFTS, Mode.REPORTS, Mode.ACTIVITY -> StoryTvPanel(
                storyCtx,
                when (mode) {
                    Mode.SCENES -> StoryTvTab.SCENES; Mode.LISTS -> StoryTvTab.LISTS; Mode.MAP -> StoryTvTab.MAP
                    Mode.DRAFTS -> StoryTvTab.DRAFTS; Mode.REPORTS -> StoryTvTab.REPORTS; else -> StoryTvTab.ACTIVITY
                },
                onBack = { mode = Mode.EDIT },
                modifier = Modifier.weight(1f),
                today = today(),
                goal = TvGoal(goal, goalUnit, allDays.filter { it.day != today() } + todayWritten, today()) { amount, unit ->
                    scope.launch { writingSync?.setGoal(userId, dev.nitrate.core.writing.WritingGoal(amount, unit)) }
                },
                onExport = { text, format -> exportNow(format, text) },
            )
            Mode.SHARE -> if (shared != null && docId != null) SharePanel(
                shared, docId!!, onMessage = { status = it }, onDone = { toScript() },
                modifier = Modifier.weight(1f),
            )
        }
    }
        if (beside && playback != null) BesidePicture(
            playback, scenes, cursor = value.selection.start,
            onSaveMoment = { playing -> moment = Triple(playing.id, playing.spokenTitle, playback.positionMs); focusView = false; mode = Mode.MOMENT },
            onScene = { storyCtx.openInScript(it) },
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FadeInNote(doc: WritingDoc, pair: dev.nitrate.android.writing.FadeInPair, waiting: Boolean, story: Any, changed: suspend () -> Boolean) {
    val changedHere by produceState(false, doc.modifiedMs, pair, story) { this.value = changed() }
    val at = remember(pair) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(pair.broughtMs)) }
    Text(dev.nitrate.android.writing.FadeInCopies.note(waiting, changedHere, at).text(), color = if (waiting) MaterialTheme.colorScheme.primary else Color.Unspecified)
}

@Composable
private fun Documents(
    docs: List<WritingDoc>,
    current: String?,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit,
    /** Scripts deleted here not long ago, to bring back or remove for good. */
    deleted: List<dev.nitrate.core.writing.DeletedScript> = emptyList(),
    onRestore: (String) -> Unit = {},
    onDeleteForGood: (String) -> Unit = {},
    /** Sends a script to Fade In; null where that isn't possible. */
    onSend: ((String) -> Unit)? = null,
    /** Moves a script to another account's server, or (null) keeps it on this TV only. */
    onMove: (String, String?) -> Unit = { _, _ -> },
    moveTargets: suspend () -> List<dev.nitrate.android.writing.SharedWriting.SyncOption> = { emptyList() },
    /** Fade In's part of the page: signing in, and whether Writing opens there. */
    fadeIn: @Composable () -> Unit = {},
    /** Where a copy of one of Fade In's scripts stands. */
    fadeInNote: @Composable (WritingDoc) -> Unit = {},
    onImport: () -> Unit,
    transfer: TransferServer.State,
    onTransfer: (Boolean) -> Unit,
    modifier: Modifier,
    sharedWithYou: (@Composable () -> Unit)? = null,
) {
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    var reallyDelete by remember { mutableStateOf(false) }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Wraps when the editor shares the screen with a video.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The button that opened this page has gone: the first one here takes focus.
            val first = remember { FocusRequester() }
            TakeFocus(first)
            OutlinedButton(onClick = onNew, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.writing_editor_new)) }
            OutlinedButton(onClick = onImport) { Text(stringResource(R.string.writing_editor_import)) }
        }
        val targets by produceState(emptyList<dev.nitrate.android.writing.SharedWriting.SyncOption>(), confirmDelete) { this.value = moveTargets() }
        LazyColumn(Modifier.fillMaxSize()) {
            sharedWithYou?.let { content -> item(key = "shared-with-you") { Column { content() } } }
            items(docs, key = { it.id }) { doc ->
                val confirming = confirmDelete == doc.id
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ListItem(
                        selected = doc.id == current,
                        onClick = { onOpen(doc.id) },
                        onLongClick = { confirmDelete = doc.id },
                        headlineContent = { Text(doc.shownTitle.text()) },
                        supportingContent = { Column { Text(stringResource(R.string.writing_editor_place_when, doc.placeLabel.text(), format.format(Date(doc.modifiedMs)))); fadeInNote(doc) } },
                        modifier = Modifier.weight(1f),
                    )
                    // The visible way to what holding OK on a document does.
                    OutlinedButton(onClick = { confirmDelete = if (confirming) null else doc.id; reallyDelete = false }) {
                        val optionsFor = stringResource(R.string.writing_editor_options_for, doc.shownTitle.text())
                        Text(stringResource(R.string.writing_editor_options), Modifier.semantics { contentDescription = optionsFor })
                    }
                }
                if (confirming) ListItem(
                    selected = false,
                    onClick = { if (reallyDelete) { onDelete(doc.id); confirmDelete = null; reallyDelete = false } else reallyDelete = true },
                    headlineContent = { Text(if (reallyDelete) stringResource(R.string.writing_editor_delete_confirm, doc.shownTitle.text()) else stringResource(R.string.writing_editor_delete)) },
                    modifier = Modifier.padding(start = 24.dp),
                )
                if (confirming && onSend != null) ListItem(
                    selected = false,
                    onClick = { confirmDelete = null; onSend(doc.id) },
                    headlineContent = { Text(stringResource(R.string.writing_fadein_send)) },
                    modifier = Modifier.padding(start = 24.dp),
                )
                // Options open: where else it can go (someone else's script stays theirs).
                if (confirming && doc.ownerName == null) {
                    targets.forEach { o ->
                        ListItem(
                            selected = false,
                            onClick = { onMove(doc.id, o.account.key); confirmDelete = null },
                            headlineContent = { Text(stringResource(R.string.writing_editor_move_to, o.account.serverName, o.account.userName)) },
                            supportingContent = if (doc.isShared) { { Text(stringResource(R.string.writing_editor_sharing_stops)) } } else null,
                            modifier = Modifier.padding(start = 24.dp),
                        )
                    }
                    if (doc.sharedId != null) ListItem(
                        selected = false,
                        onClick = { onMove(doc.id, null); confirmDelete = null },
                        headlineContent = { Text(stringResource(R.string.writing_editor_keep_here)) },
                        supportingContent = { Text(stringResource(R.string.writing_editor_removed_from_server)) },
                        modifier = Modifier.padding(start = 24.dp),
                    )
                    ListItem(selected = false, onClick = { confirmDelete = null }, headlineContent = { Text(stringResource(R.string.writing_editor_cancel)) }, modifier = Modifier.padding(start = 24.dp))
                }
            }
            item(key = "fade-in") { Column(Modifier.padding(top = 20.dp)) { fadeIn() } }
            item(key = "transfer") {
                ListItem(
                    selected = false,
                    onClick = { onTransfer(!transfer.running) },
                    headlineContent = { Text(stringResource(R.string.writing_editor_transfer)) },
                    supportingContent = {
                        Text(
                            when {
                                transfer.running && transfer.address != null ->
                                    stringResource(R.string.writing_editor_transfer_on, transfer.address.toString(), transfer.pin.toString())
                                transfer.running -> stringResource(R.string.writing_editor_transfer_no_address, transfer.pin.toString())
                                else -> transfer.note?.text() ?: stringResource(R.string.writing_editor_transfer_off)
                            },
                        )
                    },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = transfer.running, onCheckedChange = null) },
                )
            }
            if (deleted.isNotEmpty()) item(key = "deleted-heading") {
                Column(Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp)) {
                    Text(stringResource(R.string.writing_editor_deleted_heading), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.writing_editor_deleted_note, dev.nitrate.android.writing.WritingStore.DELETED_KEPT_DAYS), style = MaterialTheme.typography.bodySmall)
                }
            }
            items(deleted, key = { "deleted-" + it.id }) { gone ->
                var confirm by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(gone.shownTitle.text(), style = MaterialTheme.typography.titleMedium)
                        Text(format.format(Date(gone.deletedMs)), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { onRestore(gone.id) }) { Text(stringResource(R.string.writing_editor_deleted_restore)) }
                    OutlinedButton(onClick = { if (confirm) onDeleteForGood(gone.id) else confirm = true }) {
                        Text(stringResource(if (confirm) R.string.writing_editor_deleted_confirm else R.string.writing_editor_deleted_remove))
                    }
                }
            }
        }
    }
}

@Composable
private fun Help(withVideo: Boolean, typingHelp: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val rows = buildList {
        add("Ctrl+1" to context.getString(R.string.writing_editor_key_scene_heading))
        add("Ctrl+2" to context.getString(R.string.writing_editor_key_action))
        add("Ctrl+3" to context.getString(R.string.writing_editor_key_character))
        add("Ctrl+4" to context.getString(R.string.writing_editor_key_parenthetical))
        add("Ctrl+5" to context.getString(R.string.writing_editor_key_dialogue))
        add("Ctrl+6" to context.getString(R.string.writing_editor_key_transition))
        add("Ctrl+S" to context.getString(R.string.writing_editor_key_save))
        add("Ctrl+N" to context.getString(R.string.writing_editor_key_new))
        add("Ctrl+O" to context.getString(R.string.writing_editor_key_documents))
        add("Ctrl+F" to context.getString(R.string.writing_editor_key_find))
        add("F3" to context.getString(R.string.writing_editor_key_find_next))
        add("Ctrl+G" to context.getString(R.string.writing_editor_key_jump))
        add("Ctrl+B" to context.getString(R.string.writing_editor_key_bookmark))
        add("F11" to context.getString(R.string.writing_editor_key_focus))
        add("Ctrl+\u2190\u2191\u2192\u2193" to context.getString(R.string.writing_editor_key_move_card))
        if (typingHelp) {
            add("Enter" to context.getString(R.string.writing_editor_key_enter)) // English on purpose: the key's name as printed on keyboards
            add("Tab" to context.getString(R.string.writing_editor_key_tab)) // English on purpose: the key's name as printed on keyboards
            add("Shift+Tab" to context.getString(R.string.writing_editor_key_shift_tab)) // English on purpose: the key's name as printed on keyboards
            add("Esc" to context.getString(R.string.writing_editor_key_escape)) // English on purpose: the key's name as printed on keyboards
        }
        if (withVideo) {
            add("Ctrl+K" to context.getString(R.string.writing_editor_key_play_pause))
            add("Ctrl+J / Ctrl+L" to context.getString(R.string.writing_editor_key_seek))
            add("Ctrl+E" to context.getString(R.string.writing_editor_key_hide))
        }
    }
    val inAccess = buildList {
        add("Ctrl+M / F10" to context.getString(R.string.writing_access_key_menus))
        if (withVideo) {
            add("Alt+K" to context.getString(R.string.writing_editor_key_play_pause))
            add("Alt+J / Alt+L" to context.getString(R.string.writing_editor_key_seek))
        }
        add("Alt+E" to context.getString(if (withVideo) R.string.writing_editor_key_hide else R.string.writing_access_key_leave))
        add("Ctrl+/" to context.getString(R.string.writing_access_key_keys))
    }
    LazyColumn(modifier) {
        item {
            Text(
                stringResource(R.string.writing_editor_help),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        items(rows) { (key, action) -> KeyLine(key, action) }
        item { Text(stringResource(R.string.writing_access_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) }
        items(inAccess) { (key, action) -> KeyLine(key, action) }
    }
}

@Composable
private fun KeyLine(key: String, action: String) = Row(Modifier.padding(vertical = 3.dp)) {
    Text(key, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(0.4f))
    Text(action, modifier = Modifier.weight(0.6f))
}

/** Colours Fountain elements and lays them out as a script page; only how it's shown, the text itself is unchanged. */
private class FountainHighlight(
    private val heading: Color,
    private val character: Color,
    private val muted: Color,
    /** Where the others writing in a shared script are. */
    private val cursors: List<Int> = emptyList(),
    private val cursorColor: Color = muted,
    /** Who wrote what ("who wrote this"), or null. */
    private val writers: dev.nitrate.core.writing.story.Attribution? = null,
    /** Misspelt words (ranges of the text with its markers), underlined. */
    private val misspelled: List<IntRange> = emptyList(),
    private val misspeltColor: Color = muted,
    /** How many characters fit across, for laying the script out as a page (core `ScriptPage`); 0 before it's measured. */
    private val columns: Int = 0,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        // Scene ids are hidden: the editor shows the script without them.
        val hidden = dev.nitrate.core.writing.story.Outline.Hidden(text.text)
        val shown = hidden.shown
        val elements = Fountain.classify(shown)
        val page = ScriptPage(shown, elements, columns)
        val styled = buildAnnotatedString {
            append(page.shown)
            fun style(s: SpanStyle, from: Int, to: Int) = addStyle(s, page.toShown(from), page.endShown(to))
            writers?.takeIf { it.length == text.text.length }?.let { w ->
                var at = 0
                for (r in w.runs()) {
                    val a = hidden.toShown(at)
                    val b = hidden.toShown(at + r.length)
                    if (a < b) style(SpanStyle(background = Color(dev.nitrate.core.writing.story.StoryColors.writer(r.userId)).copy(alpha = 0.25f)), a, b)
                    at += r.length
                }
            }
            var offset = 0
            for ((i, line) in shown.split('\n').withIndex()) {
                val style = when (elements.getOrNull(i)) {
                    Element.SCENE_HEADING -> SpanStyle(color = heading, fontWeight = FontWeight.Bold)
                    Element.CHARACTER -> SpanStyle(color = character, fontWeight = FontWeight.Bold)
                    Element.PARENTHETICAL -> SpanStyle(color = muted, fontStyle = FontStyle.Italic)
                    Element.TRANSITION -> SpanStyle(color = heading)
                    Element.NOTE, Element.BONEYARD, Element.SYNOPSIS -> SpanStyle(color = muted, fontStyle = FontStyle.Italic)
                    Element.SECTION, Element.TITLE_PAGE -> SpanStyle(color = muted, fontWeight = FontWeight.Bold)
                    else -> null
                }
                if (style != null && line.isNotEmpty()) style(style, offset, offset + line.length)
                if (elements.getOrNull(i) != Element.NOTE && elements.getOrNull(i) != Element.BONEYARD) {
                    for (e in Fountain.emphasis(line)) {
                        style(
                            SpanStyle(
                                fontWeight = if (e.bold) FontWeight.Bold else null,
                                fontStyle = if (e.italic) FontStyle.Italic else null,
                                textDecoration = if (e.underline) TextDecoration.Underline else null,
                            ),
                            offset + e.start, offset + e.end,
                        )
                    }
                }
                offset += line.length + 1
            }
            for (r in misspelled) {
                if (r.last >= text.text.length) continue
                val a = hidden.toShown(r.first)
                val b = hidden.toShown(r.last + 1)
                if (a < b) style(SpanStyle(textDecoration = TextDecoration.Underline, background = misspeltColor.copy(alpha = 0.16f)), a, b)
            }
            // Others' cursors: the character they're at is marked (the one before, at the end of a line).
            for (original in cursors) {
                val c = hidden.toShown(original)
                val at = if (c < shown.length && shown[c] != '\n') c else c - 1
                if (at in shown.indices) style(SpanStyle(background = cursorColor), at, at + 1)
            }
        }
        return TransformedText(styled, object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = page.toShown(hidden.toShown(offset))
            override fun transformedToOriginal(offset: Int) = hidden.toOriginal(page.toScript(offset))
        })
    }
}

/** Writes to Downloads/Nitrate where a file manager or USB connection can reach it. */
private fun exportToDownloads(context: android.content.Context, name: String, mime: String, bytes: ByteArray): String = runCatching {
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Nitrate")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error(context.getString(R.string.writing_editor_no_downloads))
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        context.getString(R.string.writing_editor_exported_downloads, name)
    } else {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: error(context.getString(R.string.writing_editor_no_shared_storage))
        java.io.File(dir, name).writeBytes(bytes)
        context.getString(R.string.writing_editor_exported_to, dir.absolutePath, name)
    }
}.getOrElse { context.getString(R.string.writing_editor_export_failed, it.message.toString()) }


/**
 * The script alone (focus view) on TV: centred at a comfortable width, the line being written kept
 * in the middle of the screen, today's progress towards the goal as a thin line along the bottom,
 * and Leave focus view (Back, Escape or F11 too).
 */
@Composable
private fun FocusEditorTv(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    transformation: VisualTransformation,
    textStyle: TextStyle,
    cursor: Color,
    keys: Modifier,
    progress: Float?,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    onLayout: (androidx.compose.ui.text.TextLayoutResult) -> Unit = {},
) {
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val half = maxHeight / 2
        LaunchedEffect(value.selection, value.text, layout) {
            val l = layout ?: return@LaunchedEffect
            val shown = transformation.filter(AnnotatedString(value.text)).offsetMapping.originalToTransformed(value.selection.start)
            val rect = runCatching { l.getCursorRect(shown.coerceIn(0, l.layoutInput.text.length)) }.getOrNull() ?: return@LaunchedEffect
            // The text starts half a screen down, so scrolling by the line's own place puts it in the middle.
            scroll.animateScrollTo(rect.center.y.toInt().coerceIn(0, scroll.maxValue))
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                visualTransformation = transformation,
                textStyle = textStyle,
                cursorBrush = SolidColor(cursor),
                onTextLayout = { layout = it; onLayout(it) },
                modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = half).then(keys),
            )
        }
        OutlinedButton(onClick = onLeave, modifier = Modifier.align(Alignment.TopEnd)) { Text(stringResource(R.string.writing_editor_leave_focus)) }
        if (progress != null) {
            val description = stringResource(R.string.writing_editor_focus_goal, (progress.coerceIn(0f, 1f) * 100).toInt())
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).semantics { contentDescription = description }
                    .background(Color.Transparent),
            ) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)))
            }
        }
    }
}

/** How long "Sent to Fade In" stays. */
private const val SENT_NOTE_MS = 6_000L
