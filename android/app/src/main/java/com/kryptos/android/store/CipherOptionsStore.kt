package com.kryptos.android.store

import android.content.Context
import com.kryptos.android.R
import com.kryptos.android.core.CachePurge
import com.kryptos.android.core.CipherOptions
import com.kryptos.android.core.TextObfuscation
import com.kryptos.android.security.AppLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

object CipherOptionsStore {
    private const val STORAGE_KEY = "cipher.options"
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()
    private var cached: CipherOptions? = null
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    init {
        CachePurge.register {
            synchronized(this) { cached = null }
            revision.update { it + 1 }
        }
    }

    private fun requireUnlocked() {
        if (AppLock.isCryptoSessionLocked(SecureStore.appContext()) || SecureStore.keysLocked()) {
            throw SharedKeyException(SharedKeyException.Reason.LOCKED)
        }
    }

    @Synchronized
    fun get(): CipherOptions {
        requireUnlocked()
        cached?.let { return it }
        val bytes = SecureStore.readStrict(STORAGE_KEY)
        val options = if (bytes == null) CipherOptions() else try {
            require(bytes.size <= 4096) { "Cipher options are too large" }
            val document = json.parseToJsonElement(bytes.decodeToString())
            require(document.jsonObject.keys.containsAll(
                setOf("kind", "mode", "caesarShift", "sharedKeyId", "overlayEnabled"),
            )) { "Incomplete cipher options" }
            json.decodeFromJsonElement<CipherOptions>(document)
        } finally {
            bytes.fill(0)
        }
        validate(options)
        requireUnlocked()
        cached = options
        return options
    }

    @Synchronized
    fun save(options: CipherOptions) {
        validate(options)
        requireUnlocked()
        val bytes = json.encodeToString(options).encodeToByteArray()
        try {
            SecureStore.write(STORAGE_KEY, bytes)
        } finally {
            bytes.fill(0)
        }
        cached = options
        revision.update { it + 1 }
    }

    private fun validate(options: CipherOptions) {
        require(options.caesarShift in 1..25) { "Invalid Caesar shift" }
        require(options.sharedKeyId == null || options.sharedKeyId.length in 1..80) { "Invalid shared key ID" }
    }

    fun errorMessage(context: Context, error: Throwable): String =
        if (error is SharedKeyException) SharedKeyStore.errorMessage(context, error)
        else context.getString(R.string.cipher_options_failed)

    fun modeLabelRes(mode: TextObfuscation.Mode): Int = when (mode) {
        TextObfuscation.Mode.CAESAR -> R.string.kb_caesar
        TextObfuscation.Mode.PIGPEN -> R.string.kb_pigpen
        TextObfuscation.Mode.REVERSE_TEXT -> R.string.kb_reverse_text
        TextObfuscation.Mode.REVERSE_WORDS -> R.string.kb_reverse_words
        TextObfuscation.Mode.ROT13 -> R.string.cipher_rot13
        TextObfuscation.Mode.ATBASH -> R.string.cipher_atbash
        TextObfuscation.Mode.BASE64 -> R.string.cipher_base64
        TextObfuscation.Mode.HEX -> R.string.cipher_hex
        TextObfuscation.Mode.PIG_LATIN -> R.string.cipher_pig_latin
        TextObfuscation.Mode.LEET -> R.string.cipher_leet
    }
}
