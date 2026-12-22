package macro.engine

/** Разделяет ведущую метку с двоеточием и остаток строки. */
private val labelPattern = Regex("""^([A-Za-z_]\w*):\s*(.*)$""")

/** Литералы в одинарных или двойных кавычках пропускаются при подстановках. */
internal const val LITERAL = "[CX]?'[^']*'|\"[^\"]*\""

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
    val isDefinition = words.getOrNull(1) == "MACRO" && op !in variableDirectives

    /** Вторая форма START содержит имя программы перед директивой. */
    val isStart =
        mnemonic == "START" ||
            (label == null && op !in directives && op !in instructions && identifier.matches(op) && commandWords.getOrNull(1) == "START")

    /**
     * Прерывает обработку с диагностикой, привязанной к исходной строке.
     *
     * @param message описание ошибки без номера строки.
     * @throws IllegalStateException всегда.
     */
    fun fail(message: String): Nothing = error("Строка $number: $message ($code)")
}

private val byteLiteral = Regex("""(?:C'(?:[^']|'')*'|X'[a-fA-F0-9]+')""")
private val quotedField = Regex(LITERAL)

/** Читает одну физическую строку, сохраняя регистр и разделители в кавычках. */
internal fun parseLine(
    raw: String,
    number: Int,
): Line? {
    val code = StringBuilder()
    val words = mutableListOf<String>()
    var fieldStart = 0
    var afterComma = false
    var i = if (number == 1 && raw.startsWith('\uFEFF')) 1 else 0
    while (i < raw.length) {
        val ch = raw[i++]
        when {
            ch == ';' -> {
                break
            }

            ch == '\'' || ch == '"' -> {
                val end = raw.indexOf(ch, i)
                if (end < 0 && code.lastOrNull() in listOf('C', 'X') && fieldStart == code.length - 1) {
                    error("Строка $number: Не закрыта кавычка в литерале BYTE")
                }
                if (end < 0) error("Строка $number: Незакрытый строковый литерал ($raw)")
                afterComma = false
                code.append(raw, i - 1, end + 1)
                i = end + 1
            }

            ch.isWhitespace() || ch == ',' -> {
                if (fieldStart < code.length) words.add(code.substring(fieldStart))
                if (ch == ',') {
                    if (afterComma || words.size <= 1 || (words.size == 2 && (words[1] == "MACRO" || words[0].endsWith(":")))) {
                        error("Строка $number: Ожидается поле рядом с запятой ($raw)")
                    }
                    afterComma = true
                }
                code.append(ch)
                fieldStart = code.length
            }

            else -> {
                afterComma = false
                code.append(ch.uppercaseChar())
            }
        }
    }
    if (fieldStart < code.length) words.add(code.substring(fieldStart))
    val text = code.toString().trim()
    if (text.isEmpty()) return null
    if (words.isEmpty() || text.startsWith(',') || text.endsWith(',')) {
        error("Строка $number: Ожидается поле рядом с запятой ($text)")
    }
    val line = Line(number, text, words)
    if (line.mnemonic == "BYTE") {
        words.forEach { line.checkByteField(it) }
    }
    return line
}

/** Одна и та же проверка действует для исходного поля и подставленного значения. */
internal fun Line.checkByteField(field: String) {
    if ((field.startsWith("C'") || field.startsWith("X'")) && !byteLiteral.matches(field)) {
        fail("Ожидается литерал BYTE C'текст' или BYTE X'01'")
    }
}

/**
 * Разбирает список именных параметров в порядке их появления.
 *
 * @param line строка для привязки диагностики.
 * @param words аргументы в форме ИМЯ=значение.
 * @return соответствия имён и значений. В заголовке пустое значение обозначает обязательный ключ.
 * @throws IllegalStateException если запись некорректна или ключ повторён.
 */
internal fun bindings(
    line: Line,
    words: List<String>,
): Map<String, String> {
    val result = mutableMapOf<String, String>()
    for (word in words) {
        if ('=' !in word) line.fail("Ожидается ИМЯ=значение. Позиционные параметры не поддерживаются")
        val (name, value) = word.split('=', limit = 2)
        if (!identifier.matches(name) || '=' in quotedField.replace(value, "")) {
            line.fail("Ожидается ИМЯ=значение")
        }
        line.checkName(name)
        if (value.isEmpty() && !line.isDefinition) line.fail("При вызове укажите значение параметра $name")
        if (result.put(name, value) != null) line.fail("Повтор ключа")
    }
    return result
}
