package com.specktest.chat.domain.tools

class CalculatorEvaluationException(message: String) : Exception(message)

object CalculatorEvaluator {
    fun evaluate(expression: String): Double {
        if (expression.length > ToolLimits.MAX_EXPRESSION_LENGTH) {
            throw CalculatorEvaluationException("表达式过长")
        }
        if (expression.isBlank()) throw CalculatorEvaluationException("表达式为空")
        val parser = Parser(expression)
        val result = parser.parse()
        if (!result.isFinite()) throw CalculatorEvaluationException("计算结果超出范围")
        return result
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun parse(): Double {
            skipSpaces()
            if (index >= text.length) throw CalculatorEvaluationException("表达式为空")
            val value = parseExpression()
            skipSpaces()
            if (index != text.length) throw CalculatorEvaluationException("表达式不合法")
            return value
        }

        private fun parseExpression(): Double {
            var value = parseTerm()
            while (true) {
                skipSpaces()
                val op = peek() ?: break
                if (op != '+' && op != '-') break
                index++
                val right = parseTerm()
                value = if (op == '+') value + right else value - right
            }
            return value
        }

        private fun parseTerm(): Double {
            var value = parseFactor()
            while (true) {
                skipSpaces()
                val op = peek() ?: break
                if (op != '*' && op != '/') break
                index++
                val right = parseFactor()
                if (op == '*') {
                    value *= right
                } else {
                    if (right == 0.0) throw CalculatorEvaluationException("除数不能为 0")
                    value /= right
                }
            }
            return value
        }

        private fun parseFactor(): Double {
            skipSpaces()
            val c = peek() ?: throw CalculatorEvaluationException("表达式不完整")
            if (c == '+') {
                index++
                return parseFactor()
            }
            if (c == '-') {
                index++
                return -parseFactor()
            }
            if (c == '(') {
                index++
                val value = parseExpression()
                skipSpaces()
                if (peek() != ')') throw CalculatorEvaluationException("括号不匹配")
                index++
                return value
            }
            return parseNumber()
        }

        private fun parseNumber(): Double {
            skipSpaces()
            val start = index
            var hasDigits = false
            while (index < text.length && text[index].isDigit()) {
                hasDigits = true
                index++
            }
            if (index < text.length && text[index] == '.') {
                index++
                while (index < text.length && text[index].isDigit()) {
                    hasDigits = true
                    index++
                }
            }
            if (!hasDigits) throw CalculatorEvaluationException("表达式不合法")
            val raw = text.substring(start, index)
            if (index < text.length && (text[index].isLetter() || text[index] == '.')) {
                throw CalculatorEvaluationException("表达式不合法")
            }
            return raw.toDoubleOrNull() ?: throw CalculatorEvaluationException("数字不合法")
        }

        private fun skipSpaces() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        private fun peek(): Char? = if (index < text.length) text[index] else null
    }
}
