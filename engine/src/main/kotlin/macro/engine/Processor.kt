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
    fun steps(source: String): Sequence<Int>
    fun result(): String
    fun definitions(): List<List<String>>
    fun globals(): List<List<String>>
}
