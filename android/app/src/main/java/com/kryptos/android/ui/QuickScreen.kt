package com.kryptos.android.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kryptos.android.R
import com.kryptos.android.core.KryptosCore
import com.kryptos.android.security.AppLock
import com.kryptos.android.signal.AppSettingsStore
import com.kryptos.android.store.SharedKeyInfo
import com.kryptos.android.store.SharedKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun QuickScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lowMemoryMessage = stringResource(R.string.low_memory)
    val encryptFailedMessage = stringResource(R.string.encrypt_failed)
    val wrongPasswordMessage = stringResource(R.string.wrong_password)
    var encrypting by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var resultStoreVersion by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var autoCopied by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var selectedKeyId by rememberSaveable { mutableStateOf<String?>(null) }
    var sharedKeys by remember { mutableStateOf(emptyList<SharedKeyInfo>()) }
    var keysAvailable by remember { mutableStateOf(false) }
    var inputVersion by remember { mutableLongStateOf(0L) }
    val keyChanges by SharedKeyStore.changes.collectAsState()
    val locked by AppLock.locked.collectAsState()
    val shielded by AppLock.shielded.collectAsState()

    fun reset() {
        inputVersion++
        result = ""; error = null; autoCopied = false
    }

    LaunchedEffect(keyChanges, locked, shielded) {
        reset()
        keysAvailable = false
        sharedKeys = emptyList()
        if (AppLock.isCryptoSessionLocked(context)) {
            password = ""
            return@LaunchedEffect
        }
        val outcome = withContext(Dispatchers.IO) { runCatching { SharedKeyStore.list() } }
        if (AppLock.isCryptoSessionLocked(context) || keyChanges != SharedKeyStore.changes.value) {
            return@LaunchedEffect
        }
        outcome.onSuccess { keys ->
            sharedKeys = keys
            keysAvailable = true
            if (selectedKeyId != null && keys.none { it.id == selectedKeyId }) selectedKeyId = null
        }.onFailure { error = SharedKeyStore.errorMessage(context, it) }
    }

    KScreen(
        stringResource(R.string.tab_quick),
        modifier,
        subtitle = stringResource(R.string.quick_subtitle),
    ) {
        KSegmented(
            listOf(stringResource(R.string.encrypt), stringResource(R.string.decrypt)),
            selected = if (encrypting) 0 else 1,
            onSelect = { encrypting = it == 0; reset() },
        )

        SharedKeysCard(sharedKeys, selectedKeyId, keysAvailable) { id ->
            selectedKeyId = id
            password = ""
            reset()
        }

        GlassCard {
            FieldLabel(stringResource(R.string.password))
            if (selectedKeyId == null) {
                KTextField(
                    password, { password = it; reset() },
                    placeholder = stringResource(R.string.shared_secret),
                    password = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    error = if (encrypting && password.isNotEmpty() && password.length < KryptosCore.MIN_PASSWORD_LENGTH) {
                        stringResource(R.string.password_min_length)
                    } else {
                        null
                    },
                )
            } else {
                sharedKeys.firstOrNull { it.id == selectedKeyId }?.let {
                    Text(stringResource(R.string.shared_key_selected, it.name), color = K.textPrimary)
                }
            }
            FieldLabel(stringResource(if (encrypting) R.string.label_message_text else R.string.label_encrypted_block))
            KTextField(
                text,
                {
                    text = it
                    reset()
                    if (encrypting && KryptosCore.containsMessage(it)) encrypting = false
                },
                mono = !encrypting,
                minLines = 5,
                maxLines = 9,
            )
            Row {
                SecondaryButton(
                    stringResource(R.string.paste),
                    Modifier.weight(1f),
                    icon = Icons.Default.ContentPaste,
                    accent = true,
                ) {
                    text = clipboardText(context)
                    reset()
                    if (encrypting && KryptosCore.containsMessage(text)) encrypting = false
                }
                Spacer(Modifier.width(12.dp))
                PrimaryButton(
                    stringResource(if (encrypting) R.string.encrypt else R.string.decrypt),
                    Modifier.weight(1f),
                    icon = if (encrypting) Icons.Default.Lock else Icons.Default.LockOpen,
                    enabled = text.isNotBlank() &&
                        (if (selectedKeyId != null) keysAvailable
                        else if (encrypting) password.length >= KryptosCore.MIN_PASSWORD_LENGTH
                        else password.isNotEmpty()) && !AppLock.isCryptoSessionLocked(context),
                    busy = busy,
                ) {
                    reset()
                    busy = true
                    val enc = encrypting
                    val body = text
                    val manualSecret = password
                    val keyId = selectedKeyId
                    val version = inputVersion
                    val storeVersion = SharedKeyStore.changes.value
                    scope.launch {
                        var keyFailure = false
                        try {
                            val outcome = runCatching {
                                val secret = if (keyId == null) manualSecret else {
                                    try {
                                        withContext(Dispatchers.IO) { SharedKeyStore.secret(keyId) }
                                    } catch (e: Exception) {
                                        keyFailure = true
                                        throw e
                                    }
                                }
                                currentCoroutineContext().ensureActive()
                                withContext(Dispatchers.Default) {
                                    if (enc) KryptosCore.encrypt(body, secret, AppSettingsStore.lengthPadding)
                                    else KryptosCore.decrypt(body, secret)
                                }
                            }
                            currentCoroutineContext().ensureActive()
                            if (AppLock.isCryptoSessionLocked(context) || version != inputVersion ||
                                storeVersion != SharedKeyStore.changes.value
                            ) return@launch
                            outcome.onSuccess {
                                resultStoreVersion = storeVersion
                                result = it
                                if (enc && !AppLock.isCryptoSessionLocked(context)) {
                                    copyCipher(context, it, null)
                                    autoCopied = true
                                }
                            }.onFailure { e ->
                                error = if (keyFailure) SharedKeyStore.errorMessage(context, e)
                                else when {
                                    e is OutOfMemoryError -> lowMemoryMessage
                                    enc -> encryptFailedMessage
                                    else -> wrongPasswordMessage
                                }
                            }
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        }

        error?.let { Banner(it, BannerKind.Error) }
        if (autoCopied && resultStoreVersion == keyChanges && !AppLock.isCryptoSessionLocked(context)) {
            Banner(stringResource(R.string.copied_banner), BannerKind.Success)
        }

        if (result.isNotEmpty() && resultStoreVersion == keyChanges &&
            !AppLock.isCryptoSessionLocked(context)
        ) {
            ResultCard(result, encrypting, resultStoreVersion)
        }
    }
}

@Composable
private fun ResultCard(result: String, encrypting: Boolean, storeVersion: Long) {
    val context = LocalContext.current
    val copiedMessage = stringResource(R.string.copied)
    GlassCard {
        FieldLabel(stringResource(if (encrypting) R.string.label_ready else R.string.label_decrypted))
        Text(
            if (encrypting) AnnotatedString(result) else linkedText(result, K.link),
            fontSize = if (encrypting) 13.sp else 16.sp,
            fontFamily = if (encrypting) FontFamily.Monospace else null,
            color = K.textPrimary,
            style = LocalTextStyle.current.copy(textDirection = TextDirection.ContentOrLtr),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState()),
        )
        Row {
            SecondaryButton(
                stringResource(R.string.copy),
                Modifier.weight(1f),
                icon = Icons.Outlined.FileCopy,
                accent = true,
            ) {
                if (!AppLock.isCryptoSessionLocked(context) && storeVersion == SharedKeyStore.changes.value) {
                    copySensitive(context, result, copiedMessage)
                }
            }
            Spacer(Modifier.width(12.dp))
            ShareButton(result, plaintext = !encrypting, modifier = Modifier.weight(1f))
        }
    }
}
