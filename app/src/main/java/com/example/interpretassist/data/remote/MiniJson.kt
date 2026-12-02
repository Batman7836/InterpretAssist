package com.example.interpretassist.data.remote

/**
 * Pure-Kotlin JSON parser and string escaper so remote REST/WebSocket clients work identically
 * on Android devices and in local JVM unit tests without depending on unmocked `org.json` stubs.
 */
internal object MiniJson {

    fun quote(value: String): String {
        val sb = StringBuilder(value.length + 16)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun parseObject(json: String): Map<String, Any?>? {
        val parser = Parser(json)
        parser.skipWhitespace()
        val parsed = parser.parseValueOrNull()
        return asObject(parsed)
    }

    fun asObject(value: Any?): Map<String, Any?>? {
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
    }

    fun asArray(value: Any?): List<Any?>? {
        @Suppress("UNCHECKED_CAST")
        return value as? List<Any?>
    }

    fun asString(value: Any?): String? = value as? String

    fun asBoolean(value: Any?): Boolean? = value as? Boolean

    fun asInt(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        else -> null
    }

    private class Parser(private val input: String) {
        private var index = 0

        fun skipWhitespace() {
            while (index < input.length && input[index].isWhitespace()) {
                index++
            }
        }

        fun parseValueOrNull(): Any? {
            return runCatching { parseValue() }.getOrNull()
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (index >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (input[index]) {
                '{' -> parseObjectInternal()
                '[' -> parseArrayInternal()
                '"' -> parseStringInternal()
                't', 'f' -> parseBooleanInternal()
                'n' -> parseNullInternal()
                '-', in '0'..'9' -> parseNumberInternal()
                else -> throw IllegalArgumentException("Unexpected char '${input[index]}' at $index")
            }
        }

        private fun parseObjectInternal(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = linkedMapOf<String, Any?>()
            if (peek('}')) {
                index++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseStringInternal()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when {
                    peek(',') -> index++
                    peek('}') -> {
                        index++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $index")
                }
            }
        }

        private fun parseArrayInternal(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = mutableListOf<Any?>()
            if (peek(']')) {
                index++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when {
                    peek(',') -> index++
                    peek(']') -> {
                        index++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $index")
                }
            }
        }

        private fun parseStringInternal(): String {
            expect('"')
            val sb = StringBuilder()
            while (index < input.length) {
                val ch = input[index++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (index >= input.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = input[index++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (index + 4 > input.length) {
                                    throw IllegalArgumentException("Invalid unicode escape")
                                }
                                val hex = input.substring(index, index + 4)
                                sb.append(hex.toInt(16).toChar())
                                index += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseBooleanInternal(): Boolean {
            return if (input.startsWith("true", index)) {
                index += 4
                true
            } else if (input.startsWith("false", index)) {
                index += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean at $index")
            }
        }

        private fun parseNullInternal(): Any? {
            if (input.startsWith("null", index)) {
                index += 4
                return null
            }
            throw IllegalArgumentException("Invalid null at $index")
        }

        private fun parseNumberInternal(): Number {
            val start = index
            if (input[index] == '-') index++
            var isFloat = false
            while (index < input.length) {
                val ch = input[index]
                if (ch in '0'..'9') {
                    index++
                } else if (ch == '.' || ch == 'e' || ch == 'E' || ch == '+' || ch == '-') {
                    if (ch == '-' && index == start) {
                        index++
                    } else {
                        isFloat = true
                        index++
                    }
                } else {
                    break
                }
            }
            val raw = input.substring(start, index)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        private fun peek(expected: Char): Boolean = index < input.length && input[index] == expected

        private fun expect(expected: Char) {
            if (index >= input.length || input[index] != expected) {
                throw IllegalArgumentException("Expected '$expected' at $index")
            }
            index++
        }
    }
}
