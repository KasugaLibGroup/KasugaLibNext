package builder.lattice

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Path

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNotEquals
import static org.junit.jupiter.api.Assertions.assertTrue

class CiMirrorIntegrationTest {
    @TempDir Path temporary

    private File mirror() { new File('../../.github/ci/maven-mirror.gradle').canonicalFile }

    private void write(File directory, String name, String content) {
        def file = new File(directory, name)
        file.parentFile.mkdirs()
        file.text = content
    }

    private def run(File directory, List<String> tasks) {
        def source = mirror()
        def copy = temporary.resolve('init.d/lattice-ci-mirror.gradle').toFile()
        copy.parentFile.mkdirs()
        copy.bytes = source.bytes
        assertNotEquals(source.canonicalFile, copy.canonicalFile)
        // Load both copies explicitly even when the helper deduplicates CI's
        // environment copy: the script itself must tolerate repeated loading.
        def arguments = tasks + ['--init-script', source.path, '--init-script', copy.path,
                '--offline', '--no-configuration-cache', '--max-workers=2', '--console=plain']
        assertEquals(arguments, CiMirror.argumentsWithInitScript(arguments, copy.path))
        for (def option : [['-I', source.path], ['--init-script=' + source.path], ['-I' + source.path]]) {
            assertEquals(option, CiMirror.argumentsWithInitScript(option, copy.path))
        }
        def different = temporary.resolve('distinct-init.gradle').toFile()
        different.text = "gradle.beforeSettings { println('DISTINCT_INIT_SCRIPT_LOADED') }\n"
        def withDifferent = CiMirror.argumentsWithInitScript(arguments, different.path)
        assertEquals(arguments + ['--init-script', different.path], withDifferent)
        def result = GradleRunner.create().withProjectDir(directory)
                .withTestKitDir(temporary.resolve('testkit').toFile())
                .withArguments(CiMirror.argumentsWithInitScript(withDifferent))
                .build()
        assertTrue(result.output.contains('DISTINCT_INIT_SCRIPT_LOADED'), result.output)
        result
    }

    @Test
    void settingsPluginsAndBuildscriptSeeTheMirrorBeforeResolvingTheirClasspath() {
        def producer = temporary.resolve('producer').toFile()
        write(producer, 'settings.gradle', "rootProject.name='settings-producer'\n")
        write(producer, 'build.gradle', '''
            plugins { id 'groovy'; id 'java-gradle-plugin'; id 'maven-publish' }
            group='example'; version='1.0'
            dependencies { implementation localGroovy() }
            gradlePlugin { plugins { probe { id='example.settings-probe'; implementationClass='example.SettingsProbe' } } }
            publishing { repositories { maven { url=uri('repository') } } }
        '''.stripIndent())
        write(producer, 'src/main/groovy/example/SettingsProbe.groovy', '''
            package example
            import org.gradle.api.Plugin
            import org.gradle.api.initialization.Settings
            class SettingsProbe implements Plugin<Settings> {
                void apply(Settings settings) {
                    assert settings.pluginManagement.repositories.collect { it.name } ==
                        ['privateFirst', 'latticeCiMavenCentralMirror', 'Gradle Central Plugin Repository']
                    println('SETTINGS_PLUGIN_MIRROR_READY')
                }
            }
        '''.stripIndent())
        run(producer, ['publish'])
        def repository = new File(producer, 'repository').toURI()
        def consumer = temporary.resolve('consumer').toFile()
        write(consumer, 'settings.gradle', """
            pluginManagement { repositories { maven { name='privateFirst'; url=uri('${repository}') }; gradlePluginPortal() } }
            plugins { id 'example.settings-probe' version '1.0' }
            rootProject.name='consumer'
        """.stripIndent())
        write(consumer, 'build.gradle', """
            buildscript {
                repositories { maven { name='privateFirst'; url=uri('${repository}') }; mavenCentral() }
                assert repositories.collect { it.name } == ['privateFirst','latticeCiMavenCentralMirror','MavenRepo']
                dependencies { classpath 'example:settings-producer:1.0' }
                println('BUILDSCRIPT_MIRROR_READY')
            }
            tasks.register('probe')
        """.stripIndent())
        def result = run(consumer, ['probe'])
        assertTrue(result.output.contains('SETTINGS_PLUGIN_MIRROR_READY'), result.output)
        assertTrue(result.output.contains('BUILDSCRIPT_MIRROR_READY'), result.output)
    }

    @Test
    void preservesPrivateOrderContentFiltersAndLateExclusiveContent() {
        def directory = temporary.resolve('filters').toFile()
        write(directory, 'settings.gradle', "rootProject.name='filters'\n")
        write(directory, 'build.gradle', '''
            import org.gradle.api.internal.artifacts.repositories.ArtifactResolutionDetails
            import org.gradle.api.artifacts.ModuleIdentifier
            import org.gradle.api.artifacts.component.ModuleComponentIdentifier
            class ProbeDetails implements ArtifactResolutionDetails {
                String group
                boolean rejected
                ModuleIdentifier getModuleId() { [getGroup: { group }, getName: { 'sample' }] as ModuleIdentifier }
                ModuleComponentIdentifier getComponentId() { null }
                boolean isVersionListing() { true }
                void notFound() { rejected = true }
            }
            boolean allows(repo, String group) {
                def details = new ProbeDetails(group: group)
                repo.contentFilter?.execute(details)
                !details.rejected
            }
            repositories {
                maven { name='privateFirst'; url=uri('private-first') }
                mavenCentral()
                maven { name='privateLast'; url=uri('private-last') }
                mavenCentral { name='filteredCentral'; content { includeGroup('allowed.group') } }
                exclusiveContent {
                    forRepository { maven { name='privateExclusive'; url=uri('exclusive') } }
                    filter { includeGroup('private.group') }
                }
            }
            repositories.named('MavenRepo') { content { excludeGroup('late.blocked') } }
            assert repositories.collect { it.name } == ['privateFirst','latticeCiMavenCentralMirror','MavenRepo',
                'privateLast','latticeCiMavenCentralMirror2','filteredCentral','privateExclusive']
            tasks.register('probe') { doLast {
                def primary = repositories.getByName('latticeCiMavenCentralMirror')
                def filtered = repositories.getByName('latticeCiMavenCentralMirror2')
                assert allows(primary, 'allowed.group')
                assert !allows(primary, 'private.group')
                assert !allows(primary, 'late.blocked')
                assert allows(filtered, 'allowed.group')
                assert !allows(filtered, 'other.group')
                assert !allows(filtered, 'private.group')
                println('MIRROR_FILTERS_PRESERVED')
            } }
        '''.stripIndent())
        def result = run(directory, ['probe'])
        assertTrue(result.output.contains('MIRROR_FILTERS_PRESERVED'), result.output)
    }
}
