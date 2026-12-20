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

    /** Имена из заголовков MACRO для диагностики. Регистрация по-прежнему выполняется по ходу прохода. */
    private var declaredMacros = emptySet<String>()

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
            val names = mutableSetOf<String>()
            val lines =
                readLines(source) { line ->
                    expansion.reserveSourceLabels(line)
                    if (line.isDefinition && identifier.matches(line.op) && line.op !in directives && line.op !in instructions) {
                        names.add(line.op)
                    }
                }
            declaredMacros = names
            val pending = mutableListOf<Line>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.isDefinition) {
                    i = define(lines, i)
                    yield(DefinitionRegistered(line.number))
                } else {
                    pending.add(line)
                    yield(LineProcessed(line.number))
                    i++
                }
            }
            yield(PassCompleted(1))
            pass = 2
            for (line in pending) yieldAll(expansion.process(line, macros[line.op]))
        }

    /**
     * Регистрирует определение, начинающееся на позиции [start].
     *
     * @param lines нормализованные строки программы.
     * @param start индекс строки заголовка в [lines].
     * @return индекс первой строки после соответствующего MEND.
     * @throws IllegalStateException если заголовок или тело содержат ошибку.
     */
    private fun define(
        lines: List<Line>,
        start: Int,
    ): Int {
        val header = lines[start]
        val name = header.op
        if (!identifier.matches(name) || name in macros || name in directives || name in instructions) {
            header.fail("Недопустимое или повторное имя макроса")
        }
        val params = bindings(header, header.words.drop(2))
        val body = mutableListOf<Line>()
        var i = start + 1
        while (i < lines.size) {
            val line = lines[i]
            if (line.code == "MEND") {
                if (name in macros) header.fail("Повторное определение")
                macros[name] = Definition(params, body, declaredMacros)
                return i + 1
            }
            if (line.isDefinition) {
                i = define(lines, i)
            } else {
                body.add(line)
                i++
            }
        }
        header.fail("Отсутствует MEND")
    }
}
