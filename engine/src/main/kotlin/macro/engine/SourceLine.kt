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

/**
 * Убирает комментарии и пустые строки, нормализует регистр.
 *
 * @param source полный исходный текст.
 * @return непустые строки с сохранённой исходной нумерацией.
 */
internal fun readLines(source: String): List<Line> =
    source
        .lineSequence()
        .mapIndexedNotNull { index, raw ->
            val code = raw.substringBefore(';').trim().uppercase()
            if (code.isEmpty()) null else Line(index + 1, code)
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
        if (parts.size != 2 || !identifier.matches(parts[0]) || parts[1].isEmpty()) {
            line.fail("Ожидается ИМЯ=значение")
        }
        if (result.put(parts[0], parts[1]) != null) line.fail("Повтор ключа")
    }
    return result
}
