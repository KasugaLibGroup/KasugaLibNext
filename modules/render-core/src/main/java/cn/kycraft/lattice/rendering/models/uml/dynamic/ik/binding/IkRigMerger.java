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
        for (BoundIkChain chain : chains) {
            if (IkCompatibilityProfile.isLegacy(chain.definition()) || chain.targetSource().isEmpty()) continue;
            for (Bone bone = chain.targetSource().get(); bone != null; bone = bone.getParent())
                if (drivers.containsKey(bone)) throw new IllegalArgumentException("IK target dependency for chain '" + chain.id() + "'");
        }
        IkAssetDefinition definition = new IkAssetDefinition(1,List.copyOf(roles.keySet()),definitions,targets,diamonds);
        return new BoundIkRig(definition,skeleton,roles,chains);
    }
}
