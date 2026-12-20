package macro.engine

/** Распознаёт ссылку на параметр или глобальную переменную после знака доллара. */
private val reference = Regex("""$LITERAL|\x24([A-Za-z_]\w*)""")

/** Выделяет два операнда и оператор отношения. */
private val condition = Regex("""(\S+?)\s*(<=|>=|==|!=|<>|=|<|>)\s*(\S+)""")

/** Находит имена, которые можно заменить в операндах выходной команды. */
private val operandSymbol = Regex("""$LITERAL|\b[A-Z_]\w*\b""")

/** Выполняет директивы и накапливает результат и значения переменных одного сеанса. */
internal class Expansion {
    /** Значения глобальных переменных текущего сеанса. */
    private val variables = mutableMapOf<String, Int>()

    /** Сформированные строки выходного текста. */
    private val output = mutableListOf<String>()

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

    private val emitted = mutableSetOf<String>()
    private val references = mutableMapOf<String, Line>()

    /** Проверяем после всего вызова, чтобы разрешить переход вперёд. */
    private fun validateTargets() {
        for ((target, source) in references) {
            if (target !in emitted) source.fail("Не определена локальная метка $target в выбранной ветви")
        }
        references.clear()
    }

    /** Возвращает накопленный вывод со строками, разделёнными LF. */
    fun result(): String = output.joinToString("\n")

    /** Возвращает снимок текущих значений глобальных переменных. */
    fun globals(): List<VariableSnapshot> = variables.map { (name, value) -> VariableSnapshot(name, value) }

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
            val labels = labelAllocator.forExpansion(line.op, macro.labels)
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
            validateTargets()
        }

    /**
     * Выполняет текстовые подстановки. Параметр имеет приоритет перед переменной.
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
            params[key] ?: variables[key]?.toString() ?: line.fail("Неизвестное имя $key")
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
        return variables[resolved] ?: resolved.toIntOrNull() ?: line.fail("Ожидается целое число")
    }

    /**
     * Вычисляет условие директивы с двумя числовыми операндами.
     *
     * @param line строка условной директивы.
     * @param params действующие параметры раскрытия.
     * @return признак истинности заданного сравнения.
     * @throws IllegalStateException если условие или его операнды некорректны.
     */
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
        val assign = line.op == "VAR" || line.op == "SET"
        if (line.words.size != (if (assign) 3 else 2)) line.fail("Ошибка числа операндов")
        val key = line.words[1]
        if (!identifier.matches(key)) line.fail("Ошибка имени")
        if (line.op != "VAR" && key !in variables) line.fail("Необъявленная переменная")
        variables[key] =
            if (assign) {
                number(line.words[2], params, line)
            } else {
                val current = variables.getValue(key)
                val increment = line.op == "INC"
                if ((increment && current == Int.MAX_VALUE) || (!increment && current == Int.MIN_VALUE)) {
                    line.fail("Переполнение Int32 при " + line.op)
                }
                current + (if (increment) 1 else -1)
            }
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
        labels: Map<String, String>,
    ) {
        val command = line.command
        val words = line.commandWords
        if (words.first() !in instructions && words.getOrNull(1) != "START") {
            line.fail("Команда ${line.mnemonic} не поддерживается или макрос не определён")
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
        val rewritten =
            mnemonic +
                operandSymbol.replace(result.drop(mnemonic.length)) { symbol ->
                    val target = labels[symbol.value]
                    if (target != null) references.putIfAbsent(target, line)
                    target ?: symbol.value
                }
        val name = line.label?.let { labels[it] ?: it }
        if (name != null && !emitted.add(name)) line.fail("Повтор метки $name")
        val prefix = name?.let { "$it: " }.orEmpty()
        output.add(prefix + rewritten)
    }
}
