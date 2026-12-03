package builder.kasuga

import org.gradle.api.tasks.JavaExec
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertTrue

class KasugaResourceCompilerPluginTest {
    @ParameterizedTest
    @CsvSource([
            ',1.0.0',
            '2.3.4-nightly-abcdef123456,2.3.4-nightly-abcdef123456'
    ])
    void configuresCompilerDependencyAndClearsGeneratedResourcesBeforeCompilation(String kasugaVersion, String expectedVersion) {
        def project = ProjectBuilder.builder().withName('resource-consumer').build()
        project.extensions.extraProperties.set('mod_id', 'test_mod')
        if (kasugaVersion != null) project.extensions.extraProperties.set('kasugaVersion', kasugaVersion)
        project.pluginManager.apply('java')
        project.pluginManager.apply(KasugaResourceCompilerPlugin)

        def dependencies = project.configurations.getByName('resourceCompilerDependency').dependencies
        assertEquals(1, dependencies.size())
        def dependency = dependencies.first()
        assertEquals('lib.kasuga', dependency.group)
        assertEquals('resource-compiler', dependency.name)
        assertEquals(expectedVersion, dependency.version)

        def stale = project.file('src/compiled/resources/scripts/packages/removed/index.js')
        stale.parentFile.mkdirs()
        stale.text = 'stale'

        JavaExec compileResources = project.tasks.getByName('compileResources') as JavaExec
        assertEquals('lib.kasuga.resource.ResourceCompilerMain', compileResources.mainClass.get())
        def processResources = project.tasks.getByName('processResources')
        assertTrue(processResources.taskDependencies.getDependencies(processResources).contains(compileResources))
        compileResources.actions.first().execute(compileResources)

        assertFalse(stale.exists())
    }

    @ParameterizedTest
    @ValueSource(strings = ['modules', 'KasugaLibNext:modules'])
    void prefersInternalCompilerProjectsToAnExternalVersion(String parentPath) {
        def root = ProjectBuilder.builder().withName('resource-build').build()
        def parent = root
        parentPath.tokenize(':').each { name ->
            parent = ProjectBuilder.builder().withName(name).withParent(parent).build()
        }
        def compiler = ProjectBuilder.builder().withName('resource-compiler').withParent(parent).build()
        def consumer = ProjectBuilder.builder().withName('consumer').withParent(root).build()
        consumer.extensions.extraProperties.set('mod_id', 'test_mod')
        consumer.extensions.extraProperties.set('kasugaVersion', '2.3.4-nightly-abcdef123456')
        consumer.pluginManager.apply('java')

        consumer.pluginManager.apply(KasugaResourceCompilerPlugin)

        def dependencies = consumer.configurations.getByName('resourceCompilerDependency').dependencies
        assertEquals(1, dependencies.size())
        assertSame(compiler, dependencies.first().dependencyProject)
    }
}
