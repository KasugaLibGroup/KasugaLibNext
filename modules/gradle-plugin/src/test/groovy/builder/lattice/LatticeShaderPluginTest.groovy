package builder.lattice

import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertTrue

class LatticeShaderPluginTest {
    @ParameterizedTest
    @CsvSource([
            '2.3.4,,2.3.4',
            '2.3.4,2.3.4-internal-abcdef123456,2.3.4-internal-abcdef123456',
            ',,1.0.0'
    ])
    void configuresShaderSourcesCompilerAndSelectedVersionDependency(String modVersion, String latticeVersion, String expectedVersion) {
        def project = ProjectBuilder.builder().withName('shader-consumer').build()
        if (modVersion != null) project.extensions.extraProperties.set('mod_version', modVersion)
        if (latticeVersion != null) project.extensions.extraProperties.set('latticeVersion', latticeVersion)

        project.pluginManager.apply(LatticeShaderPlugin)

        def sourceSets = project.extensions.getByType(SourceSetContainer)
        def shader = sourceSets.getByName('shader')
        assertTrue(shader.java.srcDirs.any { it == project.file('src/shader/java') })
        assertTrue(shader.resources.srcDirs.any { it == project.file('src/shader/resources') })

        def dependencies = project.configurations
                .getByName(shader.implementationConfigurationName)
                .dependencies
        assertEquals(1, dependencies.size())
        def dependency = dependencies.iterator().next()
        assertEquals('cn.kycraft.lattice', dependency.group)
        assertEquals('shader', dependency.name)
        assertEquals(expectedVersion, dependency.version)

        JavaExec generate = project.tasks.getByName('generateLatticeShaders') as JavaExec
        assertEquals('cn.kycraft.lattice.shader.compiler.ShaderCompilerMain', generate.mainClass.get())
        assertTrue(project.tasks.getByName('processResources').taskDependencies
                .getDependencies(project.tasks.getByName('processResources'))
                .contains(generate))
        assertTrue(sourceSets.main.resources.srcDirs.any {
            it == project.layout.buildDirectory.dir('generated/latticeShaders/resources').get().asFile
        })
    }

    @Test
    void prefersInternalShaderProjectToAnExternalVersion() {
        def root = ProjectBuilder.builder().withName('shader-build').build()
        def modules = ProjectBuilder.builder().withName('modules').withParent(root).build()
        def shader = ProjectBuilder.builder().withName('shader').withParent(modules).build()
        def consumer = ProjectBuilder.builder().withName('consumer').withParent(root).build()
        consumer.extensions.extraProperties.set('latticeVersion', '2.3.4-nightly-abcdef123456')

        consumer.pluginManager.apply(LatticeShaderPlugin)

        def dependencies = consumer.configurations.getByName('shaderImplementation').dependencies
        assertEquals(1, dependencies.size())
        assertSame(shader, dependencies.first().dependencyProject)
    }
}
