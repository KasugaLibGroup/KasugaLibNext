package builder.lattice

import org.gradle.api.tasks.JavaExec
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertTrue

class LatticeResourceCompilerPluginTest {
    @ParameterizedTest
    @CsvSource([
            ',1.0.0',
            '2.3.4-nightly-abcdef123456,2.3.4-nightly-abcdef123456'
    ])
    void configuresCompilerDependencyAndClearsGeneratedResourcesBeforeCompilation(String latticeVersion, String expectedVersion) {
        def project = ProjectBuilder.builder().withName('resource-consumer').build()
        project.extensions.extraProperties.set('mod_id', 'test_mod')
        if (latticeVersion != null) project.extensions.extraProperties.set('latticeVersion', latticeVersion)
        project.pluginManager.apply('java')
        project.pluginManager.apply(LatticeResourceCompilerPlugin)

        def dependencies = project.configurations.getByName('resourceCompilerDependency').dependencies
        assertEquals(1, dependencies.size())
        def dependency = dependencies.first()
        assertEquals('cn.kycraft.lattice', dependency.group)
        assertEquals('resource-compiler', dependency.name)
        assertEquals(expectedVersion, dependency.version)

        def stale = project.file('src/compiled/resources/scripts/packages/removed/index.js')
        stale.parentFile.mkdirs()
        stale.text = 'stale'

        JavaExec compileResources = project.tasks.getByName('compileResources') as JavaExec
        assertEquals('cn.kycraft.lattice.resource.ResourceCompilerMain', compileResources.mainClass.get())
        def processResources = project.tasks.getByName('processResources')
        assertTrue(processResources.taskDependencies.getDependencies(processResources).contains(compileResources))
        compileResources.actions.first().execute(compileResources)

        assertFalse(stale.exists())
    }

    @ParameterizedTest
    @ValueSource(strings = ['modules', 'Lattice:modules'])
    void prefersInternalCompilerProjectsToAnExternalVersion(String parentPath) {
        def root = ProjectBuilder.builder().withName('resource-build').build()
        def parent = root
        parentPath.tokenize(':').each { name ->
            parent = ProjectBuilder.builder().withName(name).withParent(parent).build()
        }
        def compiler = ProjectBuilder.builder().withName('resource-compiler').withParent(parent).build()
        def consumer = ProjectBuilder.builder().withName('consumer').withParent(root).build()
        consumer.extensions.extraProperties.set('mod_id', 'test_mod')
        consumer.extensions.extraProperties.set('latticeVersion', '2.3.4-nightly-abcdef123456')
        consumer.pluginManager.apply('java')

        consumer.pluginManager.apply(LatticeResourceCompilerPlugin)

        def dependencies = consumer.configurations.getByName('resourceCompilerDependency').dependencies
        assertEquals(1, dependencies.size())
        assertSame(compiler, dependencies.first().dependencyProject)
    }
}
