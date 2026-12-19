package com.kryptos.android.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TextObfuscationTest {
    @Test fun caesarWrapsAndPreservesNonLatinText() {
        assertEquals("Def ABC! Привет 123", TextObfuscation.encode("Abc XYZ! Привет 123", TextObfuscation.Mode.CAESAR))
        assertEquals("Abc XYZ!", TextObfuscation.decode("Def ABC!", TextObfuscation.Mode.CAESAR))
        assertEquals("Abc", TextObfuscation.encode("Abc", TextObfuscation.Mode.CAESAR, 26))
        assertEquals("Abc", TextObfuscation.decode(
            TextObfuscation.encode("Abc", TextObfuscation.Mode.CAESAR, 25), TextObfuscation.Mode.CAESAR, 25,
        ))
    }

    @Test fun pigpenRoundTripsCaseAndLiteralTokens() {
        val text = "ABCDEFGHIJKLMNOPQRSTUVWXYZ abcxyz [1] <4.> ~ \\ café 🐱"
        val encoded = TextObfuscation.encode(text, TextObfuscation.Mode.PIGPEN)
        assertEquals("[1][1.]<1><1.>", TextObfuscation.encode("AJSW", TextObfuscation.Mode.PIGPEN))
        assertEquals(text, TextObfuscation.decode(encoded, TextObfuscation.Mode.PIGPEN))
        assertEquals("~[99] trailing\\", TextObfuscation.decode("~[99] trailing\\", TextObfuscation.Mode.PIGPEN))
    }

    @Test fun reversingPreservesGraphemesAndWhitespace() {
        val family = "👨‍👩‍👧‍👦"
        assertEquals("${family}e\u0301A", TextObfuscation.encode("Ae\u0301$family", TextObfuscation.Mode.REVERSE_TEXT))
        val text = "Hello\tworld\n  e\u0301$family"
        val encoded = TextObfuscation.encode(text, TextObfuscation.Mode.REVERSE_WORDS)
        assertEquals("olleH\tdlrow\n  ${family}e\u0301", encoded)
        assertEquals(text, TextObfuscation.decode(encoded, TextObfuscation.Mode.REVERSE_WORDS))
    }

    @Test fun wordReversePreservesUnicodeWhitespaceWithoutRegexFlags() {
        val text = "One\u00a0two\u0085three\u2003four\u202f \n"
        val encoded = TextObfuscation.encode(text, TextObfuscation.Mode.REVERSE_WORDS)
        assertEquals("enO\u00a0owt\u0085eerht\u2003ruof\u202f \n", encoded)
        assertEquals(text, TextObfuscation.decode(encoded, TextObfuscation.Mode.REVERSE_WORDS))
    }
}
