package com.kryptos.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.kryptos.android.R
import com.kryptos.android.core.CipherKind
import com.kryptos.android.core.CipherOptions
import com.kryptos.android.core.TextObfuscation
import com.kryptos.android.security.AppLock
import com.kryptos.android.store.CipherOptionsStore
import com.kryptos.android.store.SharedKeyInfo
import com.kryptos.android.store.SharedKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun CipherOptionsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf<CipherOptions?>(null) }
    var keys by remember { mutableStateOf(emptyList<SharedKeyInfo>()) }
    var keysAvailable by remember { mutableStateOf(false) }
    var optionsError by remember { mutableStateOf<String?>(null) }
    var keysError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var pickingMode by remember { mutableStateOf(false) }
    val optionChanges by CipherOptionsStore.changes.collectAsState()
    val keyChanges by SharedKeyStore.changes.collectAsState()
    val locked by AppLock.locked.collectAsState()
    val shielded by AppLock.shielded.collectAsState()

    LaunchedEffect(optionChanges, locked, shielded) {
        options = null
        optionsError = null
        pickingMode = false
        if (AppLock.isCryptoSessionLocked(context)) {
            saved = false
            return@LaunchedEffect
        }
        val outcome = withContext(Dispatchers.IO) { runCatching { CipherOptionsStore.get() } }
        currentCoroutineContext().ensureActive()
        if (AppLock.isCryptoSessionLocked(context) || optionChanges != CipherOptionsStore.changes.value) {
            return@LaunchedEffect
        }
        outcome.onSuccess { options = it }
            .onFailure { optionsError = CipherOptionsStore.errorMessage(context, it) }
    }

    LaunchedEffect(keyChanges, locked, shielded) {
        keys = emptyList()
        keysAvailable = false
        keysError = null
        if (AppLock.isCryptoSessionLocked(context)) return@LaunchedEffect
        val outcome = withContext(Dispatchers.IO) { runCatching { SharedKeyStore.list() } }
        currentCoroutineContext().ensureActive()
        if (AppLock.isCryptoSessionLocked(context) || keyChanges != SharedKeyStore.changes.value) {
            return@LaunchedEffect
        }
        outcome.onSuccess {
            keys = it
            keysAvailable = true
        }.onFailure { keysError = SharedKeyStore.errorMessage(context, it) }
    }

    LaunchedEffect(keysAvailable, keys, options?.sharedKeyId) {
        val current = options ?: return@LaunchedEffect
        if (keysAvailable && current.sharedKeyId != null && keys.none { it.id == current.sharedKeyId }) {
            options = current.copy(sharedKeyId = null)
            saved = false
        }
    }

    fun edit(next: CipherOptions) {
        if (busy || AppLock.isCryptoSessionLocked(context)) return
        options = next
        optionsError = null
        saved = false
    }

    KScreen(
        stringResource(R.string.cipher_options_title),
        modifier,
        subtitle = stringResource(R.string.cipher_options_description),
    ) {
        if (!AppLock.isCryptoSessionLocked(context)) {
            val current = options
            if (current == null && optionsError == null) CircularProgressIndicator(color = K.accent)
            if (current != null) {
                GlassCard {
                    val kinds = listOf(
                        CipherKind.CONTACT to R.string.cipher_kind_contact,
                        CipherKind.SHARED_KEY to R.string.cipher_kind_shared,
                        CipherKind.OBFUSCATION to R.string.cipher_kind_obfuscation,
                    )
                    kinds.forEach { (kind, label) ->
                        SecondaryButton(
                            stringResource(label),
                            Modifier.fillMaxWidth(),
                            enabled = !busy,
                            accent = current.kind == kind,
                        ) { edit(current.copy(kind = kind)) }
                    }
                    if (current.kind == CipherKind.SHARED_KEY) {
                        FieldLabel(stringResource(R.string.cipher_selected_key))
                        Text(
                            keys.firstOrNull { it.id == current.sharedKeyId }?.name
                                ?: stringResource(R.string.cipher_select_key),
                            color = K.textSecondary,
                        )
                    }
                    if (current.kind == CipherKind.OBFUSCATION) {
                        Banner(stringResource(R.string.kb_obfuscation_warning), BannerKind.Warning)
                        Text(
                            stringResource(R.string.cipher_obfuscation_description),
                            color = K.textSecondary,
                            fontSize = 14.sp,
                        )
                        FieldLabel(stringResource(R.string.cipher_mode))
                        Box {
                            SecondaryButton(
                                stringResource(CipherOptionsStore.modeLabelRes(current.mode)),
                                Modifier.fillMaxWidth(),
                                enabled = !busy,
                                accent = true,
                            ) { pickingMode = true }
                            DropdownMenu(expanded = pickingMode, onDismissRequest = { pickingMode = false }) {
                                TextObfuscation.Mode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(CipherOptionsStore.modeLabelRes(mode))) },
                                        onClick = {
                                            edit(current.copy(mode = mode))
                                            pickingMode = false
                                        },
                                    )
                                }
                            }
                        }
                        when (current.mode) {
                            TextObfuscation.Mode.CAESAR -> {
                                FieldLabel(stringResource(R.string.kb_caesar_shift, current.caesarShift))
                                Slider(
                                    value = current.caesarShift.toFloat(),
                                    onValueChange = { edit(current.copy(caesarShift = it.roundToInt().coerceIn(1, 25))) },
                                    valueRange = 1f..25f,
                                    steps = 23,
                                    enabled = !busy,
                                )
                            }
                            TextObfuscation.Mode.PIG_LATIN -> Text(
                                stringResource(R.string.cipher_pig_latin_description),
                                color = K.textSecondary,
                                fontSize = 14.sp,
                            )
                            TextObfuscation.Mode.LEET -> Text(
                                stringResource(R.string.cipher_leet_description),
                                color = K.textSecondary,
                                fontSize = 14.sp,
                            )
                            else -> Unit
                        }
                    }
                    if (current.kind != CipherKind.CONTACT) {
                        CardDivider()
                        ToggleRow(
                            stringResource(R.string.cipher_overlay_enabled),
                            current.overlayEnabled,
                            onChange = { edit(current.copy(overlayEnabled = it)) },
                            subtitle = stringResource(R.string.cipher_overlay_description),
                            enabled = !busy,
                        )
                    }
                }
                SharedKeysCard(
                    keys,
                    current.sharedKeyId,
                    keysAvailable && !busy,
                    manualLabel = stringResource(R.string.cipher_kind_contact),
                ) { id ->
                    options?.let { latest ->
                        edit(latest.copy(
                            kind = if (id == null) CipherKind.CONTACT else CipherKind.SHARED_KEY,
                            sharedKeyId = id,
                        ))
                    }
                }
                PrimaryButton(
                    stringResource(R.string.save),
                    Modifier.fillMaxWidth(),
                    enabled = current.kind != CipherKind.SHARED_KEY ||
                        (keysAvailable && keys.any { it.id == current.sharedKeyId }),
                    busy = busy,
                ) {
                    if (!AppLock.isCryptoSessionLocked(context)) {
                        busy = true
                        saved = false
                        optionsError = null
                        scope.launch {
                            try {
                                val outcome = withContext(Dispatchers.IO) {
                                    runCatching {
                                        check(!AppLock.isCryptoSessionLocked(context))
                                        CipherOptionsStore.save(current)
                                    }
                                }
                                currentCoroutineContext().ensureActive()
                                if (!AppLock.isCryptoSessionLocked(context)) {
                                    outcome.onSuccess { saved = true }
                                        .onFailure { optionsError = CipherOptionsStore.errorMessage(context, it) }
                                }
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
            optionsError?.let { Banner(it, BannerKind.Error) }
            keysError?.let { Banner(it, BannerKind.Error) }
            if (saved) Banner(stringResource(R.string.cipher_options_saved), BannerKind.Success)
        }
    }
}
