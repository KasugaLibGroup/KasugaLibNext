package builder.lattice

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.process.ExecResult

import javax.inject.Inject
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class GradleTestTask extends DefaultTask {
    @Internal
    Map<String, String> additionalProjectProperties = [:]

    @Internal
    List<Map<String, Object>> additionalExecutionNotes = []

    private final ExecOperations execOperations

    @Inject
    GradleTestTask(ExecOperations execOperations) {
        this.execOperations = execOperations
    }

    @TaskAction
    public final void runInGameTests() {
        if (project.findProperty('topology') != null) {
            new MultiplayerExecution(project, this.@execOperations, this.additionalProjectProperties).run()
            return
        }
        String runId = UUID.randomUUID().toString()
        String startedAt = TestkitSupport.timestamp()
        long actionStarted = System.nanoTime()
        File root = project.rootProject.projectDir
        File summaryFile = new File(root, "build/reports/lattice-test/${runId}/summary.json")
        Map context = [runId: runId, startedAt: startedAt, minecraftVersion: project.findProperty('minecraft_version')?.toString() ?: 'unknown',
                       neoforgeVersion: project.findProperty('neo_version')?.toString(),
                       requestedBackend: requestBackendProperty(project.findProperty('backend'))]
        boolean interrupted = false
        List<String> additionalPropertyArguments
        try {
            additionalPropertyArguments = additionalProjectPropertyArguments(this.additionalProjectProperties)
            TestkitReport.validateNotes(this.additionalExecutionNotes ?: [])
        } catch (RuntimeException error) {
            context.failure = failure('preflight', 'consumer_configuration_invalid', error.message ?: error.class.name, null, error)
            writeNoPlanFailure(context, summaryFile, actionStarted)
            throw new GradleException("Invalid consumer testkit configuration; preflight summary: ${summaryFile}", error)
        }

        ExecResult compileResult
        try {
            compileResult = invokeWrapper(root, [wrapper(root), compileTaskPath(project.path), '--no-configuration-cache', '--no-daemon', '--console=plain'], 1200)
        } catch (InterruptedException error) {
            interrupted = true
            context.failure = failure('preflight', 'compile_interrupted', 'inGameTest compilation was interrupted', null, error)
            writeNoPlanFailure(context, summaryFile, actionStarted)
            Thread.currentThread().interrupt()
            throw new GradleException('Testkit inGameTest compilation was interrupted; preflight summary was written.', error)
        } catch (Exception error) {
            context.failure = failure('preflight', 'compile_start_failed', error.message ?: error.class.name, null, error)
            writeNoPlanFailure(context, summaryFile, actionStarted)
            throw new GradleException('Could not start the inGameTest compilation; preflight summary was written.', error)
        }
        if (compileResult.exitValue != 0) {
            context.failure = failure('preflight', 'compile_failed', "compileInGameTestJava exited with ${compileResult.exitValue}",
                    [expected: 0, actual: compileResult.exitValue])
            writeNoPlanFailure(context, summaryFile, actionStarted)
            throw new GradleException("inGameTest compilation failed with exit code ${compileResult.exitValue}; preflight summary: ${summaryFile}")
        }

        List<Map> candidates
        try {
            Collection<File> classDirectories = project.extensions.getByType(SourceSetContainer).getByName('inGameTest').output.classesDirs.files
            List<File> manifests = classDirectories.collect { new File(it, 'META-INF/lattice/test-manifest-v1.json') }.findAll { it.isFile() }
            if (manifests.size() != 1) throw new IllegalArgumentException("expected exactly one compiled test manifest, found ${manifests.size()}")
            List<Map> entries = TestkitSupport.readManifest(manifests.first(), classDirectories)
            String backendValue = project.findProperty('backend') == null ? null : project.findProperty('backend').toString()
            Map plan = TestkitPlan.create(entries, [testId: readProjectProperty('testId'), testClass: readProjectProperty('testClass'), testTag: readProjectProperty('testTag')], backendValue)
            context.requestedBackend = plan.requestedBackend
            candidates = plan.candidates as List<Map>
            if (candidates.isEmpty()) throw new IllegalArgumentException('selection produced no planned executions')
            candidates.each { Map candidate ->
                candidate.coreRequestedTestId = plan.selectorKey == 'testTag' ? candidate.test.id : candidate.requestedTestId
                this.assignReportPaths(candidate, root, runId)
            }
            context.requestedBackend = plan.requestedBackend
            context.requestedTestId = plan.requestedTestId
            if (plan.preflightErrors) {
                Map globalFailure = failure('backend_selection', 'preflight_rejected', plan.preflightErrors.join('; '),
                        [expected: 'all requested backends available and capability-compatible', actual: plan.preflightErrors.collect { it.toString() }])
                List<Map> reports = candidates.collect { Map candidate ->
                    if (candidate.selectionReason != 'rejected_empty_intersection') {
                        candidate.selectionReason = 'preflight_rejected'
                    }
                    Map report = this.syntheticExecution(candidate, context + [
                            phase: 'backend_selection', code: 'preflight_rejected', message: globalFailure.message,
                            expected: globalFailure.expected, actual: globalFailure.actual, terminalState: 'preflight_rejected',
                            processTermination: 'not_started'])
                    this.writeExecution(candidate, report)
                    report
                }
                writeSummary(context, candidates, reports, summaryFile, actionStarted)
                throw new GradleException("Testkit request rejected before game launch; summary: ${summaryFile}")
            }
        } catch (GradleException error) {
            throw error
        } catch (Exception error) {
            context.failure = failure('preflight', 'manifest_or_selection_invalid', error.message ?: error.class.name, null, error)
            writeNoPlanFailure(context, summaryFile, actionStarted)
            throw new GradleException("Testkit preflight failed; summary: ${summaryFile}", error)
        }

        List<Map> reports = []
        boolean workerUnavailable = false
        candidates.eachWithIndex { Map candidate, int index ->
            if (interrupted || workerUnavailable) {
                Map report = this.syntheticFor(candidate, context, [phase: 'launch', code: 'not_started',
                        message: interrupted ? 'execution was not started after caller interruption' : 'execution was not started because the wrapper worker did not stop',
                        terminalState: 'launch_failed', processTermination: 'not_started', fixtureStatus: candidate.test.fixtureId ? 'failed' : 'not_used',
                        unrunBackends: GradleTestTask.plannedUnrun(candidate, candidates, reports)])
                this.writeExecution(candidate, report)
                reports << report
                return
            }

            Map fixture = null
            File worldDirectory = null
            File gameDirectory = new File(root, "build/lattice-test/runs/${runId}/${TestkitSupport.slug(candidate.test.id as String)}/${candidate.selectedBackend ? TestkitSupport.slug(candidate.selectedBackend as String) : 'unselected'}/game")
            File reportDirectory = new File(root, "build/reports/lattice-test/${runId}/${TestkitSupport.slug(candidate.test.id as String)}/${candidate.selectedBackend ? TestkitSupport.slug(candidate.selectedBackend as String) : 'unselected'}")
            File reportFile = new File(reportDirectory, 'report.json')
            try {
                if (candidate.test.fixtureId) {
                    String fixtureId = candidate.test.fixtureId as String
                    File fixtureDirectory = new File(project.projectDir, "src/inGameTest/fixtures/${fixtureId}")
                    fixture = TestkitSupport.readFixture(fixtureDirectory, fixtureId, context.minecraftVersion as String, candidate.test as Map)
                    File fixtureWorld = TestkitSupport.unpackFixture(fixture, gameDirectory, runId, candidate.test.id as String, candidate.selectedBackend as String)
                    worldDirectory = fixtureWorld
                }
            } catch (Exception error) {
                IllegalArgumentException fixtureFailure = TestkitSupport.fixturePreflightFailure(
                        candidate.test.fixtureId as String, error)
                Map report = this.syntheticFor(candidate, context, [phase: 'fixture_preflight', code: 'fixture_preflight_failed',
                        message: fixtureFailure.message, actual: [cause: error.class.name],
                        terminalState: 'preflight_rejected', processTermination: 'not_started', fixture: fixture, fixtureStatus: 'failed',
                        durationMs: elapsedMillis(actionStarted), unrunBackends: GradleTestTask.plannedUnrun(candidate, candidates, reports)])
                this.writeExecution(candidate, report)
                reports << report
                return
            }
            candidate.fixture = fixture
            candidate.fixtureWorldDirectory = worldDirectory

            Map launch = this.launchValues(candidate, context, fixture, gameDirectory, worldDirectory, reportDirectory)
            candidate.copyRelativePath = launch.copyRelativePath
            long launchStarted = System.nanoTime()
            try {
                List<String> command = [wrapper(root), taskPath(project.path, this.runTask(candidate.selectedBackend as String)), '--no-configuration-cache', '--no-daemon', '--console=plain',
                        "-Plattice.test.runId=${runId}", "-Plattice.test.id=${candidate.test.id}",
                        "-Plattice.test.backend=${TestkitReport.jsonBackend(candidate.selectedBackend as String)}",
                        "-Plattice.test.reportDir=${reportDirectory.absolutePath}",
                        "-Plattice.gameDirectory=${gameDirectory.absolutePath}",
                        "-Plattice.test.requestedTestId=${candidate.coreRequestedTestId}",
                        "-Plattice.test.requestedBackend=${candidate.requestedBackend ?: ''}",
                        "-Plattice.test.selectionReason=${candidate.selectionReason}",
                        "-Plattice.test.unrunBackends=${(candidate.unrunBackends as List).collect { TestkitReport.jsonBackend(it as String) }.join(',')}",
                        "-Plattice.test.fixtureId=${fixture?.id ?: ''}",
                        "-Plattice.test.fixtureWorldId=${launch.fixtureWorldId ?: ''}",
                        "-Plattice.test.fixturePath=${launch.copyRelativePath ?: ''}",
                        "-Plattice.test.fixtureSha256=${fixture?.sha256 ?: ''}",
                        "-Plattice.test.fixtureDataVersion=${fixture?.dataVersion ?: ''}",
                        "-Plattice.test.fixtureDimensions=${fixture == null ? '' : (fixture.dimensions as List).join(',')}"]
                if (launch.fixtureWorldId) command << "-PlatticeQuickPlayWorld=${launch.fixtureWorldId}"
                command.addAll(additionalPropertyArguments)
                ExecResult result = this.invokeWrapper(root, command, 1200)
                long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - launchStarted)
                candidate.processExitCode = result.exitValue
                candidate.launched = true
                Map report = this.reconcile(candidate, context, launch, reportFile, result.exitValue, durationMs)
                candidate.fixture = fixture
                candidate.fixtureWorldDirectory = worldDirectory
                candidate.report = report
                reports << report
            } catch (InterruptedException error) {
                interrupted = true
                Thread.interrupted()
                Map report = this.syntheticFor(candidate, context, [phase: 'launch', code: 'wrapper_interrupted',
                        message: 'wrapper invocation was interrupted', stackTrace: stack(error), terminalState: 'watchdog_terminated',
                        processTermination: 'unknown', fixture: fixture, fixtureStatus: fixture ? 'prepared' : 'not_used',
                        copyRelativePath: launch.copyRelativePath, processExitCode: null, durationMs: TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - launchStarted),
                        unrunBackends: GradleTestTask.plannedUnrun(candidate, candidates, reports)])
                this.writeExecution(candidate, report)
                reports << report
            } catch (TimeoutException error) {
                Map report = this.syntheticFor(candidate, context, [phase: 'launch', code: 'wrapper_timeout',
                        message: 'wrapper invocation exceeded the 1200 second wall-clock deadline', stackTrace: stack(error),
                        terminalState: 'watchdog_terminated', processTermination: 'unknown', fixture: fixture,
                        fixtureStatus: fixture ? 'prepared' : 'not_used', copyRelativePath: launch.copyRelativePath,
                        durationMs: TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - launchStarted),
                        unrunBackends: GradleTestTask.plannedUnrun(candidate, candidates, reports)])
                this.writeExecution(candidate, report)
                reports << report
                workerUnavailable = error.getSuppressed().any { it instanceof WorkerStoppedException }
            } catch (IOException error) {
                if (candidate.processExitCode != null) throw error
                Map report = this.syntheticFor(candidate, context, [phase: 'launch', code: 'wrapper_start_failed',
                        message: error.message ?: error.class.name, stackTrace: stack(error), terminalState: 'launch_failed',
                        processTermination: 'not_started', fixture: fixture, fixtureStatus: fixture ? 'prepared' : 'not_used',
                        copyRelativePath: launch.copyRelativePath, durationMs: TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - launchStarted),
                        unrunBackends: GradleTestTask.plannedUnrun(candidate, candidates, reports)])
                this.writeExecution(candidate, report)
                reports << report
            } catch (Exception error) {
                Map report = candidate.processExitCode != null
                        ? this.syntheticFor(candidate, context, [phase: 'report_validation', code: 'report_finalization_failed',
                                message: error.message ?: error.class.name, stackTrace: stack(error), terminalState: 'report_validation_failed',
                                processTermination: candidate.processExitCode == 0 ? 'normal_exit' : 'nonzero_exit',
                                processExitCode: candidate.processExitCode, fixture: fixture, fixtureStatus: fixture ? 'prepared' : 'not_used',
                                copyRelativePath: launch.copyRelativePath, durationMs: TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - launchStarted),
                                unrunBackends: GradleTestTask.plannedUnrun(candidate, candidates, reports)])
                        : this.syntheticFor(candidate, context, [phase: 'launch', code: 'wrapper_start_failed',
                                message: error.message ?: error.class.name, stackTrace: stack(error), terminalState: 'launch_failed',
                                processTermination: 'not_started', fixture: fixture, fixtureStatus: fixture ? 'prepared' : 'not_used',
                                copyRelativePath: launch.copyRelativePath, durationMs: TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - launchStarted),
                                unrunBackends: GradleTestTask.plannedUnrun(candidate, candidates, reports)])
                this.writeExecution(candidate, report)
                reports << report
            }
        }

        writeSummary(context, candidates, reports, summaryFile, actionStarted)
        if (interrupted) {
            Thread.currentThread().interrupt()
            throw new GradleException("Testkit wrapper was interrupted; all reports and summary were written to ${summaryFile}")
        }
        if (reports.any { it.status != 'PASS' }) {
            throw new GradleException("In-game test request failed; summary: ${summaryFile}")
        }
    }

    String readProjectProperty(String name) {
        Object value = project.findProperty(name)
        value == null ? null : value.toString()
    }

    static String requestBackendProperty(Object raw) {
        if (raw == null) return null
        String value = raw.toString()
        value in ['headless_client', 'windowed_client', 'gametest', 'all'] ? value : null
    }

    static String wrapper(File root) {
        String script = System.getProperty('os.name').toLowerCase(Locale.ROOT).contains('windows') ? 'gradlew.bat' : 'gradlew'
        File file = new File(root, script)
        if (!file.isFile()) throw new IllegalStateException("Gradle wrapper does not exist: ${file}")
        file.absolutePath
    }

    static String compileTaskPath(String projectPath) {
        taskPath(projectPath, 'compileInGameTestJava')
    }

    static String taskPath(String projectPath, String taskName) {
        if (projectPath == null || !projectPath.startsWith(':')) {
            throw new IllegalArgumentException("invalid Gradle project path: ${projectPath}")
        }
        if (taskName == null || taskName.trim().isEmpty() || taskName.contains(':')) {
            throw new IllegalArgumentException("invalid Gradle task name: ${taskName}")
        }
        projectPath == ':' ? ":${taskName}" : "${projectPath}:${taskName}"
    }

    static List<String> additionalProjectPropertyArguments(Map<String, String> properties) {
        List<String> arguments = []
        (properties ?: [:]).each { Object rawKey, Object rawValue ->
            String key = rawKey instanceof String ? rawKey : null
            if (key == null || key.trim().isEmpty() || key.contains('=')
                    || key.startsWith('lattice.test.') || key in ['lattice.gameDirectory', 'latticeQuickPlayWorld']) {
                throw new IllegalArgumentException("additionalProjectProperties contains a reserved or invalid property key: ${rawKey}")
            }
            if (rawValue == null) throw new IllegalArgumentException("additionalProjectProperties.${key} must not be null")
            arguments << ("-P${key}=${rawValue}".toString())
        }
        arguments
    }

    void assignReportPaths(Map candidate, File root, String runId) {
        String backendSlug = candidate.selectedBackend ? TestkitSupport.slug(candidate.selectedBackend as String) : 'unselected'
        File reportFile = new File(root, "build/reports/lattice-test/${runId}/${TestkitSupport.slug(candidate.test.id as String)}/${backendSlug}/report.json")
        candidate.reportFile = reportFile
        candidate.reportPath = root.toPath().relativize(reportFile.toPath()).toString().replace('\\', '/')
    }

    Map launchValues(Map candidate, Map context, Map fixture, File gameDirectory, File worldDirectory, File reportDirectory) {
        File copyPath = worldDirectory
        String worldId = worldDirectory == null ? null : worldDirectory.name
        [fixtureWorldId: worldId, copyRelativePath: copyPath == null ? null : gameDirectory.toPath().relativize(copyPath.toPath()).toString().replace('\\', '/'),
         gameDirectory: gameDirectory, reportDirectory: reportDirectory, fixture: fixture]
    }

    static String runTask(String backend) {
        switch (backend) {
            case 'HEADLESS_CLIENT': return 'runClientHeadless'
            case 'WINDOWED_CLIENT': return 'runClient'
            case 'GAMETEST': throw new IllegalArgumentException('GAMETEST is unavailable in the MVP')
            default: throw new IllegalArgumentException("unsupported backend ${backend}")
        }
    }

    ExecResult invokeWrapper(File root, List<String> command, long timeoutSeconds) {
        ExecOperations operations = this.@execOperations
        ExecutorService worker = Executors.newSingleThreadExecutor({ Runnable run ->
            Thread thread = new Thread(run, 'lattice-test-wrapper')
            thread.daemon = true
            thread
        } as java.util.concurrent.ThreadFactory)
        Future<ExecResult> future = worker.submit({
            operations.exec { spec ->
                spec.workingDir(root)
                spec.commandLine(command)
                spec.ignoreExitValue = true
            }
        } as Callable<ExecResult>)
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS)
        } catch (TimeoutException timeout) {
            future.cancel(true)
            worker.shutdownNow()
            boolean stopped = worker.awaitTermination(5, TimeUnit.SECONDS)
            if (!stopped) timeout.addSuppressed(new WorkerStoppedException('wrapper worker did not stop within five seconds'))
            throw timeout
        } catch (InterruptedException interruption) {
            future.cancel(true)
            worker.shutdownNow()
            worker.awaitTermination(5, TimeUnit.SECONDS)
            throw interruption
        } catch (ExecutionException wrapperFailure) {
            Throwable cause = wrapperFailure.cause ?: wrapperFailure
            if (cause instanceof Exception) throw (Exception) cause
            throw new RuntimeException(cause)
        } finally {
            if (!worker.isShutdown()) worker.shutdownNow()
        }
    }

    Map reconcile(Map candidate, Map context, Map launch, File reportFile, int processExit, long durationMs) {
        if (!reportFile.isFile()) {
            if (processExit != 0) {
                return writeSynthetic(candidate, context, launch, [phase: 'launch', code: 'host_report_missing',
                        message: "game process exited with ${processExit} without submitting its host execution report",
                        expected: [hostReport: 'execution report'], actual: [hostReport: 'missing', processExitCode: processExit],
                        terminalState: 'launch_failed', processTermination: 'nonzero_exit', processExitCode: processExit,
                        fixtureStatus: launch.fixture ? 'prepared' : 'not_used', fixture: launch.fixture,
                        copyRelativePath: launch.copyRelativePath, durationMs: durationMs])
            }
            return writeSynthetic(candidate, context, launch, [phase: 'report_validation', code: 'report_missing',
                    message: "execution report is missing after wrapper exit ${processExit}",
                    terminalState: 'report_validation_failed', processTermination: processExit == 0 ? 'normal_exit' : 'nonzero_exit',
                    processExitCode: processExit, fixtureStatus: launch.fixture ? 'prepared' : 'not_used',
                    fixture: launch.fixture, copyRelativePath: launch.copyRelativePath, durationMs: durationMs])
        }
        Map report
        try {
            report = TestkitSupport.parseObject(reportFile, 'execution report')
            TestkitReport.validateExecution(report, expectedIdentity(candidate, context, candidate.unrunBackends as List, true), true)
            report = deepMutableCopy(report)
        } catch (Exception error) {
            TestkitSupport.preserveReport(reportFile, new File(reportFile.parentFile, 'report.invalid.json'))
            return writeSynthetic(candidate, context, launch, [phase: 'report_validation', code: 'report_invalid',
                    message: error.message ?: error.class.name, stackTrace: stack(error), terminalState: 'report_validation_failed',
                    processTermination: processExit == 0 ? 'normal_exit' : 'nonzero_exit', processExitCode: processExit,
                    fixtureStatus: launch.fixture ? 'prepared' : 'not_used', fixture: launch.fixture,
                    copyRelativePath: launch.copyRelativePath, durationMs: durationMs])
        }
        if (TestkitReport.passedThenCrashed(report, processExit)) {
            TestkitSupport.preserveReport(reportFile, new File(reportFile.parentFile, 'report.pre-crash.json'))
            return writeSynthetic(candidate, context, launch, [phase: 'process_exit', code: 'process_crashed',
                    message: "game process exited with ${processExit} after writing PASS",
                    expected: [processExitCode: 0], actual: [processExitCode: processExit],
                    terminalState: 'process_crashed', processTermination: 'nonzero_exit', processExitCode: processExit,
                    fixtureStatus: launch.fixture ? 'prepared' : 'not_used', fixture: launch.fixture,
                    copyRelativePath: launch.copyRelativePath, durationMs: durationMs])
        }
        report.processExitCode = processExit
        report.processTermination = processExit == 0 ? 'normal_exit' : 'nonzero_exit'
        report.durationMs = durationMs
        report.unrunBackends = (candidate.unrunBackends as List).collect { TestkitReport.jsonBackend(it as String) }
        try {
            candidate.trustedExecutionReport = true
            TestkitReport.normalizeObservedProcess(report, processExit, durationMs)
            TestkitReport.validateExecution(report, expectedIdentity(candidate, context, candidate.unrunBackends as List, true), false)
            report.requestedTestId = candidate.requestedTestId
            TestkitReport.validateExecution(report, expectedIdentity(candidate, context, candidate.unrunBackends as List), false)
            TestkitSupport.writeAtomic(reportFile, report)
            return report
        } catch (Exception error) {
            candidate.trustedExecutionReport = false
            TestkitSupport.preserveReport(reportFile, new File(reportFile.parentFile, 'report.invalid.json'))
            return writeSynthetic(candidate, context, launch, [phase: 'report_validation', code: 'report_invalid',
                    message: error.message ?: error.class.name, stackTrace: stack(error), terminalState: 'report_validation_failed',
                    processTermination: processExit == 0 ? 'normal_exit' : 'nonzero_exit', processExitCode: processExit,
                    fixtureStatus: launch.fixture ? 'prepared' : 'not_used', fixture: launch.fixture,
                    copyRelativePath: launch.copyRelativePath, durationMs: durationMs])
        }
    }

    Map writeSynthetic(Map candidate, Map context, Map launch, Map spec) {
        Map report = syntheticFor(candidate, context, spec + [fixture: launch.fixture, copyRelativePath: launch.copyRelativePath])
                this.writeExecution(candidate, report)
        return report
    }

    Map syntheticFor(Map candidate, Map context, Map spec) {
        Map reportContext = context + spec
        if (!reportContext.containsKey('backend') && candidate.processExitCode != null) {
            reportContext.backend = candidate.selectedBackend
        }
        Map report = this.syntheticExecution(candidate, reportContext)
        writeExecution(candidate, report)
        return report
    }

    Map syntheticExecution(Map candidate, Map context) {
        Map report = TestkitReport.syntheticExecution(candidate, context)
        report.notes.addAll((this.additionalExecutionNotes ?: []).collect { Map<String, Object> note ->
            new LinkedHashMap<String, Object>(note)
        })
        report
    }

    void writeExecution(Map candidate, Map report) {
        TestkitReport.validateExecution(report, null, false)
        TestkitSupport.writeAtomic(candidate.reportFile as File, report)
    }

    Map expectedIdentity(Map candidate, Map context, List<String> unrun, boolean coreIdentity = false) {
        Map test = candidate.test as Map
        String selectedBackend = candidate.selectedBackend == null ? null : TestkitReport.jsonBackend(candidate.selectedBackend as String)
        String backend = coreIdentity || candidate.trustedExecutionReport || candidate.processExitCode != null ? selectedBackend : null
        [runId: context.runId, requestedTestId: coreIdentity ? candidate.coreRequestedTestId : candidate.requestedTestId,
         testId: test.id, className: test.className, tags: test.tags,
         backend: backend, selectedBackend: selectedBackend, declaredBackends: (test.backends as List).collect { TestkitReport.jsonBackend(it as String) },
         declaredCapabilities: test.requires, backendCapabilities: TestkitSupport.backendCapabilityNames(candidate.selectedBackend as String),
         requestedBackend: candidate.requestedBackend == null ? null : TestkitReport.jsonBackendRequest(candidate.requestedBackend as String),
         selectionReason: candidate.selectionReason, unrunBackends: unrun.collect { TestkitReport.jsonBackend(it) },
         fixture: [id: candidate.fixture?.id ?: (test.fixtureId ? test.fixtureId : null),
                   sha256: candidate.fixture?.sha256, copyRelativePath: candidate.copyRelativePath,
                   status: candidate.fixture == null && !test.fixtureId ? 'not_used' : null]]
    }

    static List<String> plannedUnrun(Map candidate, List<Map> allCandidates, List<Map> completedReports) {
        List<Map> sameTest = allCandidates.findAll { it.test.id == candidate.test.id }
        Set<String> launched = sameTest.findAll { it.launched }.collect { it.selectedBackend as String } as Set
        Set<String> requested = sameTest.findAll { it.selectedBackend != null }.collect { it.selectedBackend as String } as Set
        List<String> declared = candidate.test.backends as List<String>
        declared.findAll { String backend -> !launched.contains(backend) || !requested.contains(backend) }
    }

    static List<String> finalUnrun(Map candidate, List<Map> allCandidates) {
        List<Map> sameTest = allCandidates.findAll { it.test.id == candidate.test.id }
        Set<String> launched = sameTest.findAll { it.launched }.collect { it.selectedBackend as String } as Set
        Set<String> requested = sameTest.findAll { it.selectedBackend != null }.collect { it.selectedBackend as String } as Set
        List<String> declared = candidate.test.backends as List<String>
        declared.findAll { String backend -> !launched.contains(backend) || !requested.contains(backend) }
    }

    void writeSummary(Map context, List<Map> candidates, List<Map> reports, File summaryFile, long actionStarted) {
        long durationMs = elapsedMillis(actionStarted)
        Map cleanContext = context + [durationMs: durationMs]
        while (reports.size() < candidates.size()) reports << null
        candidates.eachWithIndex { Map candidate, int index ->
            List<String> unrun = this.finalUnrun(candidate, candidates)
            Map report = index < reports.size() ? reports[index] : null
            try {
                if (report == null) throw new IllegalArgumentException('execution report was not produced for a planned item')
                report.unrunBackends = unrun.collect { TestkitReport.jsonBackend(it) }
                TestkitReport.validateExecution(report, this.expectedIdentity(candidate, context, unrun), false)
                this.writeExecution(candidate, report)
            } catch (RuntimeException error) {
                preserveReportForValidation(candidate)
                reports[index] = validationFailure(candidate, context, report, unrun, error)
            }
        }

        List<Map> verifiedReports = rereadAndValidateReports(context, candidates, reports)
        Map summary
        try {
            summary = TestkitReport.aggregate(cleanContext, verifiedReports, candidates, false)
        } catch (RuntimeException error) {
            candidates.eachWithIndex { Map candidate, int index ->
                Map report = verifiedReports[index]
                preserveReportForValidation(candidate)
                List<String> unrun = this.finalUnrun(candidate, candidates)
                reports[index] = validationFailure(candidate, context, report, unrun, error)
            }
            verifiedReports = rereadAndValidateReports(context, candidates, reports)
            summary = TestkitReport.aggregate(cleanContext, verifiedReports, candidates, false)
        }
        TestkitSupport.writeAtomic(summaryFile, summary)
    }

    List<Map> rereadAndValidateReports(Map context, List<Map> candidates, List<Map> reports) {
        List<Map> verified = []
        candidates.eachWithIndex { Map candidate, int index ->
            List<String> unrun = this.finalUnrun(candidate, candidates)
            try {
                Map report = TestkitSupport.parseObject(candidate.reportFile as File, 'execution report')
                TestkitReport.validateExecution(report, this.expectedIdentity(candidate, context, unrun), false)
                verified << report
            } catch (RuntimeException error) {
                preserveReportForValidation(candidate)
                Map report = validationFailure(candidate, context, reports[index], unrun, error)
                reports[index] = report
                verified << report
            }
        }
        verified
    }

    Map validationFailure(Map candidate, Map context, Map previous, List<String> unrun, RuntimeException error) {
        candidate.trustedExecutionReport = false
        Integer observedExit = candidate.processExitCode instanceof Number ? (candidate.processExitCode as Number).intValue()
                : (previous?.processExitCode instanceof Number ? (previous.processExitCode as Number).intValue() : null)
        String previousTermination = previous?.processTermination as String
        String termination = observedExit != null ? (observedExit == 0 ? 'normal_exit' : 'nonzero_exit')
                : (previousTermination in ['unknown', 'abnormal'] ? previousTermination
                : (previousTermination == 'not_started' || !candidate.launched ? 'not_started' : 'unknown'))
        if (termination == 'not_started') observedExit = null
        String fixtureStatus = candidate.fixture != null ? 'prepared' : (candidate.test.fixtureId ? 'failed' : 'not_used')
        Map failed = this.syntheticExecution(candidate, context + [
                phase: 'report_validation', code: 'report_finalization_failed',
                message: error.message ?: error.class.name, stackTrace: stack(error),
                terminalState: 'report_validation_failed', processTermination: termination,
                processExitCode: observedExit, fixture: candidate.fixture, fixtureStatus: fixtureStatus,
                backend: candidate.processExitCode != null ? candidate.selectedBackend : null,
                copyRelativePath: candidate.copyRelativePath, durationMs: previous?.durationMs instanceof Number ? (previous.durationMs as Number).longValue() : 0L,
                unrunBackends: unrun])
        this.writeExecution(candidate, failed)
        failed
    }

    void preserveReportForValidation(Map candidate) {
        File reportFile = candidate.reportFile as File
        if (reportFile.isFile()) {
            TestkitSupport.preserveReport(reportFile, new File(reportFile.parentFile, 'report.invalid.json'))
        }
    }

    void writeNoPlanFailure(Map context, File summaryFile, long actionStarted) {
        Map summary = [schemaVersion: 1, reportType: 'aggregate', runId: context.runId,
                      requestedBackend: context.requestedBackend == null ? null : TestkitReport.jsonBackendRequest(context.requestedBackend as String),
                      startedAt: context.startedAt, durationMs: elapsedMillis(actionStarted), status: 'FAIL', exitCode: 1,
                      executionReports: [], totalCount: 0, passedCount: 0, failedCount: 0, notRunCount: 0, failure: context.failure]
        TestkitReport.validateAggregate(summary, [], [], true)
        TestkitSupport.writeAtomic(summaryFile, summary)
    }

    static Map failure(String phase, String code, String message, Map values = null, Throwable cause = null) {
        [phase: phase, code: code, message: message, expected: values?.expected, actual: values?.actual,
         stackTrace: cause == null ? null : stack(cause)]
    }

    static String stack(Throwable error) {
        StringWriter writer = new StringWriter()
        error.printStackTrace(new PrintWriter(writer))
        writer.toString()
    }

    static long elapsedMillis(long started) { Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)) }

    static Map deepMutableCopy(Map value) {
        (Map) copyJson(value)
    }

    static Object copyJson(Object value) {
        if (value instanceof Map) return new LinkedHashMap(((Map)value).collectEntries { key, item -> [(key): copyJson(item)] })
        if (value instanceof List) return ((List)value).collect { copyJson(it) }
        value
    }

    private static final class WorkerStoppedException extends IllegalStateException {
        WorkerStoppedException(String message) { super(message) }
    }
}
