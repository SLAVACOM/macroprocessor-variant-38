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

    /**
     * Регистрирует определения на первом проходе и раскрывает отложенные строки на втором.
     *
     * @param source полный исходный текст программы.
     * @return события обработки, включая PassCompleted между проходами.
     */
    override fun steps(source: String): Sequence<ProcessingEvent> =
        sequence {
            val lines = readLines(source).iterator()
            val pending = mutableListOf<Line>()
            var ended = false
            for (line in lines) {
                if (ended) line.fail("Команды и определения после END не поддерживаются")
                if (line.isDefinition) {
                    define(line, lines)
                    yield(DefinitionRegistered(line.number))
                } else {
                    checkStatement(line)
                    line.label?.let(expansion::reserveSourceLabel)
                    ended = line.mnemonic == "END"
                    pending.add(line)
                    yield(LineProcessed(line.number))
                }
            }
            yield(PassCompleted(1))
            pass = 2
            for (line in pending) yieldAll(expansion.process(line, macros[line.op]))
        }

    /** Читает тело из общего итератора до соответствующего MEND включительно. */
    private fun define(
        header: Line,
        lines: Iterator<Line>,
    ) {
        val name = header.op
        if (name in directives || name in instructions) {
            header.fail("Зарезервированное имя $name для макроса не поддерживается")
        }
        if (!identifier.matches(name) || name in macros) header.fail("Недопустимое или повторное имя макроса")
        val params = bindings(header, header.words.drop(2))
        val body = mutableListOf<Line>()
        for (line in lines) {
            if (line.code == "MEND") {
                if (name in macros) header.fail("Повторное определение макроса $name не поддерживается")
                macros[name] = Definition(params, body)
                return
            }
            if (line.isDefinition) {
                define(line, lines)
            } else {
                checkStatement(line, inMacro = true)
                body.add(line)
            }
        }
        header.fail("Отсутствует MEND")
    }
}
