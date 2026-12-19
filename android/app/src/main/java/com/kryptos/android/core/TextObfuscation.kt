package com.kryptos.android.core

import java.util.regex.Pattern
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64
import kotlinx.serialization.Serializable

/** Reversible text transforms, not cryptographic protection. Add modes here to extend the keyboard menu. */
object TextObfuscation {
    @Serializable
    enum class Mode(val id: String) {
        CAESAR("caesar"), PIGPEN("pigpen"), REVERSE_TEXT("reverse-text"), REVERSE_WORDS("reverse-words"),
        ROT13("rot13"), ATBASH("atbash"), BASE64("base64"), HEX("hex"), PIG_LATIN("pig-latin"), LEET("leet");
    }

    private val grapheme = Pattern.compile("\\X")
    private val latinWords = Pattern.compile("[A-Za-z]+")
    private val pigWords = Pattern.compile("([A-Za-z]+)~([0-9]+);")
    private val leet = mapOf('a' to '4', 'e' to '3', 'i' to '!', 'l' to '1', 'o' to '0', 's' to '5', 't' to '7')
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
        Mode.ROT13 -> caesar(text, 13)
        Mode.ATBASH -> atbash(text)
        Mode.BASE64 -> Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
        Mode.HEX -> buildString {
            text.toByteArray(Charsets.UTF_8).forEach {
                val value = it.toInt() and 255
                append("0123456789abcdef"[value ushr 4])
                append("0123456789abcdef"[value and 15])
            }
        }
        Mode.PIG_LATIN -> encodePigLatin(text)
        Mode.LEET -> encodeLeet(text)
    }

    fun decode(text: String, mode: Mode, shift: Int = 3): String = when (mode) {
        Mode.CAESAR -> caesar(text, -shift)
        Mode.PIGPEN -> decodePigpen(text)
        Mode.REVERSE_TEXT -> reverse(text)
        Mode.REVERSE_WORDS -> reverseWords(text)
        Mode.ROT13 -> caesar(text, 13)
        Mode.ATBASH -> atbash(text)
        Mode.BASE64 -> {
            require(text.length % 4 == 0 && text.matches(Regex("[A-Za-z0-9+/]*={0,2}"))) { "Malformed Base64" }
            val bytes = Base64.getDecoder().decode(text)
            require(Base64.getEncoder().encodeToString(bytes) == text) { "Noncanonical Base64" }
            utf8(bytes)
        }
        Mode.HEX -> {
            require(text.length % 2 == 0 && text.all { it in "0123456789abcdefABCDEF" }) { "Malformed hex" }
            utf8(ByteArray(text.length / 2) { index ->
                ((text[index * 2].digitToInt(16) shl 4) or text[index * 2 + 1].digitToInt(16)).toByte()
            })
        }
        Mode.PIG_LATIN -> decodePigLatin(text)
        Mode.LEET -> decodeLeet(text)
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

    private fun utf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()

    private fun atbash(text: String): String = text.map { char ->
        when (char) {
            in 'a'..'z' -> ('z'.code - (char - 'a')).toChar()
            in 'A'..'Z' -> ('Z'.code - (char - 'A')).toChar()
            else -> char
        }
    }.joinToString("")

    private fun encodePigLatin(text: String): String = buildString {
        val matcher = latinWords.matcher(text)
        var end = 0
        fun escape(literal: String) {
            literal.forEach { if (it in "\\~;") append('\\'); append(it) }
        }
        while (matcher.find()) {
            escape(text.substring(end, matcher.start()))
            val word = matcher.group()
            val split = word.indexOfFirst { it.lowercaseChar() in "aeiou" }.let { if (it < 0) word.length else it }
            if (split == 0) append(word).append("way") else append(word.substring(split)).append(word.substring(0, split)).append("ay")
            append('~').append(split).append(';')
            end = matcher.end()
        }
        escape(text.substring(end))
    }

    private fun decodePigLatin(text: String): String = buildString {
        var i = 0
        val matcher = pigWords.matcher(text)
        while (i < text.length) {
            if (text[i] == '\\') {
                require(i + 1 < text.length && text[i + 1] in "\\~;") { "Malformed Pig Latin escape" }
                append(text[i + 1]); i += 2
            } else if (text[i] in 'A'..'Z' || text[i] in 'a'..'z') {
                matcher.region(i, text.length)
                require(matcher.lookingAt()) { "Missing Pig Latin rotation hint" }
                val word = matcher.group(1)!!
                val split = matcher.group(2)!!.toIntOrNull() ?: throw IllegalArgumentException("Invalid rotation")
                val suffix = if (split == 0) "way" else "ay"
                require(word.endsWith(suffix)) { "Malformed Pig Latin suffix" }
                val rotated = word.dropLast(suffix.length)
                require(rotated.isNotEmpty() && split in 0..rotated.length) { "Invalid rotation" }
                append(rotated.takeLast(split)).append(rotated.dropLast(split))
                i = matcher.end()
            } else {
                require(text[i] !in "~;") { "Unescaped Pig Latin delimiter" }
                append(text[i++])
            }
        }
    }

    private fun encodeLeet(text: String): String = buildString {
        text.forEach { char ->
            val mapped = leet[char.lowercaseChar()]
            if (mapped != null && (char in 'A'..'Z' || char in 'a'..'z')) {
                if (char in 'A'..'Z') append('~')
                append(mapped)
            } else {
                if (char in "\\~!014357") append('\\')
                append(char)
            }
        }
    }

    private fun decodeLeet(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            val char = text[i++]
            if (char == '\\') {
                require(i < text.length && text[i] in "\\~!014357") { "Malformed leet escape" }
                append(text[i++])
            } else if (char == '~') {
                require(i < text.length) { "Missing leet character" }
                val symbol = text[i++]
                val original = leet.entries.firstOrNull { it.value == symbol }?.key
                    ?: throw IllegalArgumentException("Invalid uppercase leet character")
                append(original.uppercaseChar())
            } else append(leet.entries.firstOrNull { it.value == char }?.key ?: char)
        }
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
