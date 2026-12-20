package macro.engine

/** Мнемоники и директивы ассемблера, разрешённые в выходном тексте. */
internal val instructions =
    setOf(
        "ADD",
        "SUB",
        "MUL",
        "DIV",
        "JMP",
        "JZ",
        "JNZ",
        "MOV",
        "LOAD",
        "STORE",
        "NOP",
        "END",
        "START",
        "BYTE",
        "WORD",
        "RESB",
        "RESW",
        "PUSH",
        "POP",
        "RET",
        "CALL",
        "LOADR1",
        "LOADR2",
        "SAVER1",
        "SAVER2",
    )

/** Зарезервированные слова, которые нельзя использовать как имена макросов. */
internal val directives = setOf("IF", "ELSE", "ENDIF", "WHILE", "ENDW", "VAR", "SET", "INC", "DEC", "AIF", "AGO", "MEND", "MACRO")

/**
 * Отклоняет директивы, которые не входят в язык этого варианта.
 *
 * @param line строка программы с возможной меткой.
 * @throws IllegalStateException если директива запрещена.
 */
internal fun checkForbiddenDirective(line: Line) {
    when (line.mnemonic) {
        "AIF", "AGO" -> line.fail("Директива ${line.mnemonic} запрещена в варианте 38")
        "WHILE", "ENDW" -> line.fail("${line.mnemonic} запрещён в варианте 38")
    }
}

/** Директивы макроязыка, допустимые внутри тела для этого варианта. */
private val bodyDirectives = setOf("IF", "ELSE", "ENDIF", "VAR", "SET", "INC", "DEC")

/**
 * Зарегистрированный макрос с проверенным телом и готовой картой переходов.
 *
 * @property params имена параметров и их значения по умолчанию.
 * @property body команды тела в исходном порядке.
 * @param declaredMacros имена макрозаголовков для диагностики запрещённых вызовов.
 * @throws IllegalStateException если тело содержит недопустимую команду или блок.
 */
internal class Definition(
    val params: Map<String, String>,
    val body: List<Line>,
    declaredMacros: Set<String>,
) {
    /** Карта переходов с индексами команд в теле. */
    val jumps = jumps(body)

    init {
        for (line in body) {
            val command = line.mnemonic
            when {
                command in instructions || command in bodyDirectives -> Unit
                command in declaredMacros -> line.fail("Вызов макроса $command внутри тела запрещён")
                else -> line.fail("Неизвестная команда $command в теле макроса")
            }
        }
    }
}

/**
 * Сопоставляет директивы управления с их границами с помощью стека.
 *
 * @param body строки тела в порядке исполнения.
 * @return переходы между индексами открывающих и завершающих директив.
 * @throws IllegalStateException при незакрытом блоке, лишней границе или нарушении вложенности.
 */
private fun jumps(body: List<Line>): Map<Int, Int> {
    val stack = mutableListOf<Int>()
    val links = mutableMapOf<Int, Int>()
    for ((i, line) in body.withIndex()) {
        checkForbiddenDirective(line)
        if (line.mnemonic in bodyDirectives && line.label != null) line.fail("Метка перед директивой запрещена")
        if (line.op in setOf("ELSE", "ENDIF", "ENDW") && line.code != line.op) {
            line.fail("Лишний операнд директивы " + line.op)
        }
        when (line.op) {
            "IF" -> {
                stack.add(i)
            }

            "ELSE", "ENDIF" -> {
                val start = stack.removeLastOrNull() ?: line.fail("Лишний конец блока")
                val expected = if (line.op == "ELSE") setOf("IF") else setOf("IF", "ELSE")
                if (body[start].op !in expected) line.fail("Нарушена вложенность")
                links[start] = i
                if (line.op == "ELSE") stack.add(i)
            }
        }
    }
    if (stack.isNotEmpty()) body[stack.last()].fail("Незакрытый блок")
    return links
}
