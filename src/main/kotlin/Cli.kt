import macro.engine.Processor
import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

/** Сравнивает и обычные пути, и разные ссылки на один файл. */
internal fun checkDestination(
    input: File?,
    output: File,
) {
    if (input == null) return
    require(
        input.canonicalFile != output.canonicalFile &&
            !(input.exists() && output.exists() && Files.isSameFile(input.toPath(), output.toPath())),
    ) {
        "Выберите для результата другой файл. Исходный файл защищён от перезаписи."
    }
}

private const val HELP = """Макропроцессор 38
  -interactive [-input_file <файл>] [-output_file <файл>]   Меню с командами 0–9 и п
  -input_file <файл> -output_file <файл>                   Обработка без меню
  -help, /help, /?                                         Справка
В меню по умолчанию открывается input.txt или встроенный пример, результат сохраняется в output.txt.
Ключи также принимают префикс /. Без аргументов откроется редактор со справкой по F1."""

private fun key(arg: String) = arg.takeIf { it.startsWith('-') || it.startsWith('/') }?.drop(1)?.lowercase()

/** Пара путей без -interactive сохраняет пакетный режим для скриптов. */
fun runCli(
    args: Array<String>,
    processor: Processor,
) {
    try {
        if (args.size == 1 && key(args[0]) in setOf("help", "?")) {
            println(HELP)
            return
        }
        var interactive = false
        val files = mutableMapOf<String, File>()
        val tokens = args.iterator()
        while (tokens.hasNext()) {
            when (val option = key(tokens.next())) {
                "interactive" -> {
                    require(!interactive) { HELP }
                    interactive = true
                }

                "input_file", "output_file" -> {
                    require(option !in files && tokens.hasNext()) { HELP }
                    files[option] = File(tokens.next())
                }

                else -> {
                    error(HELP)
                }
            }
        }
        val input = files["input_file"]
        val output = files["output_file"]
        if (interactive) {
            val source = input ?: File("input.txt").takeIf { it.exists() }
            val console = InteractiveConsole(processor, source, output ?: File("output.txt"))
            if (!console.run()) exitProcess(1)
            return
        }
        require(input != null && output != null) { HELP }
        checkDestination(input, output)
        val result = input.useLines(Charsets.UTF_8) { lines -> processor.process(lines.iterator()) }
        output.writeText(result + "\n")
    } catch (e: Exception) {
        System.err.println(e.message)
        exitProcess(1)
    }
}
