package builder.lattice

/** Applies the CI-only Gradle init script to TestKit builds when it is configured. */
final class CiMirror {
    private CiMirror() {}

    static List<String> argumentsWithInitScript(List arguments) {
        List<String> result = arguments.collect { it.toString() }
        String script = System.getenv('LATTICE_CI_GRADLE_INIT_SCRIPT')
        if (script && new File(script).isFile()) {
            result += ['--init-script', script]
        }
        return result
    }
}
