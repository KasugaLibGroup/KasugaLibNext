package builder.lattice

import org.gradle.api.Project
import org.gradle.api.GradleException
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.tasks.JavaExec

import org.gradle.api.provider.Provider

public class LatticeGenerator {
    public static void useGenerator(Project project) {
        def generatorProject = project.findProject(':modules:generator') ?:
                project.findProject(':Lattice:modules:generator')
        if (generatorProject == null) {
            // Older consumers call useGenerator even when they have no templates.
            // The generator is internal and must never be resolved from Maven.
            def hasTemplates = project.providers.of(LatticeGeneratorTemplatePresence) {
                parameters.templateDirectory.set(project.layout.projectDirectory.dir('src/codeTemplate/java'))
            }
            if (hasTemplates.get()) {
                throw new GradleException('Lattice generator is an internal tool; code templates require the generator project in the same Gradle build.')
            }
            return
        }
        project.configurations {
            codeGenDependency
        }
        project.sourceSets {
            codeTemplate {
                java {
                    srcDir 'src/codeTemplate/java'
                }
                resources {
                    srcDir 'src/codeTemplate/resources'
                }

                compileClasspath += project.sourceSets.main.output
                runtimeClasspath += project.sourceSets.main.output

                compileClasspath += project.sourceSets.main.compileClasspath
                runtimeClasspath += project.sourceSets.main.runtimeClasspath


                compileClasspath += project.configurations.codeGenDependency
            }
        }
        var minecraftArtifacts = project.tasks.findByName("createMinecraftArtifacts");

        String utilsMinecraftArtifactPath = null
        File utilsArtifactsDir = null
        def utilsProject = project.findProject(':modules:utils')
        if (utilsProject != null) {
            def utilsTask = utilsProject.tasks.findByName("createMinecraftArtifacts")
            if (utilsTask != null) {
                utilsMinecraftArtifactPath = utilsTask.path
            }
            utilsArtifactsDir = new File(utilsProject.buildDir, "moddev/artifacts")
        }

        var runGenerator = project.tasks.register('runGenerator', JavaExec) {

            inputs.files(project.sourceSets.codeTemplate.allSource)
                    .withPropertyName("sources");

            outputs.dir("$project.buildDir/generated/sources/codegen/java/main")

            classpath = project.configurations.codeGenDependency
            mainClass = 'cn.kycraft.lattice.internal.generator.LatticeCodeGen'
            Provider<Set<FileSystemLocation>> provider = project.sourceSets.main.runtimeClasspath.getElements()
            def codeTemplateSrcDir = project.sourceSets.codeTemplate.java.srcDirs.first().absolutePath
            def generatedDir = "$project.buildDir/generated/sources/codegen/java/main"
            def buildDirPath = project.buildDir.absolutePath
            def mainSrcDirs = project.sourceSets.main.java.srcDirs
                    .findAll { !it.absolutePath.startsWith(buildDirPath) }
            args(codeTemplateSrcDir)
            args(generatedDir)
            doFirst{
                def allClasspath = mainSrcDirs.collect { it.absolutePath } + provider.get().asFile*.absolutePath
                if (utilsArtifactsDir != null && utilsArtifactsDir.exists()) {
                    utilsArtifactsDir.eachFile { f ->
                        if (f.name.endsWith('.jar') && !f.name.endsWith('-sources.jar')) {
                            allClasspath.add(f.absolutePath)
                        }
                    }
                }
                args(allClasspath.join(File.pathSeparator))
            }

            javaLauncher.set(project.javaToolchains.launcherFor {
                languageVersion = project.java.toolchain.languageVersion
            })

            if(minecraftArtifacts != null)
                dependsOn(minecraftArtifacts)
            if(utilsMinecraftArtifactPath != null)
                dependsOn(utilsMinecraftArtifactPath)
        }
        project.compileJava.dependsOn(runGenerator)

        project.dependencies.add('codeGenDependency', generatorProject)
    }
}
