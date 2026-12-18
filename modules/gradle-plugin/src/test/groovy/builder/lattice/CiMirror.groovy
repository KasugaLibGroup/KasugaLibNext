package builder.lattice

/** Applies the CI-only Gradle init script to TestKit builds when it is configured. */
final class CiMirror {
    private CiMirror() {}

    static List<String> argumentsWithInitScript(List arguments) {
        argumentsWithInitScript(arguments, System.getenv('LATTICE_CI_GRADLE_INIT_SCRIPT'))
    }

    static List<String> argumentsWithInitScript(List arguments, String script) {
        List<String> result = arguments.collect { it.toString() }
        if (script && new File(script).isFile()) {
            File mirror = new File(script)
            List<String> suppliedScripts = []
            result.eachWithIndex { argument, index ->
                if (argument in ['--init-script', '-I'] && index + 1 < result.size()) {
                    suppliedScripts.add(result[index + 1])
                } else if (argument.startsWith('--init-script=')) {
                    suppliedScripts.add(argument.substring('--init-script='.length()))
                } else if (argument.startsWith('-I') && argument.length() > 2) {
                    suppliedScripts.add(argument.substring(2))
                }
            }
            boolean supplied = suppliedScripts.any { path ->
                File explicit = new File(path)
                explicit.isFile() && (explicit.canonicalFile == mirror.canonicalFile ||
                        Arrays.equals(explicit.bytes, mirror.bytes))
            }
            if (!supplied) result += ['--init-script', script]
        }
        return result
    }
}
