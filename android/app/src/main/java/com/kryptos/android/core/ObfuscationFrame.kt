package com.kryptos.android.core

object ObfuscationFrame {
    const val PREFIX = "[[KRYPTOS-OBF:"
    const val MAX_CHARS = 64_000
    private val header = Regex("""\[\[KRYPTOS-OBF:1:([a-z0-9-]+):([0-9]{1,2}):([0-9]{1,5})]]""")

    data class Message(val mode: TextObfuscation.Mode, val shift: Int, val body: String)

    fun wrap(body: String, mode: TextObfuscation.Mode, shift: Int = 3): String {
        require(body.length <= MAX_CHARS) { "Obfuscated message is too long" }
        require(shift in 1..25) { "Invalid Caesar shift" }
        val parameter = if (mode == TextObfuscation.Mode.CAESAR) shift else 0
        val frame = "$PREFIX" + "1:${mode.id}:$parameter:${body.length}]]$body"
        require(frame.length <= MAX_CHARS) { "Obfuscated message is too long" }
        return frame
    }

    fun containsMarker(text: String): Boolean = text.contains(PREFIX)

    fun extract(text: String): Message? {
        val start = text.indexOf(PREFIX)
        if (start < 0) return null
        require(text.length <= MAX_CHARS) { "Message is too long" }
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

    fun decode(text: String, selected: TextObfuscation.Mode, shift: Int = 3): String {
        val message = extract(text) ?: throw IllegalArgumentException("Missing obfuscation marker")
        require(message.mode == selected) { "Selected mode does not match the message" }
        require(selected != TextObfuscation.Mode.CAESAR || message.shift == shift) { "Selected shift does not match" }
        val decoded = TextObfuscation.decode(message.body, selected, shift)
        require(TextObfuscation.encode(decoded, selected, shift) == message.body) { "Malformed obfuscation payload" }
        return decoded
    }
}
