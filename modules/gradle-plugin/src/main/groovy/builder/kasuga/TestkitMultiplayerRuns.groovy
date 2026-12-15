package builder.kasuga

import org.gradle.api.Project
import org.gradle.api.tasks.SourceSet

/** Official ModDevGradle adaptation, activated only in an isolated prepare child build. */
final class TestkitMultiplayerRuns {
    static void configure(Project project, SourceSet source) {
        String directory = project.findProperty('kasuga.mp.launchDirectory')?.toString()
        if (directory == null) return
        File root = project.file(directory)
        int clients = project.findProperty('kasuga.mp.clients').toString().toInteger()
        List<String> roles = ['server:0'] + (0..<clients).collect { 'client:' + it }
        roles.each { String role ->
            String suffix = role == 'server:0' ? 'Server' : 'Client' + role.substring(7)
            File game = new File(root, role.replace(':', '-') + '/game')
            project.neoForge.runs.create('testkitMp' + suffix) {
                if (role == 'server:0') {
                    server()
                    programArguments.addAll('--nogui', '--universe', new File(game, 'worlds').absolutePath, '--world', 'fixture')
                } else {
                    client()
                    programArguments.addAll('--username', 'Tk' + root.name.replace('-', '').take(8) + role.substring(7),
                            '--quickPlayMultiplayer', '127.0.0.1:TESTKIT_MP_PORT')
                    if (project.findProperty('kasuga.mp.clientMode') == 'headless_client') {
                        systemProperty 'kasuga.headless', 'hidden'
                        systemProperty 'kasuga.headless.fps', '60'
                        systemProperty 'java.awt.headless', 'true'
                    }
                }
                gameDirectory = game
                sourceSet = source
                jvmArguments.add('-Xmx2G')
                ['runId', 'topologyRunId', 'testId', 'manifestDigest', 'sessionToken', 'fixtureSha256', 'dataVersion', 'dimensions', 'anchor', 'acceptanceHold', 'observationNegative'].each { key ->
                    String value = project.findProperty('kasuga.mp.' + key)?.toString()
                    if (value != null) systemProperty 'kasuga.mp.' + key, value
                }
                systemProperty 'kasuga.mp.participant', role
                systemProperty 'kasuga.mp.environment', role == 'server:0' ? 'dedicated_server' : project.findProperty('kasuga.mp.clientMode').toString()
                systemProperty 'kasuga.mp.backendCapabilities', project.findProperty('kasuga.mp.' + (role == 'server:0' ? 'serverCapabilities' : 'clientCapabilities')).toString()
                systemProperty 'kasuga.mp.evidenceDirectory', new File(project.findProperty('kasuga.mp.reportDirectory').toString(), 'participants/' + role.replace(':', '-')).absolutePath
                systemProperty 'kasuga.mp.world', new File(root, 'server-0/game/worlds/fixture').absolutePath
                systemProperty 'kasuga.mp.port', role == 'server:0' ? '0' : 'TESTKIT_MP_PORT'
                logLevel = org.slf4j.event.Level.INFO
            }
            project.tasks.named('createTestkitMp' + suffix + 'LaunchScript').configure {
                runtimeClasspath.setFrom(source.runtimeClasspath)
            }
        }
        project.tasks.register('exportTestkitMultiplayerLaunch') {
            dependsOn source.classesTaskName
            roles.each { role -> dependsOn 'createTestkitMp' + (role == 'server:0' ? 'Server' : 'Client' + role.substring(7)) + 'LaunchScript' }
            doLast {
                Map launches = [:]
                roles.each { role ->
                    String suffix = role == 'server:0' ? 'Server' : 'Client' + role.substring(7)
                    def launcher = project.tasks.named('createTestkitMp' + suffix + 'LaunchScript').get()
                    File copied = new File(root, role.replace(':', '-') + '/launch'); copied.mkdirs()
                    List<File> inputs = [launcher.classpathArgsFile.get().asFile, project.file(launcher.vmArgsFile.get()), project.file(launcher.programArgsFile.get())]
                    List<String> files = inputs.collect { input -> File output = new File(copied, input.name); output.bytes = input.bytes; output.absolutePath }
                    launches[role] = [command: [launcher.javaExecutable.get(), '@' + files[0], '@' + files[1], launcher.modFolders.get().argument,
                                               'net.neoforged.devlaunch.Main', '@' + files[2]], cwd: launcher.workingDirectory.get(),
                                      environment: launcher.environment.get(), vmArgsFile: files[1], programArgsFile: files[2]]
                }
                TestkitSupport.writeAtomic(new File(root, 'launches.json'), launches)
            }
        }
    }
}
