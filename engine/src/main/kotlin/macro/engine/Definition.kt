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
internal val directives = setOf("IF", "ELSE", "ENDIF", "VAR", "SET", "INC", "DEC", "AIF", "AGO", "MEND", "MACRO")

/** Директивы макроязыка, допустимые внутри тела для этого варианта. */
private val bodyDirectives = setOf("IF", "ELSE", "ENDIF", "VAR", "SET", "INC", "DEC")

/**
 * Зарегистрированный макрос с проверенным телом и готовой картой переходов.
 *
 * @property params имена параметров и их значения по умолчанию.
 * @property body команды тела в исходном порядке.
 * @throws IllegalStateException если тело содержит недопустимую команду или блок.
 */
internal class Definition(
    val params: Map<String, String>,
    val body: List<Line>,
) {
    /** Карта переходов с индексами команд в теле. */
    val jumps = jumps(body)

    init {
        for (line in body) {
            val command = line.mnemonic
            if (command !in instructions && command !in bodyDirectives) {
                line.fail("Недопустимая директива или вызов в теле макроса")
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
        when (line.op) {
            "IF" -> {
                stack.add(i)
            }

            "WHILE", "ENDW" -> {
                line.fail("${line.op} запрещён")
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
