import macro.engine.BatchProcessor
import java.io.File
import kotlin.system.exitProcess

private const val HELP =
    "Использование: -input_file <файл> -output_file <файл> или -help. " +
        "Ключи также принимают префикс /. Без аргументов откроется редактор со справкой по F1."

/** Обрабатывает файловый запуск и направляет диагностику в стандартный поток ошибок. */
fun runCli(
    args: Array<String>,
    processor: BatchProcessor,
) {
    try {
        val keys = args.map { it.takeIf { key -> key.startsWith('-') || key.startsWith('/') }?.drop(1)?.lowercase() }
        if (args.size == 1 && keys.first() in setOf("help", "?")) {
            println(HELP)
            return
        }
        require(args.size == 4 && setOf(keys[0], keys[2]) == setOf("input_file", "output_file")) { HELP }
        val files = mapOf(keys[0] to File(args[1]), keys[2] to File(args[3]))
        val result = processor.process(files.getValue("input_file").readText())
        files.getValue("output_file").writeText(result + "\n")
    } catch (e: Exception) {
        System.err.println(e.message)
        exitProcess(1)
    }
}
