package macro.engine

/** Распознаёт ссылку на параметр или глобальную переменную после знака доллара. */
private val reference = Regex("""$LITERAL|\x24([A-Za-z_]\w*)""")

/** Находит имена, которые можно заменить в операндах выходной команды. */
private val operandSymbol = Regex("""$LITERAL|\b[A-Z_]\w*\b""")

/** Выполняет директивы и накапливает результат и значения переменных одного сеанса. */
internal class Expansion {
    /** Значения глобальных переменных текущего сеанса. */
    private data class Variable(
        val declaration: Int,
        val value: Int?,
    )

    private val variables = mutableMapOf<String, Variable>()

    private fun checkParams(
        macro: Definition,
        line: Line,
    ) {
        for (name in macro.params.keys) {
            if (name in variables) line.fail("Параметр $name совпадает с переменной")
        }
    }

    private fun readVariable(
        name: String,
        line: Line,
    ): Int {
        val variable = variables[name] ?: line.fail("Неизвестное имя $name")
        return variable.value ?: line.fail("Переменной $name не присвоено значение")
    }

    /** Фрагменты команд и ссылки на метки в порядке выдачи. */
    private val output = mutableListOf<OutputPart>()

    /** Резервирует имена на протяжении всего сеанса. */
    private val labelAllocator = LabelAllocator()

    /** Суммарное число выполненных шагов внутри раскрываемых макросов. */
    private var expandedSteps = 0

    /**
     * Резервирует имена на первом проходе.
     *
     * @param line очередная строка исходника.
     * @param topLevel находится ли строка вне тела макроса.
     */
    fun reserveSourceLabels(
        line: Line,
        topLevel: Boolean,
    ) = labelAllocator.reserveSourceLabels(line, topLevel)

    private val globalsDeclared = mutableSetOf<String>()
    private val references = mutableMapOf<LocalLabel, Line>()

    /** Проверяем после всего вызова, чтобы разрешить переход вперёд. */
    private fun validateTargets() {
        for ((target, source) in references) {
            if (!target.defined) source.fail("Не определена локальная метка ${target.text} в выбранной ветви")
        }
        references.clear()
    }

    /** Возвращает накопленный вывод со строками, разделёнными LF. */
    fun result(): String = output.joinToString("") { it.text }

    /** Возвращает снимок текущих значений глобальных переменных. */
    fun globals(): List<VariableSnapshot> = variables.map { (name, value) -> VariableSnapshot(name, value.value) }

    /**
     * Обрабатывает обычную строку либо раскрывает связанный с ней макрос.
     *
     * @param line команда или вызов в основной программе.
     * @param macro найденное определение либо null для обычной строки.
     * @return ленивые события исполнения с позициями исходника.
     * @throws IllegalStateException при ошибке макроязыка, обнаруженной при итерации.
     */
    fun process(
        line: Line,
        macro: Definition?,
    ): Sequence<ProcessingEvent> =
        sequence {
            if (macro == null) {
                if (line.op in variableDirectives) {
                    change(line, emptyMap())
                } else {
                    emit(line, emptyMap(), emptyMap())
                }
                yield(LineProcessed(line.number))
                return@sequence
            }
            checkParams(macro, line)
            val args = bindings(line, line.words.drop(1))
            if (!macro.params.keys.containsAll(args.keys)) line.fail("Неизвестный параметр")
            // Фиксируем значения до первого шага тела. Переопределённые умолчания не вычисляются.
            val params =
                macro.params.mapValues { (name, default) ->
                    val raw = args[name] ?: default
                    if (raw.isEmpty()) line.fail("Не задан обязательный параметр $name для макроса ${line.op}")
                    value(raw, emptyMap(), line)
                }
            val labels = labelAllocator.forExpansion(line.op, macro.labels)
            val jumps = macro.jumps
            yield(LineProcessed(line.number))
            var pc = 0
            while (pc < macro.body.size) {
                val item = macro.body[pc]
                if (++expandedSteps > 100000) item.fail("Превышен предел шагов раскрытия")
                pc =
                    when (item.op) {
                        "IF" -> {
                            if (test(item, params, macro.conditions.getValue(pc))) pc + 1 else jumps.getValue(pc) + 1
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
            validateTargets()
        }

    /**
     * Выполняет текстовые подстановки. Содержимое кавычек сохраняется.
     *
     * @param text текст с подстановками.
     * @param params действующие параметры раскрытия.
     * @param line строка для диагностики.
     * @return текст после замены ссылок.
     * @throws IllegalStateException если имя ссылки неизвестно.
     */
    private fun value(
        text: String,
        params: Map<String, String>,
        line: Line,
    ): String =
        reference.replace(text) { match ->
            val key = match.groups[1]?.value ?: return@replace match.value
            params[key] ?: readVariable(key, line).toString()
        }

    /**
     * Разрешает операнд в целочисленное значение.
     *
     * @param token литерал, имя переменной или текст с подстановкой.
     * @param params действующие параметры раскрытия.
     * @param line строка для диагностики.
     * @return значение переменной или целое число из операнда.
     * @throws IllegalStateException если операнд не разрешается в целое число.
     */
    private fun number(
        token: String,
        params: Map<String, String>,
        line: Line,
    ): Int {
        val resolved = params[token] ?: value(token, params, line)
        if (resolved in variables) return readVariable(resolved, line)
        return resolved.toIntOrNull() ?: line.fail("Ожидается целое число")
    }

    /**
     * Вычисляет условие директивы с двумя числовыми операндами.
     *
     * @param line строка условной директивы.
     * @param params действующие параметры раскрытия.
     * @param comparison разобранное при чтении тела условие.
     * @return признак истинности заданного сравнения.
     * @throws IllegalStateException если условие или его операнды некорректны.
     */
    private fun test(
        line: Line,
        params: Map<String, String>,
        comparison: Comparison,
    ): Boolean {
        val (left, op, right) = comparison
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

    /**
     * Выполняет VAR, SET, INC или DEC и обновляет таблицу переменных.
     *
     * @param line директива изменения переменной.
     * @param params действующие параметры раскрытия.
     * @throws IllegalStateException если операнды некорректны или переменная не объявлена.
     */
    private fun change(
        line: Line,
        params: Map<String, String>,
    ) {
        val key = line.words[1]
        val previous = variables[key]
        if (line.op == "VAR") {
            // Одна строка VAR может исполняться снова при каждом новом вызове макроса.
            if (previous != null && previous.declaration != line.number) {
                line.fail("Повторное объявление переменной $key")
            }
            val initial = line.words.getOrNull(2)?.let { number(it, params, line) }
            variables[key] = Variable(line.number, initial)
            return
        }
        if (previous == null) line.fail("Необъявленная переменная $key")
        val next =
            if (line.op == "SET") {
                number(line.words[2], params, line)
            } else {
                val current = readVariable(key, line)
                val increment = line.op == "INC"
                if ((increment && current == Int.MAX_VALUE) || (!increment && current == Int.MIN_VALUE)) {
                    line.fail("Переполнение Int32 при " + line.op)
                }
                current + (if (increment) 1 else -1)
            }
        variables[key] = previous.copy(value = next)
    }

    /**
     * Проверяет обычную команду и добавляет выходную строку после подстановок.
     *
     * @param line команда для выходного текста.
     * @param params действующие параметры раскрытия.
     * @param labels соответствия исходных и выделенных имён меток.
     * @throws IllegalStateException если команда, её подстановка или адрес START недопустимы.
     */
    private fun emit(
        line: Line,
        params: Map<String, String>,
        labels: Map<String, LocalLabel>,
    ) {
        val command = line.command
        val words = line.commandWords
        if (words.first() !in instructions && !line.isStart) {
            line.fail("Команда ${line.mnemonic} не поддерживается или макрос не определён")
        }
        val result = value(command, params, line)
        if (line.mnemonic == "BYTE" && result != command) {
            for (field in line.words) {
                if ('$' in field) line.checkByteField(value(field, params, line))
            }
        }
        if (line.isStart) {
            val operands = words.drop(if (words.first() == "START") 1 else 2)
            if (operands.size > 1 || operands.any { (it.toIntOrNull() ?: -1) < 0 }) {
                line.fail("Неверный операнд START")
            }
        }
        if (output.isNotEmpty()) output.add(Plain("\n"))
        line.label?.let { name ->
            val local = labels[name]
            if (local == null) {
                if (!globalsDeclared.add(name)) line.fail("Повтор метки $name")
                labelAllocator.reserve(name)
                output.add(Plain(name))
            } else {
                if (local.defined) line.fail("Повтор метки ${local.text}")
                local.defined = true
                output.add(local)
            }
            output.add(Plain(": "))
        }
        var from = 0
        val start = result.takeWhile { !it.isWhitespace() }.length
        for (symbol in operandSymbol.findAll(result, start)) {
            if (!identifier.matches(symbol.value)) continue
            val target = labels[symbol.value]
            if (target == null) {
                labelAllocator.reserve(symbol.value)
                continue
            }
            output.add(Plain(result.substring(from, symbol.range.first)))
            output.add(target)
            references.putIfAbsent(target, line)
            from = symbol.range.last + 1
        }
        output.add(Plain(result.substring(from)))
    }
}
