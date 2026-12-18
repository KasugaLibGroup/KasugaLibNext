package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import java.util.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.IkCompatibilityProfile;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.*;

/** Constructor-time union; existing legacy order is retained and injected chains follow it. */
public final class IkRigMerger {
    private IkRigMerger() {}

    public static BoundIkRig merge(Skeleton skeleton, BoundIkRig legacy, BoundIkRig injected) {
        List<BoundIkRig> rigs = new ArrayList<>();
        if (legacy != null) rigs.add(legacy);
        if (injected != null) rigs.add(injected);
        if (rigs.isEmpty()) return null;
        Map<String,Bone> roles = new LinkedHashMap<>();
        List<ChainDefinition> definitions = new ArrayList<>();
        List<BoundIkChain> chains = new ArrayList<>();
        List<TargetDefinition> targets = new ArrayList<>();
        List<DiamondDefinition> diamonds = new ArrayList<>();
        Set<String> chainIds = new HashSet<>(), targetIds = new HashSet<>(), groupIds = new HashSet<>();
        for (BoundIkRig rig : rigs) {
            if (rig.skeleton() != skeleton) throw new IllegalArgumentException("IK rig belongs to another skeleton");
            for (String role : rig.definition().roles()) {
                if (roles.putIfAbsent(role,rig.roleBindings().get(role)) != null)
                    throw new IllegalArgumentException("IK role conflict: '" + role + "'");
            }
            for (TargetDefinition target : rig.definition().targets()) {
                if (!targetIds.add(target.id())) throw new IllegalArgumentException("IK target conflict: '" + target.id() + "'");
                targets.add(target);
            }
            Map<String,String> effective = new HashMap<>();
            for (BoundIkChain bound : rig.chains()) {
                if (!chainIds.add(bound.id())) throw new IllegalArgumentException("IK chain conflict: '" + bound.id() + "'");
                ChainDefinition c = bound.definition();
                effective.put(c.id(),bound.id());
                ChainDefinition definition = new ChainDefinition(bound.id(),c.root(),c.links(),c.effectorRole(),
                        c.effectorOffset(),c.terminalJoint(),c.targetId(),c.solver(),c.failurePolicy(),c.posePolicy());
                definitions.add(definition);
                chains.add(new BoundIkChain(definition,bound.id(),bound.root(),bound.links(),bound.effector(),bound.targetSource()));
            }
            for (DiamondDefinition d : rig.definition().diamonds()) {
                String first = effective.get(d.firstChainId()), second = effective.get(d.secondChainId());
                if (first == null || second == null) throw new IllegalArgumentException("IK diamond references missing branch: '" + d.id() + "'");
                String prefix = first.substring(0,first.length() - d.firstChainId().length());
                String id = prefix + d.id();
                if (!groupIds.add(id)) throw new IllegalArgumentException("IK diamond conflict: '" + id + "'");
                diamonds.add(new DiamondDefinition(id,first,second,d.iterations(),d.tolerance()));
            }
        }
        for (String group : groupIds) if (chainIds.contains(group))
            throw new IllegalArgumentException("IK diamond name conflicts with chain: '" + group + "'");
        Map<Bone,BoundIkChain> drivers = new IdentityHashMap<>();
        for (BoundIkChain chain : chains) {
            List<Bone> owned = new ArrayList<>(chain.links());
            if (chain.definition().terminalJoint() != null) owned.add(chain.effector());
            for (Bone bone : owned) {
                BoundIkChain previous = drivers.put(bone,chain);
                if (previous != null && !(IkCompatibilityProfile.isLegacy(previous.definition())
                        && IkCompatibilityProfile.isLegacy(chain.definition())))
                    throw new IllegalArgumentException("IK driver conflict between '" + previous.id() + "' and '"
                            + chain.id() + "' on bone '" + bone.getName() + "'");
            }
        }
        validateTargetDependencies(chains);
        IkAssetDefinition definition = new IkAssetDefinition(1,List.copyOf(roles.keySet()),definitions,targets,diamonds);
        return new BoundIkRig(definition,skeleton,roles,chains);
    }

    /**
     * Matches {@link IkRigBinder}'s chain dependency graph: a BONE target creates an edge X -> Y when
     * the target source Bone is Y's driver or a descendant of it. Self dependencies, cycles and edges
     * to later-declared chains are rejected; backward acyclic edges are allowed. Legacy chains keep
     * their existing exemption for dependencies on themselves or other legacy chains.
     */
    private static void validateTargetDependencies(List<BoundIkChain> chains) {
        List<Set<Bone>> owned = new ArrayList<>(chains.size());
        Map<String, Set<String>> dependencies = new LinkedHashMap<>();
        Map<String, Integer> order = new LinkedHashMap<>();
        for (int index = 0; index < chains.size(); index++) {
            BoundIkChain chain = chains.get(index);
            Set<Bone> bones = Collections.newSetFromMap(new IdentityHashMap<>());
            bones.addAll(chain.links());
            if (chain.definition().terminalJoint() != null) bones.add(chain.effector());
            owned.add(bones);
            order.put(chain.id(), index);
            dependencies.put(chain.id(), new LinkedHashSet<>());
        }
        for (int xIndex = 0; xIndex < chains.size(); xIndex++) {
            BoundIkChain x = chains.get(xIndex);
            if (x.targetSource().isEmpty()) continue;
            Bone source = x.targetSource().get();
            Set<String> edges = dependencies.get(x.id());
            for (int yIndex = 0; yIndex < chains.size(); yIndex++) {
                BoundIkChain y = chains.get(yIndex);
                if (!isDriverOrDescendant(source, owned.get(yIndex))) continue;
                if (y == x) {
                    if (IkCompatibilityProfile.isLegacy(x.definition())) continue;
                    throw new IllegalArgumentException("IK target dependency for chain '" + x.id()
                            + "': target source cannot be driven by the same chain");
                }
                if (IkCompatibilityProfile.isLegacy(x.definition())
                        && IkCompatibilityProfile.isLegacy(y.definition())) continue;
                edges.add(y.id());
            }
        }
        Map<String, Integer> visitState = new LinkedHashMap<>();
        List<String> stack = new ArrayList<>();
        for (BoundIkChain chain : chains) {
            if (visitState.getOrDefault(chain.id(), 0) != 0) continue;
            List<String> cycle = findDependencyCycle(chain.id(), dependencies, visitState, stack);
            if (cycle != null) {
                throw new IllegalArgumentException("IK target dependency cycle: "
                        + String.join(" -> ", cycle));
            }
        }
        for (BoundIkChain x : chains) {
            int xIndex = order.get(x.id());
            for (String yId : dependencies.get(x.id())) {
                if (order.get(yId) > xIndex) {
                    throw new IllegalArgumentException("IK target dependency for chain '" + x.id()
                            + "': depends on chain '" + yId + "' declared after it");
                }
            }
        }
    }

    private static List<String> findDependencyCycle(String chainId, Map<String, Set<String>> dependencies,
            Map<String, Integer> visitState, List<String> stack) {
        visitState.put(chainId, 1);
        stack.add(chainId);
        for (String dependency : dependencies.getOrDefault(chainId, Set.of())) {
            int state = visitState.getOrDefault(dependency, 0);
            if (state == 1) {
                int start = stack.indexOf(dependency);
                List<String> cycle = new ArrayList<>(stack.subList(start, stack.size()));
                cycle.add(dependency);
                return cycle;
            }
            if (state == 0) {
                List<String> found = findDependencyCycle(dependency, dependencies, visitState, stack);
                if (found != null) return found;
            }
        }
        stack.remove(stack.size() - 1);
        visitState.put(chainId, 2);
        return null;
    }

    private static boolean isDriverOrDescendant(Bone source, Set<Bone> drivers) {
        if (drivers.contains(source)) return true;
        IdentityHashMap<Bone, Boolean> seen = new IdentityHashMap<>();
        for (Bone current = source.getParent(); current != null; current = current.getParent()) {
            if (drivers.contains(current)) return true;
            if (seen.put(current, Boolean.TRUE) != null) return true;
        }
        return false;
    }
}
