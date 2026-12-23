package com.riyadm.flowrivo.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.*
import kotlin.random.Random

/** Small arithmetic evaluator for "do maths" fields. Comparisons and logic give 1 or 0, and a variable that isn't set counts as 0. */
object Maths {
    class MathError(message: String) : IllegalArgumentException(message)

    fun eval(expr: String): Double = Parser(expr).run {
        val v = expression()
        skip()
        if (pos < src.length) throw MathError("Unexpected '${src[pos]}' in \"$expr\"")
        v
    }

    fun evalOrNull(expr: String): Double? = runCatching { eval(expr) }.getOrNull()?.takeIf { it.isFinite() }

    fun format(v: Double, maxDigits: Int = 3): String {
        if (v.isNaN()) return "NaN"
        if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
        val s = BigDecimal(v).setScale(maxDigits.coerceIn(0, 15), RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return if (s == "-0") "0" else s
    }

    private val UNSET = Regex("%+[A-Za-z][A-Za-z0-9_]*(?:\\([^()]*\\))?")

    /** Nothing but the name of a variable that isn't set. In a sum that's 0, but a field that needs a number should say so. */
    fun isUnset(text: String) = UNSET.matches(text.trim())

    private class Parser(val src: String) {
        var pos = 0
        fun skip() { while (pos < src.length && src[pos].isWhitespace()) pos++ }
        fun eat(s: String): Boolean {
            skip()
            if (!src.startsWith(s, pos)) return false
            pos += s.length
            return true
        }
        private fun b(v: Boolean) = if (v) 1.0 else 0.0

        fun expression(): Double = or()
        private fun or(): Double { var v = and(); while (eat("||")) { val r = and(); v = b(v != 0.0 || r != 0.0) }; return v }
        private fun and(): Double { var v = cmp(); while (eat("&&")) { val r = cmp(); v = b(v != 0.0 && r != 0.0) }; return v }
        private fun cmp(): Double {
            val v = add()
            return when {
                eat("==") -> b(v == add()); eat("!=") -> b(v != add())
                eat("<=") -> b(v <= add()); eat(">=") -> b(v >= add())
                eat("<") -> b(v < add()); eat(">") -> b(v > add())
                else -> v
            }
        }
        private fun add(): Double {
            var v = mul()
            while (true) v = when { eat("+") -> v + mul(); eat("-") -> v - mul(); else -> return v }
        }
        private fun mul(): Double {
            var v = unary()
            while (true) v = when {
                eat("*") -> v * unary()
                eat("/") -> { val d = unary(); if (d == 0.0) throw MathError("Division by zero"); v / d }
                eat("%") -> v % unary()
                else -> return v
            }
        }
        private var depth = 0
        private fun unary(): Double {
            // Every bracket, sign and power passes through here, so this is the one place to stop runaway nesting.
            if (++depth > 200) throw MathError("That sum is nested too deeply")
            val v = when {
                eat("-") -> -unary()
                eat("+") -> unary()
                peekNot() -> { pos++; b(unary() == 0.0) }
                else -> power()
            }
            depth--
            return v
        }
        private fun peekNot(): Boolean { skip(); return pos < src.length && src[pos] == '!' && src.getOrNull(pos + 1) != '=' }
        private fun power(): Double { val v = atom(); return if (eat("^")) v.pow(unary()) else v }

        private fun atom(): Double {
            skip()
            if (pos >= src.length) throw MathError("Expression ends early: \"$src\"")
            if (eat("(")) { val v = expression(); if (!eat(")")) throw MathError("Missing ) in \"$src\""); return v }
            val c = src[pos]
            // Where a value belongs, % can only start the name of a variable that had nothing to put in its place.
            if (c == '%') { val m = UNSET.matchAt(src, pos) ?: throw MathError("Unexpected '%' in \"$src\""); pos += m.value.length; return 0.0 }
            if (c.isDigit() || c == '.') {
                val m = Regex("0[xX][0-9a-fA-F]+|\\d*\\.?\\d+(?:[eE][+-]?\\d+)?|\\d+\\.").matchAt(src, pos) ?: throw MathError("Bad number in \"$src\"")
                pos += m.value.length
                return if (m.value.startsWith("0x", true)) m.value.drop(2).toLong(16).toDouble() else m.value.toDouble()
            }
            if (c.isLetter()) {
                val start = pos
                while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_')) pos++
                val name = src.substring(start, pos)
                if (!eat("(")) return constant(name)
                val args = ArrayList<Double>()
                if (!eat(")")) {
                    do args += expression() while (eat(","))
                    if (!eat(")")) throw MathError("Missing ) after $name")
                }
                return call(name, args)
            }
            throw MathError("Unexpected '$c' in \"$src\"")
        }

        private fun constant(n: String) = when (n.lowercase()) {
            "pi" -> PI; "e" -> E; "true" -> 1.0; "false" -> 0.0; "phi" -> (1 + sqrt(5.0)) / 2; "eul" -> 0.5772156649015329; "ln2" -> ln(2.0); "ln10" -> ln(10.0); "log2e" -> 1 / ln(2.0); "log10e" -> 1 / ln(10.0)
            else -> throw MathError("\"$n\" isn't a number")
        }

        private fun call(name: String, a: List<Double>): Double {
            fun one() = a.singleOrNull() ?: throw MathError("$name takes one value")
            fun two() = if (a.size == 2) a[0] to a[1] else throw MathError("$name takes two values")
            return when (name.lowercase()) {
                "abs" -> abs(one()); "ceil" -> ceil(one()); "floor" -> floor(one())
                "round" -> if (a.size == 2) { val f = 10.0.pow(a[1]); floor(a[0] * f + 0.5) / f } else floor(one() + 0.5)
                "int", "trunc" -> truncate(one()); "sign", "signum" -> sign(one()); "roundhe" -> Math.rint(one())
                "sqrt" -> sqrt(one()); "cbrt" -> cbrt(one()); "exp" -> exp(one()); "expm1" -> expm1(one())
                "ln", "log" -> if (a.size == 2) log(a[0], a[1]) else ln(one()); "log10" -> log10(one()); "log2" -> log2(one()); "log1p" -> ln1p(one())
                "sin" -> sin(one()); "cos" -> cos(one()); "tan" -> tan(one())
                "asin" -> asin(one()); "acos" -> acos(one())
                "atan" -> if (a.size == 2) atan2(a[0], a[1]) else atan(one()); "atan2" -> two().let { atan2(it.first, it.second) }
                "sinh" -> sinh(one()); "cosh" -> cosh(one()); "tanh" -> tanh(one())
                "todegrees", "todeg", "deg" -> Math.toDegrees(one()); "toradians", "torad", "rad" -> Math.toRadians(one())
                "pow" -> two().let { it.first.pow(it.second) }; "hypot" -> two().let { hypot(it.first, it.second) }
                "min" -> a.minOrNull() ?: throw MathError("min needs a value")
                "max" -> a.maxOrNull() ?: throw MathError("max needs a value")
                "avg" -> if (a.isEmpty()) throw MathError("avg needs a value") else a.average()
                "sum" -> a.sum()
                "clamp" -> if (a.size == 3) a[0].coerceIn(a[1], a[2]) else throw MathError("clamp takes value, low, high")
                "rand", "random" -> when (a.size) { 0 -> Random.nextDouble(); 1 -> Random.nextDouble() * a[0]; else -> a[0] + Random.nextDouble() * (a[1] - a[0]) }
                "nextup" -> one().nextUp(); "ulp" -> one().ulp; "getexp" -> Math.getExponent(one()).toDouble()
                "if" -> if (a.size == 3) (if (a[0] != 0.0) a[1] else a[2]) else throw MathError("if takes test, yes, no")
                else -> throw MathError("There's no function called $name")
            }
        }
    }
}
