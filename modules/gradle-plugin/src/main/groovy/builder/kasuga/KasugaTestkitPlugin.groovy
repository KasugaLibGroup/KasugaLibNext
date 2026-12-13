package builder.kasuga

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.SourceSet

class KasugaTestkitPlugin implements Plugin<Project> {
    @Override
    void apply(Project project) {
        project.tasks.register('runInGameTests', GradleTestTask) {
            group = 'verification'
            description = 'Compiles, plans, and runs selected Kasuga in-game tests.'
            notCompatibleWithConfigurationCache('Run orchestration inspects the consumer project during task execution.')
        }

        project.pluginManager.withPlugin('java') {
            SourceSet inGameTest = project.extensions.getByType(org.gradle.api.tasks.SourceSetContainer)
                    .maybeCreate('inGameTest')
            SourceSet main = project.extensions.getByType(org.gradle.api.tasks.SourceSetContainer).getByName('main')
            inGameTest.compileClasspath += main.output + main.compileClasspath
            inGameTest.runtimeClasspath += inGameTest.output + main.output + main.runtimeClasspath

            project.dependencies.add('inGameTestAnnotationProcessor',
                    project.dependencies.project(path: ':modules:testkit', configuration: 'testkitProcessor'))

            project.pluginManager.withPlugin('net.neoforged.moddev') {
                project.afterEvaluate {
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
                            'kasuga.test.runId'     : 'kasuga.test.runId',
                            'kasuga.test.id'        : 'kasuga.test.id',
                            'kasuga.test.backend'   : 'kasuga.test.backend',
                            'kasuga.test.reportDir' : 'kasuga.test.reportDir',
                            'kasuga.test.requestedTestId' : 'kasuga.test.requestedTestId',
                            'kasuga.test.requestedBackend' : 'kasuga.test.requestedBackend',
                            'kasuga.test.selectionReason' : 'kasuga.test.selectionReason',
                            'kasuga.test.unrunBackends' : 'kasuga.test.unrunBackends',
                            'kasuga.test.fixtureId' : 'kasuga.test.fixtureId',
                            'kasuga.test.fixtureWorldId' : 'kasuga.test.fixtureWorldId',
                            'kasuga.test.fixturePath' : 'kasuga.test.fixturePath',
                            'kasuga.test.fixtureSha256' : 'kasuga.test.fixtureSha256',
                            'kasuga.test.fixtureDataVersion' : 'kasuga.test.fixtureDataVersion',
                            'kasuga.test.fixtureDimensions' : 'kasuga.test.fixtureDimensions'
                    ].each { systemPropertyName, projectPropertyName ->
                        runTask.systemProperty(systemPropertyName, project.providers.gradleProperty(projectPropertyName).getOrElse(''))
                    }
                }
            }
        }
    }
}
