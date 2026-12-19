package com.kryptos.android.screen

import android.os.SystemClock
import com.kryptos.android.core.CachePurge
import com.kryptos.android.core.ExpiringCache
import com.kryptos.android.core.LetterStego
import com.kryptos.android.core.SmartTextStego
import com.kryptos.android.core.TextStego
import com.kryptos.android.core.WireFormat
import com.kryptos.android.core.CipherKind
import com.kryptos.android.core.CipherOptions
import com.kryptos.android.core.ObfuscationFrame
import com.kryptos.android.core.SelectedCipherDecoder
import com.kryptos.android.core.sha256Hex
import com.kryptos.android.security.AppLock
import com.kryptos.android.store.CipherOptionsStore
import com.kryptos.android.store.SharedKeyStore
import com.kryptos.android.store.SecureStore
import com.kryptos.android.R
import com.kryptos.android.signal.SignalService
import com.kryptos.android.signal.SignalWire
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object ScreenDecryptor {
    private const val MAX_ENTRIES = 500
    private const val HIT_TTL_MS = 5 * 60 * 1000L
    private const val NEG_RETRY_MS = 60_000L
    private const val MAX_STEGO_CHARS = 64_000
    private const val NO_PAYLOAD = 'N'

    const val MAX_SCAN_CHARS = MAX_STEGO_CHARS

    class Result(val name: String, val text: String, val mine: Boolean, val target: String)

    private val clock: () -> Long = { SystemClock.elapsedRealtime() }
    private val cache = ExpiringCache<Result>(MAX_ENTRIES, HIT_TTL_MS, NEG_RETRY_MS, clock)
    private val keys = ExpiringCache<String>(MAX_ENTRIES, HIT_TTL_MS, HIT_TTL_MS, clock)
    private val epoch = AtomicInteger()
    private val decoder = SelectedCipherDecoder(SharedKeyStore::secret)
    private val pendingFailure = AtomicBoolean()
    private val lastFailure = AtomicLong(Long.MIN_VALUE)
    private val updates = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile var onPurge: ((full: Boolean) -> Unit)? = null
    @Volatile var onDecodeFailure: (() -> Unit)? = null

    init {
        CachePurge.register { forget(); onPurge?.invoke(true) }
        CachePurge.registerDecrypted { forget(); onPurge?.invoke(false) }
        CachePurge.registerMisses { cache.clearMisses() }
        updates.launch { CipherOptionsStore.changes.collect { selectionChanged() } }
        updates.launch { SharedKeyStore.changes.collect { selectionChanged() } }
    }

    private fun selectionChanged() {
        forget()
        onPurge?.invoke(true)
    }

    fun forget() {
        epoch.incrementAndGet()
        cache.clear()
        keys.clear()
        pendingFailure.set(false)
        lastFailure.set(Long.MIN_VALUE)
    }

    fun consumeDecodeFailure(): Boolean = pendingFailure.getAndSet(false)

    private fun reportFailure() {
        val now = clock()
        val previous = lastFailure.get()
        if (previous != Long.MIN_VALUE && now - previous < 5_000) return
        if (!lastFailure.compareAndSet(previous, now)) return
        pendingFailure.set(true)
        onDecodeFailure?.invoke()
    }

    fun quickCheck(text: String): Boolean {
        if (text.length > MAX_STEGO_CHARS) return false
        val options = try { CipherOptionsStore.get() } catch (e: Exception) { reportFailure(); return false }
        if (options.kind != CipherKind.CONTACT) {
            return options.overlayEnabled && (ObfuscationFrame.containsMarker(text) || WireFormat.extractToken(text) != null)
        }
        if (ObfuscationFrame.containsMarker(text)) return false
        if (WireFormat.extractToken(text) != null) return true
        return text.length >= 40 &&
            (TextStego.mightBeStego(text) || SmartTextStego.mightBeStego(text) || LetterStego.mightBeStego(text))
    }

    fun decryptIfPresent(text: String): Result? {
        if (text.length > MAX_SCAN_CHARS) return null
        if (AppLock.isCryptoSessionLocked(SecureStore.appContext())) return null
        val start = epoch.get()
        val optionRevision = CipherOptionsStore.changes.value
        val options = try {
            CipherOptionsStore.get()
        } catch (e: Exception) {
            reportFailure()
            return null
        }
        if (options.kind != CipherKind.CONTACT && !options.overlayEnabled) return null
        val marked = ObfuscationFrame.containsMarker(text)
        if (options.kind == CipherKind.CONTACT && marked) return null
        if (options.kind != CipherKind.CONTACT && !marked && WireFormat.extractToken(text) == null) return null
        if (CipherOptionsStore.changes.value != optionRevision) return null
        val keyRevision = SharedKeyStore.changes.value
        fun unchanged(): Boolean = epoch.get() == start && CipherOptionsStore.changes.value == optionRevision &&
            SharedKeyStore.changes.value == keyRevision && !AppLock.isCryptoSessionLocked(SecureStore.appContext())
        val textKey = sha256Hex(text.toByteArray(Charsets.UTF_8))
        val key = keys.lookup(textKey)?.value ?: dedupKey(text).also { keys.remember(textKey, it) }
        val cacheKey = "$options:$optionRevision:$keyRevision:$key"
        cache.lookup(cacheKey)?.let { return if (unchanged()) it.value else null }
        val result = if (key[0] == NO_PAYLOAD) null else attempt(text, options)
        if (!unchanged()) return null
        cache.remember(cacheKey, result)
        return result
    }

    private fun attempt(text: String, options: CipherOptions): Result? {
        if (options.kind != CipherKind.CONTACT) {
            val outcome = try {
                decoder.decode(text, options)
            } catch (e: OutOfMemoryError) {
                SelectedCipherDecoder.Outcome.Failed(e)
            }
            return when (outcome) {
                is SelectedCipherDecoder.Outcome.Decoded -> {
                    pendingFailure.set(false)
                    val context = SecureStore.appContext()
                    val title = if (options.kind == CipherKind.SHARED_KEY) context.getString(R.string.kb_shared_key_mode)
                        else context.getString(CipherOptionsStore.modeLabelRes(options.mode))
                    Result(title, outcome.text, false,
                        if (options.kind == CipherKind.SHARED_KEY) "cipher:${options.sharedKeyId}" else "obfuscator:${options.mode.id}")
                }
                is SelectedCipherDecoder.Outcome.Failed -> { reportFailure(); null }
                SelectedCipherDecoder.Outcome.NotApplicable -> null
            }
        }
        val opened = runCatching { SignalService.open(text) }.getOrNull() as? SignalService.Opened.Text ?: return null
        return Result(opened.title, opened.text, opened.mine, opened.chat)
    }

    private fun dedupKey(text: String): String {
        if (ObfuscationFrame.containsMarker(text)) return "O" + sha256Hex(text.toByteArray(Charsets.UTF_8))
        WireFormat.extractToken(text)?.let { run ->
            WireFormat.tokenBytes(run)?.let { return "W" + sha256Hex(it) }
        }
        if (text.length in 40..MAX_STEGO_CHARS) {
            SignalWire.stegoFrame(text)?.let { return "S" + sha256Hex(it) }
        }
        return NO_PAYLOAD + sha256Hex(text.trim().toByteArray(Charsets.UTF_8))
    }
}
