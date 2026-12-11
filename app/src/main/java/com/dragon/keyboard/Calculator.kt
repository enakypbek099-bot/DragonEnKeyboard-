package com.dragon.keyboard

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Калькулятор прямо в поле ввода (логика эталона QazaqBoard_Dragon_RGB.html: ev() + calc()).
 *
 * Берёт пример перед курсором (цифры, + - − * × / ÷ ( ) . , % и пробелы),
 * считает его и предлагает заменить пример на результат.
 *
 * Использование в DragonImeService (KeyboardView.Listener.onEquals):
 *
 *   val before = ic.getTextBeforeCursor(200, 0) ?: ""
 *   when (val r = Calculator.solve(before)) {
 *       is Calculator.Outcome.Success -> {
 *           ic.deleteSurroundingText(r.deleteBefore, 0)
 *           ic.commitText(r.insert, 1)
 *           onToast(r.toast)
 *       }
 *       is Calculator.Outcome.Failure -> onToast(r.message)
 *   }
 */
object Calculator {

    /** Результат попытки посчитать */
    sealed class Outcome {
        /**
         * @param deleteBefore сколько символов перед курсором удалить (пример + пробелы после него)
         * @param insert       что вставить на их место (результат + те же пробелы)
         * @param toast        подсказка вида "2+2 = 4"
         */
        class Success(val deleteBefore: Int, val insert: String, val toast: String) : Outcome()

        class Failure(val message: String) : Outcome()
    }

    const val MSG_NO_EXPRESSION = "Сначала набери пример"
    const val MSG_FAILED = "Не получилось посчитать"

    /** Защита от слишком длинных примеров и глубокой вложенности */
    private const val MAX_EXPR_LEN = 500
    private const val MAX_DEPTH = 100

    /** Хвост текста перед курсором, состоящий только из символов примера */
    private val TAIL = Regex("[\\d+\\-−*×/÷().,%\\s]+\\z")

    private class CalcException : Exception()

    // ------------------------------------------------------------------
    // Публичный API
    // ------------------------------------------------------------------

    /** Находит пример в конце [textBeforeCursor] и считает его */
    fun solve(textBeforeCursor: CharSequence): Outcome {
        val pre = textBeforeCursor.toString().takeLast(MAX_EXPR_LEN * 2)
        val match = TAIL.find(pre) ?: return Outcome.Failure(MSG_NO_EXPRESSION)

        val raw = match.value
        val expr = raw.trim()
        if (expr.isEmpty()) return Outcome.Failure(MSG_NO_EXPRESSION)
        if (expr.length > MAX_EXPR_LEN) return Outcome.Failure(MSG_FAILED)

        val value = evaluate(expr) ?: return Outcome.Failure(MSG_FAILED)
        val result = format(value)

        // Пробелы после примера остаются на месте: удаляем и вставляем их заново
        val trailing = raw.substring(raw.trimEnd().length)
        return Outcome.Success(
            deleteBefore = expr.length + trailing.length,
            insert = result + trailing,
            toast = "$expr = $result"
        )
    }

    /**
     * Считает выражение. Понимает + - − * × / ÷ скобки, унарный минус, % (деление на 100),
     * десятичную точку или запятую. Возвращает null, если выражение неверное
     * или результат не является конечным числом (деление на ноль).
     */
    fun evaluate(expression: String): Double? {
        val normalized = expression
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace(',', '.')
        return try {
            val v = Parser(normalized).parse()
            if (v.isFinite()) v else null
        } catch (e: CalcException) {
            null
        }
    }

    /** Округляет до 8 знаков, убирает лишние нули, десятичный разделитель - запятая */
    fun format(value: Double): String {
        val rounded = BigDecimal(value).setScale(8, RoundingMode.HALF_UP).stripTrailingZeros()
        return rounded.toPlainString().replace('.', ',')
    }

    // ------------------------------------------------------------------
    // Рекурсивный разбор: сложение -> умножение -> проценты -> число
    // ------------------------------------------------------------------

    private class Parser(private val s: String) {
        private var i = 0
        private var depth = 0

        fun parse(): Double {
            val v = addSub()
            skipSpaces()
            if (i < s.length) throw CalcException()
            return v
        }

        private fun skipSpaces() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun addSub(): Double {
            var v = mulDiv()
            while (true) {
                skipSpaces()
                if (i >= s.length) return v
                when (s[i]) {
                    '+' -> { i++; v += mulDiv() }
                    '-' -> { i++; v -= mulDiv() }
                    else -> return v
                }
            }
        }

        private fun mulDiv(): Double {
            var v = percent()
            while (true) {
                skipSpaces()
                if (i >= s.length) return v
                when (s[i]) {
                    '*' -> { i++; v *= percent() }
                    '/' -> { i++; v /= percent() }
                    else -> return v
                }
            }
        }

        /** Постфиксный % делит значение на 100 (можно несколько подряд) */
        private fun percent(): Double {
            var v = number()
            skipSpaces()
            while (i < s.length && s[i] == '%') {
                i++
                v /= 100.0
                skipSpaces()
            }
            return v
        }

        private fun number(): Double {
            if (++depth > MAX_DEPTH) throw CalcException()
            skipSpaces()
            if (i >= s.length) throw CalcException()

            val result: Double
            val c = s[i]
            when {
                c == '(' -> {
                    i++
                    val v = addSub()
                    skipSpaces()
                    if (i >= s.length || s[i] != ')') throw CalcException()
                    i++
                    result = v
                }
                c == '-' -> {
                    i++
                    result = -number()
                }
                c == '+' -> {
                    i++
                    result = number()
                }
                else -> {
                    val start = i
                    while (i < s.length && (s[i] in '0'..'9' || s[i] == '.')) i++
                    if (start == i) throw CalcException()
                    result = s.substring(start, i).toDoubleOrNull() ?: throw CalcException()
                }
            }
            depth--
            return result
        }
    }
}
