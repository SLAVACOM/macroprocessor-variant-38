package macro.engine

/** Разделяет ведущую метку с двоеточием и остаток строки. */
private val labelPattern = Regex("""^([A-Za-z_]\w*):\s*(.*)$""")

/** Литералы в одинарных или двойных кавычках пропускаются при подстановках. */
internal const val LITERAL = "'[^']*'|\"[^\"]*\""

/** Разделяет команду и операнды по пробельным символам. */
private val spaceSeparator = Regex("""\s+""")

/** Допустимый шаблон имён макросов, параметров и переменных. */
internal val identifier = Regex("[A-Za-z_][A-Za-z_0-9]*")

/**
 * Нормализованная строка учебного макроязыка.
 *
 * @property number номер в исходнике, начиная с единицы.
 * @property code текст без комментария с сохранением регистра внутри кавычек.
 * @property words поля, разделённые пробелами и запятыми за пределами литералов.
 */
internal class Line(
    val number: Int,
    val code: String,
    val words: List<String>,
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

/** Разбирает только запрошенную строку и сохраняет исходную нумерацию. */
internal fun readLines(source: String): Sequence<Line> = source.lineSequence().mapIndexedNotNull(::parseLine)

private fun parseLine(
    index: Int,
    raw: String,
): Line? {
    val code = StringBuilder()
    val words = mutableListOf<String>()
    var fieldStart = 0
    var i = 0
    while (i < raw.length) {
        val ch = raw[i++]
        when {
            ch == ';' -> {
                break
            }

            ch == '\'' || ch == '"' -> {
                val end = raw.indexOf(ch, i)
                if (end < 0) error("Строка ${index + 1}: Незакрытый строковый литерал ($raw)")
                code.append(raw, i - 1, end + 1)
                i = end + 1
            }

            ch.isWhitespace() || ch == ',' -> {
                if (fieldStart < code.length) words.add(code.substring(fieldStart))
                code.append(ch)
                fieldStart = code.length
            }

            else -> {
                code.append(ch.uppercaseChar())
            }
        }
    }
    if (fieldStart < code.length) words.add(code.substring(fieldStart))
    val text = code.toString().trim()
    if (text.isEmpty()) return null
    if (words.isEmpty() || text.startsWith(',') || text.endsWith(',')) {
        error("Строка ${index + 1}: Ожидается поле рядом с запятой ($text)")
    }
    return Line(index + 1, text, words)
}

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
        if ('=' !in word) line.fail("Ожидается ИМЯ=значение. Позиционные параметры не поддерживаются")
        val parts = word.split('=', limit = 2)
        if (!identifier.matches(parts[0]) || parts[1].isEmpty()) {
            line.fail("Ожидается ИМЯ=значение")
        }
        if (result.put(parts[0], parts[1]) != null) line.fail("Повтор ключа")
    }
    return result
}
