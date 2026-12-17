package builder.lattice

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters

import java.nio.file.Files

/** Recomputes template presence when Gradle checks configuration-cache inputs. */
abstract class LatticeGeneratorTemplatePresence implements ValueSource<Boolean, Parameters> {
    interface Parameters extends ValueSourceParameters {
        DirectoryProperty getTemplateDirectory()
    }

    @Override
    Boolean obtain() {
        def directory = parameters.templateDirectory.get().asFile.toPath()
        if (!Files.isDirectory(directory)) return false
        Files.walk(directory).withCloseable { paths ->
            paths.anyMatch { path -> Files.isRegularFile(path) && path.fileName.toString().endsWith('.java') }
        }
    }
}
