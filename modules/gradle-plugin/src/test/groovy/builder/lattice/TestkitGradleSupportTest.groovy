package builder.lattice

import groovy.json.JsonOutput
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.gradle.testfixtures.ProjectBuilder

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.concurrent.TimeoutException

import static org.junit.jupiter.api.Assertions.*
import static org.junit.jupiter.api.Assumptions.assumeFalse

class TestkitGradleSupportTest {
    @TempDir
    File temporaryDirectory

    @Test
    void manifestSelectionIsExactAndAllUsesDeclarationOrder() {
        Map entry = testEntry()
        Map single = TestkitPlan.create([entry], [testId: entry.id, testClass: null, testTag: null], null)
        assertEquals(['HEADLESS_CLIENT'], single.candidates*.selectedBackend)
        assertEquals('declared_preference', single.candidates.first().selectionReason)
        assertEquals(['WINDOWED_CLIENT'], single.candidates.first().unrunBackends)

        Map all = TestkitPlan.create([entry], [testTag: 'save-flow', testId: null, testClass: null], 'all')
        assertEquals(['HEADLESS_CLIENT', 'WINDOWED_CLIENT'], all.candidates*.selectedBackend)
        assertTrue(all.candidates.every { it.selectionReason == 'all_declared' })
        assertTrue(all.candidates.every { it.unrunBackends.isEmpty() })

        Map incompatible = TestkitPlan.create([entry], [testId: entry.id, testClass: null, testTag: null], 'gametest')
        assertTrue(incompatible.preflightErrors.any { it.contains('does not declare requested backend') })
        assertNull(incompatible.candidates.first().selectedBackend)
        assertEquals('rejected_empty_intersection', incompatible.candidates.first().selectionReason)
        assertThrows(IllegalArgumentException) {
            TestkitPlan.create([entry], [testId: 'missing', testClass: null, testTag: null], null)
        }
        assertThrows(IllegalArgumentException) {
            TestkitPlan.create([entry], [testId: null, testClass: null, testTag: null], null)
        }
    }

    @Test
    void strictManifestRequiresClassFileAndNormalizesProcessorBackendNames() {
        File classes = new File(temporaryDirectory, 'classes')
        File classFile = new File(classes, 'test/SampleTest.class')
        assertTrue(classFile.parentFile.mkdirs())
        classFile.bytes = [0, 1, 2] as byte[]
        File manifest = new File(classes, 'META-INF/lattice/test-manifest-v1.json')
        assertTrue(manifest.parentFile.mkdirs())
        manifest.text = JsonOutput.toJson([schemaVersion: 1, entries: [[id: 'vanilla-sample', class: 'test.SampleTest',
                tags: ['save-flow'], fixtureId: '', backends: ['headless_client', 'windowed_client'], requires: ['WORLD_TICK']]]])

        List<Map> parsed = TestkitSupport.readManifest(manifest, [classes])
        assertEquals(['HEADLESS_CLIENT', 'WINDOWED_CLIENT'], parsed.first().backends)
        assertThrows(IllegalArgumentException) { TestkitSupport.readManifest(manifest, []) }

        manifest.text = JsonOutput.toJson([schemaVersion: 1, entries: [[id: 'vanilla-sample', class: 'test.SampleTest',
                tags: ['save-flow'], fixtureId: '', backends: ['headless_client'], requires: ['WORLD_TICK'], extra: true]]])
        assertThrows(IllegalArgumentException) { TestkitSupport.readManifest(manifest, [classes]) }
    }

    @Test
    void strictExecutionSchemaRejectsUnknownAndMissingNullableKeys() {
        Map report = passingExecution()
        TestkitReport.validateExecution(report, expectedIdentity(), true)
        report.backendCapabilities = report.backendCapabilities.reverse()
        TestkitReport.validateExecution(report, expectedIdentity(), true)

        Map unknown = deepCopy(report)
        unknown.unfrozenField = true
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(unknown, expectedIdentity(), true) }

        Map missingNullable = deepCopy(report)
        missingNullable.remove('className')
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(missingNullable, expectedIdentity(), true) }

        Map badStepEnum = deepCopy(report)
        badStepEnum.result.steps[0].status = 'PASSED'
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(badStepEnum, expectedIdentity(), true) }

        Map reorderedDeclaredBackends = deepCopy(passingExecution())
        reorderedDeclaredBackends.declaredBackends = reorderedDeclaredBackends.declaredBackends.reverse()
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(reorderedDeclaredBackends, expectedIdentity(), true) }
    }

    @Test
    void reportTimestampsMustBeUtcIso8601AtEverySchemaLocation() {
        Map badExecutionTime = deepCopy(passingExecution())
        badExecutionTime.startedAt = '2026-12-14T01:00:00+01:00'
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(badExecutionTime, null, true) }

        Map badStepTime = deepCopy(passingExecution())
        badStepTime.result.steps[0].startedAt = 'yesterday'
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(badStepTime, null, true) }

        Map badScreenshotTime = deepCopy(passingExecution())
        badScreenshotTime.screenshots = [[stepId: 'assert', relativePath: null, captureStatus: 'not_attempted',
                capturedAt: '2026-12-14T00:00:00Ztrailing', tick: null, width: null, height: null,
                playerPosition: null, playerRotation: null, error: null]]
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(badScreenshotTime, null, true) }

        Map entry = testEntry()
        Map candidate = TestkitPlan.create([entry], [testId: entry.id, testClass: null, testTag: null], null).candidates.first()
        candidate.reportPath = 'build/reports/lattice-test/run/vanilla_sample/headless_client/report.json'
        Map execution = passingExecution()
        TestkitReport.normalizeObservedProcess(execution, 0, 10L)
        Map context = [runId: 'run', requestedBackend: null, startedAt: '2026-12-14T00:00:00Z', durationMs: 10L]
        Map aggregate = TestkitReport.aggregate(context, [execution], [candidate])
        aggregate.startedAt = 'not-a-timestamp'
        assertThrows(IllegalArgumentException) { TestkitReport.validateAggregate(aggregate, [execution], [candidate]) }

        TestkitReport.validateExecution(passingExecution(), null, true)
    }

    @Test
    void terminalCleanupRulesMatchNotStartedAndWatchdogStates() {
        Map notStarted = deepCopy(passingExecution())
        notStarted.status = 'FAIL'
        notStarted.exitCode = 1
        notStarted.terminalState = 'launch_failed'
        notStarted.backend = null
        notStarted.startedAt = null
        notStarted.processExitCode = null
        notStarted.processTermination = 'not_started'
        notStarted.cleanupStatus = 'not_started'
        notStarted.result.failure = [phase: 'launch', code: 'wrapper_start_failed', message: 'wrapper did not start',
                                     expected: null, actual: null, stackTrace: null]
        TestkitReport.validateExecution(notStarted, null, false)

        Map notStartedWithBackend = deepCopy(notStarted)
        notStartedWithBackend.backend = 'headless_client'
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(notStartedWithBackend, null, false) }
        Map notStartedWithStartTime = deepCopy(notStarted)
        notStartedWithStartTime.startedAt = '2026-12-14T00:00:00Z'
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(notStartedWithStartTime, null, false) }
        Map notStartedWithExit = deepCopy(notStarted)
        notStartedWithExit.processExitCode = 7
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(notStartedWithExit, null, false) }
        Map notStartedWithCleanup = deepCopy(notStarted)
        notStartedWithCleanup.cleanupStatus = 'incomplete'
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(notStartedWithCleanup, null, false) }

        Map watchdog = deepCopy(notStarted)
        watchdog.terminalState = 'watchdog_terminated'
        watchdog.processTermination = 'unknown'
        watchdog.cleanupStatus = 'incomplete'
        TestkitReport.validateExecution(watchdog, null, false)
        Map watchdogWithCompletedCleanup = deepCopy(watchdog)
        watchdogWithCompletedCleanup.cleanupStatus = 'completed'
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(watchdogWithCompletedCleanup, null, false) }
    }

    @Test
    void discoveryFailureMayOmitDeclaredBackendsAndProcessExitCodeIsSignedNullableInteger() {
        Map undiscovered = passingExecution()
        undiscovered.className = null
        undiscovered.tags = []
        undiscovered.backend = null
        undiscovered.selectedBackend = null
        undiscovered.declaredBackends = []
        undiscovered.declaredCapabilities = []
        undiscovered.backendCapabilities = []
        undiscovered.selectionReason = 'preflight_rejected'
        undiscovered.unrunBackends = []
        undiscovered.startedAt = null
        undiscovered.status = 'FAIL'
        undiscovered.terminalState = 'preflight_rejected'
        undiscovered.exitCode = 1
        undiscovered.processExitCode = null
        undiscovered.processTermination = 'not_started'
        undiscovered.fixture = [id: null, sha256: null, copyRelativePath: null, status: 'not_used']
        undiscovered.cleanupStatus = 'not_started'
        undiscovered.summary = [stepCount: 0, passedSteps: 0, failedSteps: 0, timedOutSteps: 0, cancelledSteps: 0,
                                firstFailedStepId: null, consoleLogPath: null, clientLogPath: null]
        undiscovered.result = [steps: [], failure: [phase: 'preflight', code: 'manifest_invalid', message: 'manifest could not be discovered',
                                                        expected: null, actual: null, stackTrace: null]]
        TestkitReport.validateExecution(undiscovered, null, false)

        Map invalidEmptyDeclaration = passingExecution()
        invalidEmptyDeclaration.declaredBackends = []
        assertThrows(IllegalArgumentException) { TestkitReport.validateExecution(invalidEmptyDeclaration, null, false) }

        Map negativeExit = passingExecution()
        negativeExit.status = 'FAIL'
        negativeExit.exitCode = 1
        negativeExit.terminalState = 'process_crashed'
        negativeExit.processTermination = 'unknown'
        negativeExit.result.steps[0].status = 'FAIL'
        negativeExit.summary.passedSteps = 0
        negativeExit.summary.failedSteps = 1
        negativeExit.summary.firstFailedStepId = 'assert'
        TestkitReport.normalizeObservedProcess(negativeExit, -1, 10L)
        assertEquals(-1, negativeExit.processExitCode)
        assertEquals('nonzero_exit', negativeExit.processTermination)
    }

    @Test
    void observedExitNormalizesCandidateAndPassFollowedByCrashIsPreserved() {
        Map normal = passingExecution()
        TestkitReport.normalizeObservedProcess(normal, 0, 123L)
        assertEquals(0, normal.processExitCode)
        assertEquals('normal_exit', normal.processTermination)
        assertEquals(123L, normal.durationMs)

        Map crashed = passingExecution()
        assertTrue(TestkitReport.passedThenCrashed(crashed, 7))
        File report = new File(temporaryDirectory, 'report.json')
        File retained = new File(temporaryDirectory, 'report.pre-crash.json')
        TestkitSupport.writeAtomic(report, crashed)
        TestkitSupport.preserveReport(report, retained)
        assertFalse(report.exists())
        assertTrue(retained.isFile())
        assertEquals('PASS', TestkitSupport.parseObject(retained, 'retained report').status)
        TestkitSupport.writeAtomic(report, [status: 'FAIL'])
        TestkitSupport.preserveReport(report, retained)
        assertEquals('FAIL', TestkitSupport.parseObject(report, 'later report').status)
        assertEquals('PASS', TestkitSupport.parseObject(retained, 'first retained report').status)
    }

    @Test
    void nonzeroExitAndPassThenCrashBothCloseAsFailedExecutions() {
        Map candidate = TestkitPlan.create([testEntry()], [testId: 'vanilla-sample', testClass: null, testTag: null], null).candidates.first()
        candidate.reportPath = 'build/reports/lattice-test/run/vanilla_sample/headless_client/report.json'

        Map nonzero = passingExecution()
        nonzero.status = 'FAIL'
        nonzero.exitCode = 1
        nonzero.terminalState = 'process_crashed'
        nonzero.processExitCode = null
        nonzero.processTermination = 'unknown'
        nonzero.result.steps[0].status = 'FAIL'
        nonzero.summary.passedSteps = 0
        nonzero.summary.failedSteps = 1
        nonzero.summary.firstFailedStepId = 'assert'
        TestkitReport.normalizeObservedProcess(nonzero, 7, 250L)
        assertEquals(7, nonzero.processExitCode)
        assertEquals('nonzero_exit', nonzero.processTermination)
        assertEquals(250L, nonzero.durationMs)

        Map context = [runId: 'run', startedAt: '2026-12-14T00:00:00Z', minecraftVersion: '1.21.1',
                       phase: 'process_exit', code: 'process_crashed', message: 'game process exited with 7 after writing PASS',
                       expected: [processExitCode: 0], actual: [processExitCode: 7], terminalState: 'process_crashed',
                       processTermination: 'nonzero_exit', processExitCode: 7, fixtureStatus: 'not_used']
        Map crashed = TestkitReport.syntheticExecution(candidate, context)
        TestkitReport.validateExecution(crashed, null, false)
        assertEquals('process_crashed', crashed.result.failure.code)
        assertEquals(7, crashed.processExitCode)
        assertEquals('nonzero_exit', crashed.processTermination)

        Map summary = TestkitReport.aggregate(context + [durationMs: 250L], [crashed], [candidate])
        assertEquals(1, summary.totalCount)
        assertEquals(0, summary.passedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(0, summary.notRunCount)
        assertEquals('FAIL', summary.status)
    }

    @Test
    void missingReportProducesTerminalFailureAndAggregateCountsNotRunAsFailSubset() {
        Map candidate = TestkitPlan.create([testEntry()], [testId: 'vanilla-sample', testClass: null, testTag: null], null).candidates.first()
        candidate.reportPath = 'build/reports/lattice-test/run/vanilla_sample/headless_client/report.json'
        Map context = [runId: 'run', startedAt: '2026-12-14T00:00:00Z', minecraftVersion: '1.21.1',
                       requestedBackend: null, phase: 'report_validation', code: 'report_missing',
                       message: 'execution report is missing', terminalState: 'report_validation_failed',
                       processTermination: 'normal_exit', processExitCode: 0]
        Map report = TestkitReport.syntheticExecution(candidate, context)
        TestkitReport.validateExecution(report, null, false)
        assertEquals('report_missing', report.result.failure.code)
        assertEquals([], report.result.steps)
        assertEquals('incomplete', report.cleanupStatus)

        Map summary = TestkitReport.aggregate(context + [durationMs: 30L], [report], [candidate])
        assertEquals(1, summary.totalCount)
        assertEquals(0, summary.passedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(0, summary.notRunCount)
        assertEquals('FAIL', summary.status)

        Map notStarted = TestkitReport.syntheticExecution(candidate, context + [processTermination: 'not_started',
                processExitCode: null, terminalState: 'launch_failed', phase: 'launch', code: 'wrapper_start_failed'])
        assertEquals('not_started', notStarted.cleanupStatus)
        Map notStartedSummary = TestkitReport.aggregate(context + [durationMs: 30L], [notStarted], [candidate])
        assertEquals(1, notStartedSummary.failedCount)
        assertEquals(1, notStartedSummary.notRunCount)

        Map stopped = TestkitReport.syntheticExecution(candidate, context + [processTermination: null,
                processExitCode: null, terminalState: 'watchdog_terminated', phase: 'launch', code: 'wrapper_timeout'])
        TestkitReport.validateExecution(stopped, null, false)
        assertEquals('unknown', stopped.processTermination)
        assertEquals('incomplete', stopped.cleanupStatus)

        Map knownCleanup = TestkitReport.syntheticExecution(candidate, context + [processTermination: 'unknown',
                processExitCode: null, terminalState: 'watchdog_terminated', cleanupStatus: 'failed'])
        assertEquals('failed', knownCleanup.cleanupStatus)
    }

    @Test
    void invokeWrapperCancelsACommandWhenAShortDeadlineExpires() {
        assumeFalse(System.getProperty('os.name').toLowerCase(Locale.ROOT).contains('windows'),
                'the timeout fixture currently uses a POSIX shell')
        File fakeWrapper = new File(temporaryDirectory, 'slow-wrapper.sh')
        fakeWrapper.text = '#!/bin/sh\nsleep 30\n'
        assertTrue(fakeWrapper.setExecutable(true))

        def project = ProjectBuilder.builder().withProjectDir(temporaryDirectory).build()
        GradleTestTask task = project.tasks.create('wrapperTimeoutProbe', GradleTestTask)
        long started = System.nanoTime()
        TimeoutException timeout = assertThrows(TimeoutException) {
            task.invokeWrapper(temporaryDirectory, [fakeWrapper.absolutePath], 1L)
        }
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)

        assertTrue(elapsedMillis < 7000L, "cancelled wrapper returned after ${elapsedMillis} ms")
        assertEquals(0, timeout.suppressed.length, timeout.suppressed.toString())
    }

    @Test
    void fixtureManifestRejectsUnknownFieldsAndPathEscape() {
        File fixtureDir = new File(temporaryDirectory, 'fixture')
        assertTrue(fixtureDir.mkdirs())
        File archive = new File(fixtureDir, 'world.zip')
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive), StandardCharsets.UTF_8)
        try {
            zip.putNextEntry(new ZipEntry('level.dat'))
            zip.write('world'.getBytes(StandardCharsets.UTF_8))
            zip.closeEntry()
        } finally { zip.close() }
        String digest = TestkitSupport.sha256(archive.toPath())
        Map fixture = [schemaVersion: 1, id: 'vanilla-flat-v1', relativePath: 'world.zip', sha256: digest,
                       minecraftVersion: '1.21.1', dataVersion: 3955, dimensions: ['minecraft:overworld'],
                       allowedTestIds: ['vanilla-sample'], allowedTags: ['save-flow'], experimentalSettings: true,
                       source: 'generated world fixture', license: 'All Rights Reserved']
        File manifest = new File(fixtureDir, 'fixture.json')
        manifest.text = JsonOutput.toJson(fixture)
        Map accepted = TestkitSupport.readFixture(fixtureDir, 'vanilla-flat-v1', '1.21.1', testEntry())
        assertEquals(digest, accepted.sha256)
        assertEquals(3955, accepted.dataVersion)

        Map unknown = new LinkedHashMap(fixture)
        unknown.unfrozen = true
        manifest.text = JsonOutput.toJson(unknown)
        assertThrows(IllegalArgumentException) { TestkitSupport.readFixture(fixtureDir, 'vanilla-flat-v1', '1.21.1', testEntry()) }

        Map escape = new LinkedHashMap(fixture)
        escape.relativePath = '../world.zip'
        manifest.text = JsonOutput.toJson(escape)
        assertThrows(IllegalArgumentException) { TestkitSupport.readFixture(fixtureDir, 'vanilla-flat-v1', '1.21.1', testEntry()) }
    }

    @Test
    void fixturePreflightDiagnosticsNormalizeRawErrorsAndPreserveStructuredHashDetails() {
        String missing = TestkitSupport.fixturePreflightFailure('absent-world-v1',
                new java.nio.file.NoSuchFileException('/module/src/inGameTest/fixtures/absent-world-v1')).message
        assertTrue(missing ==~ /fixture=absent-world-v1 stage=preflight expected=.+ actual=.+ cause=.+/, missing)
        assertTrue(missing.contains('NoSuchFileException'), missing)
        assertTrue(missing.contains('/module/src/inGameTest/fixtures/absent-world-v1'), missing)

        String rawKeyError = TestkitSupport.fixturePreflightFailure('absent-world-v1',
                new IllegalArgumentException('fixture absent-world-v1 keys differ; missing=[id], unknown=[]')).message
        assertTrue(rawKeyError.startsWith('fixture=absent-world-v1 stage=preflight expected='), rawKeyError)
        assertTrue(rawKeyError.contains('keys differ'), rawKeyError)
        assertTrue(rawKeyError.endsWith('cause=IllegalArgumentException'), rawKeyError)

        IllegalArgumentException hashError = TestkitSupport.fixtureError('vanilla-flat-v1', 'sha256',
                'a'.repeat(64), 'b'.repeat(64), 'SHA-256 mismatch')
        assertSame(hashError, TestkitSupport.fixturePreflightFailure('vanilla-flat-v1', hashError))
        assertTrue(hashError.message.contains("expected=sha256:${'a'.repeat(64)} actual=sha256:${'b'.repeat(64)}"), hashError.message)
    }

    @Test
    void compileTaskPathSupportsRootAndConsumerProjects() {
        assertEquals(':compileInGameTestJava', GradleTestTask.compileTaskPath(':'))
        assertEquals(':consumer:compileInGameTestJava', GradleTestTask.compileTaskPath(':consumer'))
        assertEquals(':runClientHeadless', GradleTestTask.taskPath(':', 'runClientHeadless'))
        assertEquals(':consumer:runClientHeadless', GradleTestTask.taskPath(':consumer', 'runClientHeadless'))
        assertThrows(IllegalArgumentException) { GradleTestTask.compileTaskPath('consumer') }
    }

    @Test
    void genericConsumerPropertiesCannotOverrideTaskIdentityProperties() {
        List<String> args = GradleTestTask.additionalProjectPropertyArguments(['consumer.mode': 'vanilla test'])
        assertEquals(1, args.size())
        assertEquals('-Pconsumer.mode=vanilla test', args.first())
        assertThrows(IllegalArgumentException) {
            GradleTestTask.additionalProjectPropertyArguments(['lattice.test.id': 'overridden'])
        }
        assertThrows(IllegalArgumentException) {
            GradleTestTask.additionalProjectPropertyArguments(['lattice.gameDirectory': '/other/game'])
        }
    }

    private static Map testEntry() {
        [id: 'vanilla-sample', className: 'test.SampleTest', tags: ['save-flow'], fixtureId: '',
         backends: ['HEADLESS_CLIENT', 'WINDOWED_CLIENT'], requires: ['WORLD_TICK']]
    }

    private static Map expectedIdentity() {
        [runId: 'run', requestedTestId: 'vanilla-sample', testId: 'vanilla-sample', className: 'test.SampleTest',
         tags: ['save-flow'], backend: 'headless_client', selectedBackend: 'headless_client',
         declaredBackends: ['headless_client', 'windowed_client'], declaredCapabilities: ['WORLD_TICK'],
         backendCapabilities: TestkitSupport.backendCapabilityNames('HEADLESS_CLIENT'), requestedBackend: null,
         selectionReason: 'declared_preference', unrunBackends: ['windowed_client'],
         fixture: [id: null, sha256: null, copyRelativePath: null, status: 'not_used']]
    }

    private static Map passingExecution() {
        [schemaVersion: 1, reportType: 'execution', runId: 'run', requestedTestId: 'vanilla-sample', testId: 'vanilla-sample',
         className: 'test.SampleTest', tags: ['save-flow'], backend: 'headless_client', selectedBackend: 'headless_client',
         declaredBackends: ['headless_client', 'windowed_client'], declaredCapabilities: ['WORLD_TICK'],
         backendCapabilities: TestkitSupport.backendCapabilityNames('HEADLESS_CLIENT'), requestedBackend: null,
         selectionReason: 'declared_preference', unrunBackends: ['windowed_client'], startedAt: '2026-12-14T00:00:00Z',
         durationMs: 10L, status: 'PASS', terminalState: 'completed', exitCode: 0, processExitCode: null,
         processTermination: 'unknown',
         environment: [os: 'macOS', arch: 'aarch64', javaVersion: '21', minecraftVersion: '1.21.1', neoforgeVersion: null, mods: [], packs: []],
         fixture: [id: null, sha256: null, copyRelativePath: null, status: 'not_used'], cleanupStatus: 'completed',
         summary: [stepCount: 1, passedSteps: 1, failedSteps: 0, timedOutSteps: 0, cancelledSteps: 0,
                   firstFailedStepId: null, consoleLogPath: null, clientLogPath: null],
         result: [steps: [[id: 'assert', action: 'assert', status: 'PASS', movementMode: 'none',
                           startedAt: '2026-12-14T00:00:00Z', durationMs: 1L, startTick: 1L, endTick: 2L,
                           expected: null, actual: null, requestedPos: null, serverReceivedPos: null, actualPos: null, failure: null]],
                  failure: null], screenshots: [], notes: []]
    }

    private static Map deepCopy(Map map) {
        (Map) map.collectEntries { key, value -> [(key): value instanceof Map ? deepCopy(value) : value instanceof List ? value.collect { it instanceof Map ? deepCopy(it) : it } : value] }
    }
}
