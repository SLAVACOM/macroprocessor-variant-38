import macro.engine.Processor
import macro.engine.TwoPassProcessor
import javax.swing.SwingUtilities

fun createProcessor(): Processor = TwoPassProcessor()

fun main(args: Array<String>) {
    val processor = createProcessor()
    if (args.isEmpty()) {
        SwingUtilities.invokeLater { window(processor) }
    } else {
        runCli(args, processor)
    }
}
