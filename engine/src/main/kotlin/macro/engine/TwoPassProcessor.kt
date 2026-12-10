package macro.engine

private val id = Regex("[A-Za-z_][A-Za-z_0-9]*")
private val reference = Regex("""\x24([A-Za-z_]\w*)""")
private val label = Regex("""^([A-Za-z_]\w*):\s*(.*)$""")
private val condition = Regex("""(\S+?)\s*(<=|>=|==|!=|<>|=|<|>)\s*(\S+)""")
private val instructions = setOf("ADD","SUB","MUL","DIV","JMP","JZ","JNZ","MOV","LOAD","STORE","NOP","END","START","BYTE","WORD","RESB","RESW","PUSH","POP","RET","CALL","LOADR1","LOADR2","SAVER1","SAVER2")
private val directives = setOf("IF","ELSE","ENDIF","VAR","SET","INC","DEC","AIF","AGO","MEND","MACRO")
private data class Line(val number: Int, val code: String) {
    val words = code.split(Regex("""[\s,]+"""))
    val op = words.first()
    fun fail(message: String): Nothing = error("Строка $number: $message ($code)")
}
private data class Definition(val params: Map<String,String>, val body: List<Line>)

class TwoPassProcessor : Processor {
    override fun newSession(): ProcessingSession = Session()
}

private class Session : ProcessingSession {
    private val macros = mutableMapOf<String,Definition>()
    private val variables = mutableMapOf<String,Int>()
    private val output = mutableListOf<String>()
    private val reservedLabels = mutableSetOf<String>()
    private var sequence = 0
    private var expandedSteps = 0

    override var pass = 1
        private set
    override fun result() = output.joinToString("\n")
    override fun definitions() = macros.map { (name, macro) ->
        val header = (listOf(name, "MACRO") + macro.params.map { (k,v) -> "$k=$v" }).joinToString(" ")
        listOf(header, macro.body.joinToString("\n") { it.code })
    }
    override fun globals() = variables.map { (name,value) -> listOf(name,value.toString()) }

    override fun steps(source: String): Sequence<Int> = sequence {
        val lines = source.lineSequence().mapIndexed { i, raw ->
            Line(i+1, raw.substringBefore(';').trim().uppercase())
        }.filter { it.code.isNotEmpty() }.toList()
        lines.mapNotNullTo(reservedLabels) { label.matchEntire(it.code)?.groupValues?.get(1) }
        val pending = mutableListOf<Line>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.words.getOrNull(1) == "MACRO") { i = define(lines,i); yield(line.number) }
            else {
                pending.add(line)
                yield(line.number)
                i++
            }
        }
        yield(0)
        pass = 2
        for (line in pending) yieldAll(mainLine(line))

    }

    private fun define(lines: List<Line>, start: Int): Int {
        val header = lines[start]
        val name = header.op
        if (!id.matches(name) || name in macros || name in directives || name in instructions)
            header.fail("Недопустимое или повторное имя макроса")
        val params = bindings(header,header.words.drop(2))
        val body = mutableListOf<Line>()
        var i = start+1
        while (i < lines.size) {
            val line = lines[i]
            if (line.code == "MEND") {
                if (name in macros) header.fail("Повторное определение")
                jumps(body)
                for (item in body) {
                    val command = label.matchEntire(item.code)?.groupValues?.get(2) ?: item.code
                    val op = command.takeWhile { !it.isWhitespace() }
                    if (op !in instructions && op !in setOf("IF","ELSE","ENDIF","VAR","SET","INC","DEC"))
                        item.fail("Недопустимая директива или вызов в теле макроса")
                }
                macros[name] = Definition(params,body)
                return i+1
            }
            if (line.words.getOrNull(1) == "MACRO") {
                i = define(lines,i)
            } else {
                body.add(line)
                i++
            }
        }
        header.fail("Отсутствует MEND")
    }

    private fun bindings(line: Line, words: List<String>): Map<String,String> {
        val result = mutableMapOf<String,String>()
        for (word in words) {
            val parts = word.split('=',limit=2)
            if (parts.size != 2 || !id.matches(parts[0]) || parts[1].isEmpty())
                line.fail("Ожидается ИМЯ=значение")
            if (result.put(parts[0],parts[1]) != null) line.fail("Повтор ключа")
        }
        return result
    }

    private fun mainLine(line: Line): Sequence<Int> = sequence {
        val macro = macros[line.op]
        if (macro == null) {
            if (line.op in setOf("VAR","SET","INC","DEC")) change(line, emptyMap())
            else emit(line,emptyMap(),emptyMap())
            yield(line.number)
            return@sequence
        }
        val args = bindings(line,line.words.drop(1))
        if (!macro.params.keys.containsAll(args.keys)) line.fail("Неизвестный параметр")
        val labels = mutableMapOf<String,String>()
        for (item in macro.body) {
            val name = label.matchEntire(item.code)?.groupValues?.get(1) ?: continue
            if (name in labels) item.fail("Повтор метки")
            labels[name] = uniqueLabel("${name}_${line.op}_$sequence")
        }
        sequence++
        val jumps = jumps(macro.body)
        val params = macro.params + args
        yield(line.number)
        var pc = 0
        while (pc < macro.body.size) {
            val item = macro.body[pc]
            if (++expandedSteps > 100000) item.fail("Превышен предел шагов раскрытия")
            pc = when (item.op) {
                "IF" -> if (test(item,params)) pc+1 else jumps.getValue(pc)+1
                "ELSE" -> jumps.getValue(pc)+1
                "ENDIF" -> pc+1
                "VAR","SET","INC","DEC" -> { change(item,params); pc+1 }
                else -> { emit(item,params,labels); pc+1 }
            }
            yield(item.number)
        }
    }

    private fun uniqueLabel(base: String): String {
        var candidate = base
        var suffix = 1
        while (!reservedLabels.add(candidate)) candidate = "${base}_${suffix++}"
        return candidate
    }

    private fun jumps(body: List<Line>): Map<Int,Int> {
        val stack = mutableListOf<Int>()
        val links = mutableMapOf<Int,Int>()
        for ((i,line) in body.withIndex()) {
            when (line.op) {
                "IF" -> stack.add(i)
                "WHILE","ENDW" -> line.fail("${line.op} запрещён")
                "ELSE","ENDIF" -> {
                    val start = stack.removeLastOrNull() ?: line.fail("Лишний конец блока")
                    val expected = if (line.op == "ELSE") setOf("IF") else setOf("IF","ELSE")
                    if (body[start].op !in expected) line.fail("Нарушена вложенность")
                    links[start] = i
                    if (line.op == "ELSE") stack.add(i)
                }
            }
        }
        if (stack.isNotEmpty()) body[stack.last()].fail("Незакрытый блок")
        return links
    }

    private fun value(text: String, params: Map<String,String>, line: Line): String =
        reference.replace(text) { match ->
            val key = match.groupValues[1]
            params[key] ?: variables[key]?.toString() ?: line.fail("Неизвестное имя $key")
        }

    private fun number(token: String, params: Map<String,String>, line: Line): Int {
        val resolved = value(token,params,line)
        return variables[resolved] ?: resolved.toIntOrNull() ?: line.fail("Ожидается целое число")
    }

    private fun test(line: Line, params: Map<String,String>): Boolean {
        val match = condition.matchEntire(line.code.removePrefix(line.op).trim()) ?: line.fail("Ошибка сравнения")
        val (left,op,right) = match.destructured
        val a = number(left,params,line)
        val b = number(right,params,line)
        return when(op) {
            "<" -> a<b
            ">" -> a>b
            "<=" -> a<=b
            ">=" -> a>=b
            "=","==" -> a==b
            else -> a!=b
        }
    }

    private fun change(line: Line, params: Map<String,String>) {
        val assign = line.op == "VAR" || line.op == "SET"
        if (line.words.size != (if (assign) 3 else 2)) line.fail("Ошибка числа операндов")
        val key = line.words[1]
        if (!id.matches(key)) line.fail("Ошибка имени")
        if (line.op != "VAR" && key !in variables) line.fail("Необъявленная переменная")
        variables[key] = if (assign) number(line.words[2],params,line)
            else variables.getValue(key) + (if (line.op == "INC") 1 else -1)
    }

    private fun emit(line: Line, params: Map<String,String>, labels: Map<String,String>) {
        val match = label.matchEntire(line.code)
        val command = match?.groupValues?.get(2) ?: line.code
        val words = command.split(Regex("""\s+"""))
        if (words.first() !in instructions && words.getOrNull(1) != "START")
            line.fail("Неизвестная команда или недопустимый макровызов")
        val result = value(command,params,line)
        val startAt = when {
            words.first() == "START" -> 0
            words.getOrNull(1) == "START" -> 1
            else -> -1
        }
        if (startAt >= 0) {
            val operands = words.drop(startAt + 1)
            if (operands.size > 1 || operands.any { (it.toIntOrNull() ?: -1) < 0 })
                line.fail("Неверный операнд START")
        }
        val mnemonic = result.takeWhile { !it.isWhitespace() }
        val rewritten = mnemonic + Regex("""\b[A-Z_]\w*\b""").replace(result.drop(mnemonic.length)) { labels[it.value] ?: it.value }
        val prefix = match?.groupValues?.get(1)?.let { (labels[it] ?: it)+": " }.orEmpty()
        output.add(prefix + rewritten)
    }
}
