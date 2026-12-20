import macro.engine.BatchProcessor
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

/** Текст справки о ключах и правилах запуска из командной строки. */
private const val HELP =
    "Использование: -input_file <файл> -output_file <файл> или -help. " +
        "Ключи также принимают префикс /. Без аргументов откроется редактор со справкой по F1."

/**
 * Читает исходный файл и записывает результат, сообщает об ошибках в stderr.
 * При ошибке выполнение завершается с кодом 1.
 *
 * @param args аргументы с префиксом ключа и путями либо ключ справки.
 * @param processor движок полного раскрытия.
 */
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
        val input = files.getValue("input_file")
        val output = files.getValue("output_file")
        checkDestination(input, output)
        val result = input.useLines(Charsets.UTF_8) { lines -> processor.process(lines.iterator()) }
        output.writeText(result + "\n")
    } catch (e: Exception) {
        System.err.println(e.message)
        exitProcess(1)
    }
}
