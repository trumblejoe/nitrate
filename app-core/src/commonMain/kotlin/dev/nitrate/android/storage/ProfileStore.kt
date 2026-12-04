package dev.nitrate.android.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.nitrate.android.nowMs
import dev.nitrate.core.family.PinTries
import dev.nitrate.core.family.TitleLockSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import kotlin.random.Random

/**
 * How accounts are picked on this device and what guards it: PINs that lock a profile, whether to
 * ask who's watching when the app opens, the parent PIN and the lock on grown-up titles
 * ([TitleLockSettings]). Device-only (a PIN guards this device, not the account): never synced,
 * backed up or sent anywhere. PINs are kept only as a salted, slow hash, and wrong tries make the
 * pad wait ([PinTries]).
 */
class ProfileStore(private val store: DataStore<Preferences>) {
    private fun pinKey(account: String) = stringPreferencesKey("pin:$account")
    private val askKey = booleanPreferencesKey("ask_at_start")
    private val parentKey = stringPreferencesKey("parent_pin")
    private val failsKey = intPreferencesKey("pin_fails")
    private val waitKey = longPreferencesKey("pin_wait_until")
    private val lockKey = stringPreferencesKey("title_lock")

    /** Accounts (by key) that need a PIN. */
    val locked: Flow<Set<String>> = store.data.map { prefs ->
        prefs.asMap().filter { (k, v) -> k.name.startsWith("pin:") && (v as? String)?.startsWith(V2) == true }.keys.map { it.name.removePrefix("pin:") }.toSet()
    }

    val askAtStart: Flow<Boolean> = store.data.map { it[askKey] ?: false }

    suspend fun setAskAtStart(ask: Boolean) {
        store.edit { it[askKey] = ask }
    }

    /** A PIN saved by an earlier version (before salted hashes) counts as none: set it again. */
    suspend fun hasPin(account: String): Boolean = store.data.first()[pinKey(account)]?.startsWith(V2) == true

    /** True when [pin] is [account]'s PIN, or the account has none. False while the pad must wait. */
    suspend fun check(account: String, pin: String): Boolean {
        val stored = store.data.first()[pinKey(account)]?.takeIf { it.startsWith(V2) } ?: return true
        return verify(stored, pin)
    }

    /** Sets, changes or (with null) removes [account]'s PIN. */
    suspend fun setPin(account: String, pin: String?) {
        val hashed = pin?.let { hash(it) }
        store.edit { prefs ->
            if (hashed == null) prefs.remove(pinKey(account)) else prefs[pinKey(account)] = hashed
        }
    }

    suspend fun forget(account: String) = setPin(account, null)

    // The parent PIN: unlocks grown-up titles and a child's limits on this device.

    val hasParentPin: Flow<Boolean> = store.data.map { it[parentKey] != null }

    /** True when [pin] is the parent PIN. False without one, or while the pad must wait. */
    suspend fun checkParent(pin: String): Boolean {
        val stored = store.data.first()[parentKey] ?: return false
        return verify(stored, pin)
    }

    /** Sets, changes or (with null) removes the parent PIN. Removing it turns the title lock off too. */
    suspend fun setParentPin(pin: String?) {
        val hashed = pin?.let { hash(it) }
        store.edit { prefs ->
            if (hashed == null) { prefs.remove(parentKey); prefs.remove(lockKey) } else prefs[parentKey] = hashed
        }
    }

    // The lock on grown-up titles.

    val titleLock: Flow<TitleLockSettings> = store.data.map { prefs ->
        prefs[lockKey]?.let { runCatching { json.decodeFromString<TitleLockSettings>(it) }.getOrNull() } ?: TitleLockSettings()
    }

    suspend fun setTitleLock(settings: TitleLockSettings) {
        store.edit { it[lockKey] = json.encodeToString(TitleLockSettings.serializer(), settings) }
    }

    // Children's profiles ("<userId>:<display profile id>"): their limits and each one's day so far.

    private val childKey = stringPreferencesKey("child_limits")
    private val dayKey = stringPreferencesKey("child_days")

    val childLimits: Flow<Map<String, dev.nitrate.core.family.ChildLimits>> = store.data.map { prefs ->
        prefs[childKey]?.let { runCatching { json.decodeFromString<Map<String, dev.nitrate.core.family.ChildLimits>>(it) }.getOrNull() } ?: emptyMap()
    }

    /** Marks [key] a child's profile with [limits], or (null) not a child's any more. */
    suspend fun setChildLimits(key: String, limits: dev.nitrate.core.family.ChildLimits?) {
        store.edit { prefs ->
            val now = prefs[childKey]?.let { runCatching { json.decodeFromString<Map<String, dev.nitrate.core.family.ChildLimits>>(it) }.getOrNull() } ?: emptyMap()
            prefs[childKey] = json.encodeToString(if (limits == null) now - key else now + (key to limits))
        }
    }

    /** The Companion's word on one account's children ([prefix] "<userId>:"): those entries replaced by [kept]. */
    suspend fun replaceChildLimits(prefix: String, kept: Map<String, dev.nitrate.core.family.ChildLimits>) {
        store.edit { prefs ->
            val now = prefs[childKey]?.let { runCatching { json.decodeFromString<Map<String, dev.nitrate.core.family.ChildLimits>>(it) }.getOrNull() } ?: emptyMap()
            prefs[childKey] = json.encodeToString(now.filterKeys { !it.startsWith(prefix) } + kept)
        }
    }

    val childDays: Flow<Map<String, dev.nitrate.core.family.ChildDay>> = store.data.map { prefs ->
        prefs[dayKey]?.let { runCatching { json.decodeFromString<Map<String, dev.nitrate.core.family.ChildDay>>(it) }.getOrNull() } ?: emptyMap()
    }

    /** Changes [key]'s day as of [today] (a new day starts fresh). */
    suspend fun updateChildDay(key: String, today: String, change: (dev.nitrate.core.family.ChildDay) -> dev.nitrate.core.family.ChildDay) {
        store.edit { prefs ->
            val now = prefs[dayKey]?.let { runCatching { json.decodeFromString<Map<String, dev.nitrate.core.family.ChildDay>>(it) }.getOrNull() } ?: emptyMap()
            prefs[dayKey] = json.encodeToString(now + (key to change((now[key] ?: dev.nitrate.core.family.ChildDay()).on(today))))
        }
    }

    // Wrong tries, shared by every PIN on this device.

    /** When the pad may be tried again (ms), or 0. */
    val tryAgainAt: Flow<Long> = store.data.map { it[waitKey] ?: 0L }

    private suspend fun verify(stored: String, pin: String): Boolean {
        val prefs = store.data.first()
        if (nowMs() < (prefs[waitKey] ?: 0L)) return false
        val right = matches(stored, pin)
        store.edit { p ->
            if (right) { p.remove(failsKey); p.remove(waitKey) }
            else {
                val fails = (p[failsKey] ?: 0) + 1
                p[failsKey] = fails
                PinTries.waitAfter(fails).takeIf { it > 0 }?.let { p[waitKey] = nowMs() + it }
            }
        }
        return right
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val V2 = "v2:"
        private const val ROUNDS = 20_000

        /** 4 to 8 digits. */
        fun isValid(pin: String) = pin.length in 4..8 && pin.all(Char::isDigit)

        /** "v2:<salt>:<rounds>:<key>": PBKDF2 with HMAC-SHA256 and a random salt. */
        internal suspend fun hash(pin: String, salt: ByteString = Random.nextBytes(16).toByteString(), rounds: Int = ROUNDS): String =
            "$V2${salt.hex()}:$rounds:${pbkdf2(pin, salt, rounds).hex()}"

        internal suspend fun matches(stored: String, pin: String): Boolean {
            val parts = stored.removePrefix(V2).split(':')
            if (parts.size != 3) return false
            val salt = runCatching { parts[0].decodeHex() }.getOrNull() ?: return false
            val rounds = parts[1].toIntOrNull()?.takeIf { it in 1..1_000_000 } ?: return false
            return pbkdf2(pin, salt, rounds).hex() == parts[2]
        }

        /** PBKDF2-HMAC-SHA256, one 32-byte block, off the main thread (it's meant to be slow). */
        private suspend fun pbkdf2(pin: String, salt: ByteString, rounds: Int): ByteString = withContext(Dispatchers.Default) {
            val key = pin.encodeUtf8()
            var u = Buffer().write(salt).writeInt(1).readByteString().hmacSha256(key)
            val out = u.toByteArray()
            repeat(rounds - 1) {
                u = u.hmacSha256(key)
                val b = u.toByteArray()
                for (i in out.indices) out[i] = (out[i].toInt() xor b[i].toInt()).toByte()
            }
            out.toByteString()
        }
    }
}
