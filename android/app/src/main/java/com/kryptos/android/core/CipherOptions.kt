package com.kryptos.android.core

import kotlinx.serialization.Serializable

@Serializable
enum class CipherKind { CONTACT, SHARED_KEY, OBFUSCATION }

@Serializable
data class CipherOptions(
    val kind: CipherKind = CipherKind.CONTACT,
    val mode: TextObfuscation.Mode = TextObfuscation.Mode.CAESAR,
    val caesarShift: Int = 3,
    val sharedKeyId: String? = null,
    val overlayEnabled: Boolean = true,
)
