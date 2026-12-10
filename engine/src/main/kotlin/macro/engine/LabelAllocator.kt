package macro.engine

/** Резервирует исходные имена и выделяет уникальные имена меток на весь сеанс. */
internal class LabelAllocator {
    private val reservedLabels = mutableSetOf<String>()
    private var nextExpansion = 0

    fun reserveSourceLabels(lines: List<Line>) {
        lines.mapNotNullTo(reservedLabels) { it.label }
    }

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

    private fun uniqueLabel(base: String): String {
        var candidate = base
        var suffix = 1
        while (!reservedLabels.add(candidate)) candidate = "${base}_${suffix++}"
        return candidate
    }
}
