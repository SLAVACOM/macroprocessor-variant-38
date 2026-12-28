import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InteractiveConsoleTest {
    private val dir = createTempDirectory("macro 38").toFile()
    private val input = File(dir, "source file.asm")
    private val output = File(dir, "result file.asm")
    private val log = ByteArrayOutputStream()

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun runCommands(vararg commands: String): Boolean {
        val answers = commands.iterator()
        return InteractiveConsole(createProcessor(), input, output, PrintStream(log, true, Charsets.UTF_8)) {
            if (answers.hasNext()) answers.next() else null
        }.run()
    }

    @Test
    fun stopAtPassBoundaryThenContinue() {
        input.writeText(File("src/main/resources/demo.asm").readText())
        assertTrue(runCommands("1", "п", "9", "4", "1", "p", "7", "0"))
        val text = log.toString(Charsets.UTF_8)
        assertContains(text, "Проход 1 · строка 1")
        assertContains(text, "Первый проход завершён")
        assertContains(text, "INNER  Начало: 6  Длина: 5")
        assertContains(text, "OUTER  Начало: 5  Длина: 1")
        assertContains(text, "Результат пока пуст.")
        assertContains(text, "Проход 2 · строка 1")
        assertEquals(File("examples/result.asm").readText().replace("\r\n", "\n"), output.readText())
    }

    @Test
    fun overwriteRequiresClearConfirmationInEitherLayout() {
        input.writeText("NOP")
        for (answer in listOf("y", " YES ", "Д", "да", "l", "LF", "НуЫ")) {
            output.writeText("old")
            assertTrue(runCommands("7", answer, "0"))
            assertEquals("NOP\n", output.readText(), answer)
        }
        assertContains(log.toString(Charsets.UTF_8), "[y/N или д/Н]")
        for (answer in listOf("n", "No", "н", "НЕТ", "т", "тщ", "ytn", "", "?", "maybe")) {
            output.writeText("old")
            assertTrue(runCommands("7", answer, "0"))
            assertEquals("old", output.readText(), answer)
        }
        assertTrue(runCommands("7"))
        assertEquals("old", output.readText())
    }

    @Test
    fun emptyBodyAndRestart() {
        input.writeText("M MACRO\nMEND\nM")
        assertTrue(runCommands("p", "9", "8", "9", "0"))
        val text = log.toString(Charsets.UTF_8)
        assertContains(text, "M  Начало: 1  Длина: 0")
        assertContains(text, "Нет зарегистрированных макросов.")
        assertFalse(output.exists())
    }

    @Test
    fun failedExpansionPreservesOutput() {
        input.writeText("M\nM MACRO\nADD \$UNKNOWN 1\nMEND")
        output.writeText("old")
        assertFalse(runCommands("п", "7", "0"))
        assertContains(log.toString(Charsets.UTF_8), "Строка 3")
        assertEquals("old", output.readText())
    }
}
