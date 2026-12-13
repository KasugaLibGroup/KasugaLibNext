package builder.kasuga

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Files

import static org.junit.jupiter.api.Assertions.*
import static org.junit.jupiter.api.Assumptions.assumeFalse

class GradleTestTaskIntegrationTest {
    @TempDir
    File temporaryDirectory

    @Test
    void decoratedTaskUsesConsumerPathClosesFailuresAndContinuesToLaterPlanItems() {
        assumeFalse(System.getProperty('os.name').toLowerCase(Locale.ROOT).contains('windows'),
                'the fake wrapper fixture currently uses a POSIX executable')
        File root = temporaryDirectory
        write(root, 'settings.gradle', "rootProject.name = 'testkit-action-it'\ninclude ':consumer', ':modules:testkit'\n")
        write(root, 'build.gradle', '')
        write(root, 'consumer/build.gradle', '''
plugins { id 'java'; id 'builder.kasuga.testkit' }
def rendererOverride = providers.gradleProperty('kasugaRendererMods')
tasks.named('runInGameTests') {
    additionalProjectProperties.put('consumer.marker', 'forwarded-value')
    if (rendererOverride.isPresent()) additionalProjectProperties.put('kasugaRendererMods', rendererOverride.get())
    additionalExecutionNotes.add([stepId: null, code: 'RENDERER_MODS_DISABLED',
            message: 'Iris/Sodium are configured disabled; host loading status is unconfirmed.',
            omittedCoverage: ['Sodium/Iris 渲染链路未覆盖']])
}
''')
        write(root, 'modules/testkit/build.gradle', "configurations { testkitProcessor }\n")

        List<Map> tests = [
                [id: 'missing-report', className: 'sample.MissingReportTest'],
                [id: 'missing-report-nonzero', className: 'sample.MissingReportNonzeroTest'],
                [id: 'pass-crash', className: 'sample.PassCrashTest'],
                [id: 'trailing-json', className: 'sample.TrailingJsonTest'],
                [id: 'duplicate-key', className: 'sample.DuplicateKeyTest'],
                [id: 'malformed-time', className: 'sample.MalformedTimeTest'],
                [id: 'invalid-cleanup', className: 'sample.InvalidCleanupTest'],
                [id: 'second-success', className: 'sample.SecondSuccessTest']
        ]
        File classes = new File(root, 'consumer/build/classes/java/inGameTest')
        File classRoot = new File(classes, 'sample')
        assertTrue(classRoot.mkdirs())
        tests.each { Map test -> new File(classes, test.className.replace('.', '/') + '.class').tap { parentFile.mkdirs(); bytes = [0] as byte[] } }
        write(root, 'consumer/build/classes/java/inGameTest/META-INF/kasuga/test-manifest-v1.json', JsonOutput.toJson([
                schemaVersion: 1, entries: tests.collect { Map test -> [id: test.id, class: test.className, tags: ['integration'],
                        fixtureId: '', backends: ['headless_client'], requires: ['WORLD_TICK']] }
        ]))
        tests.drop(1).each { Map test -> writeTemplate(root, test.id, test.className) }
        File trailingTemplate = new File(root, 'templates/trailing-json.json')
        trailingTemplate.text = trailingTemplate.getText('UTF-8') + ' trailing-garbage'
        File duplicateTemplate = new File(root, 'templates/duplicate-key.json')
        duplicateTemplate.text = duplicateTemplate.getText('UTF-8').replace(
                '"runId":"__RUN_ID__"', '"runId":"__RUN_ID__","runId":"__RUN_ID__"')
        File timeTemplate = new File(root, 'templates/malformed-time.json')
        Map badTimeReport = new JsonSlurper().parse(timeTemplate) as Map
        badTimeReport.startedAt = 'last week'
        timeTemplate.text = JsonOutput.toJson(badTimeReport)
        File cleanupTemplate = new File(root, 'templates/invalid-cleanup.json')
        Map badCleanupReport = new JsonSlurper().parse(cleanupTemplate) as Map
        badCleanupReport.status = 'FAIL'
        badCleanupReport.exitCode = 1
        badCleanupReport.terminalState = 'watchdog_terminated'
        badCleanupReport.processExitCode = null
        badCleanupReport.processTermination = 'unknown'
        badCleanupReport.cleanupStatus = 'completed'
        badCleanupReport.result.failure = [phase: 'shutdown', code: 'watchdog_cleanup', message: 'cleanup was marked complete',
                                           expected: 'incomplete', actual: 'completed', stackTrace: null]
        cleanupTemplate.text = JsonOutput.toJson(badCleanupReport)
        writeFakeWrapper(root)

        def result = GradleRunner.create()
                .withProjectDir(root)
                .withPluginClasspath()
                .withArguments('--stacktrace', ':consumer:runInGameTests', '-PtestTag=integration', '-PkasugaRendererMods=false')
                .buildAndFail()
        assertTrue(result.output.contains('In-game test request failed'), result.output)

        File runRoot = new File(root, 'build/reports/kasuga-test').listFiles().find { it.isDirectory() }
        assertNotNull(runRoot)
        Map summary = new JsonSlurper().parse(new File(runRoot, 'summary.json')) as Map
        assertEquals('FAIL', summary.status)
        assertEquals(8, summary.totalCount)
        assertEquals(1, summary.passedCount)
        assertEquals(7, summary.failedCount)
        assertEquals(0, summary.notRunCount)

        Map byId = summary.executionReports.collectEntries { Map ref ->
            [(ref.testId): new JsonSlurper().parse(new File(root, ref.reportPath)) as Map]
        }
        assertEquals('report_missing', byId['missing-report'].result.failure.code, byId['missing-report'].result.failure.toString())
        assertEquals('report_validation', byId['missing-report'].result.failure.phase)
        assertEquals('report_validation_failed', byId['missing-report'].terminalState)
        assertEquals('normal_exit', byId['missing-report'].processTermination)
        assertEquals('incomplete', byId['missing-report'].cleanupStatus)
        assertEquals('headless_client', byId['missing-report'].backend)
        assertEquals('host_report_missing', byId['missing-report-nonzero'].result.failure.code)
        assertEquals('launch', byId['missing-report-nonzero'].result.failure.phase)
        assertEquals('launch_failed', byId['missing-report-nonzero'].terminalState)
        assertEquals('nonzero_exit', byId['missing-report-nonzero'].processTermination)
        assertEquals(9, byId['missing-report-nonzero'].processExitCode)
        assertTrue(byId['missing-report-nonzero'].result.failure.message.contains('exited with 9 without submitting'),
                byId['missing-report-nonzero'].result.failure.message)
        assertFalse(new File(runRoot, 'missing_report_nonzero/headless_client/report.invalid.json').exists())
        assertFalse(new File(runRoot, 'missing_report_nonzero/headless_client/report.pre-crash.json').exists())
        assertEquals('process_crashed', byId['pass-crash'].result.failure.code)
        assertEquals('process_exit', byId['pass-crash'].result.failure.phase)
        assertEquals('process_crashed', byId['pass-crash'].terminalState)
        assertEquals('nonzero_exit', byId['pass-crash'].processTermination)
        assertEquals('headless_client', byId['pass-crash'].backend)
        assertEquals('report_invalid', byId['trailing-json'].result.failure.code)
        assertEquals('report_invalid', byId['duplicate-key'].result.failure.code)
        assertEquals('report_invalid', byId['malformed-time'].result.failure.code)
        assertEquals('report_validation_failed', byId['malformed-time'].terminalState)
        assertEquals('report_invalid', byId['invalid-cleanup'].result.failure.code)
        assertEquals('incomplete', byId['trailing-json'].cleanupStatus)
        assertEquals('incomplete', byId['duplicate-key'].cleanupStatus)
        assertEquals('incomplete', byId['malformed-time'].cleanupStatus)
        assertEquals('incomplete', byId['invalid-cleanup'].cleanupStatus)
        assertTrue(new File(runRoot, 'trailing_json/headless_client/report.invalid.json').isFile())
        assertTrue(new File(runRoot, 'duplicate_key/headless_client/report.invalid.json').isFile())
        assertTrue(new File(runRoot, 'malformed_time/headless_client/report.invalid.json').isFile())
        assertTrue(new File(runRoot, 'invalid_cleanup/headless_client/report.invalid.json').isFile())
        assertTrue(new File(runRoot, 'trailing_json/headless_client/report.invalid.json').getText('UTF-8').endsWith(' trailing-garbage'))
        assertEquals(2, new File(runRoot, 'duplicate_key/headless_client/report.invalid.json').getText('UTF-8').count('"runId"'))
        assertEquals('last week', (new JsonSlurper().parse(new File(runRoot, 'malformed_time/headless_client/report.invalid.json')) as Map).startedAt)
        Map retainedCleanup = new JsonSlurper().parse(new File(runRoot, 'invalid_cleanup/headless_client/report.invalid.json')) as Map
        assertEquals('watchdog_terminated', retainedCleanup.terminalState)
        assertEquals('completed', retainedCleanup.cleanupStatus)
        assertEquals('PASS', byId['second-success'].status)
        assertEquals(0, byId['second-success'].processExitCode)
        assertEquals('normal_exit', byId['second-success'].processTermination)
        assertEquals([], byId['second-success'].notes, 'candidate report notes remain owned by the game host')
        Map rendererNote = [stepId: null, code: 'RENDERER_MODS_DISABLED',
                            message: 'Iris/Sodium are configured disabled; host loading status is unconfirmed.',
                            omittedCoverage: ['Sodium/Iris 渲染链路未覆盖']]
        assertEquals([rendererNote], byId['missing-report'].notes)
        assertEquals([rendererNote], byId['missing-report-nonzero'].notes)
        assertTrue(new File(runRoot, 'pass_crash/headless_client/report.pre-crash.json').isFile())
        assertEquals('PASS', (new JsonSlurper().parse(new File(runRoot, 'pass_crash/headless_client/report.pre-crash.json')) as Map).status)
        assertEquals('FAIL', byId['pass-crash'].status)
        assertEquals('FAIL', (new JsonSlurper().parse(new File(runRoot, 'missing_report_nonzero/headless_client/report.json')) as Map).status)

        List<String> commands = Files.readAllLines(new File(root, 'wrapper.log').toPath())
        assertEquals(9, commands.size(), commands.toString())
        assertTrue(commands.first().contains(':consumer:compileInGameTestJava'), commands.first())
        assertFalse(commands.any { it.contains(':modules:modelling:compileInGameTestJava') }, commands.toString())
        assertTrue(commands[1].contains(':consumer:runClientHeadless') && commands[1].contains('missing-report'))
        assertTrue(commands[1].contains('-Pconsumer.marker=forwarded-value'), commands[1])
        assertTrue(commands[1].contains('-PkasugaRendererMods=false'), commands[1])
        assertTrue(commands[1].contains('-Pkasuga.test.id=missing-report'), commands[1])
        assertTrue(commands[2].contains(':consumer:runClientHeadless') && commands[2].contains('missing-report-nonzero'))
        assertTrue(commands[3].contains(':consumer:runClientHeadless') && commands[3].contains('pass-crash'))
        assertTrue(commands[4].contains(':consumer:runClientHeadless') && commands[4].contains('trailing-json'))
        assertTrue(commands[5].contains(':consumer:runClientHeadless') && commands[5].contains('duplicate-key'))
        assertTrue(commands[6].contains(':consumer:runClientHeadless') && commands[6].contains('malformed-time'))
        assertTrue(commands[7].contains(':consumer:runClientHeadless') && commands[7].contains('invalid-cleanup'))
        assertTrue(commands[8].contains(':consumer:runClientHeadless') && commands[8].contains('second-success'))
    }

    @Test
    void invalidConsumerPropertiesAndNotesWritePreflightSummaryWithoutLaunchingWrapper() {
        assumeFalse(System.getProperty('os.name').toLowerCase(Locale.ROOT).contains('windows'),
                'the fake wrapper fixture currently uses a POSIX executable')
        File root = temporaryDirectory
        write(root, 'settings.gradle', "rootProject.name = 'testkit-invalid-consumer-config-it'\ninclude ':modules:testkit'\n")
        write(root, 'build.gradle', '''
plugins { id 'java'; id 'builder.kasuga.testkit' }
def invalidConfig = providers.gradleProperty('invalidConsumerConfig').getOrElse('')
tasks.named('runInGameTests') {
    if (invalidConfig == 'property') additionalProjectProperties.put('kasuga.test.id', 'attempted-override')
    if (invalidConfig == 'note') additionalExecutionNotes.add([stepId: null, code: 'INVALID', message: '', omittedCoverage: []])
}
''')
        write(root, 'modules/testkit/build.gradle', "configurations { testkitProcessor }\n")
        writeFakeWrapper(root)

        ['property', 'note'].each { String invalidConfig ->
            def result = GradleRunner.create()
                    .withProjectDir(root)
                    .withPluginClasspath()
                    .withArguments('--stacktrace', ':runInGameTests', "-PinvalidConsumerConfig=${invalidConfig}")
                    .buildAndFail()
            assertTrue(result.output.contains('Invalid consumer testkit configuration'), result.output)
            if (invalidConfig == 'note') {
                assertTrue(result.output.contains('execution.notes[0].message must be a non-empty string'), result.output)
            }
        }

        assertFalse(new File(root, 'wrapper.log').exists(), 'invalid consumer configuration must fail before compile/game wrapper')
        File reportRoot = new File(root, 'build/reports/kasuga-test')
        List<File> runs = reportRoot.listFiles().findAll { it.isDirectory() }
        assertEquals(2, runs.size())
        runs.each { File run ->
            Map summary = new JsonSlurper().parse(new File(run, 'summary.json')) as Map
            assertEquals('FAIL', summary.status)
            assertEquals(0, summary.totalCount)
            assertEquals(0, summary.executionReports.size())
            assertEquals('consumer_configuration_invalid', summary.failure.code)
        }
        assertTrue(runs.any { File run ->
            Map summary = new JsonSlurper().parse(new File(run, 'summary.json')) as Map
            summary.failure.message == 'execution.notes[0].message must be a non-empty string'
        }, 'empty note message must produce a readable field-specific summary diagnostic')
    }

    @Test
    void rootTaskPathAndRejectedBackendReasonSurviveActionWhenConfigurationCacheIsRequested() {
        assumeFalse(System.getProperty('os.name').toLowerCase(Locale.ROOT).contains('windows'),
                'the fake wrapper fixture currently uses a POSIX executable')
        File root = temporaryDirectory
        write(root, 'settings.gradle', "rootProject.name = 'testkit-configuration-cache-it'\ninclude ':modules:testkit'\n")
        write(root, 'build.gradle', "plugins { id 'java'; id 'builder.kasuga.testkit' }\n")
        write(root, 'modules/testkit/build.gradle', "configurations { testkitProcessor }\n")

        Map test = [id: 'second-success', className: 'sample.SecondSuccessTest']
        File classes = new File(root, 'build/classes/java/inGameTest')
        File classFile = new File(classes, 'sample/SecondSuccessTest.class')
        classFile.parentFile.mkdirs()
        classFile.bytes = [0] as byte[]
        write(root, 'build/classes/java/inGameTest/META-INF/kasuga/test-manifest-v1.json', JsonOutput.toJson([
                schemaVersion: 1, entries: [[id: test.id, class: test.className, tags: ['integration'],
                        fixtureId: '', backends: ['headless_client'], requires: ['WORLD_TICK']]]
        ]))
        writeTemplate(root, test.id, test.className)
        writeFakeWrapper(root)

        def result = GradleRunner.create()
                .withProjectDir(root)
                .withPluginClasspath()
                .withArguments('--configuration-cache', ':runInGameTests', '-PtestId=second-success')
                .build()
        assertTrue(result.output.contains('Configuration cache entry discarded'), result.output)

        File reportRoot = new File(root, 'build/reports/kasuga-test')
        List<File> firstRuns = reportRoot.listFiles().findAll { it.isDirectory() }
        assertEquals(1, firstRuns.size())
        Map summary = new JsonSlurper().parse(new File(firstRuns.first(), 'summary.json')) as Map
        assertEquals('PASS', summary.status)
        assertEquals(1, summary.totalCount)
        assertEquals(1, summary.passedCount)
        assertEquals(0, summary.failedCount)
        assertEquals(0, summary.notRunCount)

        def rejected = GradleRunner.create()
                .withProjectDir(root)
                .withPluginClasspath()
                .withArguments('--configuration-cache', ':runInGameTests', '-PtestId=second-success', '-Pbackend=windowed_client')
                .buildAndFail()
        assertTrue(rejected.output.contains('Testkit request rejected before game launch'), rejected.output)

        List<File> runRoots = reportRoot.listFiles().findAll { it.isDirectory() }
        assertEquals(2, runRoots.size())
        File rejectedRun = runRoots.find { File dir ->
            Map aggregate = new JsonSlurper().parse(new File(dir, 'summary.json')) as Map
            aggregate.requestedBackend == 'windowed_client'
        }
        assertNotNull(rejectedRun)
        Map rejectedSummary = new JsonSlurper().parse(new File(rejectedRun, 'summary.json')) as Map
        assertEquals('FAIL', rejectedSummary.status)
        Map rejectedRef = rejectedSummary.executionReports.first() as Map
        assertNull(rejectedRef.backend)
        Map rejectedExecution = new JsonSlurper().parse(new File(root, rejectedRef.reportPath)) as Map
        assertEquals('rejected_empty_intersection', rejectedExecution.selectionReason)
        assertNull(rejectedExecution.selectedBackend)
        assertNull(rejectedExecution.backend)
        assertNull(rejectedExecution.startedAt)
        assertNull(rejectedExecution.processExitCode)
        assertEquals('not_started', rejectedExecution.processTermination)
        assertEquals('not_started', rejectedExecution.cleanupStatus)

        List<String> commands = Files.readAllLines(new File(root, 'wrapper.log').toPath())
        assertEquals(3, commands.size(), commands.toString())
        assertTrue(commands.every { it.contains('--no-configuration-cache') }, commands.toString())
        assertTrue(commands[0].contains(':compileInGameTestJava'), commands[0])
        assertTrue(commands[1].contains(':runClientHeadless') && commands[1].contains('second-success'), commands[1])
        assertTrue(commands[2].contains(':compileInGameTestJava'), commands[2])
        assertFalse(commands.any { it.contains('::runClientHeadless') }, commands.toString())
    }

    @Test
    void missingFixtureDirectoryUsesContractDiagnosticAndClosesBeforeGameLaunch() {
        assumeFalse(System.getProperty('os.name').toLowerCase(Locale.ROOT).contains('windows'),
                'the fake wrapper fixture currently uses a POSIX executable')
        File root = temporaryDirectory
        write(root, 'settings.gradle', "rootProject.name = 'testkit-missing-fixture-it'\ninclude ':consumer', ':modules:testkit'\n")
        write(root, 'build.gradle', '')
        write(root, 'consumer/build.gradle', "plugins { id 'java'; id 'builder.kasuga.testkit' }\n")
        write(root, 'modules/testkit/build.gradle', "configurations { testkitProcessor }\n")

        String fixtureId = 'absent-world-v1'
        String className = 'sample.MissingFixtureTest'
        File classFile = new File(root, 'consumer/build/classes/java/inGameTest/sample/MissingFixtureTest.class')
        classFile.parentFile.mkdirs()
        classFile.bytes = [0] as byte[]
        write(root, 'consumer/build/classes/java/inGameTest/META-INF/kasuga/test-manifest-v1.json', JsonOutput.toJson([
                schemaVersion: 1, entries: [[id: 'missing-fixture', class: className, tags: ['integration'],
                        fixtureId: fixtureId, backends: ['headless_client'], requires: ['SAVE_LOADING']]]
        ]))
        writeFakeWrapper(root)

        def result = GradleRunner.create()
                .withProjectDir(root)
                .withPluginClasspath()
                .withArguments('--stacktrace', ':consumer:runInGameTests', '-PtestId=missing-fixture')
                .buildAndFail()
        assertTrue(result.output.contains('In-game test request failed'), result.output)

        File runRoot = new File(root, 'build/reports/kasuga-test').listFiles().find { it.isDirectory() }
        assertNotNull(runRoot)
        Map summary = new JsonSlurper().parse(new File(runRoot, 'summary.json')) as Map
        assertEquals('FAIL', summary.status)
        assertEquals(1, summary.totalCount)
        assertEquals(1, summary.failedCount)
        assertEquals(1, summary.notRunCount)
        Map ref = summary.executionReports.first() as Map
        Map execution = new JsonSlurper().parse(new File(root, ref.reportPath)) as Map
        assertEquals('fixture_preflight_failed', execution.result.failure.code)
        assertEquals('not_started', execution.processTermination)
        String message = execution.result.failure.message as String
        assertTrue(message ==~ /fixture=absent-world-v1 stage=preflight expected=.+ actual=.+ cause=.+/, message)
        assertTrue(message.contains('valid fixture directory, manifest and archive'), message)
        assertTrue(message.contains('NoSuchFileException'), message)

        List<String> commands = Files.readAllLines(new File(root, 'wrapper.log').toPath())
        assertEquals(1, commands.size(), commands.toString())
        assertTrue(commands.first().contains(':consumer:compileInGameTestJava'), commands.first())
    }

    private static void writeTemplate(File root, String id, String className) {
        Map report = [schemaVersion: 1, reportType: 'execution', runId: '__RUN_ID__', requestedTestId: id, testId: id,
                className: className, tags: ['integration'], backend: 'headless_client', selectedBackend: 'headless_client',
                declaredBackends: ['headless_client'], declaredCapabilities: ['WORLD_TICK'],
                backendCapabilities: TestkitSupport.backendCapabilityNames('HEADLESS_CLIENT'), requestedBackend: null,
                selectionReason: 'capability_match', unrunBackends: [], startedAt: null, durationMs: 1L, status: 'PASS',
                terminalState: 'completed', exitCode: 0, processExitCode: null, processTermination: 'unknown',
                environment: [os: 'test-os', arch: 'test-arch', javaVersion: '21', minecraftVersion: '1.21.1',
                              neoforgeVersion: null, mods: [], packs: []],
                fixture: [id: null, sha256: null, copyRelativePath: null, status: 'not_used'], cleanupStatus: 'completed',
                summary: [stepCount: 1, passedSteps: 1, failedSteps: 0, timedOutSteps: 0, cancelledSteps: 0,
                          firstFailedStepId: null, consoleLogPath: null, clientLogPath: null],
                result: [steps: [[id: 'assert-ready', action: 'assert', status: 'PASS', movementMode: 'none',
                                  startedAt: null, durationMs: 1L, startTick: null, endTick: null, expected: null, actual: null,
                                  requestedPos: null, serverReceivedPos: null, actualPos: null, failure: null]], failure: null],
                screenshots: [], notes: []]
        write(root, "templates/${id}.json", JsonOutput.toJson(report))
    }

    private static void writeFakeWrapper(File root) {
        String wrapper = '''#!/bin/sh
set -eu
printf '%s\n' "$*" >> "$PWD/wrapper.log"
case "$*" in
  *compileInGameTestJava*) exit 0 ;;
esac
test_id=''
run_id=''
report_dir=''
for argument in "$@"; do
  case "$argument" in
    -Pkasuga.test.id=*) test_id=${argument#*=} ;;
    -Pkasuga.test.runId=*) run_id=${argument#*=} ;;
    -Pkasuga.test.reportDir=*) report_dir=${argument#*=} ;;
  esac
done
case "$test_id" in
  missing-report) exit 0 ;;
  missing-report-nonzero) exit 9 ;;
  pass-crash|trailing-json|duplicate-key|malformed-time|invalid-cleanup|second-success)
    mkdir -p "$report_dir"
    sed "s/__RUN_ID__/$run_id/g" "$PWD/templates/$test_id.json" > "$report_dir/report.json"
    ;;
  *) exit 42 ;;
esac
if [ "$test_id" = pass-crash ]; then exit 7; fi
exit 0
'''
        File file = write(root, 'gradlew', wrapper)
        assertTrue(file.setExecutable(true), 'fake wrapper must be executable')
    }

    private static File write(File root, String relative, String content) {
        File file = new File(root, relative)
        file.parentFile.mkdirs()
        file.setText(content, 'UTF-8')
        file
    }
}
