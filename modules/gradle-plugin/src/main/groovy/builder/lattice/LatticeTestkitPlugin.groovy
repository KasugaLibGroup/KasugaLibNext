package builder.lattice

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.SourceSet

class LatticeTestkitPlugin implements Plugin<Project> {
    @Override
    void apply(Project project) {
        project.tasks.register('runInGameTests', GradleTestTask) {
            group = 'verification'
            description = 'Compiles, plans, and runs selected Lattice in-game tests.'
            notCompatibleWithConfigurationCache('Run orchestration inspects the consumer project during task execution.')
        }

        project.pluginManager.withPlugin('java') {
            SourceSet inGameTest = project.extensions.getByType(org.gradle.api.tasks.SourceSetContainer)
                    .maybeCreate('inGameTest')
            SourceSet main = project.extensions.getByType(org.gradle.api.tasks.SourceSetContainer).getByName('main')
            inGameTest.compileClasspath += main.output + main.compileClasspath
            inGameTest.runtimeClasspath += inGameTest.output + main.output + main.runtimeClasspath

            // Consumers supply their processor dependency through inGameTestAnnotationProcessor.

            project.pluginManager.withPlugin('net.neoforged.moddev') {
                project.afterEvaluate {
                    TestkitMultiplayerRuns.configure(project, inGameTest)
                    def modId = project.findProperty('mod_id') ?: 'main'
                    project.neoForge {
                        mods {
                            "${modId}" {
                                sourceSet inGameTest
                            }
                        }
                    }
                }

                project.tasks.withType(org.gradle.api.tasks.JavaExec).configureEach { runTask ->
                    if (!(runTask.name in ['runClientHeadless', 'runClient'])) return
                    [
                            'lattice.test.runId'     : 'lattice.test.runId',
                            'lattice.test.id'        : 'lattice.test.id',
                            'lattice.test.backend'   : 'lattice.test.backend',
                            'lattice.test.reportDir' : 'lattice.test.reportDir',
                            'lattice.test.requestedTestId' : 'lattice.test.requestedTestId',
                            'lattice.test.requestedBackend' : 'lattice.test.requestedBackend',
                            'lattice.test.selectionReason' : 'lattice.test.selectionReason',
                            'lattice.test.unrunBackends' : 'lattice.test.unrunBackends',
                            'lattice.test.fixtureId' : 'lattice.test.fixtureId',
                            'lattice.test.fixtureWorldId' : 'lattice.test.fixtureWorldId',
                            'lattice.test.fixturePath' : 'lattice.test.fixturePath',
                            'lattice.test.fixtureSha256' : 'lattice.test.fixtureSha256',
                            'lattice.test.fixtureDataVersion' : 'lattice.test.fixtureDataVersion',
                            'lattice.test.fixtureDimensions' : 'lattice.test.fixtureDimensions'
                    ].each { systemPropertyName, projectPropertyName ->
                        runTask.systemProperty(systemPropertyName, project.providers.gradleProperty(projectPropertyName).getOrElse(''))
                    }
                }
            }
        }
    }
}
