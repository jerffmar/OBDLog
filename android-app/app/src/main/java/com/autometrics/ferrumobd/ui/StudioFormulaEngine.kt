package com.autometrics.ferrumobd.ui

import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Zero-allocation bytecode RPN compiler & evaluator for Studio `calculated_fields`.
 * Supports PID_* (mapped directly to [TelemetrySnapshot.slots]), CALC_* references,
 * arithmetic (`+ - * /`), comparisons (`== != < <= > >=`), and functions
 * (`min`, `max`, `abs`, `clamp`, `if`, `round`, `sqrt`).
 */
class CompiledStudioFormula(
    private val ops: IntArray,
    private val args: FloatArray,
    private val idArgs: Array<String?>,
) {
    fun evaluate(snapshot: TelemetrySnapshot, calcValues: Map<String, Float>, stack: FloatArray): Float {
        var sp = 0
        for (i in ops.indices) {
            when (ops[i]) {
                OP_CONST -> if (sp < stack.size) stack[sp++] = args[i]
                OP_PID -> {
                    val slotIdx = args[i].toInt()
                    val v = snapshot.slot(slotIdx)
                    if (sp < stack.size) stack[sp++] = if (v.isFinite()) v else Float.NaN
                }
                OP_CALC -> {
                    val v = calcValues[idArgs[i]] ?: Float.NaN
                    if (sp < stack.size) stack[sp++] = v
                }
                OP_ADD -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] += b }
                OP_SUB -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] -= b }
                OP_MUL -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] *= b }
                OP_DIV -> if (sp >= 2) {
                    val b = stack[--sp]
                    stack[sp - 1] = if (b == 0f) Float.NaN else stack[sp - 1] / b
                }
                OP_GT -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] > b) 1f else 0f }
                OP_GE -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] >= b) 1f else 0f }
                OP_LT -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] < b) 1f else 0f }
                OP_LE -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] <= b) 1f else 0f }
                OP_EQ -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] == b) 1f else 0f }
                OP_NE -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] != b) 1f else 0f }
                OP_ABS -> if (sp >= 1) stack[sp - 1] = abs(stack[sp - 1])
                OP_ROUND -> if (sp >= 1) stack[sp - 1] = round(stack[sp - 1])
                OP_SQRT -> if (sp >= 1) stack[sp - 1] = if (stack[sp - 1] >= 0f) sqrt(stack[sp - 1]) else Float.NaN
                OP_MIN -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = minOf(stack[sp - 1], b) }
                OP_MAX -> if (sp >= 2) { val b = stack[--sp]; stack[sp - 1] = maxOf(stack[sp - 1], b) }
                OP_CLAMP -> if (sp >= 3) {
                    val hi = stack[--sp]
                    val lo = stack[--sp]
                    stack[sp - 1] = stack[sp - 1].coerceIn(lo, hi)
                }
                OP_IF -> if (sp >= 3) {
                    val els = stack[--sp]
                    val thn = stack[--sp]
                    val cond = stack[--sp]
                    stack[sp++] = if (cond != 0f && cond.isFinite()) thn else els
                }
            }
        }
        return if (sp > 0) stack[sp - 1] else Float.NaN
    }

    companion object {
        const val OP_CONST = 1
        const val OP_PID = 2
        const val OP_CALC = 3
        const val OP_ADD = 10
        const val OP_SUB = 11
        const val OP_MUL = 12
        const val OP_DIV = 13
        const val OP_GT = 20
        const val OP_GE = 21
        const val OP_LT = 22
        const val OP_LE = 23
        const val OP_EQ = 24
        const val OP_NE = 25
        const val OP_ABS = 30
        const val OP_ROUND = 31
        const val OP_SQRT = 32
        const val OP_MIN = 33
        const val OP_MAX = 34
        const val OP_CLAMP = 35
        const val OP_IF = 36
    }
}

object StudioFormulaEngine {
    fun pidSlotIndex(pidId: String): Int? = when (pidId.uppercase()) {
        "PID_010C" -> TelemetrySnapshot.SLOT_RPM
        "PID_010D" -> TelemetrySnapshot.SLOT_SPEED_KMH
        "PID_0105" -> TelemetrySnapshot.SLOT_COOLANT_C
        "PID_010B" -> TelemetrySnapshot.SLOT_MAP_KPA
        "PID_010F" -> TelemetrySnapshot.SLOT_IAT_C
        "PID_0111" -> TelemetrySnapshot.SLOT_TPS_PCT
        "PID_0104" -> TelemetrySnapshot.SLOT_ENGINE_LOAD_PCT
        "PID_010E" -> TelemetrySnapshot.SLOT_TIMING_ADV_DEG
        "PID_0110" -> TelemetrySnapshot.SLOT_MAF_GPS
        "PID_0142" -> TelemetrySnapshot.SLOT_BATTERY_VOLTS
        "PID_0106" -> TelemetrySnapshot.SLOT_STFT_PCT
        "PID_0107" -> TelemetrySnapshot.SLOT_LTFT_PCT
        "PID_012F" -> TelemetrySnapshot.SLOT_FUEL_LEVEL_PCT
        "PID_0152" -> TelemetrySnapshot.SLOT_ETHANOL_PCT
        "PID_FUEL_LPH" -> TelemetrySnapshot.SLOT_FUEL_RATE_LPH
        "PID_INSTANT_KML" -> TelemetrySnapshot.SLOT_INSTANT_KML
        "PID_AVG_KML" -> TelemetrySnapshot.SLOT_AVG_TRIP_KML
        "PID_TRIP_DIST" -> TelemetrySnapshot.SLOT_TRIP_DIST_KM
        "PID_ENGINE_TIME" -> TelemetrySnapshot.SLOT_ENGINE_RUN_TIME_S
        else -> null
    }

    fun readValue(sourceId: String, snapshot: TelemetrySnapshot, calcValues: Map<String, Float>): Float {
        pidSlotIndex(sourceId)?.let { return snapshot.slot(it) }
        return calcValues[sourceId] ?: Float.NaN
    }

    fun compile(expr: String): CompiledStudioFormula? {
        val parser = Parser(expr.trim())
        if (!parser.parseCmp()) return null
        parser.skipWs()
        if (parser.pos != parser.src.length) return null
        return CompiledStudioFormula(
            parser.ops.toIntArray(),
            parser.args.toFloatArray(),
            parser.idArgs.toTypedArray(),
        )
    }

    private class Parser(val src: String) {
        val ops = mutableListOf<Int>()
        val args = mutableListOf<Float>()
        val idArgs = mutableListOf<String?>()
        var pos = 0

        fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun emit(op: Int, arg: Float = 0f, idArg: String? = null) {
            ops.add(op); args.add(arg); idArgs.add(idArg)
        }

        private fun parsePrimary(): Boolean {
            skipWs()
            if (pos >= src.length) return false
            val c = src[pos]
            if (c == '(') {
                pos++
                if (!parseCmp()) return false
                skipWs()
                if (pos >= src.length || src[pos] != ')') return false
                pos++
                return true
            }
            if (c == '-' || c.isDigit() || c == '.') {
                val start = pos
                if (c == '-') pos++
                while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
                val v = src.substring(start, pos).toFloatOrNull() ?: return false
                emit(CompiledStudioFormula.OP_CONST, v)
                return true
            }
            if (c.isLetter() || c == '_') {
                val start = pos
                while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_')) pos++
                val ident = src.substring(start, pos)
                skipWs()
                if (pos < src.length && src[pos] == '(') {
                    pos++
                    val argc = parseArgs()
                    if (argc < 0) return false
                    when (ident.lowercase()) {
                        "abs" -> if (argc == 1) emit(CompiledStudioFormula.OP_ABS) else return false
                        "round" -> if (argc == 1) emit(CompiledStudioFormula.OP_ROUND) else return false
                        "sqrt" -> if (argc == 1) emit(CompiledStudioFormula.OP_SQRT) else return false
                        "min" -> if (argc == 2) emit(CompiledStudioFormula.OP_MIN) else return false
                        "max" -> if (argc == 2) emit(CompiledStudioFormula.OP_MAX) else return false
                        "clamp" -> if (argc == 3) emit(CompiledStudioFormula.OP_CLAMP) else return false
                        "if" -> if (argc == 3) emit(CompiledStudioFormula.OP_IF) else return false
                        else -> return false
                    }
                    return true
                }
                val slot = pidSlotIndex(ident)
                if (slot != null) {
                    emit(CompiledStudioFormula.OP_PID, slot.toFloat())
                    return true
                }
                if (ident.startsWith("CALC_")) {
                    emit(CompiledStudioFormula.OP_CALC, 0f, ident)
                    return true
                }
                return false
            }
            return false
        }

        private fun parseMul(): Boolean {
            if (!parsePrimary()) return false
            while (true) {
                skipWs()
                if (pos >= src.length) break
                val op = when (src[pos]) {
                    '*' -> CompiledStudioFormula.OP_MUL
                    '/' -> CompiledStudioFormula.OP_DIV
                    else -> break
                }
                pos++
                if (!parsePrimary()) return false
                emit(op)
            }
            return true
        }

        private fun parseAdd(): Boolean {
            if (!parseMul()) return false
            while (true) {
                skipWs()
                if (pos >= src.length) break
                val op = when (src[pos]) {
                    '+' -> CompiledStudioFormula.OP_ADD
                    '-' -> CompiledStudioFormula.OP_SUB
                    else -> break
                }
                pos++
                if (!parseMul()) return false
                emit(op)
            }
            return true
        }

        fun parseCmp(): Boolean {
            if (!parseAdd()) return false
            skipWs()
            if (pos >= src.length) return true
            val op = when {
                src.startsWith(">=", pos) -> { pos += 2; CompiledStudioFormula.OP_GE }
                src.startsWith("<=", pos) -> { pos += 2; CompiledStudioFormula.OP_LE }
                src.startsWith("==", pos) -> { pos += 2; CompiledStudioFormula.OP_EQ }
                src.startsWith("!=", pos) -> { pos += 2; CompiledStudioFormula.OP_NE }
                src[pos] == '>' -> { pos += 1; CompiledStudioFormula.OP_GT }
                src[pos] == '<' -> { pos += 1; CompiledStudioFormula.OP_LT }
                else -> return true
            }
            if (!parseAdd()) return false
            emit(op)
            return true
        }

        private fun parseArgs(): Int {
            skipWs()
            if (pos < src.length && src[pos] == ')') { pos++; return 0 }
            var count = 0
            while (true) {
                if (!parseCmp()) return -1
                count++
                skipWs()
                if (pos >= src.length) return -1
                if (src[pos] == ')') { pos++; return count }
                if (src[pos] == ',') { pos++; continue }
                return -1
            }
        }
    }
}
