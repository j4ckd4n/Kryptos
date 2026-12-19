package com.kryptos.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kryptos.android.R
import com.kryptos.android.core.KryptosCore
import com.kryptos.android.security.AppLock
import com.kryptos.android.store.SharedKeyInfo
import com.kryptos.android.store.SharedKeyStore
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SharedKeysCard(
    keys: List<SharedKeyInfo>,
    selectedId: String?,
    available: Boolean,
    manualLabel: String? = null,
    onSelect: (String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
    }
    var editing by remember { mutableStateOf(false) }
    var editKey by remember { mutableStateOf<SharedKeyInfo?>(null) }
    var deleting by remember { mutableStateOf<SharedKeyInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    val locked by AppLock.locked.collectAsState()
    val shielded by AppLock.shielded.collectAsState()
    LaunchedEffect(locked, shielded) {
        if (AppLock.isCryptoSessionLocked(context)) {
            editing = false
            editKey = null
            deleting = null
            saved = false
            error = null
        }
    }

    GlassCard {
        FieldLabel(stringResource(R.string.shared_keys_title))
        Text(stringResource(R.string.shared_keys_description), color = K.textSecondary, fontSize = 14.sp)
        keys.firstOrNull { it.id == selectedId }?.let {
            Banner(stringResource(R.string.shared_key_selected, it.name), BannerKind.Success)
        }
        SecondaryButton(
            manualLabel ?: stringResource(R.string.shared_key_manual),
            Modifier.fillMaxWidth(),
            enabled = !busy,
            accent = selectedId == null,
        ) { onSelect(null) }
        if (available && keys.isEmpty()) {
            Text(stringResource(R.string.shared_key_empty), color = K.textSecondary, fontSize = 14.sp)
        }
        keys.forEach { info ->
            key(info.id) {
                CardDivider()
                Text(info.name, color = K.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.shared_key_created, dateFormat.format(Date(info.createdAt))),
                    color = K.textSecondary,
                    fontSize = 12.sp,
                )
                Text(
                    stringResource(R.string.shared_key_rotated, dateFormat.format(Date(info.rotatedAt))),
                    color = K.textSecondary,
                    fontSize = 12.sp,
                )
                SecondaryButton(
                    stringResource(R.string.shared_key_use),
                    Modifier.fillMaxWidth(),
                    enabled = available && !busy,
                    accent = selectedId == info.id,
                ) {
                    if (!AppLock.isCryptoSessionLocked(context)) onSelect(info.id)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton(
                        stringResource(R.string.shared_key_edit),
                        Modifier.weight(1f),
                        icon = Icons.Default.Edit,
                        enabled = available && !busy,
                    ) {
                        editKey = info
                        editing = true
                        saved = false
                        error = null
                    }
                    SecondaryButton(
                        stringResource(R.string.shared_key_delete),
                        Modifier.weight(1f),
                        icon = Icons.Default.Delete,
                        enabled = available && !busy,
                        danger = true,
                    ) { deleting = info; saved = false; error = null }
                }
            }
        }
        if (editing && !AppLock.isCryptoSessionLocked(context)) {
            CardDivider()
            key(editKey?.id) {
                SharedKeyEditor(
                    info = editKey,
                    busy = busy,
                    onDismiss = { editing = false; editKey = null; error = null },
                    onSave = { name, secret ->
                        val id = editKey?.id
                        busy = true
                        error = null
                        saved = false
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                runCatching { SharedKeyStore.save(id, name, secret) }
                            }
                            currentCoroutineContext().ensureActive()
                            busy = false
                            if (!AppLock.isCryptoSessionLocked(context)) {
                                outcome.onSuccess {
                                    editing = false
                                    editKey = null
                                    saved = true
                                    if (id == null) onSelect(it.id)
                                }.onFailure { error = SharedKeyStore.errorMessage(context, it) }
                            }
                        }
                    },
                )
            }
        } else {
            SecondaryButton(
                stringResource(R.string.shared_key_add),
                Modifier.fillMaxWidth(),
                icon = Icons.Default.Add,
                enabled = available && !busy,
                accent = true,
            ) { editKey = null; editing = true; saved = false; error = null }
        }
        error?.let { Banner(it, BannerKind.Error) }
        if (saved) Banner(stringResource(R.string.shared_key_saved), BannerKind.Success)
    }
    deleting?.let { info ->
        ConfirmDialog(
            title = stringResource(R.string.shared_key_delete),
            text = stringResource(R.string.shared_key_delete_confirm, info.name),
            confirmLabel = stringResource(R.string.delete),
            onDismiss = { deleting = null },
            onConfirm = {
                busy = true
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching { SharedKeyStore.delete(info.id) }
                    }
                    currentCoroutineContext().ensureActive()
                    busy = false
                    if (!AppLock.isCryptoSessionLocked(context)) {
                        outcome.onFailure { error = SharedKeyStore.errorMessage(context, it) }
                    }
                }
            },
        )
    }
}

@Composable
private fun SharedKeyEditor(
    info: SharedKeyInfo?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
) {
    var name by remember { mutableStateOf(info?.name.orEmpty()) }
    var secret by remember { mutableStateOf("") }
    val replacing = secret.isNotEmpty()
    val shortSecret = secret.isNotBlank() && secret.length < KryptosCore.MIN_PASSWORD_LENGTH
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FieldLabel(stringResource(R.string.shared_key_name))
        KTextField(name, { if (!busy) name = it }, maxLines = 1)
        FieldLabel(stringResource(R.string.shared_key_new_secret))
        KTextField(
            secret,
            { if (!busy) secret = it },
            placeholder = stringResource(if (info == null) R.string.shared_secret else R.string.shared_key_keep_secret),
            password = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            error = if (shortSecret) stringResource(R.string.password_min_length) else null,
        )
        if (info != null) {
            Text(
                stringResource(R.string.shared_key_rotation_warning),
                color = K.textSecondary,
                fontSize = 13.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton(stringResource(R.string.cancel), Modifier.weight(1f), enabled = !busy) {
                secret = ""
                onDismiss()
            }
            PrimaryButton(
                stringResource(R.string.save),
                Modifier.weight(1f),
                enabled = name.isNotBlank() && !shortSecret && (info != null || replacing),
                busy = busy,
            ) { onSave(name.trim(), secret.ifEmpty { null }) }
        }
    }
}
