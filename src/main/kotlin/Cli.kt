import macro.engine.BatchProcessor
import java.io.File
import kotlin.system.exitProcess

private const val help = "Использование: -input_file <файл> -output_file <файл> или -help. Ключи также принимают префикс /. Без аргументов откроется редактор со справкой по F1."

fun runCli(args: Array<String>, processor: BatchProcessor) {
    try {
        val keys = args.map { it.takeIf { key -> key.startsWith('-') || key.startsWith('/') }?.drop(1)?.lowercase() }
        if (args.size == 1 && keys.first() in setOf("help","?")) { println(help); return }
        require(args.size == 4 && setOf(keys[0],keys[2]) == setOf("input_file","output_file")) { help }
        val files = mapOf(keys[0] to File(args[1]),keys[2] to File(args[3]))
        val result = processor.process(files.getValue("input_file").readText())
        files.getValue("output_file").writeText(result + "\n")
    } catch (e: Exception) {
        System.err.println(e.message)
        exitProcess(1)
    }
}
