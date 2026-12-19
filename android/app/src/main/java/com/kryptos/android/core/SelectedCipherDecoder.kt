package com.kryptos.android.core

class SelectedCipherDecoder(private val secret: (String) -> String) {
    sealed class Outcome {
        data class Decoded(val text: String) : Outcome()
        data class Failed(val cause: Throwable) : Outcome()
        data object NotApplicable : Outcome()
    }

    fun decode(text: String, options: CipherOptions): Outcome {
        if (!options.overlayEnabled || options.kind == CipherKind.CONTACT) return Outcome.NotApplicable
        val marked = ObfuscationFrame.containsMarker(text)
        val token = WireFormat.extractToken(text)
        val passwordMessage = token?.let(KryptosCore::containsMessage) == true
        if (!marked && token == null) return Outcome.NotApplicable
        return try {
            val plaintext = when (options.kind) {
                CipherKind.OBFUSCATION -> ObfuscationFrame.decode(text, options.mode, options.caesarShift)
                CipherKind.SHARED_KEY -> {
                    require(passwordMessage) { "Not a password message" }
                    val id = options.sharedKeyId ?: throw IllegalArgumentException("No shared key selected")
                    KryptosCore.decrypt(requireNotNull(token), secret(id))
                }
                CipherKind.CONTACT -> return Outcome.NotApplicable
            }
            Outcome.Decoded(plaintext)
        } catch (e: Exception) {
            Outcome.Failed(e)
        }
    }
}
