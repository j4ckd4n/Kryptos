package com.kryptos.android.core

import org.junit.Assert.*
import org.junit.Test

class SelectedCipherDecoderTest {
    @Test fun newModesRoundTripCaseDigitsPunctuationAndUnicode() {
        val text = "Hello APPLE rhythm world! 014357 ~ ; \\ café 👨‍👩‍👧‍👦\n"
        for (mode in TextObfuscation.Mode.entries) {
            val encoded = TextObfuscation.encode(text, mode)
            assertEquals(mode.name, text, TextObfuscation.decode(encoded, mode))
            assertEquals(text, ObfuscationFrame.decode(ObfuscationFrame.wrap(encoded, mode), mode))
        }
        assertEquals("Uryyb", TextObfuscation.encode("Hello", TextObfuscation.Mode.ROT13))
        assertEquals("Svool", TextObfuscation.encode("Hello", TextObfuscation.Mode.ATBASH))
        assertEquals("SGVsbG8=", TextObfuscation.encode("Hello", TextObfuscation.Mode.BASE64))
        assertEquals("48656c6c6f", TextObfuscation.encode("Hello", TextObfuscation.Mode.HEX))
        assertEquals("elloHay~1;", TextObfuscation.encode("Hello", TextObfuscation.Mode.PIG_LATIN))
        assertEquals("h3110", TextObfuscation.encode("hello", TextObfuscation.Mode.LEET))
    }

    @Test fun plainTextAndDisabledModesNeverInvokeSecretLookup() {
        val decoder = SelectedCipherDecoder { throw AssertionError("Secret must not be accessed") }
        val options = CipherOptions(CipherKind.SHARED_KEY, sharedKeyId = "chosen")
        assertSame(SelectedCipherDecoder.Outcome.NotApplicable, decoder.decode("normal conversation", options))
        val marked = ObfuscationFrame.wrap("olleH", TextObfuscation.Mode.REVERSE_TEXT)
        assertSame(SelectedCipherDecoder.Outcome.NotApplicable, decoder.decode(marked, options.copy(overlayEnabled = false)))
        assertSame(SelectedCipherDecoder.Outcome.NotApplicable, decoder.decode(marked, CipherOptions()))
    }

    @Test fun markedMessagesRequireSelectedModeAndShiftWithoutTryingAlternatives() {
        val decoder = SelectedCipherDecoder { throw AssertionError("No shared key should be tried") }
        val options = CipherOptions(CipherKind.OBFUSCATION, TextObfuscation.Mode.CAESAR, 3)
        val message = ObfuscationFrame.wrap("Khoor", TextObfuscation.Mode.CAESAR, 3)
        assertEquals("Hello", (decoder.decode("sender: $message 12:00", options) as SelectedCipherDecoder.Outcome.Decoded).text)
        assertTrue(decoder.decode(message, options.copy(caesarShift = 4)) is SelectedCipherDecoder.Outcome.Failed)
        assertTrue(decoder.decode(message, options.copy(mode = TextObfuscation.Mode.ROT13)) is SelectedCipherDecoder.Outcome.Failed)
        assertTrue(decoder.decode("[[KRYPTOS-OBF:bad]]text", options) is SelectedCipherDecoder.Outcome.Failed)
        assertTrue(decoder.decode(message.dropLast(1), options) is SelectedCipherDecoder.Outcome.Failed)
    }

    @Test fun invisibleMarkersKeepBodiesReadableAndLegacyMessagesStillDecode() {
        val mode = TextObfuscation.Mode.REVERSE_WORDS
        val body = "olleH dlrow 👨‍👩‍👧‍👦"
        val frame = ObfuscationFrame.wrap(body, mode)
        val metadata = frame.removeSuffix(body)
        assertFalse(frame.contains("KRYPTOS"))
        assertTrue(metadata.isNotEmpty() && metadata.all { Character.getType(it) == Character.FORMAT.toInt() })
        assertTrue(ObfuscationFrame.containsMarker(frame))
        assertEquals("Hello world 👨‍👩‍👧‍👦", ObfuscationFrame.decode("sender: $frame 12:00", mode))
        assertEquals("Hello world 👨‍👩‍👧‍👦",
            ObfuscationFrame.decode("[[KRYPTOS-OBF:1:reverse-words:0:${body.length}]]$body", mode))
        val stripped = frame.filterNot { it in metadata }
        val decoder = SelectedCipherDecoder { throw AssertionError("Must not look up a key") }
        assertSame(SelectedCipherDecoder.Outcome.NotApplicable,
            decoder.decode(stripped, CipherOptions(CipherKind.OBFUSCATION, mode)))
        assertThrows(Exception::class.java) { ObfuscationFrame.extract(metadata.dropLast(1)) }
        assertThrows(Exception::class.java) { ObfuscationFrame.extract(metadata.replaceFirst('\u200B', 'x') + body) }
        assertThrows(Exception::class.java) { ObfuscationFrame.wrap("x".repeat(ObfuscationFrame.MAX_CHARS), mode) }
    }

    @Test fun onlySelectedSharedKeyIsUsedAndWrongKeyFails() {
        val message = KryptosCore.encrypt("private text", "correct shared secret")
        val lookups = mutableListOf<String>()
        val decoder = SelectedCipherDecoder {
            lookups.add(it)
            if (it == "correct") "correct shared secret" else "wrong shared secret"
        }
        val options = CipherOptions(CipherKind.SHARED_KEY, sharedKeyId = "correct")
        assertEquals("private text", (decoder.decode(message, options) as SelectedCipherDecoder.Outcome.Decoded).text)
        assertEquals(listOf("correct"), lookups)
        assertTrue(decoder.decode(message, options.copy(sharedKeyId = "wrong")) is SelectedCipherDecoder.Outcome.Failed)
        assertEquals(listOf("correct", "wrong"), lookups)
        assertTrue(decoder.decode(message, options.copy(sharedKeyId = null)) is SelectedCipherDecoder.Outcome.Failed)
        assertEquals(listOf("correct", "wrong"), lookups)
    }

    @Test fun malformedEncodingsAndInvalidUtf8Fail() {
        for ((mode, text) in listOf(
            TextObfuscation.Mode.BASE64 to "!!!!",
            TextObfuscation.Mode.BASE64 to "/w==",
            TextObfuscation.Mode.HEX to "abc",
            TextObfuscation.Mode.HEX to "ff",
            TextObfuscation.Mode.PIG_LATIN to "helloway",
            TextObfuscation.Mode.LEET to "~",
        )) {
            assertThrows(Exception::class.java) { TextObfuscation.decode(text, mode) }
        }
    }
}
