package macro.engine

private val reference = Regex("""\x24([A-Za-z_]\w*)""")
private val condition = Regex("""(\S+?)\s*(<=|>=|==|!=|<>|=|<|>)\s*(\S+)""")

private val operandSymbol = Regex("""\b[A-Z_]\w*\b""")

/** Выполняет директивы и накапливает результат и значения переменных одного сеанса. */
internal class Expansion {
    private val variables = mutableMapOf<String, Int>()
    private val output = mutableListOf<String>()
    private val labelAllocator = LabelAllocator()
    private var expandedSteps = 0

    fun reserveSourceLabels(lines: List<Line>) = labelAllocator.reserveSourceLabels(lines)

    fun result(): String = output.joinToString("\n")

    fun globals(): List<VariableSnapshot> = variables.map { (name, value) -> VariableSnapshot(name, value) }

    fun process(
        line: Line,
        macro: Definition?,
    ): Sequence<ProcessingEvent> =
        sequence {
            if (macro == null) {
                if (line.op in setOf("VAR", "SET", "INC", "DEC")) {
                    change(line, emptyMap())
                } else {
                    emit(line, emptyMap(), emptyMap())
                }
                yield(LineProcessed(line.number))
                return@sequence
            }
            val args = bindings(line, line.words.drop(1))
            if (!macro.params.keys.containsAll(args.keys)) line.fail("Неизвестный параметр")
            val labels = labelAllocator.forExpansion(line.op, macro.body)
            val jumps = macro.jumps
            val params = macro.params + args
            yield(LineProcessed(line.number))
            var pc = 0
            while (pc < macro.body.size) {
                val item = macro.body[pc]
                if (++expandedSteps > 100000) item.fail("Превышен предел шагов раскрытия")
                pc =
                    when (item.op) {
                        "IF" -> {
                            if (test(item, params)) pc + 1 else jumps.getValue(pc) + 1
                        }

                        "ELSE" -> {
                            jumps.getValue(pc) + 1
                        }

                        "ENDIF" -> {
                            pc + 1
                        }

                        "VAR", "SET", "INC", "DEC" -> {
                            change(item, params)
                            pc + 1
                        }

                        else -> {
                            emit(item, params, labels)
                            pc + 1
                        }
                    }
                yield(LineProcessed(item.number))
            }
        }

    private fun value(
        text: String,
        params: Map<String, String>,
        line: Line,
    ): String =
        reference.replace(text) { match ->
            val key = match.groupValues[1]
            params[key] ?: variables[key]?.toString() ?: line.fail("Неизвестное имя $key")
        }

    private fun number(
        token: String,
        params: Map<String, String>,
        line: Line,
    ): Int {
        val resolved = value(token, params, line)
        return variables[resolved] ?: resolved.toIntOrNull() ?: line.fail("Ожидается целое число")
    }

    private fun test(
        line: Line,
        params: Map<String, String>,
    ): Boolean {
        val match = condition.matchEntire(line.code.removePrefix(line.op).trim()) ?: line.fail("Ошибка сравнения")
        val (left, op, right) = match.destructured
        val a = number(left, params, line)
        val b = number(right, params, line)
        return when (op) {
            "<" -> a < b
            ">" -> a > b
            "<=" -> a <= b
            ">=" -> a >= b
            "=", "==" -> a == b
            else -> a != b
        }
    }

    private fun change(
        line: Line,
        params: Map<String, String>,
    ) {
        val assign = line.op == "VAR" || line.op == "SET"
        if (line.words.size != (if (assign) 3 else 2)) line.fail("Ошибка числа операндов")
        val key = line.words[1]
        if (!identifier.matches(key)) line.fail("Ошибка имени")
        if (line.op != "VAR" && key !in variables) line.fail("Необъявленная переменная")
        variables[key] =
            if (assign) {
                number(line.words[2], params, line)
            } else {
                variables.getValue(key) + (if (line.op == "INC") 1 else -1)
            }
    }

    private fun emit(
        line: Line,
        params: Map<String, String>,
        labels: Map<String, String>,
    ) {
        val command = line.command
        val words = line.commandWords
        if (words.first() !in instructions && words.getOrNull(1) != "START") {
            line.fail("Неизвестная команда или недопустимый макровызов")
        }
        val result = value(command, params, line)
        val startAt =
            when {
                words.first() == "START" -> 0
                words.getOrNull(1) == "START" -> 1
                else -> -1
            }
        if (startAt >= 0) {
            val operands = words.drop(startAt + 1)
            if (operands.size > 1 || operands.any { (it.toIntOrNull() ?: -1) < 0 }) {
                line.fail("Неверный операнд START")
            }
        }
        val mnemonic = result.takeWhile { !it.isWhitespace() }
        val rewritten = mnemonic + operandSymbol.replace(result.drop(mnemonic.length)) { labels[it.value] ?: it.value }
        val prefix = line.label?.let { (labels[it] ?: it) + ": " }.orEmpty()
        output.add(prefix + rewritten)
    }
}
