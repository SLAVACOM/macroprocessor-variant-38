package macro.engine

/** Резервирует исходные имена и выделяет уникальные имена меток на весь сеанс. */
internal class LabelAllocator {
    /** Исходные и уже выделенные имена, которые нельзя использовать повторно. */
    private val reservedLabels = mutableSetOf<String>()

    /** Порядковый номер следующего раскрытия, начиная с нуля. */
    private var nextExpansion = 0

    /**
     * Добавляет явные исходные метки в общий резерв имён.
     *
     * @param line очередная строка исходника.
     */
    fun reserveSourceLabels(line: Line) {
        line.label?.let(reservedLabels::add)
        if (line.mnemonic in setOf("JMP", "JZ", "JNZ", "CALL", "WORD")) {
            line.commandWords.drop(1).filterTo(reservedLabels) { identifier.matches(it) }
        }
    }

    /**
     * Выделяет имена меток для очередного вызова макроса.
     *
     * @param macroName имя вызываемого макроса.
     * @param body строки его тела.
     * @return соответствия исходных и выделенных имён.
     * @throws IllegalStateException если две строки тела объявляют одинаковую метку.
     */
    fun forExpansion(
        macroName: String,
        body: List<Line>,
    ): Map<String, String> {
        val names = mutableMapOf<String, String>()
        for (line in body) {
            val name = line.label ?: continue
            if (name in names) line.fail("Повтор метки")
            names[name] = uniqueLabel("${name}_${macroName}_$nextExpansion")
        }
        nextExpansion++
        return names
    }

    /**
     * Выбирает и резервирует первое свободное имя, при необходимости с числовым суффиксом.
     *
     * @param base предпочтительное имя.
     * @return зарезервированное имя.
     */
    private fun uniqueLabel(base: String): String {
        var candidate = base
        var suffix = 1
        while (!reservedLabels.add(candidate)) candidate = "${base}_${suffix++}"
        return candidate
    }
}
