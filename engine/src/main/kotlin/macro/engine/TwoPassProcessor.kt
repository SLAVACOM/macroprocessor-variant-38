package macro.engine

/** Регистрирует определения на первом проходе и раскрывает вызовы на втором. */
class TwoPassProcessor : Processor {
    /** Создаёт новый сеанс с отдельными таблицами и результатом. */
    override fun newSession(): ProcessingSession = Session()
}

/** Хранит определения и состояние исполнения одного запуска. */
private class Session : ProcessingSession {
    /** Таблица определений, индексированная нормализованным именем. */
    private val macros = mutableMapOf<String, Definition>()

    /** Исполнитель директив и генератор результата текущего запуска. */
    private val expansion = Expansion()

    /** Номер текущего прохода, начиная с единицы. */
    override var pass = 1
        private set

    /** Возвращает накопленный вывод со строками, разделёнными LF. */
    override fun result() = expansion.result()

    /** Возвращает снимок таблицы определений в порядке регистрации. */
    override fun definitions() =
        macros.map { (name, macro) ->
            val header = (listOf(name, "MACRO") + macro.params.map { (k, v) -> "$k=$v" }).joinToString(" ")
            DefinitionSnapshot(header, macro.body.map { it.code }.ifEmpty { listOf("") })
        }

    /** Возвращает снимок текущих значений глобальных переменных. */
    override fun globals() = expansion.globals()

    private var started = false

    /** Первый проход читает вход, второй исполняет отложенные строки в исходном порядке. */
    override fun steps(lines: Iterator<String>): Sequence<ProcessingEvent> =
        sequence<ProcessingEvent> {
            check(!started) { "Для повторного запуска создайте новый сеанс" }
            started = true
            val pending = mutableListOf<Line>()
            val active = mutableListOf<Definition>()
            val names = mutableSetOf<String>()
            // Имена нужны для проверки заголовков. Значения появятся только на втором проходе.
            val declared = mutableSetOf<String>()
            var hasCode = false
            var ended = false
            var number = 0
            while (lines.hasNext()) {
                val line = parseLine(lines.next(), ++number) ?: continue
                if (ended) line.fail("Команды и определения после END не поддерживаются")
                val current = active.lastOrNull()
                if (current == null && line.isStart && hasCode) {
                    line.fail("START допустима только один раз в начале программы")
                }
                hasCode = true
                when {
                    line.isDefinition -> {
                        val name = line.op
                        if (name in directives || name in instructions) {
                            line.fail("Зарезервированное имя $name для макроса не поддерживается")
                        }
                        if (!identifier.matches(name) || !names.add(name)) {
                            line.fail("Недопустимое или повторное имя макроса")
                        }
                        val definition = Definition(line)
                        for (key in definition.params.keys) {
                            if (key in declared) line.fail("Параметр $key совпадает с переменной")
                        }
                        active.add(definition)
                    }

                    current != null && line.code == "MEND" -> {
                        current.finish()
                        active.removeLast()
                        macros[current.header.op] = current
                        yield(DefinitionRegistered(number))
                        continue
                    }

                    current != null -> {
                        current.append(line)
                    }

                    else -> {
                        checkStatement(line)
                        if (line.op in variableDirectives) {
                            line.checkVariable(emptySet())
                            if (line.op == "VAR") declared.add(line.words[1])
                        }
                        ended = line.mnemonic == "END"
                        pending.add(line)
                    }
                }
                expansion.reserveSourceLabels(line, current == null)
                yield(LineProcessed(number))
            }
            active.lastOrNull()?.header?.fail("Отсутствует MEND")
            yield(PassCompleted(1))
            pass = 2
            for (line in pending) {
                val macro = if (line.isStart) null else macros[line.op]
                yieldAll(expansion.process(line, macro))
            }
        }.constrainOnce()
}
