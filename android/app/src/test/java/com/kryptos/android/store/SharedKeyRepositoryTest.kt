package com.kryptos.android.store

import org.junit.Assert.*
import org.junit.Test

class SharedKeyRepositoryTest {
    private class Backend : SharedKeyRepository.Backend {
        var bytes: ByteArray? = null
        var failWrite = false
        var afterRead: () -> Unit = {}
        override fun read() = bytes?.copyOf().also { afterRead() }
        override fun write(bytes: ByteArray) {
            if (failWrite) throw java.io.IOException("write failed")
            this.bytes = bytes.copyOf()
        }
    }

    @Test fun persistsKeysAndTracksCreationAndRotationSeparately() {
        val backend = Backend()
        var now = 1000L
        val repo = SharedKeyRepository(backend, { true }, { now }, { "id" })
        val first = repo.save(null, " Family ", " initial shared secret ")
        assertEquals("Family", first.name)
        assertEquals(1000L, first.createdAt)
        assertEquals(1000L, first.rotatedAt)
        now = 2000
        val renamed = repo.save(first.id, "Friends", null)
        assertEquals(first.createdAt, renamed.createdAt)
        assertEquals(first.rotatedAt, renamed.rotatedAt)
        now = 3000
        val rotated = repo.save(first.id, "Friends", "replacement shared secret")
        assertEquals(first.createdAt, rotated.createdAt)
        assertEquals(3000L, rotated.rotatedAt)
        val reopened = SharedKeyRepository(backend, { true })
        assertEquals("replacement shared secret", reopened.secret(first.id))
        assertEquals(listOf(rotated), reopened.list())
        reopened.delete(first.id)
        assertTrue(repo.list().isEmpty())
        assertReason(SharedKeyException.Reason.NOT_FOUND) { repo.secret(first.id) }
    }

    @Test fun lockedStoreCannotReadWriteOrDeleteAndRechecksAfterRead() {
        val backend = Backend()
        var unlocked = true
        val repo = SharedKeyRepository(backend, { unlocked }, newId = { "id" })
        repo.save(null, "Key", "shared secret")
        val previous = backend.bytes!!.copyOf()
        unlocked = false
        assertReason(SharedKeyException.Reason.LOCKED) { repo.list() }
        assertReason(SharedKeyException.Reason.LOCKED) { repo.secret("id") }
        assertReason(SharedKeyException.Reason.LOCKED) { repo.save(null, "Other", "shared secret") }
        assertReason(SharedKeyException.Reason.LOCKED) { repo.delete("id") }
        unlocked = true
        backend.afterRead = { unlocked = false }
        assertReason(SharedKeyException.Reason.LOCKED) { repo.secret("id") }
        assertArrayEquals(previous, backend.bytes)
    }

    @Test fun rejectsDuplicateNamesBadSecretsAndMissingUpdates() {
        val repo = SharedKeyRepository(Backend(), { true }, newId = { "id" })
        repo.save(null, "Family", "shared secret")
        assertReason(SharedKeyException.Reason.DUPLICATE_NAME) { repo.save(null, "family", "shared secret") }
        assertReason(SharedKeyException.Reason.INVALID_NAME) { repo.save("id", "  ", null) }
        assertReason(SharedKeyException.Reason.INVALID_SECRET) { repo.save("id", "Family", "short") }
        assertReason(SharedKeyException.Reason.NOT_FOUND) { repo.save("deleted", "Family", null) }
        assertEquals("shared secret", repo.secret("id"))
    }

    @Test fun corruptOrUnavailableStorageNeverBecomesAnEmptySuccess() {
        val backend = Backend()
        val repo = SharedKeyRepository(backend, { true })
        backend.bytes = "not json".encodeToByteArray()
        assertReason(SharedKeyException.Reason.CORRUPT) { repo.list() }
        assertReason(SharedKeyException.Reason.CORRUPT) { repo.save(null, "Key", "shared secret") }
        backend.bytes = "{}".encodeToByteArray()
        assertReason(SharedKeyException.Reason.CORRUPT) { repo.list() }
        backend.bytes = """{"version":2,"entries":[]}""".encodeToByteArray()
        assertReason(SharedKeyException.Reason.CORRUPT) { repo.list() }
        backend.bytes = null
        backend.failWrite = true
        assertThrows(java.io.IOException::class.java) { repo.save(null, "Key", "shared secret") }
        assertNull(backend.bytes)
    }

    @Test fun concurrentClientsCannotOverwriteEachOthersKeys() {
        val ids = java.util.concurrent.atomic.AtomicInteger()
        val repo = SharedKeyRepository(Backend(), { true }, newId = { ids.incrementAndGet().toString() })
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val results = pool.invokeAll((1..2).map { index ->
                java.util.concurrent.Callable { repo.save(null, "Key $index", "shared secret $index") }
            }).map { it.get() }
            assertEquals(results.toSet(), repo.list().toSet())
        } finally {
            pool.shutdownNow()
        }
    }

    private fun assertReason(reason: SharedKeyException.Reason, action: () -> Unit) {
        assertEquals(reason, assertThrows(SharedKeyException::class.java, action).reason)
    }
}
