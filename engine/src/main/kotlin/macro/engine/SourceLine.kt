package macro.engine

private val labelPattern = Regex("""^([A-Za-z_]\w*):\s*(.*)$""")
private val fieldSeparator = Regex("""[\s,]+""")
private val spaceSeparator = Regex("""\s+""")
internal val identifier = Regex("[A-Za-z_][A-Za-z_0-9]*")

/** Нормализованная строка с исходным номером и разобранной меткой, мнемоникой и операндами. */
internal class Line(
    val number: Int,
    val code: String,
) {
    private val labelMatch = labelPattern.matchEntire(code)
    val label: String? = labelMatch?.groupValues?.get(1)
    val command = labelMatch?.groupValues?.get(2) ?: code
    val mnemonic = command.takeWhile { !it.isWhitespace() }
    val commandWords = command.split(spaceSeparator)
    val words = code.split(fieldSeparator)
    val op = words.first()
    val isDefinition = words.getOrNull(1) == "MACRO"

    fun fail(message: String): Nothing = error("Строка $number: $message ($code)")
}

internal fun readLines(source: String): List<Line> =
    source
        .lineSequence()
        .mapIndexedNotNull { index, raw ->
            val code = raw.substringBefore(';').trim().uppercase()
            if (code.isEmpty()) null else Line(index + 1, code)
        }.toList()

internal fun bindings(
    line: Line,
    words: List<String>,
): Map<String, String> {
    val result = mutableMapOf<String, String>()
    for (word in words) {
        val parts = word.split('=', limit = 2)
        if (parts.size != 2 || !identifier.matches(parts[0]) || parts[1].isEmpty()) {
            line.fail("Ожидается ИМЯ=значение")
        }
        if (result.put(parts[0], parts[1]) != null) line.fail("Повтор ключа")
    }
    return result
}
