package macro.engine

/** Разделяет ведущую метку с двоеточием и остаток строки. */
private val labelPattern = Regex("""^([A-Za-z_]\w*):\s*(.*)$""")

/** Разделяет токены по пробельным символам и запятым. */
private val fieldSeparator = Regex("""[\s,]+""")

/** Разделяет команду и операнды по пробельным символам. */
private val spaceSeparator = Regex("""\s+""")

/** Допустимый шаблон имён макросов, параметров и переменных. */
internal val identifier = Regex("[A-Za-z_][A-Za-z_0-9]*")

/**
 * Нормализованная строка учебного макроязыка.
 *
 * @property number номер в исходнике, начиная с единицы.
 * @property code текст в верхнем регистре без комментария и крайних пробелов.
 */
internal class Line(
    val number: Int,
    val code: String,
) {
    /** Результат единственного разбора ведущей метки. */
    private val labelMatch = labelPattern.matchEntire(code)

    /** Имя ведущей метки без двоеточия или null. */
    val label: String? = labelMatch?.groupValues?.get(1)

    /** Исходная команда без ведущей метки. */
    val command = labelMatch?.groupValues?.get(2) ?: code

    /** Первое слово команды, используемое при проверке тела. */
    val mnemonic = command.takeWhile { !it.isWhitespace() }

    /** Токены команды без метки, используемые при формировании вывода. */
    val commandWords = command.split(spaceSeparator)

    /** Токены полной строки для разбора директив и параметров. */
    val words = code.split(fieldSeparator)

    /** Первый токен полной строки. */
    val op = words.first()

    /** Показывает, стоит ли MACRO во второй позиции. */
    val isDefinition = words.getOrNull(1) == "MACRO"

    /**
     * Прерывает обработку с диагностикой, привязанной к исходной строке.
     *
     * @param message описание ошибки без номера строки.
     * @throws IllegalStateException всегда.
     */
    fun fail(message: String): Nothing = error("Строка $number: $message ($code)")
}

/** В кавычках сохраняются регистр, пробелы, апострофы и точка с запятой. */
private fun normalize(
    raw: String,
    number: Int,
): String {
    val code = StringBuilder()
    var quoted = false
    for (ch in raw) {
        if (ch == ';' && !quoted) break
        if (ch == '\'') quoted = !quoted
        code.append(if (quoted) ch else ch.uppercaseChar())
    }
    if (quoted) error("Строка $number: Не закрыта кавычка")
    return code.toString().trim()
}

private val literal = Regex("""(?:C'(?:[^']|'')*'|X'[a-fA-F0-9]+')""")

/** Лексический разбор с сохранением номеров строк и регистра литералов BYTE. */
internal fun readLines(
    source: String,
    register: (Line) -> Unit,
): List<Line> =
    source
        .removePrefix("\uFEFF")
        .lineSequence()
        .mapIndexedNotNull { index, raw ->
            val code = normalize(raw, index + 1)
            if (code.isEmpty()) return@mapIndexedNotNull null
            val line = Line(index + 1, code)
            if ('\'' in code && (line.mnemonic != "BYTE" || !literal.matches(line.command.drop(4).trim()))) {
                line.fail("Ожидается литерал BYTE C'текст' или BYTE X'01'")
            }
            register(line)
            line
        }.toList()

/**
 * Разбирает список именных параметров в порядке их появления.
 *
 * @param line строка для привязки диагностики.
 * @param words аргументы в форме ИМЯ=значение.
 * @return соответствия имён и значений.
 * @throws IllegalStateException если запись некорректна или ключ повторён.
 */
internal fun bindings(
    line: Line,
    words: List<String>,
): Map<String, String> {
    val result = mutableMapOf<String, String>()
    for (word in words) {
        val parts = word.split('=', limit = 2)
        if (parts.size != 2 || !identifier.matches(parts[0]) || parts[1].isEmpty() || '=' in parts[1]) {
            line.fail("Ожидается ИМЯ=значение")
        }
        if (result.put(parts[0], parts[1]) != null) line.fail("Повтор ключа")
    }
    return result
}
