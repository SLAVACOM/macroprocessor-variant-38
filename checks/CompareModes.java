import java.awt.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import macro.engine.Processor;

/**
 * Сверяет один набор сценариев при прямом вызове ядра, в отдельном процессе CLI и в редакторе
 * Swing. Запускается из корня варианта с библиотеками, подготовленными задачей installDist.
 */
class CompareModes {
  static final List<Component> controls = new ArrayList<>();

  static void collect(Container root) {
    for (Component child : root.getComponents()) {
      controls.add(child);
      if (child instanceof Container container) collect(container);
    }
  }

  static void press(String title) {
    button(title).doClick(0);
  }

  static JButton button(String title) {
    return controls.stream()
        .filter(c -> c instanceof JButton b && title.equals(b.getText()))
        .map(c -> (JButton) c)
        .findFirst()
        .orElseThrow();
  }

  static void awaitEditor() throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    boolean[] ready = {false};
    do {
      SwingUtilities.invokeAndWait(() -> ready[0] = button("Раскрыть макросы").isEnabled());
      if (ready[0]) return;
      Thread.sleep(25);
    } while (System.nanoTime() < deadline);
    throw new AssertionError("GUI worker timeout");
  }

  static JFileChooser findChooser(Container root) {
    for (Component child : root.getComponents()) {
      if (child instanceof JFileChooser chooser) return chooser;
      if (child instanceof Container container) {
        var nested = findChooser(container);
        if (nested != null) return nested;
      }
    }
    return null;
  }

  static javax.swing.Timer choose(String button, Path file) {
    javax.swing.Timer timer =
        new javax.swing.Timer(
            100,
            e -> {
              for (Window w : Window.getWindows()) {
                if (!w.isShowing()) continue;
                var chooser = findChooser(w);
                if (chooser != null) {
                  chooser.setSelectedFile(file.toAbsolutePath().toFile());
                  chooser.approveSelection();
                  ((javax.swing.Timer) e.getSource()).stop();
                  break;
                }
              }
            });
    timer.start();
    press(button);
    return timer;
  }

  static JTextArea area(boolean editable) {
    return controls.stream()
        .filter(c -> c instanceof JTextArea a && a.isEditable() == editable)
        .map(c -> (JTextArea) c)
        .findFirst()
        .orElseThrow();
  }

  static void require(boolean condition, String context) {
    if (!condition) throw new AssertionError(context);
  }

  static String normalized(String s) {
    return s.replace("\r\n", "\n").stripTrailing();
  }

  static void checkHelp(JFrame frame, String variant) {
    var root = frame.getRootPane();
    var binding =
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke("F1"));
    require(binding != null && root.getActionMap().get(binding) != null, "F1 binding");
    boolean[] found = {false};
    var timer =
        new javax.swing.Timer(
            100,
            event -> {
              for (Window window : Window.getWindows()) {
                if (window instanceof JDialog dialog
                    && dialog.isShowing()
                    && dialog.getTitle().equals("Справочник — вариант " + variant)) {
                  var previous = new ArrayList<>(controls);
                  collect(dialog);
                  found[0] =
                      controls.stream()
                          .anyMatch(
                              c ->
                                  c instanceof JTextArea a
                                      && !a.isEditable()
                                      && a.getText().contains("ИМЯ MACRO")
                                      && a.getText().contains("Вариант " + variant));
                  controls.clear();
                  controls.addAll(previous);
                  dialog.dispose();
                }
              }
            });
    timer.start();
    try {
      root.getActionMap().get(binding).actionPerformed(null);
    } finally {
      timer.stop();
    }
    require(found[0], "F1 help content");
  }

  static void checkCliKeys() throws Exception {
    for (String key : List.of("-help", "/help", "/?", "help", "--help", "//help", "-/help")) {
      // On Windows java.exe expands an unquoted /? against single-letter entries on the drive.
      String argument = key.equals("/?") && java.io.File.separatorChar == '\\' ? "\"/?\"" : key;
      var process =
          new ProcessBuilder(
                  Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                  "-Dfile.encoding=UTF-8",
                  "-Dstderr.encoding=UTF-8",
                  "-cp",
                  System.getProperty("java.class.path"),
                  "MainKt",
                  argument)
              .redirectErrorStream(true)
              .start();
      require(process.waitFor(10, TimeUnit.SECONDS), "CLI help timeout");
      String output =
          new String(
              process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      require(
          process.exitValue() == (List.of("-help", "/help", "/?").contains(key) ? 0 : 1)
              && output.contains("-input_file")
              && output.contains("F1"),
          "CLI key " + key);
    }
  }

  /** Итератор запрещает новое чтение до разрешения теста и после первого прохода. */
  static final class Feed implements java.util.Iterator<String> {
    final String[] rows;
    int limit, read;

    Feed(String... rows) {
      this.rows = rows;
    }

    public boolean hasNext() {
      require(read < limit, "requested a future line after " + read);
      return read < rows.length;
    }

    public String next() {
      require(read < limit && read < rows.length, "read ahead");
      return rows[read++];
    }
  }

  static void checkTwoPass(Processor engine) {
    var feed =
        new Feed(
            "VAR I 1",
            "C",
            "P",
            "P MACRO",
            "C MACRO",
            "L: ADD $I 2",
            "JMP L",
            "MEND",
            "NOP",
            "MEND",
            "L_C_0: RET",
            "END");
    var session = engine.newSession();
    var events = session.steps(feed).iterator();
    for (int line = 1; line <= feed.rows.length; line++) {
      feed.limit = line;
      var event = events.next();
      require(event.getSourceLine() == line && feed.read == line, "read ahead at " + line);
      require(
          session.getPass() == 1 && session.result().isEmpty() && session.globals().isEmpty(),
          "early execution");
      require(
          session.definitions().size() == (line < 8 ? 0 : line < 10 ? 1 : 2), "MEND at " + line);
    }
    feed.limit++;
    require(
        events.next() instanceof macro.engine.PassCompleted && session.getPass() == 1,
        "missing boundary");
    feed.limit = 0;
    require(session.definitions().get(0).getHeader().equals("C MACRO"), "nested name");
    require(session.definitions().get(1).getBody().equals(List.of("NOP")), "nested body leaked");
    while (events.hasNext()) {
      require(
          !(events.next() instanceof macro.engine.PassCompleted) && session.getPass() == 2,
          "extra pass");
    }
    require(
        session.result().equals("L_C_0_1: ADD 1 2\nJMP L_C_0_1\nNOP\nL_C_0: RET\nEND"),
        "pass 2 labels");
    var early = new Feed("WHILE I<2", "BYTE C'broken");
    early.limit = 1;
    try {
      engine.process(early);
      throw new AssertionError("forbidden loop accepted");
    } catch (IllegalStateException ex) {
      require(
          ex.getMessage().startsWith("Строка 1: Директива WHILE") && early.read == 1,
          "first-pass stop");
    }
    System.out.println(
        "OK two passes, deferred execution, nested MEND, label reservation and streaming");
  }

  /**
   * Выполняет проверку интерфейсов и сравнивает результаты всех входов из examples/audit.
   *
   * @param args номер варианта в первом аргументе
   * @throws Exception если проверку прервала ошибка ввода-вывода или запуска
   */
  public static void main(String[] args) throws Exception {
    String variant = args[0];
    checkCliKeys();
    Processor engine = MainKt.createProcessor();
    checkTwoPass(engine);
    Path scratch = Files.createTempDirectory("macro audit ");
    Path output = scratch.resolve("actual result.asm");
    MainKt.main(new String[0]);
    JFrame[] frame = new JFrame[1];
    SwingUtilities.invokeAndWait(
        () -> {
          frame[0] = (JFrame) Frame.getFrames()[0];
          require(frame[0].isShowing() && frame[0].getTitle().endsWith(variant), "GUI startup");
          collect(frame[0]);
          checkHelp(frame[0], variant);
          press("Следующий шаг");
        });
    if (variant.equals("38")) {
      SwingUtilities.invokeAndWait(() -> press("До конца прохода"));
      awaitEditor();
      SwingUtilities.invokeAndWait(
          () -> {
            require(area(false).getText().isEmpty(), "pass 1 emitted code");
            require(
                controls.stream().anyMatch(c -> c instanceof JTable t && t.getRowCount() > 1),
                "macro table empty");
            press("До конца прохода");
          });
      awaitEditor();
      String demoOutput = normalized(Files.readString(Path.of("examples/result.asm")));
      SwingUtilities.invokeAndWait(
          () -> require(normalized(area(false).getText()).equals(demoOutput), "pass 2 output"));
    }
    SwingUtilities.invokeAndWait(
        () -> {
          press("Заново");
          require(
              controls.stream().noneMatch(c -> c instanceof JTable t && t.getRowCount() > 0),
              "reset");
        });
    Path demo = Path.of("src/main/resources/demo.asm");
    Path saved = scratch.resolve("gui saved.asm");
    Path custom = scratch.resolve("gui input.asm");
    Files.writeString(custom, "NOP\n");
    SwingUtilities.invokeAndWait(() -> choose("Открыть файл…", custom).stop());
    // Исходный файл должен сохраниться даже при ошибочном выборе пути в диалоге.
    var original = Files.readString(custom);
    var samePath =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dfile.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8",
                "-cp",
                System.getProperty("java.class.path"),
                "MainKt",
                "-input_file",
                custom.toString(),
                "-output_file",
                custom.toString())
            .redirectErrorStream(true)
            .start();
    require(
        samePath.waitFor(10, TimeUnit.SECONDS)
            && samePath.exitValue() == 1
            && new String(
                    samePath.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8)
                .contains("другой файл")
            && Files.readString(custom).equals(original),
        "same CLI path");
    javax.swing.Timer[] protect = new javax.swing.Timer[1];
    SwingUtilities.invokeAndWait(() -> protect[0] = choose("Сохранить результат", custom));
    awaitEditor();
    SwingUtilities.invokeAndWait(
        () -> {
          protect[0].stop();
          require(
              controls.stream()
                  .anyMatch(
                      c ->
                          c instanceof JLabel l
                              && l.getText() != null
                              && l.getText().contains("другой файл")),
              "same GUI path");
        });
    require(Files.readString(custom).equals(original), "input preserved");
    System.out.println("OK same path CLI and GUI");
    var picker =
        controls.stream()
            .filter(c -> c instanceof JComboBox<?>)
            .map(c -> (JComboBox<?>) c)
            .findFirst()
            .orElseThrow();
    var samples =
        List.of(
            demo,
            Path.of("examples/audit/01-keywords.asm"),
            Path.of("examples/audit/06-conditions.asm"),
            Path.of("examples/audit/02-forward.asm"),
            Path.of("examples/audit/03-nested.asm"));
    var sampleInputs = new ArrayList<String>();
    for (Path sample : samples) sampleInputs.add(normalized(Files.readString(sample)));
    SwingUtilities.invokeAndWait(
        () -> {
          require(normalized(area(true).getText()).equals("NOP"), "GUI open");
          require(picker.getItemCount() == sampleInputs.size() + 1, "example count");
          for (int i = 0; i < sampleInputs.size(); i++) {
            picker.setSelectedIndex(i + 1);
            require(normalized(area(true).getText()).equals(sampleInputs.get(i)), "example " + i);
            require(area(false).getText().isEmpty(), "example resets the result");
          }
          picker.setSelectedIndex(1);
          press("Раскрыть макросы");
          require(
              !button("Раскрыть макросы").isEnabled(), "processing should run in the background");
          require(!picker.isEnabled(), "examples disabled during processing");
        });
    awaitEditor();
    SwingUtilities.invokeAndWait(
        () -> require(picker.isEnabled(), "examples enabled after processing"));
    javax.swing.Timer[] saveTimer = new javax.swing.Timer[1];
    SwingUtilities.invokeAndWait(() -> saveTimer[0] = choose("Сохранить результат", saved));
    try {
      awaitEditor();
      require(
          normalized(Files.readString(saved))
              .equals(normalized(Files.readString(Path.of("examples/result.asm")))),
          "GUI save");
    } finally {
      SwingUtilities.invokeAndWait(() -> saveTimer[0].stop());
    }
    Files.delete(saved);
    Files.delete(custom);
    SwingUtilities.invokeAndWait(
        () -> {
          require(!area(false).getText().isEmpty(), "demo result before reload");
          picker.setSelectedIndex(1);
          require(area(false).getText().isEmpty(), "reselecting the demo clears the result");
        });
    System.out.println("OK CLI keys and F1 help");
    try (var regular = Files.list(Path.of("examples/audit"));
        var extra = Files.list(Path.of("checks/extra"));
        var regression = Files.list(Path.of("checks/regression"))) {
      var files =
          java.util.stream.Stream.concat(
              java.util.stream.Stream.concat(regular, extra), regression);
      for (Path file : files.filter(p -> p.toString().endsWith(".asm")).sorted().toList()) {
        String source = Files.readString(file);
        String expected =
            normalized(Files.readString(Path.of(file.toString().replace(".asm", ".expected"))));
        boolean error = expected.startsWith("!");
        String diagnostic = error ? expected.substring(1) : "";
        try {
          String result = engine.process(source);
          require(!error && result.equals(expected), file + " engine: " + result);
        } catch (IllegalStateException ex) {
          require(error && ex.getMessage().startsWith(diagnostic), file + " engine: " + ex);
        }
        Files.writeString(output, "previous output");
        Path log = scratch.resolve("cli.log");
        var process =
            new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Dfile.encoding=UTF-8",
                    "-Dstderr.encoding=UTF-8",
                    "-cp",
                    System.getProperty("java.class.path"),
                    "MainKt",
                    "/output_file",
                    output.toString(),
                    "/input_file",
                    file.toString())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
          process.destroyForcibly();
          throw new AssertionError("CLI timeout " + file);
        }
        require(
            process.exitValue() == (error ? 1 : 0), file + " CLI exit: " + Files.readString(log));
        require(
            error
                ? Files.readString(output).equals("previous output")
                    && Files.readString(log).startsWith(diagnostic)
                : normalized(Files.readString(output)).equals(expected),
            file + " CLI output");
        SwingUtilities.invokeAndWait(
            () -> {
              area(true).setText(source);
              press("Раскрыть макросы");
            });
        awaitEditor();
        SwingUtilities.invokeAndWait(
            () -> {
              if (error)
                require(
                    controls.stream()
                        .anyMatch(
                            c ->
                                c instanceof JLabel l
                                    && l.getText() != null
                                    && l.getText().startsWith(diagnostic)),
                    file + " GUI diagnostic");
              else require(area(false).getText().equals(expected), file + " GUI output");
            });
        System.out.println("OK " + file.getFileName());
      }
    } finally {
      SwingUtilities.invokeAndWait(() -> frame[0].dispose());
      Files.deleteIfExists(output);
      Files.deleteIfExists(scratch.resolve("cli.log"));
      Files.delete(scratch);
    }
  }
}
