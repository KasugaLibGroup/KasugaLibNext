package builder.lattice

/** Strict compiler-manifest preflight; never loads a Minecraft test class in Gradle. */
final class MultiplayerPlan {
    static Map create(File manifestFile, File policyFile, Collection<File> classDirectories, Map request) {
        Map manifest = TestkitSupport.parseObject(manifestFile, 'multiplayer manifest')
        TestkitSupport.exactKeys(manifest, ['schemaVersion', 'entries'], 'multiplayer manifest')
        if (TestkitSupport.exactInteger(manifest.schemaVersion, 'manifest version') != 2)
            throw new IllegalArgumentException('MANIFEST_VERSION_MISMATCH: expected=2')
        String digest = TestkitSupport.sha256(manifestFile.toPath())
        if (request.manifestDigest != null && request.manifestDigest != digest)
            throw new IllegalArgumentException('MANIFEST_DIGEST_MISMATCH')
        Map policy = TestkitSupport.parseObject(policyFile, 'topology capability policy')
        TestkitSupport.exactKeys(policy, ['schemaVersion', 'server', 'client'], 'topology capability policy')
        if (TestkitSupport.exactInteger(policy.schemaVersion, 'policy version') != 1)
            throw new IllegalArgumentException('ROLE_POLICY_VERSION_MISMATCH')
        Map capabilities = [server: TestkitSupport.stringList(policy.server, 'server capabilities'),
                            client: TestkitSupport.stringList(policy.client, 'client capabilities')]
        if (!(manifest.entries instanceof List)) throw new IllegalArgumentException('manifest entries must be an array')
        Set<String> ids = new HashSet<>()
        List<Map> multiplayer = []
        manifest.entries.each { Object raw ->
            if (!(raw instanceof Map)) throw new IllegalArgumentException('invalid manifest entry')
            Map e = raw as Map
            String id = TestkitSupport.nonEmptyString(e.id, 'test id')
            if (!ids.add(id)) throw new IllegalArgumentException('DUPLICATE_TEST_ID')
            if (e.kind == 'single') {
                TestkitSupport.exactKeys(e, ['kind', 'id', 'class', 'tags', 'fixtureId', 'backends', 'requires'], 'single entry')
                return
            }
            TestkitSupport.exactKeys(e, ['kind', 'id', 'class', 'tags', 'fixtureId', 'topology', 'participants', 'barriers'], 'multiplayer entry')
            if (e.kind != 'multiplayer') throw new IllegalArgumentException('unknown manifest kind')
            String className = TestkitSupport.nonEmptyString(e['class'], 'test class')
            TestkitSupport.nonEmptyString(e.fixtureId, 'fixture id')
            List<String> tags = TestkitSupport.stringList(e.tags, 'tags')
            List<String> barriers = TestkitSupport.stringList(e.barriers, 'barriers')
            if (barriers.empty) throw new IllegalArgumentException('BARRIERS_EMPTY')
            Map topology = e.topology as Map
            TestkitSupport.exactKeys(topology, ['kind', 'serverCount', 'clientCount'], 'topology')
            if (topology.kind != 'dedicated' || TestkitSupport.exactInteger(topology.serverCount, 'server count') != 1)
                throw new IllegalArgumentException('DEDICATED_TOPOLOGY_REQUIRED')
            int clients = TestkitSupport.exactInteger(topology.clientCount, 'client count', 1)
            if (!(e.participants instanceof List)) throw new IllegalArgumentException('participants must be an array')
            Set<String> actual = new HashSet<>()
            List<Map> members = []
            e.participants.each { Map member ->
                TestkitSupport.exactKeys(member, ['role', 'index', 'requires'], 'participant')
                if (!(member.role in ['server', 'client'])) throw new IllegalArgumentException('ROLE_INVALID')
                int index = TestkitSupport.exactInteger(member.index, 'participant index')
                String participant = member.role + ':' + index
                if (!actual.add(participant)) throw new IllegalArgumentException('DUPLICATE_PARTICIPANT')
                List<String> declared = TestkitSupport.stringList(member.requires, 'participant capabilities')
                Set<String> missing = declared.toSet() - (capabilities[member.role] as List).toSet()
                if (missing) throw new IllegalArgumentException('ROLE_CAPABILITY_NOT_AVAILABLE: participant=' + participant + ' missing=' + missing)
                members << [participant: participant, role: member.role, index: index,
                            declaredCapabilities: declared, backendCapabilities: capabilities[member.role]]
            }
            Set<String> expected = ['server:0'] as Set
            (0..<clients).each { expected.add('client:' + it) }
            if (actual != expected) throw new IllegalArgumentException('PARTICIPANT_SET_MISMATCH: expected=' + expected + ' actual=' + actual)
            if (!classDirectories.any { new File(it, className.replace('.', '/') + '.class').isFile() })
                throw new IllegalArgumentException('TEST_CLASS_MISSING: ' + className)
            members.sort { a, b -> a.role == b.role ? a.index <=> b.index : (a.role == 'server' ? -1 : 1) }
            multiplayer << [id: id, className: className, tags: tags, fixtureId: e.fixtureId,
                            clients: clients, barriers: barriers, participants: members]
        }
        String clientMode = request.clientMode ?: 'headless_client'
        if (!(clientMode in ['headless_client', 'windowed_client'])) throw new IllegalArgumentException('CLIENT_MODE_INVALID')
        if (request.backend != null) throw new IllegalArgumentException('BACKEND_AND_TOPOLOGY_MUTUALLY_EXCLUSIVE')
        List<String> selectors = ['testId', 'testClass', 'testTag'].findAll { request[it] != null }
        if (selectors.size() != 1) throw new IllegalArgumentException('exactly one multiplayer test selector required')
        String selector = selectors.first()
        List<Map> selected = multiplayer.findAll { e -> selector == 'testId' ? e.id == request.testId : selector == 'testClass' ? e.className == request.testClass : e.tags.contains(request.testTag) }
        if (selected.empty) throw new IllegalArgumentException('MULTIPLAYER_SELECTION_EMPTY')
        if (request.clients != null) {
            int clients = TestkitSupport.exactInteger(new BigDecimal(request.clients.toString()), 'requested clients', 1)
            selected.each { e -> if (clients != e.clients) throw new IllegalArgumentException('CLIENT_COUNT_MISMATCH: declared=' + e.clients + ' requested=' + clients) }
        }
        [manifestDigest: digest, clientMode: clientMode, tests: selected]
    }
}
