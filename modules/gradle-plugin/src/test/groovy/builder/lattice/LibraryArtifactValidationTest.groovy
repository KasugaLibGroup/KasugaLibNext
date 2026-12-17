package builder.lattice

import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

import static org.junit.jupiter.api.Assertions.*

class LibraryArtifactValidationTest {
    @TempDir
    Path temporary

    private File fixture() {
        def directory = temporary.resolve('consumer').toFile()
        directory.mkdirs()
        new File(directory, 'settings.gradle').text = "rootProject.name = 'library'\n"
        def policy = new File('../../gradle/library-artifact-validation.gradle').canonicalPath
                .replace('\\', '/').replace("'", "\\'")
        new File(directory, 'build.gradle').text = """
            plugins { id 'maven-publish' }
            group = 'cn.kycraft.lattice'
            version = '1.0.0-beta.3'
            ext.latticePublicationVersion = version
            publishing {
                publications { mavenJava(MavenPublication) { artifact(file('assembled.jar')) } }
                repositories { maven { url = uri('repository') } }
            }
            apply from: '${policy}'
        """.stripIndent()
        directory
    }

    private void assembled(File directory, String metadata, boolean coreClass = true) {
        new ZipOutputStream(new FileOutputStream(new File(directory, 'assembled.jar'))).withCloseable { zip ->
            if (coreClass) {
                zip.putNextEntry(new ZipEntry('cn/kycraft/lattice/Lattice.class'))
                zip.write([1, 2, 3] as byte[])
                zip.closeEntry()
            }
            zip.putNextEntry(new ZipEntry('META-INF/neoforge.mods.toml'))
            zip.write(metadata.getBytes('UTF-8'))
            zip.closeEntry()
        }
    }

    private GradleRunner runner(File directory) {
        GradleRunner.create().withProjectDir(directory)
                .withTestKitDir(temporary.resolve('testkit').toFile())
                .withArguments(CiMirror.argumentsWithInitScript(['publish', '-PlatticeLibraryArtifact=assembled.jar', '--offline', '--configuration-cache', '--console=plain']))
    }

    @Test
    void publishesTheSuppliedBytesAndRevalidatesWhenCacheIsReused() {
        def directory = fixture()
        assembled(directory, "[[mods]] # generated\nmodId = 'lattice'\nversion = '1.0.0-beta.3' # generated\n")
        runner(directory).build()
        def published = new File(directory, 'repository/cn/kycraft/lattice/library/1.0.0-beta.3/library-1.0.0-beta.3.jar')
        assertArrayEquals(new File(directory, 'assembled.jar').bytes, published.bytes)
        assembled(directory, '[[mods]]\nmodId="lattice"\nversion="1.0.0-beta.2"\n')
        def result = runner(directory).buildAndFail()
        assertTrue(result.output.contains('Reusing configuration cache'), result.output)
        assertTrue(result.output.contains("lattice mod does not have publication version"), result.output)
    }

    @Test
    void aCompanionOrCommentCannotSupplyTheLatticeVersion() {
        def directory = fixture()
        def cases = [
                '[[mods]]\nmodId="lattice"\nversion="wrong"\n[[mods]]\nmodId="companion"\nversion="1.0.0-beta.3"\n',
                '[[mods]]\nmodId="lattice"\nversion="wrong"\n# version="1.0.0-beta.3"\n',
                '[[mods]]\nmodId="companion"\nversion="1.0.0-beta.3"\n',
                '[[mods]]\nmodId="lattice"\nversion="1.0.0-beta.3"\n[[mods]]\nmodId="lattice"\nversion="wrong"\n'
        ]
        cases.each { metadata ->
            assembled(directory, metadata)
            def result = runner(directory).buildAndFail()
            assertTrue(result.output.contains('lattice mod does not have publication version'), result.output)
        }
    }

    @Test
    void missingFilesAndNonAggregateJarsFailBeforePublication() {
        def directory = fixture()
        assertTrue(runner(directory).buildAndFail().output.contains('Missing assembled library JAR'))
        assembled(directory, '[[mods]]\nmodId="lattice"\nversion="1.0.0-beta.3"\n', false)
        assertTrue(runner(directory).buildAndFail().output.contains('aggregate implementation and mod metadata'))
    }

    @Test
    void parsesRealTablesAcrossCommentsCrLfAndMultilineStrings() {
        def directory = fixture()
        for (String quote : ["'", '"']) {
            def delimiter = quote * 3
            def fake = "[[mods]]\nmodId='lattice'\nversion='1.0.0-beta.3'\n"
            def absent = "description = ${delimiter}\n${fake}${delimiter}\n[[mods]]\nmodId='companion'\nversion='wrong'\n"
            assembled(directory, absent)
            assertTrue(runner(directory).buildAndFail().output.contains('lattice mod does not have publication version'))
            def valid = "[[mods]] # real table\nmodId='lattice' # real ID\nversion='1.0.0-beta.3'\ndescription=${delimiter}\n${fake}${delimiter}\n"
            for (String newline : ['\n', '\r\n']) {
                assembled(directory, valid.replace('\n', newline))
                runner(directory).build()
            }
        }
    }
}
