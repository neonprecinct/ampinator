// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A small subset of the AVS/MilkDrop expression language (EEL): assignments,
 * arithmetic, comparisons, and the usual math functions. Enough to run the
 * init / frame / beat / point sections of a Superscope.
 */
class Eel {
    val vars = HashMap<String, Double>()

    init {
        vars["\$PI"] = PI
        vars["\$E"] = kotlin.math.E
    }

    fun reset() {
        val pi = vars["\$PI"] ?: PI
        val e = vars["\$E"] ?: kotlin.math.E
        vars.clear()
        vars["\$PI"] = pi
        vars["\$E"] = e
    }

    fun run(source: String) {
        if (source.isBlank()) return
        val stripped = source.replace(COMMENT, "")
        for (raw in stripped.split(';', '\n')) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val eq = assignmentAt(line)
            if (eq < 0) {
                eval(line)
            } else {
                val name = line.substring(0, eq).trim()
                vars[name] = eval(line.substring(eq + 1))
            }
        }
    }

    fun eval(input: String): Double = Parser(input.trim(), vars).parse()

    private fun assignmentAt(line: String): Int {
        var depth = 0
        for (i in line.indices) {
            when (line[i]) {
                '(' -> depth++
                ')' -> depth--
                '=' -> if (depth == 0 && (i == 0 || line[i - 1] !in "!<>=") && (i + 1 >= line.length || line[i + 1] != '=')) return i
            }
        }
        return -1
    }

    private class Parser(private val s: String, private val vars: Map<String, Double>) {
        private var i = 0

        fun parse(): Double {
            val v = parseAdd()
            skip()
            return v
        }

        private fun parseAdd(): Double {
            var v = parseMul()
            while (true) {
                skip()
                when {
                    take('+') -> v += parseMul()
                    take('-') -> v -= parseMul()
                    else -> return v
                }
            }
        }

        private fun parseMul(): Double {
            var v = parseUnary()
            while (true) {
                skip()
                when {
                    take('*') -> v *= parseUnary()
                    take('/') -> {
                        val d = parseUnary()
                        v = if (d == 0.0) 0.0 else v / d
                    }
                    take('%') -> {
                        val d = parseUnary()
                        v = if (d == 0.0) 0.0 else v % d
                    }
                    else -> return v
                }
            }
        }

        private fun parseUnary(): Double {
            skip()
            if (take('-')) return -parseUnary()
            if (take('+')) return parseUnary()
            if (take('(')) {
                val v = parseAdd()
                skip()
                take(')')
                return maybeCallCompare(v)
            }
            if (i < s.length && (s[i].isLetter() || s[i] == '$' || s[i] == '_')) {
                val name = readIdent()
                skip()
                if (take('(')) {
                    val args = ArrayList<Double>()
                    skip()
                    if (!peek(')')) {
                        do {
                            args += parseAdd()
                            skip()
                        } while (take(','))
                    }
                    take(')')
                    return call(name, args)
                }
                return vars[name] ?: 0.0
            }
            return readNumber()
        }

        private fun maybeCallCompare(v: Double) = v

        private fun call(name: String, args: List<Double>): Double {
            val a = args.getOrElse(0) { 0.0 }
            val b = args.getOrElse(1) { 0.0 }
            val c = args.getOrElse(2) { 0.0 }
            return when (name.lowercase()) {
                "sin" -> sin(a)
                "cos" -> cos(a)
                "tan" -> tan(a)
                "abs" -> abs(a)
                "sqr" -> a * a
                "sqrt" -> sqrt(abs(a))
                "pow" -> a.pow(b)
                "min" -> min(a, b)
                "max" -> max(a, b)
                "if" -> if (a != 0.0) b else c
                "above" -> if (a > b) 1.0 else 0.0
                "below" -> if (a < b) 1.0 else 0.0
                "equal" -> if (a == b) 1.0 else 0.0
                "sign" -> when {
                    a > 0 -> 1.0
                    a < 0 -> -1.0
                    else -> 0.0
                }
                "log" -> if (a > 0) ln(a) else 0.0
                "log10" -> if (a > 0) ln(a) / ln(10.0) else 0.0
                "exp" -> exp(a)
                "int", "floor" -> floor(a)
                "rand" -> kotlin.random.Random.nextDouble()
                else -> vars[name] ?: 0.0
            }
        }

        private fun readIdent(): String {
            val start = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '$' || s[i] == '_')) i++
            return s.substring(start, i)
        }

        private fun readNumber(): Double {
            skip()
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (start == i) return 0.0
            return s.substring(start, i).toDoubleOrNull() ?: 0.0
        }

        private fun skip() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun peek(c: Char) = i < s.length && s[i] == c

        private fun take(c: Char): Boolean {
            skip()
            if (i < s.length && s[i] == c) {
                i++
                return true
            }
            return false
        }
    }

    companion object {
        private val COMMENT = Regex("//[^\n]*")
    }
}
