package com.kryptos.android.store

import android.content.Context
import com.kryptos.android.R
import com.kryptos.android.core.CachePurge
import com.kryptos.android.security.AppLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object SharedKeyStore {
    private const val STORAGE_KEY = "shared.keys"
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()

    private val repository = SharedKeyRepository(
        object : SharedKeyRepository.Backend {
            override fun read() = SecureStore.readStrict(STORAGE_KEY)
            override fun write(bytes: ByteArray) = SecureStore.write(STORAGE_KEY, bytes)
        },
        unlocked = {
            !AppLock.isCryptoSessionLocked(SecureStore.appContext()) && !SecureStore.keysLocked()
        },
    )

    init {
        CachePurge.register { revision.update { it + 1 } }
    }

    fun list(): List<SharedKeyInfo> = repository.list()
    fun secret(id: String): String = repository.secret(id)

    fun save(id: String?, name: String, secret: String?): SharedKeyInfo =
        repository.save(id, name, secret).also { revision.update { it + 1 } }

    fun delete(id: String) {
        repository.delete(id)
        revision.update { it + 1 }
    }

    fun errorMessage(context: Context, error: Throwable): String = context.getString(
        when ((error as? SharedKeyException)?.reason) {
            SharedKeyException.Reason.LOCKED -> R.string.kb_locked
            SharedKeyException.Reason.INVALID_NAME -> R.string.shared_key_invalid_name
            SharedKeyException.Reason.INVALID_SECRET -> R.string.shared_key_invalid_secret
            SharedKeyException.Reason.DUPLICATE_NAME -> R.string.shared_key_duplicate_name
            SharedKeyException.Reason.LIMIT -> R.string.shared_key_limit
            SharedKeyException.Reason.NOT_FOUND -> R.string.shared_key_not_found
            SharedKeyException.Reason.CORRUPT -> R.string.shared_key_corrupt
            null -> R.string.storage_unavailable
        },
    )
}
