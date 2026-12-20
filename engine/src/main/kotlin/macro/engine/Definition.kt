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

/** Проверяет каждую команду при чтении, включая неисполняемые ветви и невызванные макросы. */
internal fun checkStatement(
    line: Line,
    inMacro: Boolean = false,
) {
    val command = line.mnemonic
    when (command) {
        "AIF", "AGO" -> line.fail("Директива $command не поддерживается в варианте 38")
        "WHILE", "ENDW" -> line.fail("Директива $command не поддерживается в варианте 38")
        "MACRO", "MEND" -> line.fail("Директива $command в этом месте не поддерживается")
    }
    if (inMacro && (command == "END" || command == "START")) {
        line.fail("Директива $command внутри макроса не поддерживается")
    }
    if (line.label != null && command in directives) {
        line.fail("Метка перед $command не поддерживается")
    }
    if (command in controlDirectives && !inMacro) {
        line.fail("Директива $command вне макроса не поддерживается")
    }
    if (command in blockTerminators && line.words.size != 1) {
        line.fail("Лишний операнд директивы $command")
    }
    if (command !in instructions && command !in directives) {
        if (inMacro) line.fail("Вызов макроса $command внутри тела не поддерживается")
        if (line.label != null) line.fail("Метка перед макровызовом не поддерживается")
    }
}

private val controlDirectives = setOf("IF", "ELSE", "ENDIF")
private val blockTerminators = setOf("ELSE", "ENDIF")

/** Строки каждого определения, включая вложенные, хранятся отдельно. */
internal class Definition(
    val header: Line,
) {
    val params = bindings(header, header.words.drop(2))
    val body = mutableListOf<Line>()
    val jumps = mutableMapOf<Int, Int>()
    val labels = mutableSetOf<String>()
    private val blocks = mutableListOf<Int>()

    /** При чтении строки проверяет команду и связывает границы условных блоков. */
    fun append(line: Line) {
        checkStatement(line, inMacro = true)
        line.label?.let { if (!labels.add(it)) line.fail("Повтор метки $it") }
        val index = body.size
        when (line.op) {
            "IF" -> {
                blocks.add(index)
            }

            "ELSE", "ENDIF" -> {
                val start = blocks.removeLastOrNull() ?: line.fail("Лишний конец блока")
                if (line.op == "ELSE") {
                    if (body[start].op != "IF") line.fail("Нарушена вложенность")
                    blocks.add(index)
                }
                jumps[start] = index
            }
        }
        body.add(line)
    }

    /** Завершает проверку тела при чтении MEND. */
    fun finish() {
        if (blocks.isNotEmpty()) body[blocks.last()].fail("Незакрытый блок")
    }
}
