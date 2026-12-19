package com.kryptos.android.store

import com.kryptos.android.core.KryptosCore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

data class SharedKeyInfo(val id: String, val name: String, val createdAt: Long, val rotatedAt: Long)

class SharedKeyException(val reason: Reason) : IllegalStateException(reason.name) {
    enum class Reason { LOCKED, INVALID_NAME, INVALID_SECRET, DUPLICATE_NAME, LIMIT, NOT_FOUND, CORRUPT }
}

internal class SharedKeyRepository(
    private val backend: Backend,
    private val unlocked: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    interface Backend {
        fun read(): ByteArray?
        fun write(bytes: ByteArray)
    }

    @Serializable
    private data class Entry(
        val id: String,
        val name: String,
        val secret: String,
        val createdAt: Long,
        val rotatedAt: Long,
    ) {
        fun info() = SharedKeyInfo(id, name, createdAt, rotatedAt)
    }

    @Serializable
    private data class Document(val version: Int, val entries: List<Entry>)

    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    fun list(): List<SharedKeyInfo> =
        load().map { it.info() }.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }

    @Synchronized
    fun secret(id: String): String =
        load().firstOrNull { it.id == id }?.secret ?: fail(SharedKeyException.Reason.NOT_FOUND)

    @Synchronized
    fun save(id: String?, name: String, secret: String?): SharedKeyInfo {
        val entries = load().toMutableList()
        val label = name.trim()
        if (label.isEmpty() || label.length > MAX_NAME || label.any { it.isISOControl() }) {
            fail(SharedKeyException.Reason.INVALID_NAME)
        }
        val index = if (id == null) -1 else entries.indexOfFirst { it.id == id }
        if (id != null && index < 0) fail(SharedKeyException.Reason.NOT_FOUND)
        if (entries.any { it.id != id && it.name.equals(label, ignoreCase = true) }) {
            fail(SharedKeyException.Reason.DUPLICATE_NAME)
        }
        if (id == null && entries.size >= MAX_KEYS) fail(SharedKeyException.Reason.LIMIT)
        val old = entries.getOrNull(index)
        val password = secret ?: old?.secret ?: fail(SharedKeyException.Reason.INVALID_SECRET)
        if (!validSecret(password)) fail(SharedKeyException.Reason.INVALID_SECRET)
        val now = clock()
        val entry = Entry(
            old?.id ?: newId(), label, password, old?.createdAt ?: now,
            if (old != null && old.secret == password) old.rotatedAt else now,
        )
        if (index < 0) entries.add(entry) else entries[index] = entry
        persist(entries)
        return entry.info()
    }

    @Synchronized
    fun delete(id: String) {
        val entries = load()
        if (entries.none { it.id == id }) fail(SharedKeyException.Reason.NOT_FOUND)
        persist(entries.filterNot { it.id == id })
    }

    private fun requireUnlocked() {
        if (!unlocked()) fail(SharedKeyException.Reason.LOCKED)
    }

    private fun load(): List<Entry> {
        requireUnlocked()
        val bytes = backend.read() ?: return emptyList<Entry>().also { requireUnlocked() }
        try {
            if (bytes.size > MAX_BYTES) fail(SharedKeyException.Reason.CORRUPT)
            val doc = try {
                json.decodeFromString<Document>(bytes.decodeToString())
            } catch (e: kotlinx.serialization.SerializationException) {
                throw SharedKeyException(SharedKeyException.Reason.CORRUPT).also { it.initCause(e) }
            }
            if (doc.version != 1 || doc.entries.size > MAX_KEYS ||
                doc.entries.map { it.id }.distinct().size != doc.entries.size ||
                doc.entries.map { it.name.lowercase(java.util.Locale.ROOT) }.distinct().size != doc.entries.size ||
                doc.entries.any { it.id.isBlank() || it.name.isBlank() || it.name.length > MAX_NAME ||
                    it.name.any(Char::isISOControl) || !validSecret(it.secret) }
            ) fail(SharedKeyException.Reason.CORRUPT)
            requireUnlocked()
            return doc.entries
        } finally {
            bytes.fill(0)
        }
    }

    private fun persist(entries: List<Entry>) {
        val bytes = json.encodeToString(Document(1, entries)).encodeToByteArray()
        try {
            requireUnlocked()
            backend.write(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    private fun validSecret(secret: String): Boolean =
        !secret.isBlank() && secret.length in KryptosCore.MIN_PASSWORD_LENGTH..MAX_SECRET

    private fun fail(reason: SharedKeyException.Reason): Nothing = throw SharedKeyException(reason)

    companion object {
        const val MAX_KEYS = 100
        const val MAX_NAME = 80
        const val MAX_SECRET = 4096
        private const val MAX_BYTES = 4 * 1024 * 1024
    }
}
