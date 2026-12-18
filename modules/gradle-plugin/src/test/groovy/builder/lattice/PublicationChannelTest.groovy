package builder.lattice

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

    private File publicationPolicy() {
        new File(System.getenv('LATTICE_CHANNEL_TEST_POLICY') ?: '../../gradle/publication-channel.gradle').canonicalFile
    }

    private File fixture() {
        def directory = temporary.resolve('consumer').toFile()
        directory.mkdirs()
        new File(directory, 'settings.gradle').text = "rootProject.name = 'probe'\n"
        new File(directory, 'gradle.properties').text = 'mod_version=2.3.4\nchannel=nightly\n'
        // An alternate isolated policy lets the test's regression sensitivity
        // be checked without modifying the repository's convention.
        def policy = publicationPolicy()
        def policyPath = policy.path.replace('\\', '/').replace("'", "\\'")
        new File(directory, 'build.gradle').text = """
            plugins { id 'java-library'; id 'maven-publish' }
            apply from: '${policyPath}'
            group = 'cn.kycraft.lattice'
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
                .withArguments(CiMirror.argumentsWithInitScript(arguments + ['--offline', '--max-workers=2', configurationCache ? '--configuration-cache' : '--no-configuration-cache', '--console=plain']))
    }

    @Test
    void channelsPublishToTheFourRepositoriesWithDistinctVersions() {
        def directory = fixture()
        def sourceSha = 'abcdef1234567890abcdef1234567890abcdef12'
        def channels = [nightly: '2.3.4-nightly-abcdef123456', alpha: '2.3.4-alpha.3',
                        beta: '2.3.4-beta.3', rc: '2.3.4-rc.3',
                        internal: '2.3.4-internal-abcdef123456', release: '2.3.4-release']
        def destinations = [nightly: 'nightly', alpha: 'snapshots', beta: 'snapshots',
                            rc: 'snapshots', internal: 'internal', release: 'releases']
        def repositories = ['nightly', 'snapshots', 'releases', 'internal'].collectEntries { name ->
            [(name): temporary.resolve("repository-${name}").toFile()]
        }
        def urls = repositories.collect { name, repository ->
            "-PlatticeMaven${name.capitalize()}Url=${repository.toURI()}".toString()
        }
        channels.each { channel, version ->
            def arguments = ['publish', "-Pchannel=${channel}".toString(), '-Psnapshot_serial=3',
                             '-PlatticeBuildId=105.2-run-attempt', "-PlatticeSourceSha=${sourceSha}".toString()] + urls
            runner(directory, arguments, true).build()
            if (channel == 'nightly') {
                def cached = runner(directory, arguments, true).build()
                assertTrue(cached.output.contains('Reusing configuration cache'), cached.output)
            }
            def destination = destinations[channel]
            def folder = new File(repositories[destination], "cn/kycraft/lattice/probe/${version}")
            def jar = new File(folder, "probe-${version}.jar")
            assertTrue(jar.isFile(), "Missing channel artifact: ${jar}")
            def pom = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new File(folder, "probe-${version}.pom"))
            assertEquals(version, pom.getElementsByTagName('version').item(0).textContent)
            assertEquals(channel, pom.getElementsByTagName('lattice.channel').item(0).textContent)
            assertEquals(destination, pom.getElementsByTagName('lattice.repository').item(0).textContent)
            if (channel in ['alpha', 'beta', 'rc']) {
                assertEquals('3', pom.getElementsByTagName('lattice.serial').item(0).textContent)
            }
            if (channel in ['nightly', 'internal']) {
                assertEquals(sourceSha, pom.getElementsByTagName('lattice.buildId').item(0).textContent)
                assertEquals(sourceSha, pom.getElementsByTagName('lattice.sourceSha').item(0).textContent)
            }
            new JarFile(jar).withCloseable { archive ->
                assertNotNull(archive.getEntry('probe/Probe.class'))
                assertEquals(channel, archive.manifest.mainAttributes.getValue('Lattice-Channel'))
                assertEquals(version, archive.manifest.mainAttributes.getValue('Lattice-Publication-Version'))
            }
            repositories.findAll { other, repository -> other != destination }.each { other, repository ->
                assertFalse(new File(repository, "cn/kycraft/lattice/probe/${version}").exists(),
                        "${channel} was also published to ${other}")
            }
            assertFalse(new File(directory, 'legacy-repository/cn/kycraft/lattice/probe').exists(),
                    'A stale publishing task wrote to the legacy repository')
        }
    }

    @Test
    void libraryBrandingAndToolCoordinatesArePublishedWithConsistentDependencyMetadata() {
        def directory = temporary.resolve('artifact-names').toFile()
        def coordinates = [library: 'lattice', inject: 'inject', utils: 'utils',
                           'resource-compiler': 'resource-compiler', shader: 'shader']
        coordinates.each { module, artifactId ->
            def marker = new File(directory, "modules/${module}/src/main/resources/${module}.txt")
            marker.parentFile.mkdirs()
            marker.text = "${module}\n"
        }
        new File(directory, 'settings.gradle').text = """
            rootProject.name = 'artifactId-probe'
            include ${coordinates.keySet().collect { "':modules:${it}'" }.join(', ')}
        """.stripIndent()
        new File(directory, 'gradle.properties').text = 'mod_version=2.3.4\nchannel=nightly\n'
        def policy = publicationPolicy()
        def policyPath = policy.path.replace('\\', '/').replace("'", "\\'")
        new File(directory, 'build.gradle').text = """
            apply from: '${policyPath}'
            subprojects {
                apply plugin: 'java-library'
                apply plugin: 'maven-publish'
                group = 'cn.kycraft.lattice'
                version = mod_version
                if (path == ':modules:library') {
                    // Match the aggregate's local classifier and Maven publication contract.
                    def aggregateJar = tasks.register('shadowJar', Jar) {
                        from sourceSets.main.output
                        archiveClassifier.set('all')
                    }
                    publishing {
                        publications {
                            mavenJava(MavenPublication) { artifact(aggregateJar) { classifier = null } }
                        }
                    }
                } else {
                    publishing {
                        publications {
                            mavenJava(MavenPublication) { from components.java }
                        }
                    }
                }
            }
            [':modules:inject', ':modules:resource-compiler'].each { dependent ->
                project(dependent) {
                    dependencies { implementation project(':modules:utils') }
                }
            }
        """.stripIndent()
        def repository = temporary.resolve('artifact-repository').toFile()
        def version = '2.3.4-nightly-abcdef123456'
        runner(directory, coordinates.keySet().collect { ":modules:${it}:publish".toString() } + [
                '-PlatticeBuildId=105.2-run-attempt',
                '-PlatticeSourceSha=abcdef1234567890abcdef1234567890abcdef12',
                "-PlatticeMavenNightlyUrl=${repository.toURI()}".toString()
        ]).build()

        def parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        def poms = [:]
        def metadata = [:]
        def archiveNames = new HashSet<String>()
        coordinates.each { module, artifactId ->
            def archiveName = module == 'library' ? "lattice-library-${version}-all.jar" : "lattice-${module}-${version}.jar"
            def localJar = new File(directory, "modules/${module}/build/libs/${archiveName}")
            assertTrue(localJar.isFile(), "Missing module archive: ${localJar}")
            assertTrue(archiveNames.add(localJar.name), "Module archives must have unique names: ${localJar.name}")
            def folder = new File(repository, "cn/kycraft/lattice/${artifactId}/${version}")
            def publishedJar = new File(folder, "${artifactId}-${version}.jar")
            assertTrue(publishedJar.isFile(), "Missing Maven artifact: ${publishedJar}")
            assertArrayEquals(localJar.bytes, publishedJar.bytes)
            new JarFile(publishedJar).withCloseable { archive ->
                assertNotNull(archive.getEntry("${module}.txt".toString()))
                assertEquals('nightly', archive.manifest.mainAttributes.getValue('Lattice-Channel'))
                assertEquals(version, archive.manifest.mainAttributes.getValue('Lattice-Publication-Version'))
            }
            def pom = parser.parse(new File(folder, "${artifactId}-${version}.pom"))
            poms[module] = pom
            assertEquals('cn.kycraft.lattice', pom.getElementsByTagName('groupId').item(0).textContent)
            assertEquals(artifactId, pom.getElementsByTagName('artifactId').item(0).textContent)
            assertEquals(version, pom.getElementsByTagName('version').item(0).textContent)
            if (module != 'library') {
                def moduleMetadata = new groovy.json.JsonSlurper().parse(new File(folder, "${artifactId}-${version}.module"))
                metadata[module] = moduleMetadata
                assertEquals('cn.kycraft.lattice', moduleMetadata.component.group)
                assertEquals(artifactId, moduleMetadata.component.module)
                assertEquals(version, moduleMetadata.component.version)
            }
        }
        ['inject', 'resource-compiler'].each { module ->
            def dependencies = poms[module].getElementsByTagName('dependency')
            def pomCoordinates = (0..<dependencies.length).collect {
                def dependency = dependencies.item(it)
                ['groupId', 'artifactId', 'version'].collect {
                    dependency.getElementsByTagName(it).item(0).textContent
                }.join(':')
            }.toSet()
            assertEquals(["cn.kycraft.lattice:utils:${version}".toString()].toSet(), pomCoordinates)
            def moduleCoordinates = metadata[module].variants.collectMany { variant ->
                (variant.dependencies ?: []).collect { dependency ->
                    "${dependency.group}:${dependency.module}:${dependency.version.requires}".toString()
                }
            }.toSet()
            assertEquals(pomCoordinates, moduleCoordinates, "${module} POM and Gradle metadata disagree")
        }
    }

    @Test
    void sameSourceHasIdenticalFixedFilesOnAnotherRunAndWithDifferentInputTimestamps() {
        def directory = fixture()
        def resource = new File(directory, 'src/main/resources/marker.txt')
        resource.parentFile.mkdirs()
        resource.text = 'fixed resource bytes\n'
        new File(directory, 'build.gradle').append('''
            tasks.named('jar') {
                doFirst { file('build/resources/main/marker.txt').setLastModified(providers.gradleProperty('markerTime').get() as long) }
            }
        '''.stripIndent())
        def repository = temporary.resolve('stable-repository').toFile()
        def shared = ['publish', '--rerun-tasks', '-Pchannel=nightly',
                      '-PlatticeSourceSha=abcdef1234567890abcdef1234567890abcdef12',
                      "-PlatticeMavenNightlyUrl=${repository.toURI()}".toString()]
        runner(directory, shared + ['-PlatticeBuildId=100.1-abcdef123456', '-PmarkerTime=946684800000']).build()
        def versionFolder = new File(repository, 'cn/kycraft/lattice/probe/2.3.4-nightly-abcdef123456')
        def before = [:]
        versionFolder.eachFile { file -> before[file.name] = file.bytes }
        runner(directory, shared + ['-PlatticeBuildId=101.2-abcdef123456', '-PmarkerTime=1767225600000']).build()
        versionFolder.eachFile { file -> assertArrayEquals(before[file.name], file.bytes, file.name) }
        assertTrue(before.keySet().any { it.endsWith('.pom') })
        assertTrue(before.keySet().any { it.endsWith('.jar') })
        assertTrue(before.keySet().any { it.endsWith('.module') })
    }

    @Test
    void invalidInputsAndMissingOrDuplicateRepositoryGroupsFailClearly() {
        def directory = fixture()
        def shared = temporary.resolve('shared-repository').toFile().toURI().toString()
        def cases = [
                [arguments: ['help', '-Pchannel=unknown'], error: 'Unknown channel'],
                [arguments: ['help', "-PlatticeMavenAlphaUrl=${shared}".toString()], error: 'Use latticeMavenSnapshotsUrl instead'],
                [arguments: ['help', "-PlatticeMavenBetaUrl=${shared}".toString()], error: 'Use latticeMavenSnapshotsUrl instead'],
                [arguments: ['help', "-PlatticeMavenSnapshotUrl=${shared}".toString()], error: 'Use latticeMavenSnapshotsUrl instead'],
                [arguments: ['help', "-PlatticeMavenReleaseUrl=${shared}".toString()], error: 'Use latticeMavenReleasesUrl instead'],
                [arguments: ['help', "-PlatticeMavenInternalsUrl=${shared}".toString()], error: 'Use latticeMavenInternalUrl instead'],
                [arguments: ['help', '-Pchannel=alpha', '-Psnapshot_serial=-1'], error: 'non-negative integer'],
                [arguments: ['help', '-Pchannel=rc', '-Psnapshot_serial=-1'], error: 'non-negative integer'],
                [arguments: ['help', '-Pchannel=nightly', '-PlatticeBuildId=invalid/path'], error: 'Nightly/internal latticeBuildId'],
                [arguments: ['help', '-Pchannel=internal', '-PlatticeBuildId=invalid/path'], error: 'Nightly/internal latticeBuildId'],
                [arguments: ['help', '-PlatticeSourceSha=not-a-sha'], error: 'full 40-character Git commit SHA'],
                [arguments: ['publish', '-Pchannel=release'], error: 'Set latticeMavenReleasesUrl'],
                [arguments: ['publish', '-Pchannel=alpha'], error: 'Set latticeMavenSnapshotsUrl'],
                [arguments: ['publish', '-Pchannel=internal'], error: 'Set latticeMavenInternalUrl'],
                [arguments: ['help', '-Pchannel=release', '-PlatticeMavenReleasesUrl=https:relative'], error: 'must have a host'],
                [arguments: ['help', '-Pchannel=release', '-PlatticeMavenReleasesUrl=file:relative'], error: 'absolute file paths'],
                [arguments: ['help', '-Pchannel=release', '-PlatticeMavenReleasesUrl=https://example.test/repo?token=example'], error: 'without credentials, query or fragment'],
                [arguments: ['help', '-Pchannel=alpha', "-PlatticeMavenSnapshotsUrl=${shared}".toString(),
                             "-PlatticeMavenReleasesUrl=${shared}".toString()], error: 'four repository groups must have distinct']
        ]
        cases.each { scenario ->
            def result = runner(directory, scenario.arguments).buildAndFail()
            assertTrue(result.output.contains(scenario.error), result.output)
        }
    }
}
