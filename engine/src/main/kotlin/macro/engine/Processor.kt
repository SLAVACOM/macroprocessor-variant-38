package macro.engine

/** Полное раскрытие исходного текста. */
interface BatchProcessor {
    fun process(source: String): String
}

/** Движок, предоставляющий также пошаговую обработку. */
interface Processor : BatchProcessor {
    fun newSession(): ProcessingSession

    override fun process(source: String): String {
        val session = newSession()
        session.steps(source).forEach { }
        return session.result()
    }
}

interface ProcessingSession {
    val pass: Int
    fun steps(source: String): Sequence<ProcessingEvent>
    fun result(): String
    fun definitions(): List<DefinitionSnapshot>
    fun globals(): List<VariableSnapshot>
}


sealed interface ProcessingEvent {
    val sourceLine: Int? get() = null
}

data class LineProcessed(override val sourceLine: Int) : ProcessingEvent
data class DefinitionRegistered(override val sourceLine: Int) : ProcessingEvent
data class PassCompleted(val pass: Int) : ProcessingEvent

data class DefinitionSnapshot(val header: String, val body: List<String>)
data class VariableSnapshot(val name: String, val value: Int)
