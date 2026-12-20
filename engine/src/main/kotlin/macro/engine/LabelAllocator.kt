package macro.engine

/** Резервирует исходные имена и выделяет уникальные имена меток на весь сеанс. */
internal class LabelAllocator {
    /** Исходные и уже выделенные имена, которые нельзя использовать повторно. */
    private val reservedLabels = mutableSetOf<String>()

    /** Порядковый номер следующего раскрытия, начиная с нуля. */
    private var nextExpansion = 0

    /** Запоминает имена из исходника и значения ключей, исключая текст в кавычках. */
    fun reserveSourceLabels(
        line: Line,
        topLevel: Boolean,
    ) {
        if (topLevel) line.label?.let(reservedLabels::add)
        for (field in line.words.drop(1)) {
            val value = field.substringAfter('=')
            if (identifier.matches(value)) reservedLabels.add(value)
        }
    }

    /** Назначает новым локальным меткам имена, свободные по итогам первого прохода. */
    fun forExpansion(
        macroName: String,
        names: Set<String>,
    ): Map<String, String> {
        val index = nextExpansion++
        return names.associateWith { uniqueLabel("${it}_${macroName}_$index") }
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
