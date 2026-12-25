package io.github.itzaeksia.daedalus.pdf

import java.io.ByteArrayOutputStream

/** A PDF name, such as /F1. */
data class Name(val text: String)

/** The raw bytes between the brackets of a PDF string. */
class Text(val bytes: ByteArray)

/** One drawing instruction, and exactly where its bytes sit in the page. */
class Instruction(val name: String, val args: List<Any?>, val start: Int, val end: Int) {
    fun number(index: Int): Double = args[index] as Double
    val numbers: List<Double> get() = args.map { it as Double }
}

/**
 * Splits a page's drawing instructions apart and remembers where each one is, so one can be swapped
 * without disturbing a byte of the others.
 */
class ContentStream(private val data: ByteArray) {
    private var at = 0

    fun read(): List<Instruction> {
        val found = ArrayList<Instruction>()
        var args = ArrayList<Any?>()
        var start = -1
        while (true) {
            skipBlank()
            if (at >= data.size) break
            if (start < 0) start = at
            val from = at
            val item = next()
            if (item is Keyword) {
                if (item.text == "BI") skipPicture()
                found += Instruction(item.text, args, start, at)
                args = ArrayList()
                start = -1
            } else {
                args.add(item)
                // Nothing real takes this many. It's damage, so don't let it build up.
                if (args.size > 2000) { args = ArrayList(); start = -1 }
            }
            if (at == from) at++
        }
        return found
    }

    private class Keyword(val text: String)
    private object End

    private fun peek(ahead: Int = 0): Int = if (at + ahead < data.size) data[at + ahead].toInt() and 0xff else -1

    private fun skipBlank() {
        while (at < data.size) {
            val c = peek()
            if (blank(c)) at++
            else if (c == '%'.code) while (at < data.size && peek() != 10 && peek() != 13) at++
            else return
        }
    }

    private fun next(): Any? {
        val c = peek()
        return when {
            c == '/'.code -> name()
            c == '('.code -> string()
            c == '<'.code && peek(1) == '<'.code -> { at += 2; until { it is End }; Dictionary }
            c == '<'.code -> hex()
            c == '>'.code -> { at += if (peek(1) == '>'.code) 2 else 1; End }
            c == '['.code -> { at++; until { it is End } }
            c == ']'.code -> { at++; End }
            c == '{'.code || c == '}'.code || c == ')'.code -> { at++; null }
            c == '+'.code || c == '-'.code || c == '.'.code || c in DIGITS -> number()
            else -> {
                val from = at
                while (at < data.size && !blank(peek()) && !delimiter(peek())) at++
                if (at == from) at++
                when (val word = String(data, from, at - from, Charsets.ISO_8859_1)) {
                    "true" -> true
                    "false" -> false
                    "null" -> null
                    else -> Keyword(word)
                }
            }
        }
    }

    private object Dictionary

    private fun until(stop: (Any?) -> Boolean): List<Any?> {
        val items = ArrayList<Any?>()
        while (true) {
            skipBlank()
            if (at >= data.size) return items
            val item = next()
            if (stop(item)) return items
            if (item !is Keyword) items += item
        }
    }

    private fun number(): Double {
        val from = at
        at++
        while (peek() in DIGITS || peek() == '.'.code || peek() == '-'.code) at++
        val text = String(data, from, at - from, Charsets.ISO_8859_1)
        // Some writers produce "--5" or "12-3"; readers take the part that makes sense.
        return text.toDoubleOrNull()
            ?: Regex("[+-]?\\d*\\.?\\d+").find(text.replace("--", "-"))?.value?.toDoubleOrNull()
            ?: 0.0
    }

    private fun name(): Name {
        at++
        val out = StringBuilder()
        while (at < data.size && !blank(peek()) && !delimiter(peek())) {
            val high = Character.digit(peek(1), 16)
            val low = Character.digit(peek(2), 16)
            if (peek() == '#'.code && high >= 0 && low >= 0) { out.append((high * 16 + low).toChar()); at += 3 }
            else { out.append(peek().toChar()); at++ }
        }
        return Name(out.toString())
    }

    private fun hex(): Text {
        at++
        val out = ByteArrayOutputStream()
        var held = -1
        while (at < data.size && peek() != '>'.code) {
            val digit = Character.digit(peek(), 16)
            at++
            if (digit < 0) continue
            if (held < 0) held = digit else { out.write(held * 16 + digit); held = -1 }
        }
        at++
        if (held >= 0) out.write(held * 16)
        return Text(out.toByteArray())
    }

    private fun string(): Text {
        at++
        val out = ByteArrayOutputStream()
        var depth = 1
        while (at < data.size) {
            var c = peek()
            at++
            when (c) {
                '('.code -> depth++
                ')'.code -> if (--depth == 0) return Text(out.toByteArray())
                13 -> { if (peek() == 10) at++; c = 10 }
                '\\'.code -> {
                    c = peek()
                    at++
                    when (c) {
                        'n'.code -> c = 10
                        'r'.code -> c = 13
                        't'.code -> c = 9
                        'b'.code -> c = 8
                        'f'.code -> c = 12
                        13 -> { if (peek() == 10) at++; continue }
                        10 -> continue
                        in OCTAL -> {
                            c -= 48
                            repeat(2) { if (peek() in OCTAL) { c = c * 8 + peek() - 48; at++ } }
                        }
                    }
                }
            }
            out.write(c)
        }
        return Text(out.toByteArray())
    }

    /** A picture written straight into the page: its bytes aren't instructions, so step over them. */
    private fun skipPicture() {
        while (at < data.size) {
            skipBlank()
            if (at >= data.size) return
            val item = next()
            if (item is Keyword && item.text == "ID") break
        }
        at++
        while (at < data.size) {
            if (peek() == 'E'.code && peek(1) == 'I'.code && blank(peek(-1)) && (peek(2) == -1 || blank(peek(2))) &&
                (2..12).all { val c = peek(it); c == -1 || blank(c) || c in 32..126 }
            ) { at += 2; return }
            at++
        }
    }

    companion object {
        private val DIGITS = '0'.code..'9'.code
        private val OCTAL = '0'.code..'7'.code
        private fun blank(c: Int) = c == 32 || c == 10 || c == 13 || c == 9 || c == 12 || c == 0
        private fun delimiter(c: Int) = c == '('.code || c == ')'.code || c == '<'.code || c == '>'.code || c == '['.code || c == ']'.code ||
            c == '{'.code || c == '}'.code || c == '/'.code || c == '%'.code
    }
}
