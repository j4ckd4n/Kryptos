package com.kryptos.android.core

object ObfuscationFrame {
    const val PREFIX = "[[KRYPTOS-OBF:"
    const val MAX_CHARS = 64_000
    private const val INVISIBLE_PREFIX = "\u2063\u2060\u2060\u2063"
    private const val INVISIBLE_SUFFIX = "\u2063\u2060\u2063\u2060"
    private const val ZERO = '\u200B'
    private const val ONE = '\u200C'
    private const val HEADER_BITS = 40
    // Stable wire codes; append new modes without changing existing positions.
    private val wireModes = listOf(
        TextObfuscation.Mode.CAESAR, TextObfuscation.Mode.PIGPEN,
        TextObfuscation.Mode.REVERSE_TEXT, TextObfuscation.Mode.REVERSE_WORDS,
        TextObfuscation.Mode.ROT13, TextObfuscation.Mode.ATBASH,
        TextObfuscation.Mode.BASE64, TextObfuscation.Mode.HEX,
        TextObfuscation.Mode.PIG_LATIN, TextObfuscation.Mode.LEET,
    )
    private val header = Regex("""\[\[KRYPTOS-OBF:1:([a-z0-9-]+):([0-9]{1,2}):([0-9]{1,5})]]""")

    data class Message(val mode: TextObfuscation.Mode, val shift: Int, val body: String)

    fun wrap(body: String, mode: TextObfuscation.Mode, shift: Int = 3): String {
        require(body.length <= MAX_CHARS) { "Obfuscated message is too long" }
        require(shift in 1..25) { "Invalid Caesar shift" }
        val parameter = if (mode == TextObfuscation.Mode.CAESAR) shift else 0
        val code = wireModes.indexOf(mode)
        require(code >= 0) { "Unknown obfuscation mode" }
        val frame = buildString {
            append(INVISIBLE_PREFIX)
            for (byte in listOf(1, code, parameter, body.length ushr 8, body.length and 255)) {
                for (bit in 7 downTo 0) append(if (byte and (1 shl bit) == 0) ZERO else ONE)
            }
            append(INVISIBLE_SUFFIX)
            append(body)
        }
        require(frame.length <= MAX_CHARS) { "Obfuscated message is too long" }
        return frame
    }

    fun containsMarker(text: String): Boolean = text.contains(INVISIBLE_PREFIX) || text.contains(PREFIX)

    fun extract(text: String): Message? {
        val start = text.indexOf(PREFIX)
        val invisibleStart = text.indexOf(INVISIBLE_PREFIX)
        if (start < 0 && invisibleStart < 0) return null
        require(text.length <= MAX_CHARS) { "Message is too long" }
        if (invisibleStart >= 0 && (start < 0 || invisibleStart < start)) return extractInvisible(text, invisibleStart)
        val match = header.find(text, start)
        require(match != null && match.range.first == start) { "Malformed obfuscation header" }
        val mode = TextObfuscation.Mode.entries.firstOrNull { it.id == match.groupValues[1] }
            ?: throw IllegalArgumentException("Unknown obfuscation mode")
        val shift = match.groupValues[2].toInt()
        require(if (mode == TextObfuscation.Mode.CAESAR) shift in 1..25 else shift == 0) { "Invalid mode parameter" }
        val length = match.groupValues[3].toInt()
        require(length <= MAX_CHARS) { "Body is too long" }
        val bodyStart = match.range.last + 1
        require(length <= text.length - bodyStart) { "Truncated obfuscation body" }
        return Message(mode, shift, text.substring(bodyStart, bodyStart + length))
    }

    private fun extractInvisible(text: String, start: Int): Message {
        val bitsStart = start + INVISIBLE_PREFIX.length
        val suffixStart = bitsStart + HEADER_BITS
        val bodyStart = suffixStart + INVISIBLE_SUFFIX.length
        require(bodyStart <= text.length && text.startsWith(INVISIBLE_SUFFIX, suffixStart)) { "Truncated obfuscation header" }
        val bytes = IntArray(5) { byte ->
            var value = 0
            for (bit in 0 until 8) {
                value = (value shl 1) or when (text[bitsStart + byte * 8 + bit]) {
                    ZERO -> 0
                    ONE -> 1
                    else -> throw IllegalArgumentException("Malformed obfuscation header")
                }
            }
            value
        }
        require(bytes[0] == 1) { "Unsupported obfuscation version" }
        val mode = wireModes.getOrNull(bytes[1]) ?: throw IllegalArgumentException("Unknown obfuscation mode")
        val shift = bytes[2]
        require(if (mode == TextObfuscation.Mode.CAESAR) shift in 1..25 else shift == 0) { "Invalid mode parameter" }
        val length = (bytes[3] shl 8) or bytes[4]
        require(length <= MAX_CHARS && length <= text.length - bodyStart) { "Truncated obfuscation body" }
        return Message(mode, shift, text.substring(bodyStart, bodyStart + length))
    }

    fun decode(text: String, selected: TextObfuscation.Mode, shift: Int = 3): String {
        val message = extract(text) ?: throw IllegalArgumentException("Missing obfuscation marker")
        require(message.mode == selected) { "Selected mode does not match the message" }
        require(selected != TextObfuscation.Mode.CAESAR || message.shift == shift) { "Selected shift does not match" }
        val decoded = TextObfuscation.decode(message.body, selected, shift)
        require(TextObfuscation.encode(decoded, selected, shift) == message.body) { "Malformed obfuscation payload" }
        return decoded
    }
}
