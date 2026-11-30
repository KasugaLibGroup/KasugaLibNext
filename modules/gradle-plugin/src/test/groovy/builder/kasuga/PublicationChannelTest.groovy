package builder.kasuga

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Path
import java.util.jar.JarFile
import javax.xml.parsers.DocumentBuilderFactory

import static org.junit.jupiter.api.Assertions.*

/** Exercises the shared convention through real Gradle file-repository publications. */
class PublicationChannelTest {
    @TempDir
    Path temporary

    private File fixture() {
        def directory = temporary.resolve('consumer').toFile()
        directory.mkdirs()
        new File(directory, 'settings.gradle').text = "rootProject.name = 'probe'\n"
        new File(directory, 'gradle.properties').text = 'mod_version=2.3.4\nchannel=nightly\n'
        // An alternate isolated policy lets the test's regression sensitivity
        // be checked without modifying the repository's convention.
        def policy = new File(System.getenv('KASUGA_CHANNEL_TEST_POLICY') ?: '../../gradle/publication-channel.gradle').canonicalFile
        def policyPath = policy.path.replace('\\', '/').replace("'", "\\'")
        new File(directory, 'build.gradle').text = """
            plugins { id 'java-library'; id 'maven-publish' }
            apply from: '${policyPath}'
            group = 'lib.kasuga'
            version = mod_version
            publishing {
                publications {
                    mavenJava(MavenPublication) { from components.java }
                }
                // A pre-existing repository creates tasks that can survive
                // removal from the repository container.
                repositories {
                    maven {
                        name = 'legacy'
                        url = uri('legacy-repository')
                    }
                }
            }
        """.stripIndent()
        def source = new File(directory, 'src/main/java/probe/Probe.java')
        source.parentFile.mkdirs()
        source.text = 'package probe; public final class Probe {}\n'
        directory
    }

    private GradleRunner runner(File directory, List<String> arguments, boolean configurationCache = false) {
        GradleRunner.create()
                .withProjectDir(directory)
                .withTestKitDir(temporary.resolve('testkit').toFile())
                .withArguments(arguments + ['--offline', configurationCache ? '--configuration-cache' : '--no-configuration-cache', '--console=plain'])
    }

    @Test
    void channelsPublishToTheFourRepositoriesWithDistinctVersions() {
        def directory = fixture()
        def sourceSha = 'abcdef1234567890abcdef1234567890abcdef12'
        def channels = [nightly: '2.3.4-nightly-abcdef123456', alpha: '2.3.4-alpha.3',
                        beta: '2.3.4-beta.3', rc: '2.3.4-rc.3',
                        internal: '2.3.4-internal-abcdef123456', release: '2.3.4-release']
        def destinations = [nightly: 'nightly', alpha: 'snapshot', beta: 'snapshot',
                            rc: 'snapshot', internal: 'internal', release: 'release']
        def repositories = ['nightly', 'snapshot', 'release', 'internal'].collectEntries { name ->
            [(name): temporary.resolve("repository-${name}").toFile()]
        }
        def urls = repositories.collect { name, repository ->
            "-PkasugaMaven${name.capitalize()}Url=${repository.toURI()}".toString()
        }
        channels.each { channel, version ->
            def arguments = ['publish', "-Pchannel=${channel}".toString(), '-Psnapshot_serial=3',
                             '-PkasugaBuildId=105.2-run-attempt', "-PkasugaSourceSha=${sourceSha}".toString()] + urls
            runner(directory, arguments, true).build()
            if (channel == 'nightly') {
                def cached = runner(directory, arguments, true).build()
                assertTrue(cached.output.contains('Reusing configuration cache'), cached.output)
            }
            def destination = destinations[channel]
            def folder = new File(repositories[destination], "lib/kasuga/probe/${version}")
            def jar = new File(folder, "probe-${version}.jar")
            assertTrue(jar.isFile(), "Missing channel artifact: ${jar}")
            def pom = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new File(folder, "probe-${version}.pom"))
            assertEquals(version, pom.getElementsByTagName('version').item(0).textContent)
            assertEquals(channel, pom.getElementsByTagName('kasuga.channel').item(0).textContent)
            assertEquals(destination, pom.getElementsByTagName('kasuga.repository').item(0).textContent)
            if (channel in ['alpha', 'beta', 'rc']) {
                assertEquals('3', pom.getElementsByTagName('kasuga.serial').item(0).textContent)
            }
            if (channel in ['nightly', 'internal']) {
                assertEquals('105.2-run-attempt', pom.getElementsByTagName('kasuga.buildId').item(0).textContent)
                assertEquals(sourceSha, pom.getElementsByTagName('kasuga.sourceSha').item(0).textContent)
            }
            new JarFile(jar).withCloseable { archive ->
                assertNotNull(archive.getEntry('probe/Probe.class'))
                assertEquals(channel, archive.manifest.mainAttributes.getValue('Kasuga-Channel'))
                assertEquals(version, archive.manifest.mainAttributes.getValue('Kasuga-Publication-Version'))
            }
            repositories.findAll { other, repository -> other != destination }.each { other, repository ->
                assertFalse(new File(repository, "lib/kasuga/probe/${version}").exists(),
                        "${channel} was also published to ${other}")
            }
            assertFalse(new File(directory, 'legacy-repository/lib/kasuga/probe').exists(),
                    'A stale publishing task wrote to the legacy repository')
        }
    }

    @Test
    void libKasugaArtifactIdsAndProjectDependenciesUseKasugaLibPrefixes() {
        def directory = temporary.resolve('artifact-names').toFile()
        new File(directory, 'modules/library').mkdirs()
        new File(directory, 'modules/inject').mkdirs()
        new File(directory, 'modules/utils').mkdirs()
        new File(directory, 'settings.gradle').text = """
            rootProject.name = 'artifactId-probe'
            include ':modules:library', ':modules:inject', ':modules:utils'
        """.stripIndent()
        def policy = new File('../../gradle/publication-channel.gradle').canonicalFile
        def policyPath = policy.path.replace('\\', '/').replace("'", "\\'")
        new File(directory, 'build.gradle').text = """
            apply from: '${policyPath}'
            subprojects {
                apply plugin: 'java-library'
                apply plugin: 'maven-publish'
                group = 'lib.kasuga'
                version = mod_version
                publishing {
                    publications {
                        mavenJava(MavenPublication) { from components.java }
                    }
                }
            }
            project(':modules:inject') {
                dependencies { implementation project(':modules:utils') }
            }
        """.stripIndent()
        runner(directory, [
                ':modules:library:generatePomFileForMavenJavaPublication',
                ':modules:inject:generatePomFileForMavenJavaPublication',
                ':modules:inject:generateMetadataFileForMavenJavaPublication',
                '-PkasugaBuildId=105.2-run-attempt',
                '-PkasugaSourceSha=abcdef1234567890abcdef1234567890abcdef12'
        ]).build()

        def parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        def libraryPom = parser.parse(new File(directory, 'modules/library/build/publications/mavenJava/pom-default.xml'))
        assertEquals('kasuga-lib', libraryPom.getElementsByTagName('artifactId').item(0).textContent)
        def injectPom = parser.parse(new File(directory, 'modules/inject/build/publications/mavenJava/pom-default.xml'))
        assertEquals('kasuga-lib-inject', injectPom.getElementsByTagName('artifactId').item(0).textContent)
        def dependencies = injectPom.getElementsByTagName('dependency')
        assertTrue((0..<dependencies.length).any {
            dependencies.item(it).getElementsByTagName('artifactId').item(0).textContent == 'kasuga-lib-utils'
        })
        def metadata = new groovy.json.JsonSlurper().parse(
                new File(directory, 'modules/inject/build/publications/mavenJava/module.json'))
        assertEquals('kasuga-lib-inject', metadata.component.module)
        assertTrue(metadata.variants.any { variant ->
            variant.dependencies?.any { it.group == 'lib.kasuga' && it.module == 'kasuga-lib-utils' }
        })
    }

    @Test
    void invalidInputsAndMissingOrDuplicateRepositoryGroupsFailClearly() {
        def directory = fixture()
        def shared = temporary.resolve('shared-repository').toFile().toURI().toString()
        def cases = [
                [arguments: ['help', '-Pchannel=unknown'], error: 'Unknown channel'],
                [arguments: ['help', "-PkasugaMavenAlphaUrl=${shared}".toString()], error: 'Use kasugaMavenSnapshotUrl instead'],
                [arguments: ['help', "-PkasugaMavenBetaUrl=${shared}".toString()], error: 'Use kasugaMavenSnapshotUrl instead'],
                [arguments: ['help', "-PkasugaMavenSnapshotsUrl=${shared}".toString()], error: 'Use kasugaMavenSnapshotUrl instead'],
                [arguments: ['help', "-PkasugaMavenReleasesUrl=${shared}".toString()], error: 'Use kasugaMavenReleaseUrl instead'],
                [arguments: ['help', "-PkasugaMavenInternalsUrl=${shared}".toString()], error: 'Use kasugaMavenInternalUrl instead'],
                [arguments: ['help', '-Pchannel=alpha', '-Psnapshot_serial=-1'], error: 'non-negative integer'],
                [arguments: ['help', '-Pchannel=rc', '-Psnapshot_serial=-1'], error: 'non-negative integer'],
                [arguments: ['help', '-Pchannel=nightly', '-PkasugaBuildId=invalid/path'], error: 'Nightly/internal kasugaBuildId'],
                [arguments: ['help', '-Pchannel=internal', '-PkasugaBuildId=invalid/path'], error: 'Nightly/internal kasugaBuildId'],
                [arguments: ['help', '-PkasugaSourceSha=not-a-sha'], error: 'full 40-character Git commit SHA'],
                [arguments: ['publish', '-Pchannel=release'], error: 'Set kasugaMavenReleaseUrl'],
                [arguments: ['publish', '-Pchannel=alpha'], error: 'Set kasugaMavenSnapshotUrl'],
                [arguments: ['publish', '-Pchannel=internal'], error: 'Set kasugaMavenInternalUrl'],
                [arguments: ['help', '-Pchannel=release', '-PkasugaMavenReleaseUrl=https:relative'], error: 'must have a host'],
                [arguments: ['help', '-Pchannel=release', '-PkasugaMavenReleaseUrl=file:relative'], error: 'absolute file paths'],
                [arguments: ['help', '-Pchannel=release', '-PkasugaMavenReleaseUrl=https://example.test/repo?token=example'], error: 'without credentials, query or fragment'],
                [arguments: ['help', '-Pchannel=alpha', "-PkasugaMavenSnapshotUrl=${shared}".toString(),
                             "-PkasugaMavenReleaseUrl=${shared}".toString()], error: 'four repository groups must have distinct']
        ]
        cases.each { scenario ->
            def result = runner(directory, scenario.arguments).buildAndFail()
            assertTrue(result.output.contains(scenario.error), result.output)
        }
    }
}
