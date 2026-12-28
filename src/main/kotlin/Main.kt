import macro.engine.Processor
import macro.engine.TwoPassProcessor
import javax.swing.SwingUtilities

/** Создаёт движок варианта 38 для выбранного интерфейса. */
fun createProcessor(): Processor = TwoPassProcessor()

/**
 * Запускает графический редактор, интерактивную консоль или файловую обработку.
 *
 * @param args ключи и пути для CLI. Пустой массив открывает окно Swing.
 */
fun main(args: Array<String>) {
    val processor = createProcessor()
    if (args.isEmpty()) {
        SwingUtilities.invokeLater { window(processor) }
    } else {
        runCli(args, processor)
    }
}
