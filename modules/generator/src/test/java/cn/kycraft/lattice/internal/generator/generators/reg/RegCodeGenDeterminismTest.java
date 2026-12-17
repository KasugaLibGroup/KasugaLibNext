package cn.kycraft.lattice.internal.generator.generators.reg;

import cn.kycraft.lattice.internal.generator.SourceCodeWriter;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegCodeGenDeterminismTest {
    private static final String TEMPLATE = """
            package probe;
            import cn.kycraft.lattice.internal.generator.annotations.RegGenerator;
            import java.util.Map;
            @RegGenerator.Modifier(
                    type = "MapMethods",
                    target = Map.class,
                    enumeration = {%s}
            )
            public class ProbeReg {
            }
            """;

    private static JavaParser parser() {
        ParserConfiguration configuration = new ParserConfiguration();
        configuration.setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17);
        configuration.setSymbolResolver(new JavaSymbolSolver(new CombinedTypeSolver(new ReflectionTypeSolver(false))));
        return new JavaParser(configuration);
    }

    private static Map<String, String> generate(Path root, String enumeration) throws IOException {
        Path sourceFile = root.resolve("src/probe/ProbeReg.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, TEMPLATE.formatted(enumeration));
        CompilationUnit unit = parser().parse(sourceFile).getResult().orElseThrow();
        Path output = root.resolve("generated");
        new RegCodeGen().generate(unit, new SourceCodeWriter(output));
        Map<String, String> generated = new TreeMap<>();
        try (var files = Files.walk(output)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                generated.put(output.relativize(file).toString(), Files.readString(file));
            }
        }
        return generated;
    }

    @Test
    void generatedModifierAndConfigurationOrderIsStableAndSorted(@TempDir Path temporary) throws IOException {
        String enumeration = "\"getOrDefault\", \"size\", \"get\", \"isEmpty\", \"keySet\"";
        Map<String, String> baseline = generate(temporary.resolve("baseline"), enumeration);
        assertTrue(baseline.containsKey("ProbeRegModifiers.java"));
        assertTrue(baseline.containsKey("ProbeRegConfigurations.java"));
        for (int i = 0; i < 24; i++) {
            assertEquals(baseline, generate(temporary.resolve("run-" + i), enumeration));
        }
        // Annotation enumeration order must not leak into generated member order either.
        Map<String, String> reversed = generate(temporary.resolve("reversed"),
                "\"keySet\", \"isEmpty\", \"get\", \"getOrDefault\", \"size\"");
        assertEquals(baseline, reversed);

        List<String> methods = new ArrayList<>();
        Matcher matcher = Pattern.compile("(?m)^\\s+public default \\S+ (\\w+)\\(")
                .matcher(baseline.get("ProbeRegConfigurations.java"));
        while (matcher.find()) {
            methods.add(matcher.group(1));
        }
        assertEquals(List.of("get", "getOrDefault", "isEmpty", "keySet", "size"), methods);
    }
}
