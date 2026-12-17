package builder.lattice

import groovy.json.JsonOutput
import org.gradle.api.GradleException

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

final class TestkitSupport {
    static final Set<String> BACKENDS = ['HEADLESS_CLIENT', 'WINDOWED_CLIENT', 'GAMETEST'] as Set
    static final Set<String> CAPABILITIES = [
            'WORLD_TICK', 'SERVER_INTERACTION', 'PLAYER_STATE', 'PLAYER_MOVEMENT',
            'SAVE_LOADING', 'SERVER_READ', 'CLIENT_RENDERING', 'CLIENT_INPUT',
            'CLIENT_SETTINGS', 'RESOURCE_RELOAD', 'SHADERS'
    ] as Set
    static final List<String> CAPABILITY_ORDER = [
            'WORLD_TICK', 'SERVER_INTERACTION', 'PLAYER_STATE', 'PLAYER_MOVEMENT',
            'SAVE_LOADING', 'SERVER_READ', 'CLIENT_RENDERING', 'CLIENT_INPUT',
            'CLIENT_SETTINGS', 'RESOURCE_RELOAD', 'SHADERS'
    ].asImmutable()
    static final Map<String, Set<String>> BACKEND_CAPABILITIES = [
            HEADLESS_CLIENT: CAPABILITIES,
            WINDOWED_CLIENT: CAPABILITIES,
            GAMETEST: ['WORLD_TICK', 'SERVER_INTERACTION', 'PLAYER_STATE', 'SERVER_READ'] as Set
    ].asImmutable()

    private TestkitSupport() {}

    static Map parseObject(File file, String label) {
        if (!file.isFile() || Files.isSymbolicLink(file.toPath())) {
            throw new IllegalArgumentException("${label} is missing or is a symlink: ${file}")
        }
        Object parsed
        try {
            String json = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(Files.readAllBytes(file.toPath()))).toString()
            parsed = StrictJson.parse(json)
        } catch (Exception error) {
            throw new IllegalArgumentException("${label} is not valid JSON: ${error.message}", error)
        }
        if (!(parsed instanceof Map)) throw new IllegalArgumentException("${label} must be a JSON object")
        return (Map) parsed
    }

    static void exactKeys(Map value, Collection<String> keys, String label) {
        Set<String> actual = value.keySet().collect { String.valueOf(it) } as Set
        Set<String> expected = keys as Set
        Set<String> missing = expected - actual
        Set<String> unknown = actual - expected
        if (missing || unknown) {
            throw new IllegalArgumentException("${label} keys differ; missing=${missing.sort()}, unknown=${unknown.sort()}")
        }
    }

    static String nonEmptyString(Object value, String label, boolean allowEmpty = false) {
        if (!(value instanceof String) || (!allowEmpty && value.trim().isEmpty())) {
            throw new IllegalArgumentException("${label} must be ${allowEmpty ? 'a string' : 'a non-empty string'}")
        }
        return (String) value
    }

    static List<String> stringList(Object value, String label, boolean nonEmptyValues = true) {
        if (!(value instanceof List)) throw new IllegalArgumentException("${label} must be an array")
        List<String> result = []
        ((List) value).eachWithIndex { item, index -> result << nonEmptyString(item, "${label}[${index}]", !nonEmptyValues) }
        if (result.size() != result.toSet().size()) throw new IllegalArgumentException("${label} must not contain duplicates")
        return Collections.unmodifiableList(result)
    }

    static int exactInteger(Object value, String label, int min = 0) {
        if (!(value instanceof Number)) throw new IllegalArgumentException("${label} must be an integer")
        try {
            BigInteger integer = new BigDecimal(value.toString()).toBigIntegerExact()
            if (integer < BigInteger.valueOf(min) || integer > BigInteger.valueOf(Integer.MAX_VALUE)) {
                throw new IllegalArgumentException("${label} is out of range")
            }
            return integer.intValueExact()
        } catch (ArithmeticException error) {
            throw new IllegalArgumentException("${label} must be an integer", error)
        }
    }

    static List<Map> readManifest(File file, Collection<File> classDirectories) {
        Map root = parseObject(file, 'Test manifest')
        exactKeys(root, ['schemaVersion', 'entries'], 'Test manifest')
        if (exactInteger(root.schemaVersion, 'manifest schemaVersion') != 1) {
            throw new IllegalArgumentException('Unsupported test manifest schemaVersion')
        }
        if (!(root.entries instanceof List)) throw new IllegalArgumentException('Test manifest entries must be an array')
        Set<String> ids = new HashSet<>()
        List<Map> entries = []
        ((List) root.entries).eachWithIndex { Object raw, int index ->
            if (!(raw instanceof Map)) throw new IllegalArgumentException("manifest entries[${index}] must be an object")
            Map entry = (Map) raw
            exactKeys(entry, ['id', 'class', 'tags', 'fixtureId', 'backends', 'requires'], "manifest entries[${index}]")
            String id = nonEmptyString(entry.id, "manifest entries[${index}].id")
            if (!ids.add(id)) throw new IllegalArgumentException("duplicate test id: ${id}")
            String className = nonEmptyString(entry['class'], "manifest entries[${index}].class")
            String fixtureId = nonEmptyString(entry.fixtureId, "manifest entries[${index}].fixtureId", true)
            List<String> tags = stringList(entry.tags, "manifest entries[${index}].tags")
            List<String> backendNames = stringList(entry.backends, "manifest entries[${index}].backends").collect { String backend ->
                switch (backend) {
                    case 'headless_client': return 'HEADLESS_CLIENT'
                    case 'windowed_client': return 'WINDOWED_CLIENT'
                    case 'gametest': return 'GAMETEST'
                    default: throw new IllegalArgumentException("unknown backend ${backend} for ${id}")
                }
            }
            List<String> requires = stringList(entry.requires, "manifest entries[${index}].requires")
            if (backendNames.isEmpty()) throw new IllegalArgumentException("manifest test ${id} must declare at least one backend")
            if (requires == null) throw new IllegalArgumentException("manifest test ${id} requires must be explicit")
            backendNames.each { if (!BACKENDS.contains(it)) throw new IllegalArgumentException("unknown backend ${it} for ${id}") }
            requires.each { if (!CAPABILITIES.contains(it)) throw new IllegalArgumentException("unknown capability ${it} for ${id}") }
            String classPath = className.replace('.', '/') + '.class'
            boolean found = classDirectories.any { File dir ->
                Path base = dir.toPath().toAbsolutePath().normalize()
                Path candidate = base.resolve(classPath).normalize()
                candidate.startsWith(base) && Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(candidate)
            }
            if (!found) throw new IllegalArgumentException("test class file is missing: ${className}")
            entries << [id: id, className: className, tags: tags, fixtureId: fixtureId, backends: backendNames, requires: requires]
        }
        if (entries.isEmpty()) throw new IllegalArgumentException('Test manifest contains no entries')
        return Collections.unmodifiableList(entries)
    }

    static Map readFixture(File fixtureDirectory, String expectedId, String minecraftVersion, Map test) {
        if (Files.isSymbolicLink(fixtureDirectory.toPath())) throw fixtureError(expectedId, 'fixturePath', 'directory', fixtureDirectory.toString(), 'fixture directory is a symlink')
        Path root = fixtureDirectory.toPath().toRealPath(LinkOption.NOFOLLOW_LINKS)
        Map manifest = parseObject(new File(fixtureDirectory, 'fixture.json'), "fixture ${expectedId}")
        exactKeys(manifest, ['schemaVersion', 'id', 'relativePath', 'sha256', 'minecraftVersion', 'dataVersion',
                             'dimensions', 'allowedTestIds', 'allowedTags', 'experimentalSettings', 'source', 'license'],
                "fixture ${expectedId}")
        if (exactInteger(manifest.schemaVersion, 'fixture schemaVersion') != 1) throw fixtureError(expectedId, 'schemaVersion', '1', String.valueOf(manifest.schemaVersion), 'unsupported schema')
        String id = nonEmptyString(manifest.id, 'fixture id')
        if (id != expectedId) throw fixtureError(expectedId, 'id', expectedId, id, 'id mismatch')
        String relativePath = nonEmptyString(manifest.relativePath, 'fixture relativePath')
        if (relativePath.contains(String.valueOf((char) 92))) throw fixtureError(id, 'relativePath', 'relative path without backslashes', relativePath, 'invalid path separator')
        Path relative = Path.of(relativePath)
        if (relative.isAbsolute() || relative.nameCount == 0 || relative.any { it.toString() == '..' || it.toString() == '.' }) {
            throw fixtureError(id, 'relativePath', 'path inside fixture directory', relativePath, 'path escapes fixture directory')
        }
        Path archive = root.resolve(relative).normalize()
        Path checkedParent = root
        for (Path part : relative) {
            checkedParent = checkedParent.resolve(part)
            if (Files.isSymbolicLink(checkedParent)) throw fixtureError(id, 'relativePath', 'no symlink components', relativePath, 'archive path contains a symlink')
        }
        if (!archive.startsWith(root) || !Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(archive)) {
            throw fixtureError(id, 'relativePath', 'regular file inside fixture directory', relativePath, 'archive missing, symlinked, or outside fixture directory')
        }
        String sha = nonEmptyString(manifest.sha256, 'fixture sha256')
        if (!(sha ==~ /[0-9a-f]{64}/)) throw fixtureError(id, 'sha256', '64 lowercase hexadecimal characters', sha, 'invalid hash format')
        String actualSha = sha256(archive)
        if (actualSha != sha) throw fixtureError(id, 'sha256', sha, actualSha, 'SHA-256 mismatch')
        String version = nonEmptyString(manifest.minecraftVersion, 'fixture minecraftVersion')
        if (version != minecraftVersion) throw fixtureError(id, 'minecraftVersion', minecraftVersion, version, 'Minecraft version mismatch')
        int dataVersion = exactInteger(manifest.dataVersion, 'fixture dataVersion')
        List<String> dimensions = stringList(manifest.dimensions, 'fixture dimensions')
        if (dimensions.isEmpty()) throw fixtureError(id, 'dimensions', 'one or more dimensions', '[]', 'empty dimensions')
        List<String> allowedTestIds = stringList(manifest.allowedTestIds, 'fixture allowedTestIds')
        if (!allowedTestIds.contains(test.id)) throw fixtureError(id, 'allowedTestIds', test.id, allowedTestIds.toString(), 'test id is not allowed')
        List<String> allowedTags = stringList(manifest.allowedTags, 'fixture allowedTags')
        Set<String> missingTags = (test.tags as Set) - (allowedTags as Set)
        if (missingTags) throw fixtureError(id, 'allowedTags', test.tags.toString(), allowedTags.toString(), "missing tags ${missingTags}")
        if (!(manifest.experimentalSettings instanceof Boolean)) throw new IllegalArgumentException("fixture ${id}.experimentalSettings must be boolean")
        String source = nonEmptyString(manifest.source, 'fixture source')
        String license = nonEmptyString(manifest.license, 'fixture license')
        validateZip(archive, id)
        return [id: id, relativePath: relativePath, sha256: sha, minecraftVersion: version, dataVersion: dataVersion,
                dimensions: dimensions, allowedTestIds: allowedTestIds, allowedTags: allowedTags,
                experimentalSettings: manifest.experimentalSettings, source: source, license: license,
                fixtureDirectory: root.toFile(), archive: archive.toFile()]
    }

    static void validateZip(Path archive, String fixtureId) {
        assertNoZipSymlinks(archive, fixtureId)
        Set<String> names = new HashSet<>()
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries()
            boolean hasLevel = false
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement()
                String name = entry.name
                String cleanName = name.endsWith('/') ? name.substring(0, name.length() - 1) : name
                if (cleanName.isEmpty() || name.contains(String.valueOf((char) 92)) || name.startsWith('/') || cleanName ==~ /^[A-Za-z]:.*/
                        || cleanName.split('/').any { it == '..' || it == '.' || it.isEmpty() }) {
                    throw fixtureError(fixtureId, 'zipPath', 'relative normalized entry', name, 'zip entry escapes fixture copy')
                }
                Path normalized = Path.of(cleanName).normalize()
                if (normalized.isAbsolute() || normalized.startsWith('..')) throw fixtureError(fixtureId, 'zipPath', 'contained entry', name, 'zip entry escapes fixture copy')
                if (!names.add(name)) throw fixtureError(fixtureId, 'zipPath', 'unique entry names', name, 'duplicate zip entry')
                if (name == 'level.dat') hasLevel = true
            }
            if (!hasLevel) throw fixtureError(fixtureId, 'zipContents', 'root level.dat', 'missing', 'invalid world archive')
        } catch (IOException error) {
            throw fixtureError(fixtureId, 'zipContents', 'readable ZIP archive', archive.toString(), error.message)
        }
    }

    private static void assertNoZipSymlinks(Path archive, String fixtureId) {
        byte[] bytes = Files.readAllBytes(archive)
        int min = Math.max(0, bytes.length - 65557)
        int eocd = -1
        for (int at = bytes.length - 22; at >= min; at--) {
            if (u32(bytes, at) == 0x06054b50L) { eocd = at; break }
        }
        if (eocd < 0) throw fixtureError(fixtureId, 'zipContents', 'valid ZIP central directory', 'missing EOCD', 'invalid ZIP archive')
        int entries = u16(bytes, eocd + 10)
        long offset = u32(bytes, eocd + 16)
        if (entries == 0xffff || offset == 0xffffffffL) throw fixtureError(fixtureId, 'zipContents', 'non-ZIP64 MVP archive', 'ZIP64', 'unsupported archive layout')
        int cursor = Math.toIntExact(offset)
        for (int index = 0; index < entries; index++) {
            if (cursor < 0 || cursor + 46 > bytes.length || u32(bytes, cursor) != 0x02014b50L) {
                throw fixtureError(fixtureId, 'zipContents', 'valid central directory', "entry ${index}", 'invalid ZIP central directory')
            }
            int madeBy = u16(bytes, cursor + 4)
            long external = u32(bytes, cursor + 38)
            int host = (madeBy >>> 8) & 0xff
            int mode = (int) ((external >>> 16) & 0xffff)
            if (host == 3 && (mode & 0xf000) == 0xa000) {
                throw fixtureError(fixtureId, 'zipPath', 'regular files and directories', "entry ${index}", 'symbolic link entries are forbidden')
            }
            int nameLength = u16(bytes, cursor + 28)
            int extraLength = u16(bytes, cursor + 30)
            int commentLength = u16(bytes, cursor + 32)
            cursor = Math.addExact(cursor, 46 + nameLength + extraLength + commentLength)
        }
    }

    private static int u16(byte[] data, int offset) {
        if (offset < 0 || offset + 2 > data.length) throw new IllegalArgumentException('truncated ZIP metadata')
        return (data[offset] & 0xff) | ((data[offset + 1] & 0xff) << 8)
    }

    private static long u32(byte[] data, int offset) {
        if (offset < 0 || offset + 4 > data.length) throw new IllegalArgumentException('truncated ZIP metadata')
        return (data[offset] & 0xffL) | ((data[offset + 1] & 0xffL) << 8)
                | ((data[offset + 2] & 0xffL) << 16) | ((data[offset + 3] & 0xffL) << 24)
    }

    static File unpackFixture(Map fixture, File gameDirectory, String runId, String testId, String backend) {
        String testSlug = slug(testId)
        String worldId = 'lattice_' + slug(fixture.id as String) + '_' + runId.substring(0, 8)
        Path game = gameDirectory.toPath().toAbsolutePath().normalize()
        Path saves = game.resolve('saves').normalize()
        Path world = saves.resolve(worldId).normalize()
        if (!world.startsWith(saves)) throw new IllegalArgumentException('fixture world path escaped game directory')
        if (Files.exists(world, LinkOption.NOFOLLOW_LINKS)) throw new IllegalArgumentException("refusing to reuse fixture save path ${world}")
        Files.createDirectories(world)
        try (InputStream input = Files.newInputStream((fixture.archive as File).toPath()); ZipInputStream zip = new ZipInputStream(input, java.nio.charset.StandardCharsets.UTF_8)) {
            ZipEntry entry
            while ((entry = zip.nextEntry) != null) {
                String cleanName = entry.name.endsWith('/') ? entry.name.substring(0, entry.name.length() - 1) : entry.name
                Path target = world.resolve(cleanName).normalize()
                if (!target.startsWith(world)) throw fixtureError(fixture.id as String, 'zipPath', world.toString(), target.toString(), 'zip entry escapes fixture copy')
                if (entry.directory) {
                    Files.createDirectories(target)
                } else {
                    Path parent = target.parent
                    if (parent != null) Files.createDirectories(parent)
                    if (hasSymlinkBetween(world, target)) throw fixtureError(fixture.id as String, 'zipPath', 'non-symlink path', target.toString(), 'symlink found during extraction')
                    try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                        byte[] buffer = new byte[32768]
                        int read
                        while ((read = zip.read(buffer)) >= 0) if (read > 0) out.write(buffer, 0, read)
                    }
                }
                zip.closeEntry()
            }
        } catch (Exception error) {
            deleteTree(world)
            throw error
        }
        File copied = world.toFile()
        if (!new File(copied, 'level.dat').isFile()) {
            deleteTree(world)
            throw fixtureError(fixture.id as String, 'copy', 'level.dat in copied save', 'missing', 'world archive was incomplete')
        }
        return copied
    }

    static boolean hasSymlinkBetween(Path root, Path target) {
        Path current = root
        Path relative = root.relativize(target)
        for (Path part : relative) {
            current = current.resolve(part)
            if (Files.isSymbolicLink(current)) return true
        }
        return false
    }

    static void deleteTree(Path root) {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(root).withCloseable { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
    }

    static String sha256(Path path) {
        MessageDigest digest = MessageDigest.getInstance('SHA-256')
        Files.newInputStream(path).withCloseable { input ->
            byte[] buffer = new byte[65536]
            int read
            while ((read = input.read(buffer)) >= 0) if (read > 0) digest.update(buffer, 0, read)
        }
        return digest.digest().encodeHex().toString()
    }

    static String slug(String value) {
        String result = value.toLowerCase(Locale.ROOT).replaceAll('[^a-z0-9]+', '_').replaceAll('^_+|_+$', '')
        if (result.isEmpty()) result = 'unnamed'
        return result
    }

    static String timestamp() { DateTimeFormatter.ISO_INSTANT.format(Instant.now()) }

    static List<String> backendCapabilityNames(String backend) {
        if (backend == null) return []
        CAPABILITY_ORDER.findAll { (BACKEND_CAPABILITIES[backend] as Set).contains(it) }
    }

    static void writeAtomic(File target, Object jsonValue) {
        Path destination = target.toPath().toAbsolutePath().normalize()
        Files.createDirectories(destination.parent)
        byte[] bytes = (JsonOutput.prettyPrint(JsonOutput.toJson(jsonValue)) + '\n').getBytes(java.nio.charset.StandardCharsets.UTF_8)
        Path temporary = Files.createTempFile(destination.parent, destination.fileName.toString() + '.', '.tmp')
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (AtomicMoveNotSupportedException error) {
            throw new IOException("atomic report replacement is not supported for ${destination}", error)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    static void preserveReport(File report, File retained) {
        if (!report.isFile()) return
        if (retained.exists()) return
        Files.move(report.toPath(), retained.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    static GradleException preflightFailure(String message, Throwable cause = null) {
        cause == null ? new GradleException(message) : new GradleException(message, cause)
    }

    static IllegalArgumentException fixturePreflightFailure(String id, Throwable error) {
        String prefix = "fixture=${id} stage=preflight expected="
        String message = error.message ?: error.class.simpleName
        if (error instanceof IllegalArgumentException && message.startsWith(prefix)) {
            return (IllegalArgumentException) error
        }
        String cause = error.class.simpleName ?: error.class.name
        new IllegalArgumentException("fixture=${id} stage=preflight expected=valid fixture directory, manifest and archive actual=${message} cause=${cause}", error)
    }

    static IllegalArgumentException fixtureError(String id, String field, String expected, String actual, String cause) {
        new IllegalArgumentException("fixture=${id} stage=preflight expected=${field}:${expected} actual=${field}:${actual} cause=${cause}")
    }
}
