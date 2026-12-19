package com.kryptos.android.core

import java.util.regex.Pattern

/** Reversible text transforms, not cryptographic protection. Add modes here to extend the keyboard menu. */
object TextObfuscation {
    enum class Mode { CAESAR, PIGPEN, REVERSE_TEXT, REVERSE_WORDS }

    private val grapheme = Pattern.compile("\\X")
    private val tokens = (0 until 26).map { index ->
        when {
            index < 9 -> "[${index + 1}]"
            index < 18 -> "[${index - 8}.]"
            index < 22 -> "<${index - 17}>"
            else -> "<${index - 21}.>"
        }
    }

    fun encode(text: String, mode: Mode, shift: Int = 3): String = when (mode) {
        Mode.CAESAR -> caesar(text, shift)
        Mode.PIGPEN -> buildString {
            text.forEach { char ->
                val upper = char.uppercaseChar()
                if (char in 'A'..'Z' || char in 'a'..'z') {
                    if (char in 'a'..'z') append('~')
                    append(tokens[upper - 'A'])
                } else {
                    if (char in "[<~\\") append('\\')
                    append(char)
                }
            }
        }
        Mode.REVERSE_TEXT -> reverse(text)
        Mode.REVERSE_WORDS -> reverseWords(text)
    }

    fun decode(text: String, mode: Mode, shift: Int = 3): String = when (mode) {
        Mode.CAESAR -> caesar(text, -shift)
        Mode.PIGPEN -> decodePigpen(text)
        Mode.REVERSE_TEXT -> reverse(text)
        Mode.REVERSE_WORDS -> reverseWords(text)
    }

    private fun caesar(text: String, shift: Int): String {
        val offset = Math.floorMod(shift, 26)
        return text.map { char ->
            val base = when (char) {
                in 'a'..'z' -> 'a'
                in 'A'..'Z' -> 'A'
                else -> return@map char
            }
            (base.code + (char - base + offset) % 26).toChar()
        }.joinToString("")
    }

    private fun reverse(text: String): String {
        val matcher = grapheme.matcher(text)
        val clusters = mutableListOf<String>()
        while (matcher.find()) clusters.add(matcher.group())
        return clusters.asReversed().joinToString("")
    }

    private fun reverseWords(text: String): String {
        return buildString {
            var start = 0
            text.forEachIndexed { index, char ->
                if (char.isWhitespace() || char == '\u0085') {
                    if (start < index) append(reverse(text.substring(start, index)))
                    append(char)
                    start = index + 1
                }
            }
            if (start < text.length) append(reverse(text.substring(start)))
        }
    }

    private fun decodePigpen(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            if (text[i] == '\\' && i + 1 < text.length) {
                append(text[i + 1])
                i += 2
                continue
            }
            val lower = text[i] == '~'
            val start = i + if (lower) 1 else 0
            val index = tokens.indexOfFirst { text.startsWith(it, start) }
            if (index >= 0) {
                append(((if (lower) 'a' else 'A').code + index).toChar())
                i = start + tokens[index].length
            } else {
                append(text[i++])
            }
        }
    }
}
