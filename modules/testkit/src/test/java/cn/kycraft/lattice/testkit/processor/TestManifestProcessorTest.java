package cn.kycraft.lattice.testkit.processor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import cn.kycraft.lattice.testkit.report.ReportCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TestManifestProcessorTest {
  @TempDir Path temporary;

  @Test void missingProcessorOutputFailsBeforeJavaCompilerRuns() {
    Path missing = temporary.resolve("missing-processor");
    IllegalStateException failure = assertThrows(IllegalStateException.class, () -> requireProcessorOutput(missing));
    assertTrue(failure.getMessage().contains(missing.toString()), failure.getMessage());
    assertTrue(failure.getMessage().contains(":modules:testkit:compileProcessorJava"), failure.getMessage());
  }

  @Test void emitsOrderedManifestAndOverwritesItWithEmptyManifestAfterTestsAreRemoved() throws Exception {
    Path classes = temporary.resolve("classes");
    Path generated = temporary.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String source = "package sample;"
        + "import cn.kycraft.lattice.testkit.*;"
        + "@LatticeTest(id=\"compile-case\", tags={\"smoke\"}, fixtureId=\"world-a\","
        + "backends={ExecutionEnvironment.WINDOWED_CLIENT,ExecutionEnvironment.HEADLESS_CLIENT},"
        + "requires={TestCapability.SERVER_READ})"
        + "public final class Case extends LatticeTestCase { protected void execute(TestContext c) {} }";
    String second = "package sample;"
        + "import cn.kycraft.lattice.testkit.*;"
        + "@LatticeTest(id=\"compile-second\", backends={ExecutionEnvironment.HEADLESS_CLIENT}, requires={})"
        + "public final class Second extends LatticeTestCase { protected void execute(TestContext c) {} }";
    Compilation compiled = compile(classes, generated, new Source("sample.Case", source), new Source("sample.Second", second));
    assertTrue(compiled.success(), compiled.output());
    Path manifest = classes.resolve("META-INF/lattice/test-manifest-v1.json");
    String content = Files.readString(manifest);
    assertTrue(content.contains("\"schemaVersion\":1"));
    assertTrue(content.contains("\"class\":\"sample.Case\""));
    assertTrue(content.contains("\"class\":\"sample.Second\""));
    assertTrue(content.contains("\"requires\":[]"));
    assertTrue(content.contains("\"backends\":[\"windowed_client\",\"headless_client\"]"));
    assertTrue(content.contains("\"requires\":[\"SERVER_READ\"]"));
    assertFalse(content.contains("className"));

    Compilation noTests = compile(classes, generated, new Source("sample.Empty", "package sample; public final class Empty {}"));
    assertTrue(noTests.success(), noTests.output());
    assertTrue(Files.readString(manifest).equals("{\"schemaVersion\":1,\"entries\":[]}\n"));
  }

  @Test void rejectsLatticeTestThatOmitsExplicitRequires() throws Exception {
    Path classes = temporary.resolve("classes");
    Path generated = temporary.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String source = "package sample;"
        + "import cn.kycraft.lattice.testkit.*;"
        + "@LatticeTest(id=\"missing-requires\", backends={ExecutionEnvironment.HEADLESS_CLIENT})"
        + "public final class MissingRequires extends LatticeTestCase { protected void execute(TestContext c) {} }";
    Compilation result = compile(classes, generated, new Source("sample.MissingRequires", source));
    assertFalse(result.success());
    assertTrue(result.output().contains("requires"), result.output());
    assertFalse(Files.exists(classes.resolve("META-INF/lattice/test-manifest-v1.json")));
  }

  @Test void emitsBinaryNameAndCompilesPublicStaticNestedTest() throws Exception {
    Path classes = temporary.resolve("classes");
    Path generated = temporary.resolve("generated");
    Files.createDirectories(classes);
    Files.createDirectories(generated);
    String source = "package sample; import cn.kycraft.lattice.testkit.*; public final class Outer {"
        + "@LatticeTest(id=\"nested-case\", backends={ExecutionEnvironment.HEADLESS_CLIENT}, requires={})"
        + "public static final class Nested extends LatticeTestCase { public Nested() {} protected void execute(TestContext c) {} } }";
    Compilation compiled = compile(classes, generated, new Source("sample.Outer", source));
    assertTrue(compiled.success(), compiled.output());
    assertTrue(Files.exists(classes.resolve("sample/Outer$Nested.class")));
    String manifest = Files.readString(classes.resolve("META-INF/lattice/test-manifest-v1.json"));
    assertTrue(manifest.contains("\"class\":\"sample.Outer$Nested\""), manifest);
  }

  private Compilation compile(Path classes, Path generated, JavaFileObject... units) throws Exception {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler == null) throw new IllegalStateException("A JDK compiler is required for processor tests");
    Path mainOutput = Path.of(ReportCodec.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Path processorOutput = requireProcessorOutput(mainOutput.getParent().resolve("processor"));
    String classpath = System.getProperty("java.class.path");
    String processorPath = processorOutput.toString();
    List<String> options = List.of("--release", "21", "-classpath", classpath, "-processorpath", processorPath,
        "-processor", "cn.kycraft.lattice.testkit.processor.TestManifestProcessor", "-d", classes.toString(), "-s", generated.toString());
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    StringWriter output = new StringWriter();
    boolean success;
    try (var fileManager = compiler.getStandardFileManager(diagnostics, null, null)) {
      success = Boolean.TRUE.equals(compiler.getTask(output, fileManager, diagnostics, options, null, List.of(units)).call());
    }
    diagnostics.getDiagnostics().forEach(d -> output.append(d.toString()).append('\n'));
    return new Compilation(success, output.toString());
  }

  private record Compilation(boolean success, String output) {}

  private static Path requireProcessorOutput(Path output) {
    Path processorClass = output.resolve("cn/kycraft/lattice/testkit/processor/TestManifestProcessor.class");
    if (!Files.isRegularFile(processorClass)) {
      throw new IllegalStateException("Processor tests require current compiled output at " + processorClass
          + "; run :modules:testkit:compileProcessorJava (normally scheduled by :modules:testkit:test).");
    }
    return output;
  }

  private static final class Source extends SimpleJavaFileObject {
    private final String source;
    private Source(String className, String source) {
      super(URI.create("string:///" + className.replace('.', '/') + JavaFileObject.Kind.SOURCE.extension), JavaFileObject.Kind.SOURCE);
      this.source = source;
    }
    @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return source; }
  }
}
