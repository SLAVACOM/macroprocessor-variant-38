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

    /**
     * Создаёт сеанс и полностью исчерпывает его последовательность событий.
     *
     * @param source исходный текст программы.
     * @return результат обработки всех проходов.
     * @throws IllegalStateException если исходник содержит ошибку.
     */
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
    /** Номер текущего прохода, начиная с единицы. */
    val pass: Int

    /**
     * Лениво выполняет программу по шагам и обновляет состояние сеанса.
     *
     * @param source исходник, сохраняющийся на всём протяжении запуска.
     * @return последовательность событий одного запуска.
     */
    fun steps(source: String): Sequence<ProcessingEvent>

    /** Возвращает накопленный вывод со строками, разделёнными LF. */
    fun result(): String

    /** Возвращает снимок таблицы определений в порядке регистрации. */
    fun definitions(): List<DefinitionSnapshot>

    /** Возвращает снимок текущих значений глобальных переменных. */
    fun globals(): List<VariableSnapshot>
}

/** Событие макрообработки, при наличии привязанное к исходной строке. */
sealed interface ProcessingEvent {
    /** Номер строки с единицы или null для границы прохода. */
    val sourceLine: Int? get() = null
}

/**
 * Обработана очередная строка программы или раскрываемого тела.
 *
 * @property sourceLine номер строки в исходнике, начиная с единицы.
 */
data class LineProcessed(
    override val sourceLine: Int,
) : ProcessingEvent

/**
 * Определение добавлено в таблицу макросов.
 *
 * @property sourceLine номер заголовка в исходнике, начиная с единицы.
 */
data class DefinitionRegistered(
    override val sourceLine: Int,
) : ProcessingEvent

/**
 * Завершён промежуточный проход.
 *
 * @property pass номер завершённого прохода.
 */
data class PassCompleted(
    /** Номер текущего прохода, начиная с единицы. */
    val pass: Int,
) : ProcessingEvent

/**
 * Снимок одного зарегистрированного макроса.
 *
 * @property header заголовок с именем и значениями параметров по умолчанию.
 * @property body строки тела для отображения в редакторе.
 */
data class DefinitionSnapshot(
    val header: String,
    val body: List<String>,
)

/**
 * Снимок глобальной переменной макропроцессора.
 *
 * @property name нормализованное имя.
 * @property value текущее целочисленное значение.
 */
data class VariableSnapshot(
    val name: String,
    val value: Int,
)
