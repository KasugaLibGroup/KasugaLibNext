package cn.kycraft.lattice.slp.graalpy;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.EnvironmentAccess;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.io.IOAccess;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.Locale;

/** Materializes the standard library and support files for the pinned GraalPy interpreter. */
public final class GraalPyHome {
    private static final String RESOURCE_ROOT = "META-INF/resources/engine/";
    private static final String HOME_PATH = "resources/python/python-home/";
    private static final String COMPLETE = ".complete";
    private final Path pythonHome;
    private final Path stdLib;

    private GraalPyHome(Path pythonHome) throws IOException {
        this.pythonHome = pythonHome;
        // The Windows distribution may store the standard library directly in Lib.
        Path unix = pythonHome.resolve("lib/python3.11");
        this.stdLib = Files.isRegularFile(unix.resolve("platform.py")) ? unix : pythonHome.resolve("Lib");
        if (!Files.isRegularFile(stdLib.resolve("platform.py"))) {
            throw new IOException("GraalPy standard library is incomplete: " + stdLib);
        }
    }

    public static synchronized GraalPyHome extractTo(Path destination) throws IOException {
        destination = Files.createDirectories(destination).toRealPath();
        String artifact = artifactName();
        String prefix = RESOURCE_ROOT + artifact + "/libvm/";
        String override = System.getProperty("lattice.graalpy.isolate");
        String graalVersion = graalVersion();
        Path archive = override == null
                ? destination.resolve(artifact + "-" + graalVersion + ".jar") : Path.of(override);

        if (override != null || Files.isRegularFile(archive)) {
            try (java.util.jar.JarFile jar = new java.util.jar.JarFile(archive.toFile())) {
                return extract(destination, artifact, prefix, name -> {
                    java.util.jar.JarEntry entry = jar.getJarEntry(name);
                    return entry == null ? null : jar.getInputStream(entry);
                });
            }
        }

        ClassLoader loader = GraalPyHome.class.getClassLoader();
        if (loader.getResource(prefix + "files") == null) {
            throw new IOException("Missing GraalPy runtime " + artifact + ":" + graalVersion
                    + ". Place its Maven JAR at " + archive + " or set -Dlattice.graalpy.isolate=/path/to/jar");
        }
        return extract(destination, artifact, prefix, loader::getResourceAsStream);
    }

    private static String graalVersion() throws IOException {
        try (InputStream resource = GraalPyHome.class.getResourceAsStream("/META-INF/lattice-graalpy.properties")) {
            if (resource != null) {
                java.util.Properties properties = new java.util.Properties();
                properties.load(resource);
                String version = properties.getProperty("graal.version");
                if (version != null && !version.isBlank()) return version;
            }
        }
        throw new IOException("Missing GraalPy version metadata");
    }

    private static GraalPyHome extract(Path destination, String artifact, String prefix, Resources resources)
            throws IOException {
        String hash;
        try (InputStream stream = open(resources, prefix + "sha256")) {
            hash = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII).trim();
        }
        if (!hash.matches("[a-fA-F0-9]{64}")) throw new IOException("Invalid GraalPy resource fingerprint");
        Path target = destination.resolve(artifact + "-" + hash);
        Path lockFile = destination.resolve(artifact + ".lock");
        try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = channel.lock()) {
            if (Files.isRegularFile(target.resolve(COMPLETE), LinkOption.NOFOLLOW_LINKS)) {
                try {
                    return new GraalPyHome(target);
                } catch (IOException incomplete) {
                    deleteTree(target);
                }
            } else {
                deleteTree(target);
            }
            Path staging = Files.createTempDirectory(destination, artifact + "-");
            try {
                copyHome(resources, prefix, staging);
                new GraalPyHome(staging);
                Files.createFile(staging.resolve(COMPLETE));
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
                return new GraalPyHome(target);
            } finally {
                deleteTree(staging);
            }
        }
    }

    private static void copyHome(Resources resources, String prefix, Path staging) throws IOException {
        String homePrefix = prefix + HOME_PATH;
        try (BufferedReader files = new BufferedReader(new InputStreamReader(
                open(resources, prefix + "files"), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = files.readLine()) != null) {
                int separator = line.lastIndexOf(" = ");
                if (separator < 0) continue;
                String resource = line.substring(0, separator);
                if (!resource.startsWith(homePrefix)) continue;
                String path = resource.substring(homePrefix.length());
                Path output = staging.resolve(path).normalize();
                if (path.indexOf('\\') >= 0 || !output.startsWith(staging) || output.equals(staging)) {
                    throw new IOException("Invalid GraalPy resource path: " + path);
                }
                Files.createDirectories(output.getParent());
                try (InputStream source = open(resources, resource)) {
                    Files.copy(source, output);
                }
                if (line.substring(separator + 3).contains("x")) output.toFile().setExecutable(true);
            }
        }
    }

    private static InputStream open(Resources resources, String name) throws IOException {
        InputStream stream = resources.open(name);
        if (stream == null) throw new IOException("Missing GraalPy resource " + name);
        return stream;
    }

    private static String artifactName() throws IOException {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String platform;
        if (os.startsWith("windows")) platform = "windows";
        else if (os.startsWith("mac") || os.startsWith("darwin")) platform = "darwin";
        else if (os.startsWith("linux")) platform = "linux";
        else throw new IOException("Unsupported GraalPy OS: " + os);

        String architecture = switch (System.getProperty("os.arch").toLowerCase(Locale.ROOT)) {
            case "aarch64", "arm64" -> "aarch64";
            case "amd64", "x86_64" -> "amd64";
            default -> throw new IOException("Unsupported GraalPy architecture: " + System.getProperty("os.arch"));
        };
        return "python-isolate-" + platform + "-" + architecture;
    }

    public Context openContext(java.util.function.Consumer<Context.Builder> configure) {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            // Truffle consults the runtime's loader during engine and language initialization.
            thread.setContextClassLoader(Engine.class.getClassLoader());
            Context.Builder builder = builder();
            configure.accept(builder);
            Context context = builder.build();
            try {
                context.initialize("python");
                return context;
            } catch (RuntimeException | Error failure) {
                try {
                    context.close(true);
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private Context.Builder builder() {
        return Context.newBuilder("python")
                .option("python.PythonHome", pythonHome.toString())
                .option("python.StdLibHome", stdLib.toString())
                .option("python.PythonPath", stdLib.toString())
                .option("python.DontWriteBytecodeFlag", "true")
                .allowIO(IOAccess.newBuilder().allowHostFileAccess(true).build())
                .allowHostAccess(HostAccess.NONE)
                .allowHostClassLookup(className -> false)
                .allowEnvironmentAccess(EnvironmentAccess.NONE)
                .allowNativeAccess(false)
                .allowCreateThread(false)
                .allowCreateProcess(false);
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        try (java.util.stream.Stream<Path> walk = Files.walk(path)) {
            for (Path item : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(item);
        }
    }

    private interface Resources {
        InputStream open(String name) throws IOException;
    }
}
