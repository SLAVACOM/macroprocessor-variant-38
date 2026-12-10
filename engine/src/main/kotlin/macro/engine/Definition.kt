package macro.engine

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
internal val directives = setOf("IF", "ELSE", "ENDIF", "VAR", "SET", "INC", "DEC", "AIF", "AGO", "MEND", "MACRO")
private val bodyDirectives = setOf("IF", "ELSE", "ENDIF", "VAR", "SET", "INC", "DEC")

/** Зарегистрированный макрос с проверенным телом и готовой картой переходов. */
internal class Definition(
    val params: Map<String, String>,
    val body: List<Line>,
) {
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
