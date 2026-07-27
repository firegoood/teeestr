package ir.sectstream.core.common

/**
 * A small, strict, allocation-conscious JSON reader.
 *
 * WHY THIS EXISTS: the decoded player payload is attacker-influenced input (it arrives inside an
 * HTML page and is Base64-wrapped). It is parsed here by a reader that:
 *
 *  - never evaluates anything,
 *  - has a bounded nesting depth, so a hostile payload cannot blow the stack,
 *  - has a bounded input size,
 *  - reports failure as a null/typed result instead of throwing across layers.
 *
 * It is also dependency-free, which lets the quality-decoding path be executed by
 * `tools/verify-logic-core.sh` in an environment with no Maven access.
 *
 * kotlinx.serialization remains the project's general-purpose JSON tool for trusted internal
 * payloads (sidecars, settings); this reader is used for the untrusted player payload only.
 */
public sealed interface JsonValue {
    public data class Str(val value: String) : JsonValue
    public data class Num(val value: Double) : JsonValue
    public data class Bool(val value: Boolean) : JsonValue
    public data object Null : JsonValue
    public data class Arr(val items: List<JsonValue>) : JsonValue
    public data class Obj(val entries: Map<String, JsonValue>) : JsonValue

    public val asString: String? get() = (this as? Str)?.value
    public val asDouble: Double? get() = when (this) {
        is Num -> value
        is Str -> value.trim().toDoubleOrNull()
        else -> null
    }
    public val asLong: Long? get() = when (this) {
        is Num -> value.toLong()
        is Str -> value.trim().toLongOrNull()
        else -> null
    }

    /**
     * Truthiness for the payload's `default` flag, which real-world sources emit inconsistently
     * as `true`, `"true"`, `1` or `"1"`.
     */
    public val asBoolean: Boolean? get() = when (this) {
        is Bool -> value
        is Num -> value != 0.0
        is Str -> when (value.trim().lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no", "" -> false
            else -> null
        }
        else -> null
    }
}

public object MiniJson {

    public const val MAX_DEPTH: Int = 32
    public const val MAX_INPUT_LENGTH: Int = 1_000_000

    /** Parses [text]; returns null when the input is not valid JSON or exceeds the safety bounds. */
    public fun parseOrNull(text: String): JsonValue? = try {
        if (text.length > MAX_INPUT_LENGTH) {
            null
        } else {
            Reader(text).run {
                skipWhitespace()
                val value = readValue(depth = 0)
                skipWhitespace()
                if (!atEnd()) null else value
            }
        }
    } catch (_: JsonSyntaxException) {
        null
    }

    private class JsonSyntaxException : Exception(null, null, false, false)

    private class Reader(private val src: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length) {
                when (src[pos]) {
                    ' ', '\t', '\n', '\r', '\u000C', '\uFEFF' -> pos++
                    else -> return
                }
            }
        }

        private fun fail(): Nothing = throw JsonSyntaxException()

        private fun peek(): Char = if (pos < src.length) src[pos] else fail()

        private fun expect(c: Char) {
            if (pos >= src.length || src[pos] != c) fail()
            pos++
        }

        fun readValue(depth: Int): JsonValue {
            if (depth > MAX_DEPTH) fail()
            skipWhitespace()
            return when (peek()) {
                '{' -> readObject(depth)
                '[' -> readArray(depth)
                '"' -> JsonValue.Str(readString())
                't' -> { readLiteral("true"); JsonValue.Bool(true) }
                'f' -> { readLiteral("false"); JsonValue.Bool(false) }
                'n' -> { readLiteral("null"); JsonValue.Null }
                else -> readNumber()
            }
        }

        private fun readLiteral(literal: String) {
            if (!src.startsWith(literal, pos)) fail()
            pos += literal.length
        }

        private fun readObject(depth: Int): JsonValue.Obj {
            expect('{')
            val entries = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (peek() == '}') { pos++; return JsonValue.Obj(entries) }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                val value = readValue(depth + 1)
                entries[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return JsonValue.Obj(entries) }
                    else -> fail()
                }
            }
        }

        private fun readArray(depth: Int): JsonValue.Arr {
            expect('[')
            val items = mutableListOf<JsonValue>()
            skipWhitespace()
            if (peek() == ']') { pos++; return JsonValue.Arr(items) }
            while (true) {
                items += readValue(depth + 1)
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return JsonValue.Arr(items) }
                    else -> fail()
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (pos >= src.length) fail()
                when (val c = src[pos]) {
                    '"' -> { pos++; return sb.toString() }
                    '\\' -> {
                        pos++
                        if (pos >= src.length) fail()
                        when (val esc = src[pos]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 >= src.length) fail()
                                val hex = src.substring(pos + 1, pos + 5)
                                val code = hex.toIntOrNull(16) ?: fail()
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> {
                                // Unknown escape: reject rather than silently accept.
                                if (esc.code < 0x20) fail() else fail()
                            }
                        }
                        pos++
                    }
                    else -> {
                        if (c.code < 0x20) fail() // raw control characters are invalid in JSON strings
                        sb.append(c)
                        pos++
                    }
                }
            }
        }

        private fun readNumber(): JsonValue.Num {
            val start = pos
            if (pos < src.length && (src[pos] == '-' || src[pos] == '+')) pos++
            var digits = 0
            while (pos < src.length && src[pos].isDigit()) { pos++; digits++ }
            if (pos < src.length && src[pos] == '.') {
                pos++
                while (pos < src.length && src[pos].isDigit()) { pos++; digits++ }
            }
            if (digits == 0) fail()
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '-' || src[pos] == '+')) pos++
                var expDigits = 0
                while (pos < src.length && src[pos].isDigit()) { pos++; expDigits++ }
                if (expDigits == 0) fail()
            }
            val value = src.substring(start, pos).toDoubleOrNull() ?: fail()
            return JsonValue.Num(value)
        }
    }
}
