import macro.engine.PassCompleted
import macro.engine.ProcessingEvent
import macro.engine.Processor
import java.awt.BorderLayout
import java.awt.Dimension
import java.io.File
import java.util.concurrent.ExecutionException
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTable
import javax.swing.JTextArea
import javax.swing.KeyStroke
import javax.swing.SwingWorker

/**
 * Открывает редактор и отображает состояние пошагового сеанса макрообработки.
 * Функция вызывается в потоке событий Swing.
 *
 * @param processor движок, создающий сеансы для редактора.
 */
fun window(processor: Processor) {
    val frame = JFrame("Макропроцессор · вариант 38")
    val source = JTextArea(Processor::class.java.getResource("/demo.asm")!!.readText())
    val result = JTextArea().apply { isEditable = false }
    val mono = java.awt.Font("Monospaced", java.awt.Font.PLAIN, 14)
    source.font = mono
    result.font = mono

    /**
     * Создаёт панель с рамкой и заголовком.
     *
     * @param title заголовок рамки.
     * @param child содержимое панели.
     * @return готовая панель.
     */
    fun panel(
        title: String,
        child: JComponent,
    ) = JPanel(BorderLayout()).apply {
        border = BorderFactory.createTitledBorder(title)
        add(child)
    }

    /**
     * Создаёт таблицу с нередактируемыми ячейками.
     *
     * @param headers названия столбцов.
     * @return таблица для отображения состояния сеанса.
     */
    fun table(vararg headers: String) =
        JTable(
            object : javax.swing.table.DefaultTableModel(headers, 0) {
                /**
                 * Запрещает редактирование ячеек.
                 *
                 * @param row индекс строки.
                 * @param column индекс столбца.
                 * @return false для любой ячейки.
                 */
                override fun isCellEditable(
                    row: Int,
                    column: Int,
                ) = false
            },
        ).apply {
            fillsViewportHeight = true
            rowHeight = 22
        }
    val macros = table("Определение", "Строка тела")
    val variables = table("Имя", "Значение")

    /**
     * Заменяет содержимое таблицы.
     *
     * @param table таблица с моделью DefaultTableModel.
     * @param rows новые строки в порядке отображения.
     */
    fun showRows(
        table: JTable,
        rows: List<List<String>>,
    ) {
        val model = table.model as javax.swing.table.DefaultTableModel
        model.rowCount = 0
        rows.forEach { model.addRow(it.toTypedArray()) }
    }
    val status = JLabel("Готов к обработке")
    val tools = JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT))

    val examples =
        mapOf(
            "Основной пример" to "/demo.asm",
            "Именованные аргументы" to "/examples/01-keywords.asm",
            "Вложенные условия IF" to "/examples/06-conditions.asm",
            "Вызов до определения" to "/examples/02-forward.asm",
            "Вложенные определения" to "/examples/03-nested.asm",
        )
    val examplePicker = JComboBox((listOf("Выберите пример…") + examples.keys).toTypedArray())
    val exampleBar =
        JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT)).apply {
            add(JLabel("Готовые примеры").apply { labelFor = examplePicker })
            add(examplePicker)
        }

    /** Элементы управления, блокируемые на время фоновой обработки. */
    val editingControls = mutableListOf<JComponent>(examplePicker)

    /**
     * Добавляет кнопку на панель и в список блокируемых элементов.
     *
     * @param title текст на кнопке.
     * @param action действие, выполняемое при нажатии.
     * @return зарегистрированная кнопка.
     */
    fun button(
        title: String,
        action: () -> Unit,
    ) = JButton(title).apply {
        addActionListener {
            try {
                action()
            } catch (e: Exception) {
                status.text = e.message
            }
        }
        tools.add(this)
        editingControls.add(this)
    }
    val chooser = JFileChooser()
    var openedFile: File? = null

    /** Сеанс, связанный с текущим текстом исходника. */
    var session = processor.newSession()

    /** Позиция в потоке событий текущего сеанса. */
    var iterator: Iterator<ProcessingEvent>? = null

    /** Признак того, что сеанс завершился или остановлен ошибкой. */
    var completed = false
    var failed = false

    /** Заменяет сеанс и очищает вывод, снятые с него таблицы и выделение строки. */
    fun reset() {
        session = processor.newSession()
        iterator = null
        completed = false
        failed = false
        result.text = ""
        showRows(macros, emptyList())
        showRows(variables, emptyList())
        status.text = "Готов к обработке"
        source.select(0, 0)
    }

    /**
     * Выполняет работу вне потока событий, временно блокируя редактирование.
     *
     * @param T тип результата фоновой операции.
     * @param work вычисление, выполняемое рабочим потоком.
     * @param finish обработчик успешного результата, вызываемый в потоке событий.
     */
    fun <T> inBackground(
        work: () -> T,
        finish: (T) -> Unit,
    ) {
        editingControls.forEach { it.isEnabled = false }
        source.isEditable = false
        object : SwingWorker<T, Void>() {
            /** Выполняет переданное вычисление в рабочем потоке SwingWorker. */
            override fun doInBackground(): T = work()

            /** Передаёт результат в поток событий и снимает блокировку редактора. */
            override fun done() {
                try {
                    finish(get())
                } catch (e: ExecutionException) {
                    status.text = (e.cause ?: e).message
                } catch (e: Exception) {
                    status.text = e.message
                } finally {
                    source.isEditable = true
                    editingControls.forEach { it.isEnabled = true }
                }
            }
        }.execute()
    }

    /**
     * Продвигает сеанс и обновляет редактор, сохраняя позицию для следующего шага.
     *
     * @param single true для одного события, false для фонового раскрытия.
     * @param onePass true для остановки на ближайшей границе прохода.
     */
    fun advance(
        single: Boolean,
        onePass: Boolean = false,
        after: ((String) -> Unit)? = null,
    ) {
        if (completed) {
            if (!failed && after != null) inBackground({ session.result() }, after)
            return
        }
        val cursor = iterator ?: session.steps(source.text).iterator().also { iterator = it }
        var event: ProcessingEvent? = null

        /**
         * Продвигает курсор и запоминает последнее событие для отображения.
         *
         * @return ошибка обработки или null при успешном продвижении.
         */
        fun consume(): Exception? =
            try {
                do {
                    if (!cursor.hasNext()) {
                        completed = true
                        break
                    }
                    event = cursor.next()
                    if (onePass && event is PassCompleted) break
                } while (!single)
                null
            } catch (e: Exception) {
                completed = true
                e
            }

        /**
         * Обновляет состояние, таблицы, выход и выделение строки в потоке событий.
         *
         * @param error ошибка, остановившая обработку, или null.
         */
        fun display(error: Exception?) {
            failed = error != null
            val line = event?.sourceLine
            status.text =
                when {
                    error != null -> error.message
                    completed -> "Обработка завершена · вариант 38"
                    event is PassCompleted -> "Первый проход завершён · таблица определений готова"
                    else -> "Проход ${session.pass} · строка $line"
                }
            showRows(
                macros,
                session.definitions().flatMap { definition ->
                    definition.body.ifEmpty { listOf("") }.mapIndexed { i, text -> listOf(if (i == 0) definition.header else "", text) }
                },
            )
            showRows(variables, session.globals().map { listOf(it.name, it.value?.toString() ?: "не задано") })
            result.text = session.result()
            if (line != null) source.select(source.getLineStartOffset(line - 1), source.getLineEndOffset(line - 1))
            if (completed && !failed) after?.invoke(result.text)
        }

        if (single) display(consume()) else inBackground(::consume, ::display)
    }
    source.document.addDocumentListener(
        object : javax.swing.event.DocumentListener {
            /**
             * Сбрасывает состояние после вставки текста.
             *
             * @param e событие изменения исходника.
             */
            override fun insertUpdate(e: javax.swing.event.DocumentEvent) = reset()

            /**
             * Сбрасывает состояние после удаления текста.
             *
             * @param e событие изменения исходника.
             */
            override fun removeUpdate(e: javax.swing.event.DocumentEvent) = reset()

            /**
             * Сбрасывает состояние после изменения атрибутов документа.
             *
             * @param e событие изменения исходника.
             */
            override fun changedUpdate(e: javax.swing.event.DocumentEvent) = reset()
        },
    )
    examplePicker.addActionListener {
        val title = examplePicker.selectedItem as? String ?: return@addActionListener
        val path = examples[title] ?: return@addActionListener
        try {
            val resource = checkNotNull(Processor::class.java.getResource(path)) { "Не удалось открыть пример «$title»" }
            source.text = resource.readText()
            openedFile = null
            status.text = "Загружен пример «$title»"
        } catch (e: Exception) {
            status.text = e.message ?: "Не удалось открыть пример «$title»"
        } finally {
            examplePicker.selectedIndex = 0
        }
    }
    button("Открыть файл…") {
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            source.text = chooser.selectedFile.readText().removePrefix("\uFEFF")
            openedFile = chooser.selectedFile
        }
    }
    button("Следующий шаг") { advance(true) }
    button("До конца прохода") { advance(false, true) }
    button("Раскрыть макросы") { advance(false) }
    button("Заново") { reset() }
    button("Сохранить результат") {
        advance(false) { expanded ->
            if (chooser.showSaveDialog(frame) == JFileChooser.APPROVE_OPTION) {
                val file = chooser.selectedFile
                checkDestination(openedFile, file)
                if (!file.exists() ||
                    JOptionPane.showConfirmDialog(
                        frame,
                        "Заменить содержимое файла " + file.name + "?",
                        "Сохранение результата",
                        JOptionPane.YES_NO_OPTION,
                    ) == JOptionPane.YES_OPTION
                ) {
                    file.writeText(expanded + "\n")
                    status.text = "Результат сохранён"
                }
            }
        }
    }
    /** Действие открытия встроенного справочника для кнопки и клавиши F1. */
    val help =
        object : AbstractAction("Справка (F1)") {
            /**
             * Открывает справочник макроязыка и режимов запуска.
             *
             * @param event событие кнопки или клавиши.
             */
            override fun actionPerformed(event: java.awt.event.ActionEvent?) {
                val text = Processor::class.java.getResource("/help.txt")!!.readText()
                val area =
                    JTextArea(text, 24, 76).apply {
                        isEditable = false
                        lineWrap = true
                        wrapStyleWord = true
                        caretPosition = 0
                    }
                JOptionPane.showMessageDialog(
                    frame,
                    JScrollPane(area),
                    "Справочник — вариант 38",
                    JOptionPane.INFORMATION_MESSAGE,
                )
            }
        }
    tools.add(JButton(help))
    frame.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("F1"), "help")
    frame.rootPane.actionMap.put("help", help)
    val tables =
        JPanel(java.awt.GridLayout(2, 1)).apply {
            add(panel("Таблица макроопределений", JScrollPane(macros)))
            add(panel("Глобальные переменные", JScrollPane(variables)))
        }
    val columns =
        JPanel(java.awt.GridLayout(1, 3, 6, 0)).apply {
            add(panel("Исходный код", JScrollPane(source)))
            add(tables)
            add(panel("Результат раскрытия", JScrollPane(result)))
        }
    val toolbar =
        JPanel(BorderLayout()).apply {
            add(exampleBar, BorderLayout.NORTH)
            add(tools, BorderLayout.CENTER)
        }
    frame.add(toolbar, BorderLayout.NORTH)
    frame.add(columns)
    frame.add(status, BorderLayout.SOUTH)
    frame.preferredSize = Dimension(1080, 620)
    frame.defaultCloseOperation = JFrame.EXIT_ON_CLOSE
    frame.pack()
    frame.setLocationRelativeTo(null)
    frame.isVisible = true
}
