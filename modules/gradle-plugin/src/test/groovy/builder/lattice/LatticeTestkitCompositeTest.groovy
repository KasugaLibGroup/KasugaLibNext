package builder.lattice

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import static org.junit.jupiter.api.Assertions.*

/** Exercises the real plugin and processor in a JDK-only lib composite and a separate consumer. */
class LatticeTestkitCompositeTest {
    @TempDir File temporaryDirectory

    @Test
    void separateConsumerInjectsProcessorFromLibCompositeAndCompilesManifest() {
        File sourceRoot = new File(System.getProperty('lattice.testkit.sourceRoot'))
        File producer = new File(temporaryDirectory, 'lib')
        File consumer = new File(temporaryDirectory, 'consumer')
        write(producer, 'settings.gradle', "rootProject.name = 'Lattice'\nincludeBuild 'gradle-plugin'\ninclude ':modules:testkit'\n")
        write(producer, 'build.gradle', '')
        // The plugin build shares the root publication convention and properties.
        write(temporaryDirectory, 'gradle/publication-channel.gradle',
                new File(sourceRoot, 'gradle/publication-channel.gradle').text)
        write(temporaryDirectory, 'gradle.properties',
                new File(sourceRoot, 'gradle.properties').text)

        // Keep included-build outputs independent of the plugin build running this test.
        // Compile its production sources rather than substituting a fake plugin classpath.
        String pluginBuild = new File(sourceRoot, 'modules/gradle-plugin/build.gradle').text
        pluginBuild += '\nsourceSets.main.groovy.srcDir(' + quote(new File(sourceRoot, 'modules/gradle-plugin/src/main/groovy')) + ')\n'
        pluginBuild += 'sourceSets.main.java.srcDir(' + quote(new File(sourceRoot, 'modules/gradle-plugin/src/main/java')) + ')\n'
        pluginBuild += 'sourceSets.main.java.srcDir(' + quote(new File(sourceRoot, 'modules/testkit/src/main/java')) + ')\n'
        write(producer, 'gradle-plugin/settings.gradle', "rootProject.name = 'gradle-plugin'\n")
        write(producer, 'gradle-plugin/build.gradle', pluginBuild)

        String testkitBuild = '''
plugins { id 'java-library' }
group = 'cn.kycraft.lattice'
version = '1.0.0'
java.toolchain.languageVersion = JavaLanguageVersion.of(21)
sourceSets {
    processor { compileClasspath += sourceSets.main.output }
}
configurations {
    testkitProcessor { canBeConsumed = true; canBeResolved = false }
}
tasks.register('processorJar', Jar) {
    archiveClassifier = 'processor'
    from sourceSets.processor.output
}
artifacts { testkitProcessor tasks.named('processorJar') }
'''
        testkitBuild += '\nsourceSets.processor.java.srcDir(' + quote(new File(sourceRoot, 'modules/testkit/src/processor/java')) + ')\n'
        testkitBuild += 'sourceSets.processor.resources.srcDir(' + quote(new File(sourceRoot, 'modules/testkit/src/processor/resources')) + ')\n'
        write(producer, 'modules/testkit/build.gradle', testkitBuild)
        ['LatticeTest.java', 'ExecutionEnvironment.java', 'TestCapability.java'].each { String name ->
            write(producer, 'modules/testkit/src/main/java/cn/kycraft/lattice/testkit/' + name,
                    new File(sourceRoot, 'modules/testkit/src/main/java/cn/kycraft/lattice/testkit/' + name).text)
        }
        // Only the nominal base/context are stubs: this regression concerns Gradle resolution,
        // while the actual annotation processor and its declaration types compile unchanged.
        write(producer, 'modules/testkit/src/main/java/cn/kycraft/lattice/testkit/LatticeTestCase.java',
                'package cn.kycraft.lattice.testkit; public abstract class LatticeTestCase { protected abstract void execute(TestContext context); }')
        write(producer, 'modules/testkit/src/main/java/cn/kycraft/lattice/testkit/TestContext.java',
                'package cn.kycraft.lattice.testkit; public final class TestContext {}')

        write(consumer, 'settings.gradle', '''
pluginManagement { includeBuild '../lib/gradle-plugin' }
rootProject.name = 'consumer'
includeBuild('../lib') {
    dependencySubstitution {
        substitute module('cn.kycraft.lattice:testkit') using project(':modules:testkit')
    }
}
''')
        write(consumer, 'build.gradle', '''
plugins { id 'java'; id 'builder.lattice.testkit' }
java.toolchain.languageVersion = JavaLanguageVersion.of(21)
dependencies {
    inGameTestCompileOnly 'cn.kycraft.lattice:testkit:1.0.0'
    inGameTestAnnotationProcessor group: 'cn.kycraft.lattice', name: 'testkit', version: '1.0.0', configuration: 'testkitProcessor'
}
tasks.register('verifyProcessorClasspath') {
    dependsOn 'compileInGameTestJava'
    doLast {
        def artifacts = configurations.inGameTestAnnotationProcessor.files
        assert artifacts.size() == 1
        def processor = artifacts.first()
        assert processor.name.endsWith('-processor.jar')
        def jar = new java.util.jar.JarFile(processor)
        try {
            assert jar.getEntry('cn/kycraft/lattice/testkit/processor/TestManifestProcessor.class') != null
            assert jar.getEntry('META-INF/services/javax.annotation.processing.Processor') != null
        } finally { jar.close() }
        println 'COMPOSITE_PROCESSOR_ARTIFACT=' + processor.name
    }
}
''')
        write(consumer, 'src/inGameTest/java/sample/CompositeCase.java', '''
package sample;
import cn.kycraft.lattice.testkit.*;
@LatticeTest(id="composite-case", tags={"composite"}, backends={ExecutionEnvironment.HEADLESS_CLIENT}, requires={TestCapability.SERVER_READ})
public final class CompositeCase extends LatticeTestCase {
    protected void execute(TestContext context) {}
}
''')

        def result = GradleRunner.create().withProjectDir(consumer)
                .withArguments(CiMirror.argumentsWithInitScript(['help', 'verifyProcessorClasspath', '--no-configuration-cache', '--console=plain', '--stacktrace']))
                .build()
        assertEquals(TaskOutcome.SUCCESS, result.task(':help').outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(':compileInGameTestJava').outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(':verifyProcessorClasspath').outcome)
        assertTrue(result.output.contains('COMPOSITE_PROCESSOR_ARTIFACT=testkit-1.0.0-processor.jar'), result.output)
        assertFalse(new File(consumer, 'modules/testkit').exists(), 'consumer must not contain a local testkit project')
        File manifestFile = new File(consumer, 'build/classes/java/inGameTest/META-INF/lattice/test-manifest-v1.json')
        assertTrue(manifestFile.isFile(), result.output)
        Map manifest = new JsonSlurper().parse(manifestFile) as Map
        assertEquals(1, manifest.schemaVersion)
        assertEquals([[id: 'composite-case', 'class': 'sample.CompositeCase', tags: ['composite'], fixtureId: '',
                       backends: ['headless_client'], requires: ['SERVER_READ']]], manifest.entries)
    }

    private static String quote(File path) { JsonOutput.toJson(path.absolutePath.replace(File.separator, '/')) }
    private static void write(File root, String path, String content) {
        File file = new File(root, path)
        file.parentFile.mkdirs()
        file.text = content
    }
}
