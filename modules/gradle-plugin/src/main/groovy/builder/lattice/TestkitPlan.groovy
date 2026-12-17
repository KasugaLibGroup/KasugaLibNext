package builder.lattice

final class TestkitPlan {
    static Map create(List<Map> entries, Map selectors, String requestedBackend) {
        List<Map.Entry<String, String>> activeSelectors = selectors.findAll { key, value -> value != null }
                .collect { key, value -> new AbstractMap.SimpleImmutableEntry<String, String>(key as String, value as String) }
        if (activeSelectors.size() != 1) {
            throw new IllegalArgumentException('select exactly one of -PtestId, -PtestClass, or -PtestTag')
        }
        def selector = activeSelectors.first()
        String selectorValue = selector.value
        if (selectorValue.trim().isEmpty()) throw new IllegalArgumentException("-${selector.key} must not be empty")

        String request = requestedBackend
        if (request != null && !(request in ['headless_client', 'windowed_client', 'gametest', 'all'])) {
            throw new IllegalArgumentException("unknown -Pbackend value: ${requestedBackend}")
        }
        List<Map> selected = entries.findAll { Map item ->
            switch (selector.key) {
                case 'testId': return item.id == selectorValue
                case 'testClass': return item.className == selectorValue
                case 'testTag': return item.tags.contains(selectorValue)
                default: return false
            }
        }
        if (selected.isEmpty()) throw new IllegalArgumentException("no test matches -P${selector.key}=${selectorValue}")

        List<Map> candidates = []
        List<String> preflightErrors = []
        selected.each { Map item ->
            List<String> declared = item.backends as List<String>
            List<String> chosen
            String reason
            if (request == null) {
                chosen = [declared.first()]
                reason = declared.size() == 1 ? 'capability_match' : 'declared_preference'
            } else if (request == 'all') {
                chosen = declared
                reason = 'all_declared'
            } else {
                String requested = request.toUpperCase(Locale.ROOT)
                if (!declared.contains(requested)) {
                    chosen = []
                    reason = 'rejected_empty_intersection'
                    preflightErrors << "test ${item.id} does not declare requested backend ${request}"
                } else {
                    chosen = [requested]
                    reason = 'runtime_override'
                }
            }
            List<String> unselected = declared.findAll { !chosen.contains(it) }
            if (chosen.isEmpty()) {
                candidates << candidate(item, null, null, reason, declared, request, selectorValue)
            } else {
                chosen.each { String backend ->
                    candidates << candidate(item, backend, backend, reason, unselected, request, selectorValue)
                }
            }
            if (declared.contains('GAMETEST')) {
                Set<String> gametestOnlyUnsupported = ((item.requires as Set).intersect(
                        ['SAVE_LOADING', 'PLAYER_MOVEMENT', 'CLIENT_RENDERING', 'CLIENT_INPUT',
                         'CLIENT_SETTINGS', 'RESOURCE_RELOAD', 'SHADERS'] as Set)) as Set<String>
                if (gametestOnlyUnsupported) {
                    preflightErrors << "test ${item.id} declares GAMETEST but requires client-only capabilities ${gametestOnlyUnsupported.sort()}"
                }
            }
        }

        candidates.each { Map item ->
            if (item.backend == null) return
            Set<String> missing = (item.test.requires as Set) - (TestkitSupport.BACKEND_CAPABILITIES[item.backend] as Set)
            if (missing) preflightErrors << "test ${item.test.id} requires unsupported capabilities ${missing.sort()} on ${item.backend}"
            if (item.backend == 'GAMETEST') preflightErrors << 'GAMETEST is unavailable in the testkit MVP'
        }
        return [requestedBackend: request, selectorKey: selector.key, selectorValue: selectorValue,
                requestedTestId: selectorValue, candidates: candidates, preflightErrors: preflightErrors.unique()]
    }

    private static Map candidate(Map test, String selectedBackend, String backend, String reason, List<String> unrun,
                                 String requestedBackend, String requestedTestId) {
        [test: test, backend: backend, selectedBackend: selectedBackend, selectionReason: reason,
         unrunBackends: Collections.unmodifiableList(new ArrayList<String>(unrun)),
         requestedBackend: requestedBackend, requestedTestId: requestedTestId]
    }

    static Map candidateFor(Map candidate, String backend, String selectionReason = null, List<String> unrunBackends = null) {
        candidate(candidate.test as Map, backend, backend, selectionReason ?: candidate.selectionReason as String,
                unrunBackends == null ? candidate.unrunBackends as List<String> : unrunBackends,
                candidate.requestedBackend as String, candidate.requestedTestId as String)
    }
}
