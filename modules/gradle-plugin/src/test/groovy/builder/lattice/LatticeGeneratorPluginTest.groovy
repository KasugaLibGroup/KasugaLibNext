package builder.lattice

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Path

import static org.junit.jupiter.api.Assertions.*

class LatticeGeneratorPluginTest {
    @TempDir
    Path temporary

    private File fixture() {
        def directory = temporary.resolve('consumer').toFile()
        directory.mkdirs()
        new File(directory, 'settings.gradle').text = "rootProject.name = 'consumer'\n"
        new File(directory, 'build.gradle').text = '''
            plugins { id 'java'; id 'builder.lattice.generator' }
            useGenerator(project)
        '''.stripIndent()
        def source = new File(directory, 'src/main/java/probe/Probe.java')
        source.parentFile.mkdirs()
        source.text = 'package probe; public class Probe {}\n'
        directory
    }

    private GradleRunner runner(File directory, List<String> arguments) {
        GradleRunner.create()
                .withProjectDir(directory)
                .withTestKitDir(temporary.resolve('testkit').toFile())
                .withPluginClasspath()
                .withArguments(CiMirror.argumentsWithInitScript(arguments + ['--offline', '--configuration-cache', '--console=plain']))
    }

    @Test
    void consumerWithoutTemplatesCompilesWithoutAGeneratorDependency() {
        def directory = fixture()
        new File(directory, 'build.gradle').append('''
            assert configurations.findByName('codeGenDependency') == null
            assert tasks.findByName('runGenerator') == null
        '''.stripIndent())
        runner(directory, ['compileJava']).build()
        assertTrue(new File(directory, 'build/classes/java/main/probe/Probe.class').isFile())
        def cached = runner(directory, ['compileJava']).build()
        assertTrue(cached.output.contains('Reusing configuration cache'), cached.output)
    }

    @Test
    void addingConsumerTemplatesInvalidatesCacheAndRejectsExternalGeneration() {
        def directory = fixture()
        runner(directory, ['help']).build()
        def template = new File(directory, 'src/codeTemplate/java/Generated.java')
        template.parentFile.mkdirs()
        template.text = 'package probe; public class Generated {}\n'
        def result = runner(directory, ['help']).buildAndFail()
        assertTrue(result.output.contains('Lattice generator is an internal tool'), result.output)
        assertTrue(result.output.contains('same Gradle build'), result.output)
    }

    @Test
    void internalProjectStillRunsItsLocalGeneratorAndCompilesTheOutput() {
        def directory = fixture()
        new File(directory, 'settings.gradle').append("include ':modules:generator'\n")
        def generator = new File(directory, 'modules/generator')
        generator.mkdirs()
        new File(generator, 'build.gradle').text = "plugins { id 'java' }\n"
        def main = new File(generator, 'src/main/java/cn/kycraft/lattice/internal/generator/LatticeCodeGen.java')
        main.parentFile.mkdirs()
        main.text = '''
            package cn.kycraft.lattice.internal.generator;
            import java.nio.file.*;
            public class LatticeCodeGen {
                public static void main(String[] args) throws Exception {
                    Path output = Path.of(args[1], "probe", "Generated.java");
                    Files.createDirectories(output.getParent());
                    Files.copy(Path.of(args[0], "Generated.java"), output, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        '''.stripIndent()
        def template = new File(directory, 'src/codeTemplate/java/Generated.java')
        template.parentFile.mkdirs()
        template.text = 'package probe; public class Generated {}\n'
        new File(directory, 'src/main/java/probe/Probe.java').text =
                'package probe; public class Probe { public Generated generated; }\n'
        new File(directory, 'build.gradle').append('''
            sourceSets.main.java.srcDir(layout.buildDirectory.dir('generated/sources/codegen/java/main'))
            assert configurations.codeGenDependency.dependencies.size() == 1
            assert configurations.codeGenDependency.dependencies.first().dependencyProject.path == ':modules:generator'
        '''.stripIndent())
        def result = runner(directory, ['compileJava']).build()
        assertNotNull(result.task(':runGenerator'))
        assertTrue(new File(directory, 'build/classes/java/main/probe/Generated.class').isFile())
        assertTrue(new File(directory, 'build/classes/java/main/probe/Probe.class').isFile())
    }
}
