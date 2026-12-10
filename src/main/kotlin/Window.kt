import macro.engine.Processor
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.*

fun window(processor: Processor) {
    val frame = JFrame("Макропроцессор · вариант 38")
    val source = JTextArea(Processor::class.java.getResource("/demo.asm")!!.readText())
    val result = JTextArea().apply { isEditable = false }
    val mono = java.awt.Font("Monospaced", java.awt.Font.PLAIN, 14)
    source.font = mono
    result.font = mono
    fun panel(title: String, child: JComponent) = JPanel(BorderLayout()).apply {
        border = BorderFactory.createTitledBorder(title)
        add(child)
    }
    fun table(vararg headers: String) = JTable(object : javax.swing.table.DefaultTableModel(headers, 0) {
        override fun isCellEditable(row: Int, column: Int) = false
    }).apply { fillsViewportHeight = true; rowHeight = 22 }
    val macros = table("Определение", "Строка тела")
    val variables = table("Имя", "Значение")
    fun showRows(table: JTable, rows: List<List<String>>) {
        val model = table.model as javax.swing.table.DefaultTableModel
        model.rowCount = 0
        rows.forEach { model.addRow(it.toTypedArray()) }
    }
    val status = JLabel("Готов к обработке")
    val tools = JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT))
    fun button(title: String, action: () -> Unit) = JButton(title).apply {
        addActionListener { try { action() } catch (e: Exception) { status.text = e.message } }
        tools.add(this)
    }
    val chooser = JFileChooser()
    var session = processor.newSession()
    var iterator: Iterator<Int>? = null
    var completed = false
    fun reset() {
        session = processor.newSession()
        iterator = null
        completed = false
        result.text = ""
        showRows(macros, emptyList())
        showRows(variables, emptyList())
        status.text = "Готов к обработке"
        source.select(0,0)
    }
    fun advance(single: Boolean, onePass: Boolean = false) {
        if (completed) return
        val cursor = iterator ?: session.steps(source.text).iterator().also { iterator = it }
        var line = -1
        try {
            do {
                if (!cursor.hasNext()) { completed = true; break }
                line = cursor.next()
                if (line == 0 && onePass) break
            } while (!single)
            status.text = when {
                completed -> "Обработка завершена · вариант 38"
                line == 0 -> "Первый проход завершён · таблица определений готова"
                else -> "Проход ${session.pass} · строка $line"
            }
        } catch (e: Exception) {
            completed = true
            status.text = e.message
        }
        showRows(macros, session.definitions().flatMap { (header, body) ->
            body.lines().mapIndexed { i, text -> listOf(if (i == 0) header else "", text) }
        })
        showRows(variables, session.globals())
        result.text = session.result()
        if (line > 0) source.select(source.getLineStartOffset(line-1), source.getLineEndOffset(line-1))
    }
    source.document.addDocumentListener(object : javax.swing.event.DocumentListener {
        override fun insertUpdate(e: javax.swing.event.DocumentEvent) = reset()
        override fun removeUpdate(e: javax.swing.event.DocumentEvent) = reset()
        override fun changedUpdate(e: javax.swing.event.DocumentEvent) = reset()
    })
    button("Открыть") { if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) source.text = chooser.selectedFile.readText() }
    button("Следующий шаг") { advance(true) }
    button("До конца прохода") { advance(false, true) }
    button("Раскрыть макросы") { advance(false) }
    button("Заново") { reset() }
    button("Сохранить результат") {
        val expanded = processor.process(source.text)
        if (chooser.showSaveDialog(frame) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.writeText(expanded + "\n")
    }
    val help = object : AbstractAction("Справка (F1)") {
        override fun actionPerformed(event: java.awt.event.ActionEvent?) {
            val text = Processor::class.java.getResource("/help.txt")!!.readText()
            val area = JTextArea(text, 24, 76).apply {
                isEditable = false
                lineWrap = true
                wrapStyleWord = true
                caretPosition = 0
            }
            JOptionPane.showMessageDialog(frame, JScrollPane(area), "Справочник — вариант 38",
                JOptionPane.INFORMATION_MESSAGE)
        }
    }
    tools.add(JButton(help))
    frame.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("F1"), "help")
    frame.rootPane.actionMap.put("help", help)
    val tables = JPanel(java.awt.GridLayout(2,1)).apply {
        add(panel("Таблица макроопределений", JScrollPane(macros)))
        add(panel("Глобальные переменные", JScrollPane(variables)))
    }
    val columns = JPanel(java.awt.GridLayout(1,3,6,0)).apply {
        add(panel("Исходный код", JScrollPane(source)))
        add(tables)
        add(panel("Результат раскрытия", JScrollPane(result)))
    }
    frame.add(tools,BorderLayout.NORTH)
    frame.add(columns)
    frame.add(status,BorderLayout.SOUTH)
    frame.preferredSize = Dimension(1080,620)
    frame.defaultCloseOperation = JFrame.EXIT_ON_CLOSE
    frame.pack()
    frame.setLocationRelativeTo(null)
    frame.isVisible = true
}

