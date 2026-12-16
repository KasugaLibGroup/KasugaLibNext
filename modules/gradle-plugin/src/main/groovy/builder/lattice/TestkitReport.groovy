package builder.lattice

import java.time.Instant
import java.time.format.DateTimeParseException

final class TestkitReport {
    private static final List<String> EXECUTION_KEYS = [
            'schemaVersion', 'reportType', 'runId', 'requestedTestId', 'testId', 'className', 'tags', 'backend',
            'selectedBackend', 'declaredBackends', 'declaredCapabilities', 'backendCapabilities', 'requestedBackend',
            'selectionReason', 'unrunBackends', 'startedAt', 'durationMs', 'status', 'terminalState', 'exitCode',
            'processExitCode', 'processTermination', 'environment', 'fixture', 'cleanupStatus', 'summary', 'result',
            'screenshots', 'notes'
    ]
    private static final List<String> AGGREGATE_KEYS = [
            'schemaVersion', 'reportType', 'runId', 'requestedBackend', 'startedAt', 'durationMs', 'status', 'exitCode',
            'executionReports', 'totalCount', 'passedCount', 'failedCount', 'notRunCount', 'failure'
    ]
    private static final Set<String> BACKEND_JSON = ['headless_client', 'windowed_client', 'gametest'] as Set
    private static final Set<String> BACKEND_REQUEST_JSON = (BACKEND_JSON + ['all']) as Set
    private static final Set<String> SELECTION_REASONS = ['capability_match', 'declared_preference', 'runtime_override',
            'all_declared', 'rejected_empty_intersection', 'preflight_rejected', 'launch_not_started'] as Set
    private static final Set<String> TERMINAL_STATES = ['completed', 'preflight_rejected', 'launch_failed',
            'process_crashed', 'watchdog_terminated', 'report_validation_failed'] as Set
    private static final Set<String> PROCESS_TERMINATIONS = ['not_started', 'normal_exit', 'nonzero_exit', 'abnormal', 'unknown'] as Set
    private static final Set<String> CLEANUP_STATUSES = ['not_started', 'completed', 'failed', 'incomplete'] as Set
    private static final Set<String> FIXTURE_STATUSES = ['not_used', 'prepared', 'loaded', 'failed'] as Set
    private static final Set<String> STEP_STATUSES = ['PASS', 'FAIL', 'TIMEOUT', 'CANCELLED'] as Set
    private static final Set<String> MOVEMENT_MODES = ['input', 'teleport', 'none'] as Set
    private static final Set<String> FAILURE_PHASES = ['preflight', 'backend_selection', 'fixture_preflight', 'launch',
            'world_ready', 'prepare', 'execute', 'step', 'cleanup', 'shutdown', 'process_exit', 'report_validation'] as Set
    private static final Set<String> CAPTURE_STATUSES = ['success', 'failed', 'not_attempted'] as Set

    private TestkitReport() {}

    static Map validateExecution(Map value, Map expected, boolean candidate = false) {
        object(value, EXECUTION_KEYS, 'execution')
        integer(value.schemaVersion, 'execution.schemaVersion', 1, 1)
        literal(value.reportType, 'execution', 'execution.reportType')
        ['runId', 'requestedTestId', 'testId'].each { string(value[it], "execution.${it}") }
        nullableString(value.className, 'execution.className')
        stringArray(value.tags, 'execution.tags')
        enumNullableValue(value.backend, BACKEND_JSON, 'execution.backend')
        enumNullableValue(value.selectedBackend, BACKEND_JSON, 'execution.selectedBackend')
        enumArray(value.declaredBackends, BACKEND_JSON, 'execution.declaredBackends')
        stringArray(value.declaredCapabilities, 'execution.declaredCapabilities', TestkitSupport.CAPABILITIES)
        stringArray(value.backendCapabilities, 'execution.backendCapabilities', TestkitSupport.CAPABILITIES)
        enumNullableValue(value.requestedBackend, BACKEND_REQUEST_JSON, 'execution.requestedBackend')
        enumValue(value.selectionReason, SELECTION_REASONS, 'execution.selectionReason')
        enumArray(value.unrunBackends, BACKEND_JSON, 'execution.unrunBackends')
        maybeUtc(value.startedAt, 'execution.startedAt')
        integer(value.durationMs, 'execution.durationMs', 0, Long.MAX_VALUE)
        enumValue(value.status, ['PASS', 'FAIL'] as Set, 'execution.status')
        enumValue(value.terminalState, TERMINAL_STATES, 'execution.terminalState')
        integer(value.exitCode, 'execution.exitCode', 0, 1)
        nullableInteger(value.processExitCode, 'execution.processExitCode', Integer.MIN_VALUE, Integer.MAX_VALUE)
        enumValue(value.processTermination, PROCESS_TERMINATIONS, 'execution.processTermination')
        validateEnvironment(value.environment)
        validateFixture(value.fixture)
        enumValue(value.cleanupStatus, CLEANUP_STATUSES, 'execution.cleanupStatus')
        validateResult(value.result)
        validateStepSummary(value.summary, value.result.steps)
        boolean undiscovered = value.className == null && value.tags.isEmpty() && value.declaredBackends.isEmpty()
                && value.backend == null && value.selectedBackend == null && value.selectionReason == 'preflight_rejected'
                && value.terminalState == 'preflight_rejected' && value.status == 'FAIL'
                && value.result.failure instanceof Map && value.result.failure.phase == 'preflight'
        if (value.declaredBackends.isEmpty() && !undiscovered) {
            fail('execution.declaredBackends may be empty only when test discovery failed before a test class was found')
        }
        if (value.backend != null && (value.selectedBackend == null || value.processTermination == 'not_started')) {
            fail('execution.backend must identify a selected backend that actually started')
        }
        if (value.processTermination in ['normal_exit', 'nonzero_exit'] && value.processExitCode == null) {
            fail('an observed process exit must include processExitCode')
        }
        if (value.processExitCode != null) {
            String expectedTermination = value.processExitCode == 0 ? 'normal_exit' : 'nonzero_exit'
            if (value.processTermination != expectedTermination) fail('processExitCode does not match processTermination')
        }
        array(value.screenshots, 'execution.screenshots').eachWithIndex { Object screenshot, int index -> validateScreenshot(screenshot, index) }
        validateNotes(value.notes)

        if (expected != null) validateIdentity(value, expected)
        if (!candidate) validateSemantics(value)
        return value
    }

    static Map validateAggregate(Map value, List<Map> executions, List<Map> candidates, boolean noPlanFailure = false) {
        object(value, AGGREGATE_KEYS, 'aggregate')
        integer(value.schemaVersion, 'aggregate.schemaVersion', 1, 1)
        literal(value.reportType, 'aggregate', 'aggregate.reportType')
        string(value.runId, 'aggregate.runId')
        enumNullableValue(value.requestedBackend, BACKEND_REQUEST_JSON, 'aggregate.requestedBackend')
        utc(value.startedAt, 'aggregate.startedAt')
        integer(value.durationMs, 'aggregate.durationMs', 0, Long.MAX_VALUE)
        enumValue(value.status, ['PASS', 'FAIL'] as Set, 'aggregate.status')
        integer(value.exitCode, 'aggregate.exitCode', 0, 1)
        array(value.executionReports, 'aggregate.executionReports').eachWithIndex { Object ref, int index -> validateExecutionRef(ref, index) }
        integer(value.totalCount, 'aggregate.totalCount', 0, Integer.MAX_VALUE)
        integer(value.passedCount, 'aggregate.passedCount', 0, Integer.MAX_VALUE)
        integer(value.failedCount, 'aggregate.failedCount', 0, Integer.MAX_VALUE)
        integer(value.notRunCount, 'aggregate.notRunCount', 0, Integer.MAX_VALUE)
        if (value.failure != null) validateFailure(value.failure, 'aggregate.failure')
        if (noPlanFailure) {
            if (!(value.failure instanceof Map)) fail('preflight aggregate must include failure')
            if (value.status != 'FAIL' || value.exitCode != 1) fail('preflight aggregate without a plan must fail with exitCode=1')
            if (value.executionReports || value.totalCount != 0 || value.passedCount != 0 || value.failedCount != 0 || value.notRunCount != 0) {
                fail('preflight aggregate without a plan must have no execution references or counts')
            }
        } else {
            if (executions.size() != candidates.size() || value.executionReports.size() != candidates.size()) {
                fail('aggregate must contain exactly one execution reference per plan item')
            }
            int passed = executions.count { it.status == 'PASS' }
            int failed = executions.size() - passed
            int notRun = executions.count { it.status == 'FAIL' && it.processTermination == 'not_started' }
            if (value.totalCount != executions.size() || value.passedCount != passed || value.failedCount != failed
                    || value.notRunCount != notRun || value.totalCount != value.passedCount + value.failedCount) {
                fail('aggregate counters do not match execution reports')
            }
            if (value.notRunCount > value.failedCount) fail('notRunCount must be a subset of failedCount')
            executions.eachWithIndex { Map execution, int index ->
                Map ref = value.executionReports[index] as Map
                Map candidate = candidates[index]
                String expectedBackend = execution.backend as String
                if (ref.testId != candidate.test.id || ref.testId != execution.testId || ref.backend != expectedBackend
                        || ref.reportPath != candidate.reportPath || ref.status != execution.status
                        || ref.exitCode != execution.exitCode || ref.processExitCode != execution.processExitCode
                        || ref.terminalState != execution.terminalState) {
                    fail("aggregate execution reference ${index} does not match its report")
                }
            }
            boolean pass = executions.size() > 0 && executions.every { it.status == 'PASS' } && notRun == 0
            if ((value.status == 'PASS') != pass || value.exitCode != (pass ? 0 : 1)) fail('aggregate status and exitCode do not match executions')
            if (pass && value.failure != null) fail('passing aggregate cannot have a failure')
        }
        return value
    }

    static Map syntheticExecution(Map candidate, Map context) {
        Map test = candidate.test as Map
        String backend = candidate.backend as String
        String requestedBackend = candidate.requestedBackend as String
        Map failure = [phase: (context.phase ?: 'preflight').toString(), code: (context.code ?: 'preflight_rejected').toString(),
                       message: (context.message ?: 'request rejected before the game process started').toString(),
                       expected: context.expected, actual: context.actual,
                       stackTrace: context.stackTrace == null ? null : context.stackTrace.toString()]
        Map fixture = context.fixture as Map
        String terminalState = context.terminalState == null ? 'preflight_rejected' : context.terminalState as String
        String processTermination = context.processTermination == null
                ? (terminalState in ['preflight_rejected', 'launch_failed'] ? 'not_started' : 'unknown')
                : context.processTermination as String
        String cleanupStatus = context.cleanupStatus == null
                ? (processTermination == 'not_started' ? 'not_started' : 'incomplete')
                : context.cleanupStatus as String
        Map report = [
                schemaVersion: 1, reportType: 'execution', runId: context.runId,
                requestedTestId: candidate.requestedTestId, testId: test.id, className: test.className, tags: test.tags,
                backend: context.backend == null ? null : jsonBackend(context.backend as String),
                selectedBackend: candidate.selectedBackend == null ? null : jsonBackend(candidate.selectedBackend),
                declaredBackends: (test.backends as List).collect { jsonBackend(it as String) },
                declaredCapabilities: new ArrayList<String>(test.requires as List),
                backendCapabilities: TestkitSupport.backendCapabilityNames(backend),
                requestedBackend: requestedBackend == null ? null : jsonBackendRequest(requestedBackend),
                selectionReason: candidate.selectionReason,
                unrunBackends: (context.unrunBackends ?: candidate.unrunBackends ?: []).collect { jsonBackend(it as String) },
                startedAt: context.executionStartedAt, durationMs: context.durationMs ?: 0L, status: 'FAIL',
                terminalState: terminalState, exitCode: 1,
                processExitCode: context.processExitCode, processTermination: processTermination,
                environment: [os: System.getProperty('os.name'), arch: System.getProperty('os.arch'),
                              javaVersion: System.getProperty('java.version'), minecraftVersion: context.minecraftVersion,
                              neoforgeVersion: context.neoforgeVersion, mods: [], packs: []],
                fixture: [id: fixture?.id ?: (test.fixtureId ? test.fixtureId : null), sha256: fixture?.sha256, copyRelativePath: context.copyRelativePath,
                          status: context.fixtureStatus ?: (test.fixtureId ? 'failed' : 'not_used')],
                cleanupStatus: cleanupStatus,
                summary: [stepCount: 0, passedSteps: 0, failedSteps: 0, timedOutSteps: 0, cancelledSteps: 0,
                          firstFailedStepId: null, consoleLogPath: null, clientLogPath: null],
                result: [steps: [], failure: failure], screenshots: [], notes: []
        ]
        return report
    }

    static Map aggregate(Map context, List<Map> executions, List<Map> candidates, boolean noPlanFailure = false) {
        int passed = executions.count { it.status == 'PASS' }
        int failed = executions.size() - passed
        int notRun = executions.count { it.status == 'FAIL' && it.processTermination == 'not_started' }
        List<Map> refs = executions.withIndex().collect { Map execution, int index ->
            [testId: execution.testId, backend: execution.backend, reportPath: candidates[index].reportPath,
             status: execution.status, exitCode: execution.exitCode, processExitCode: execution.processExitCode,
             terminalState: execution.terminalState]
        }
        boolean ok = !noPlanFailure && executions.size() > 0 && passed == executions.size() && notRun == 0
        Map result = [schemaVersion: 1, reportType: 'aggregate', runId: context.runId,
                      requestedBackend: context.requestedBackend == null ? null : jsonBackendRequest(context.requestedBackend as String),
                      startedAt: context.startedAt, durationMs: context.durationMs ?: 0L,
                      status: ok ? 'PASS' : 'FAIL', exitCode: ok ? 0 : 1, executionReports: refs,
                      totalCount: executions.size(), passedCount: passed, failedCount: failed, notRunCount: notRun,
                      failure: context.failure]
        return validateAggregate(result, executions, candidates, noPlanFailure)
    }

    static void normalizeObservedProcess(Map report, int processExitCode, long durationMs) {
        report.processExitCode = processExitCode
        report.processTermination = processExitCode == 0 ? 'normal_exit' : 'nonzero_exit'
        report.durationMs = Math.max(0L, durationMs)
        validateExecution(report, null, false)
    }

    static boolean passedThenCrashed(Map report, int processExitCode) {
        processExitCode != 0 && report?.status == 'PASS'
    }

    static void validateExecutionSemantics(Map report) { validateSemantics(report) }

    static String jsonBackend(String value) { value?.toLowerCase(Locale.ROOT) }
    static String jsonBackendRequest(String value) { value == null ? null : (value == 'all' ? 'all' : jsonBackend(value.toUpperCase(Locale.ROOT))) }

    private static void validateIdentity(Map value, Map expected) {
        [runId: 'runId', requestedTestId: 'requestedTestId', testId: 'testId', className: 'className', tags: 'tags',
         selectedBackend: 'selectedBackend', declaredBackends: 'declaredBackends', declaredCapabilities: 'declaredCapabilities',
         backendCapabilities: 'backendCapabilities', requestedBackend: 'requestedBackend', selectionReason: 'selectionReason',
         unrunBackends: 'unrunBackends'].each { String key, String label ->
            Object expectedValue = expected[key]
            Object actual = value[key]
            boolean matches = key == 'backendCapabilities'
                    ? ((actual as Collection).toSet() == (expectedValue as Collection).toSet())
                    : actual == expectedValue
            if (!matches) fail("execution identity mismatch at ${label}: expected ${expectedValue}, actual ${actual}")
        }
        if (expected.backend != value.backend) fail("execution backend mismatch: expected ${expected.backend}, actual ${value.backend}")
        if (expected.fixture instanceof Map) {
            Map expectedFixture = expected.fixture as Map
            Map actualFixture = value.fixture as Map
            ['id', 'sha256', 'copyRelativePath'].each { String key ->
                if (actualFixture[key] != expectedFixture[key]) fail("execution fixture identity mismatch at ${key}: expected ${expectedFixture[key]}, actual ${actualFixture[key]}")
            }
            if (expectedFixture.status != null && actualFixture.status != expectedFixture.status) {
                fail("execution fixture status mismatch: expected ${expectedFixture.status}, actual ${actualFixture.status}")
            }
            if (value.status == 'PASS' && expectedFixture.id != null && actualFixture.status != 'loaded') {
                fail('fixture-backed PASS requires fixture status loaded')
            }
        }
    }

    private static void validateSemantics(Map value) {
        List<Map> steps = value.result.steps as List<Map>
        int passed = steps.count { it.status == 'PASS' }
        int failed = steps.count { it.status == 'FAIL' }
        int timedOut = steps.count { it.status == 'TIMEOUT' }
        int cancelled = steps.count { it.status == 'CANCELLED' }
        String firstFailure = steps.find { it.status != 'PASS' }?.id as String
        Map summary = value.summary as Map
        if (summary.stepCount != steps.size() || summary.passedSteps != passed || summary.failedSteps != failed
                || summary.timedOutSteps != timedOut || summary.cancelledSteps != cancelled
                || summary.firstFailedStepId != firstFailure) {
            fail('execution step summary does not match result.steps')
        }
        if (value.processTermination == 'not_started' && (value.processExitCode != null || value.backend != null
                || value.startedAt != null || value.cleanupStatus != 'not_started')) {
            fail('not_started requires null processExitCode/backend/startedAt and not_started cleanup')
        }
        if (value.terminalState == 'watchdog_terminated' && value.cleanupStatus != 'incomplete') {
            fail('watchdog_terminated requires incomplete cleanup')
        }
        if (value.status == 'PASS') {
            if (value.exitCode != 0 || value.processExitCode != 0 || value.processTermination != 'normal_exit'
                    || value.cleanupStatus != 'completed' || value.result.failure != null || steps.isEmpty()
                    || !steps.every { it.status == 'PASS' } || value.terminalState != 'completed') {
                fail('execution PASS conditions are not satisfied')
            }
        } else {
            boolean hasFailure = value.result.failure != null || steps.any { it.status != 'PASS' }
            if (value.exitCode != 1 || !hasFailure) fail('execution FAIL requires exitCode=1 and a failure or non-PASS step')
        }
    }

    private static void validateEnvironment(Object raw) {
        Map value = object(raw, ['os', 'arch', 'javaVersion', 'minecraftVersion', 'neoforgeVersion', 'mods', 'packs'], 'execution.environment')
        ['os', 'arch', 'javaVersion', 'minecraftVersion'].each { string(value[it], "environment.${it}") }
        nullableString(value.neoforgeVersion, 'environment.neoforgeVersion')
        array(value.mods, 'environment.mods').eachWithIndex { Object item, int index -> validateMod(item, "environment.mods[${index}]") }
        array(value.packs, 'environment.packs').eachWithIndex { Object item, int index -> validateMod(item, "environment.packs[${index}]") }
    }

    private static void validateMod(Object raw, String label) {
        Map value = object(raw, ['id', 'version', 'sha256'], label)
        string(value.id, "${label}.id"); string(value.version, "${label}.version"); nullableString(value.sha256, "${label}.sha256")
    }

    private static void validateFixture(Object raw) {
        Map value = object(raw, ['id', 'sha256', 'copyRelativePath', 'status'], 'execution.fixture')
        nullableString(value.id, 'fixture.id'); nullableString(value.sha256, 'fixture.sha256')
        nullableString(value.copyRelativePath, 'fixture.copyRelativePath'); enumValue(value.status, FIXTURE_STATUSES, 'fixture.status')
        if (value.copyRelativePath != null) {
            String path = value.copyRelativePath as String
            if (path.contains(String.valueOf((char) 92)) || path.startsWith('/') || path ==~ /^[A-Za-z]:.*/
                    || path.split('/').any { it == '..' || it == '.' || it.isEmpty() }) fail('fixture.copyRelativePath must be a safe path relative to gameDirectory')
        }
        if (value.id == null && (value.sha256 != null || value.copyRelativePath != null || value.status != 'not_used')) fail('unused fixture fields must be null and status must be not_used')
    }

    private static void validateStepSummary(Object raw, List steps) {
        Map value = object(raw, ['stepCount', 'passedSteps', 'failedSteps', 'timedOutSteps', 'cancelledSteps',
                                 'firstFailedStepId', 'consoleLogPath', 'clientLogPath'], 'execution.summary')
        ['stepCount', 'passedSteps', 'failedSteps', 'timedOutSteps', 'cancelledSteps'].each { integer(value[it], "summary.${it}", 0, Integer.MAX_VALUE) }
        nullableString(value.firstFailedStepId, 'summary.firstFailedStepId')
        nullableString(value.consoleLogPath, 'summary.consoleLogPath'); nullableString(value.clientLogPath, 'summary.clientLogPath')
        int total = value.passedSteps + value.failedSteps + value.timedOutSteps + value.cancelledSteps
        if (value.stepCount != steps.size() || total != value.stepCount) fail('summary counters must equal the result step counts')
    }

    private static void validateResult(Object raw) {
        Map value = object(raw, ['steps', 'failure'], 'execution.result')
        List steps = array(value.steps, 'execution.result.steps')
        steps.eachWithIndex { Object step, int index -> validateStep(step, index) }
        if (value.failure != null) validateFailure(value.failure, 'execution.result.failure')
    }

    private static void validateStep(Object raw, int index) {
        String label = "execution.result.steps[${index}]"
        Map value = object(raw, ['id', 'action', 'status', 'movementMode', 'startedAt', 'durationMs', 'startTick', 'endTick',
                                 'expected', 'actual', 'requestedPos', 'serverReceivedPos', 'actualPos', 'failure'], label)
        string(value.id, "${label}.id"); string(value.action, "${label}.action")
        enumValue(value.status, STEP_STATUSES, "${label}.status"); enumValue(value.movementMode, MOVEMENT_MODES, "${label}.movementMode")
        maybeUtc(value.startedAt, "${label}.startedAt"); integer(value.durationMs, "${label}.durationMs", 0, Long.MAX_VALUE)
        nullableInteger(value.startTick, "${label}.startTick", 0, Long.MAX_VALUE); nullableInteger(value.endTick, "${label}.endTick", 0, Long.MAX_VALUE)
        validateJson(value.expected, "${label}.expected"); validateJson(value.actual, "${label}.actual")
        [requestedPos: 'requestedPos', serverReceivedPos: 'serverReceivedPos', actualPos: 'actualPos'].each { key, display -> if (value[key] != null) validateVec3(value[key], "${label}.${display}") }
        if (value.failure != null) validateFailure(value.failure, "${label}.failure")
    }

    private static void validateFailure(Object raw, String label) {
        Map value = object(raw, ['phase', 'code', 'message', 'expected', 'actual', 'stackTrace'], label)
        enumValue(value.phase, FAILURE_PHASES, "${label}.phase"); string(value.code, "${label}.code"); string(value.message, "${label}.message")
        validateJson(value.expected, "${label}.expected"); validateJson(value.actual, "${label}.actual"); nullableString(value.stackTrace, "${label}.stackTrace")
    }

    private static void validateVec3(Object raw, String label) {
        Map value = object(raw, ['x', 'y', 'z'], label)
        ['x', 'y', 'z'].each { finiteNumber(value[it], "${label}.${it}") }
    }

    private static void validateScreenshot(Object raw, int index) {
        String label = "execution.screenshots[${index}]"
        Map value = object(raw, ['stepId', 'relativePath', 'captureStatus', 'capturedAt', 'tick', 'width', 'height',
                                 'playerPosition', 'playerRotation', 'error'], label)
        string(value.stepId, "${label}.stepId"); nullableString(value.relativePath, "${label}.relativePath")
        enumValue(value.captureStatus, CAPTURE_STATUSES, "${label}.captureStatus"); maybeUtc(value.capturedAt, "${label}.capturedAt")
        nullableInteger(value.tick, "${label}.tick", 0, Long.MAX_VALUE)
        nullableInteger(value.width, "${label}.width", 0, Integer.MAX_VALUE); nullableInteger(value.height, "${label}.height", 0, Integer.MAX_VALUE)
        if (value.playerPosition != null) validateVec3(value.playerPosition, "${label}.playerPosition")
        if (value.playerRotation != null) {
            Map rotation = object(value.playerRotation, ['yaw', 'pitch'], "${label}.playerRotation")
            finiteNumber(rotation.yaw, "${label}.playerRotation.yaw"); finiteNumber(rotation.pitch, "${label}.playerRotation.pitch")
        }
        nullableString(value.error, "${label}.error")
    }

    private static void validateNote(Object raw, int index) {
        String label = "execution.notes[${index}]"
        Map value = object(raw, ['stepId', 'code', 'message', 'omittedCoverage'], label)
        nullableString(value.stepId, "${label}.stepId"); string(value.code, "${label}.code"); string(value.message, "${label}.message")
        stringArray(value.omittedCoverage, "${label}.omittedCoverage")
    }

    static void validateNotes(Object raw) {
        array(raw, 'execution.notes').eachWithIndex { Object note, int index -> validateNote(note, index) }
    }

    private static void validateExecutionRef(Object raw, int index) {
        String label = "aggregate.executionReports[${index}]"
        Map value = object(raw, ['testId', 'backend', 'reportPath', 'status', 'exitCode', 'processExitCode', 'terminalState'], label)
        string(value.testId, "${label}.testId"); enumNullableValue(value.backend, BACKEND_JSON, "${label}.backend")
        string(value.reportPath, "${label}.reportPath"); enumValue(value.status, ['PASS', 'FAIL'] as Set, "${label}.status")
        integer(value.exitCode, "${label}.exitCode", 0, 1); nullableInteger(value.processExitCode, "${label}.processExitCode", Integer.MIN_VALUE, Integer.MAX_VALUE)
        enumValue(value.terminalState, TERMINAL_STATES, "${label}.terminalState")
    }

    private static Map object(Object raw, Collection<String> keys, String label) {
        if (!(raw instanceof Map)) fail("${label} must be an object")
        Map value = (Map) raw
        Set<String> actual = value.keySet().collect { it as String } as Set
        Set<String> expected = keys as Set
        Set<String> missing = expected - actual; Set<String> unknown = actual - expected
        if (missing || unknown) fail("${label} has missing=${missing.sort()} unknown=${unknown.sort()} keys")
        return value
    }

    private static List array(Object value, String label) { if (!(value instanceof List)) fail("${label} must be an array"); (List) value }
    private static void literal(Object value, Object expected, String label) { if (value != expected) fail("${label} must equal ${expected}") }
    private static String string(Object value, String label) { if (!(value instanceof String) || ((String)value).trim().isEmpty()) fail("${label} must be a non-empty string"); (String)value }
    private static void nullableString(Object value, String label) { if (value != null && !(value instanceof String)) fail("${label} must be a string or null") }
    private static void maybeUtc(Object value, String label) { if (value != null) utc(value, label) }
    private static void utc(Object value, String label) {
        String timestamp = string(value, label)
        if (!timestamp.endsWith('Z')) fail("${label} must be UTC ISO-8601")
        try { Instant.parse(timestamp) } catch (DateTimeParseException error) { fail("${label} must be UTC ISO-8601") }
    }
    private static void enumValue(Object value, Set<String> allowed, String label) { if (!(value instanceof String) || !allowed.contains(value)) fail("${label} has unknown value ${value}") }
    private static void enumNullableValue(Object value, Set<String> allowed, String label) { if (value != null) enumValue(value, allowed, label) }
    private static void stringArray(Object value, String label, Set<String> allowed = null) {
        List values = array(value, label); Set<String> seen = new HashSet<>()
        values.eachWithIndex { Object item, int index ->
            string(item, "${label}[${index}]")
            if (allowed != null && !allowed.contains(item)) fail("${label}[${index}] has unknown value ${item}")
            if (!seen.add(item as String)) fail("${label} must not contain duplicate values")
        }
    }
    private static void enumArray(Object value, Set<String> allowed, String label) {
        List values = array(value, label); Set seen = new HashSet()
        values.eachWithIndex { item, index -> enumValue(item, allowed, "${label}[${index}]"); if (!seen.add(item)) fail("${label} must not contain duplicates") }
    }
    private static long integer(Object value, String label, long min, long max) {
        if (!(value instanceof Number)) fail("${label} must be an integer")
        try {
            BigInteger number = new BigDecimal(value.toString()).toBigIntegerExact()
            if (number < BigInteger.valueOf(min) || number > BigInteger.valueOf(max)) fail("${label} is out of range")
            return number.longValueExact()
        } catch (ArithmeticException error) { fail("${label} must be an integer") }
        return 0L
    }
    private static void nullableInteger(Object value, String label, long min, long max) { if (value != null) integer(value, label, min, max) }
    private static void finiteNumber(Object value, String label) {
        if (!(value instanceof Number) || !Double.isFinite(((Number)value).doubleValue())) fail("${label} must be a finite JSON number")
    }
    private static void validateJson(Object value, String label) {
        if (value == null || value instanceof String || value instanceof Boolean) return
        if (value instanceof Number) { finiteNumber(value, label); return }
        if (value instanceof List) { ((List)value).eachWithIndex { item, index -> validateJson(item, "${label}[${index}]") }; return }
        if (value instanceof Map) {
            ((Map)value).each { key, item ->
                if (!(key instanceof String)) fail("${label} contains a non-string object key")
                validateJson(item, "${label}.${key}")
            }
            return
        }
        fail("${label} contains a non-JSON value")
    }
    private static void fail(String message) { throw new IllegalArgumentException(message) }
}
