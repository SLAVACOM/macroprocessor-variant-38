package macro.engine

/** Полное раскрытие исходного текста. */
interface BatchProcessor {
    /**
     * Раскрывает макросы и возвращает результирующий текст.
     *
     * @param source исходный текст программы.
     * @throws IllegalStateException если исходник содержит ошибку.
     */
    fun process(source: String): String
}

/** Движок, предоставляющий также пошаговую обработку. */
interface Processor : BatchProcessor {
    /** Создаёт независимый сеанс с пустыми таблицами и выходом. */
    fun newSession(): ProcessingSession

    override fun process(source: String): String {
        val session = newSession()
        session.steps(source).forEach { }
        return session.result()
    }
}

/**
 * Промежуточное состояние одного запуска. Вызовы и итерация событий должны
 * выполняться последовательно. Снимки таблиц отражают последний выполненный шаг.
 */
interface ProcessingSession {
    val pass: Int

    /**
     * Лениво выполняет программу по шагам и обновляет состояние сеанса.
     *
     * @param source исходник, сохраняющийся на всём протяжении запуска.
     * @return последовательность событий одного запуска.
     */
    fun steps(source: String): Sequence<ProcessingEvent>

    fun result(): String

    fun definitions(): List<DefinitionSnapshot>

    fun globals(): List<VariableSnapshot>
}

/** Событие макрообработки, при наличии привязанное к исходной строке. */
sealed interface ProcessingEvent {
    /** Номер строки с единицы или null для границы прохода. */
    val sourceLine: Int? get() = null
}

/** Обработана очередная строка программы или раскрываемого тела. */
data class LineProcessed(
    override val sourceLine: Int,
) : ProcessingEvent

/** Определение добавлено в таблицу макросов. */
data class DefinitionRegistered(
    override val sourceLine: Int,
) : ProcessingEvent

/** Завершён этап обработки с номером [pass]. */
data class PassCompleted(
    val pass: Int,
) : ProcessingEvent

/** Заголовок и строки тела одного зарегистрированного макроса. */
data class DefinitionSnapshot(
    val header: String,
    val body: List<String>,
)

/** Текущее значение глобальной переменной макропроцессора. */
data class VariableSnapshot(
    val name: String,
    val value: Int,
)
