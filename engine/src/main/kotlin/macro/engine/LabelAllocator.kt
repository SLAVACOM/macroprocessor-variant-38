package macro.engine

/** Фрагмент вывода. Имя локальной метки разделяют её определение и все ссылки. */
internal sealed interface OutputPart {
    val text: String
}

internal class Plain(
    override val text: String,
) : OutputPart

/** Идентичность метки сохраняется и при смене её печатного имени. */
internal class LocalLabel(
    val base: String,
) : OutputPart {
    override var text = base
    var suffix = 0
    var defined = false
}

/** Хранит имена первого прохода и разрешает совпадения после подстановок. */
internal class LabelAllocator {
    private val reserved = mutableSetOf<String>()
    private val assigned = mutableMapOf<String, LocalLabel>()
    private var nextExpansion = 0

    /** Приоритет имеет внешнее имя. Меняется только объект занятой локальной метки. */
    fun reserve(name: String) {
        if (reserved.add(name)) assigned.remove(name)?.let(::place)
    }

    private fun place(label: LocalLabel) {
        while (label.text in reserved || label.text in assigned) {
            label.suffix++
            label.text = "${label.base}_${label.suffix}"
        }
        assigned[label.text] = label
    }

    private fun allocate(base: String) = LocalLabel(base).also(::place)

    /** Запоминает имена из исходника и значения ключей, исключая текст в кавычках. */
    fun reserveSourceLabels(
        line: Line,
        topLevel: Boolean,
    ) {
        if (topLevel) line.label?.let(::reserve)
        for (field in line.words.drop(1)) {
            val value = field.substringAfter('=')
            if (identifier.matches(value)) reserve(value)
        }
    }

    /** Выделяет метки одного вызова. Ссылки и объявления разделяют один объект. */
    fun forExpansion(
        macroName: String,
        names: Set<String>,
    ): Map<String, LocalLabel> {
        val index = nextExpansion++
        return names.associateWith { allocate("${it}_${macroName}_$index") }
    }
}
