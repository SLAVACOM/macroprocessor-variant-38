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
      var process =
          new ProcessBuilder(
                  Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                  "-Dfile.encoding=UTF-8",
                  "-Dstderr.encoding=UTF-8",
                  "-cp",
                  System.getProperty("java.class.path"),
                  "MainKt",
                  key)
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
    try (var files = Files.list(Path.of("examples/audit"))) {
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
