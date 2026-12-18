package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.MorphInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSetInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@link PoseSink} that flushes a {@link Blender} into the existing {@link MorphInstance} /
 * {@link SkeletonInstance} / {@link MaterialSetInstance}. The host calls {@code ModelInstance.update()}
 * once afterwards; this sink only writes. Use a single owning sink for a model's pose channels and serialize calls.
 * Independent sinks on the same channels can clear each other's writes.
 *
 * <p><b>Channel reset:</b> the underlying {@link MorphInstance}/{@link SkeletonInstance} state is persistent
 * (writes accumulate; nothing auto-clears per frame). To keep the displayed pose equal to the current
 * pose, the sink records the morph/bone/IK channels it wrote last frame and <em>neutralizes</em> any it does not
 * write this frame — morphs via {@link MorphInstance#deactivateMorph} and bones via
 * {@link SkeletonInstance#reset(String)}, and IK via {@link SkeletonInstance#clearIkEnabled(String)}.
 * Without this, channels posed by a previous state would linger indefinitely. Frames are intentionally not reset
 * ({@code setCurrentMatFrame} is idempotent; there is no neutral frame index). Bone visibility overrides
 * written by the sink are also cleared when the next pose no longer supplies them.
 *
 * <p>For the reset to reach the sink on a frame whose pose is empty (so the {@link Blender} is empty too),
 * {@link StateMachine#tick(float)} flushes whenever a sink is attached — not only when the blender is non-empty.
 */
public final class ModelInstancePoseSink implements PoseSink {

    private final ModelInstance model;
    private final MaterialResolver materials;
    private final Set<Object> lastMorphs = new HashSet<>();
    private final Set<String> lastBones = new HashSet<>();
    private final Set<String> lastBoneVisibility = new HashSet<>();
    private final Set<String> lastIkChains = new HashSet<>();
    private final Blender poseBlender = new Blender();
    private TransformLerp.Scratch boneScratch;

    /**
     * Binds a sink to one model instance and material resolver.
     *
     * @param model model whose channel state is written
     * @param materials resolver for frame commands, or null to use the instance resolver
     * @throws NullPointerException if the model is null
     */
    public ModelInstancePoseSink(ModelInstance model, MaterialResolver materials) {
        this.model = Objects.requireNonNull(model, "model");
        this.materials = materials != null ? materials : MaterialResolver.forInstance(model);
    }

    /**
     * Binds a sink using the model instance's default material resolver.
     *
     * @param model model whose channel state is written
     */
    public ModelInstancePoseSink(ModelInstance model) {
        this(model, MaterialResolver.forInstance(model));
    }

    /**
     * Returns the model instance receiving pose writes.
     *
     * @return bound model instance
     */
    public ModelInstance model() {
        return model;
    }

    /**
     * Returns the resolver used for material frame commands.
     *
     * @return resolver bound to this sink
     */
    public MaterialResolver materials() {
        return materials;
    }

    /**
     * Flushes an external layer stack, discarding the sink's private BASE blend state.
     * Pass an empty stack to clear channels the sink wrote previously.
     *
     * @param blender resolved layer state for the current update
     */
    @Override
    public void apply(Blender blender) {
        // An external layer stack supersedes the private BASE accumulators.
        poseBlender.reset();
        flush(blender);
    }

    /**
     * Flush a single {@link Pose} as a BASE layer (weight 1, full bone mask) through the shared
     * write path. The unified animation write end — every animation {@code PoseDriver} (e.g.
     * {@code AnimationPlayer}) converges here instead of writing the skeleton directly.
     *
     * <p>Even an empty (or null) pose reaches the sink so the channel-reset can neutralize channels
     * posed last frame but absent this frame (the same contract {@link #apply(Blender)} has).
     *
     * @param pose animation snapshot to apply, or null to apply an empty snapshot
     */
    public void applyPose(Pose pose) {
        if (pose == null) {
            pose = Pose.empty();
        }
        poseBlender.reset();
        if (pose.isEmpty() && lastBones.isEmpty() && noOtherResets() && model.getClass() == ModelInstance.class) {
            return;
        }
        poseBlender.applyLayer(BlendMode.BASE, pose, 1f, BoneMask.all());
        flush(poseBlender);
    }

    /**
     * Reuse the previous BASE layer for an interior blend with exactly the same bone channels.
     * A false return requires ordinary pose resolution, including any channel resets; the
     * early rejection path does not write the model. Only interior blends of a known set of
     * existing bone channels are eligible. Visibility takes the source side below half weight
     * and the destination side from half weight onward.
     *
     * @param from starting pose, with the same eligible bone keys as the current accumulator
     * @param to target pose, with the same eligible bone keys
     * @param alpha interpolation fraction strictly between zero and one
     * @return true if the model received the optimized blend; false if the caller must fall back
     */
    public boolean tryApplyBoneBlend(Pose from, Pose to, float alpha) {
        Map<String, Blender.BoneAccum> bones = poseBlender.bones();
        int count = bones.size();
        if (!(alpha > 0f && alpha < 1f) || count == 0 || count != lastBones.size()
                || !boneChannelsOnly(from, count) || !boneChannelsOnly(to, count)
                || !lastMorphs.isEmpty() || !lastIkChains.isEmpty()
                || model.getClass() != ModelInstance.class) return false;

        SkeletonInstance skeleton = model.getSkeletonInstance();
        // Validate the whole set before interpolating. Aliases can make write order observable.
        for (String name : bones.keySet()) {
            Pose.Bone previous = from.bones().get(name);
            Pose.Bone current = to.bones().get(name);
            if (previous == null || current == null || !lastBones.contains(name)
                    || bones.get(name).base.getClass() != Transform.class
                    || previous.transform().getClass() != Transform.class
                    || current.transform().getClass() != Transform.class) return false;
            if (count > 1) {
                Bone bone = skeleton.getSkeleton().getBoneMap().get(name);
                if (bone != null && !name.equals(bone.getName())) return false;
            }
        }

        // Stage every transform before touching the skeleton. A malformed later bone can throw.
        if (boneScratch == null) boneScratch = new TransformLerp.Scratch();
        for (Map.Entry<String, Blender.BoneAccum> entry : bones.entrySet()) {
            String name = entry.getKey();
            Pose.Bone current = to.bones().get(name);
            Blender.BoneAccum accum = entry.getValue();
            TransformLerp.lerpInto(from.bones().get(name).transform(), current.transform(), alpha, accum.base, boneScratch);
            accum.mode = current.mode();
        }
        for (Map.Entry<String, Blender.BoneAccum> entry : bones.entrySet()) {
            Blender.BoneAccum accum = entry.getValue();
            applyBoneWrite(entry.getKey(), accum.base, accum.mode, skeleton);
        }
        Pose visibility = alpha < 0.5f ? from : to;
        if (!visibility.boneVisibility().isEmpty() || !lastBoneVisibility.isEmpty()) {
            poseBlender.boneVisibility().clear();
            poseBlender.applyBoneVisibility(BlendMode.BASE, visibility, null);
            flushVisibility(poseBlender, skeleton);
        }
        return true;
    }

    private static boolean boneChannelsOnly(Pose pose, int count) {
        return pose.bones().size() == count && pose.morphs().isEmpty() && pose.frames().isEmpty()
                && pose.ikEnabled().isEmpty();
    }

    private boolean noOtherResets() {
        return lastMorphs.isEmpty() && lastBoneVisibility.isEmpty() && lastIkChains.isEmpty();
    }

    /**
     * Clears the recorded bone visibility overrides on the model and forgets their keys.
     * Does not clear bone transforms, IK switches, morphs, or material frames.
     */
    public void clearBoneVisibility() {
        SkeletonInstance skeleton = model.getSkeletonInstance();
        for (String name : lastBoneVisibility) skeleton.setPoseBoneVisibility(name, null);
        lastBoneVisibility.clear();
    }

    /**
     * Shared write core: resolve the {@link Blender}'s accumulators into skeleton / morph / material
     * writes, with channel reset (channels posed last frame but absent this frame are neutralized).
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void flush(Blender blender) {
        MorphInstance morph = model.getMorph();
        SkeletonInstance skeleton = model.getSkeletonInstance();
        MaterialSetInstance materialSet = model.getMaterialInstance();

        Set<Object> morphsNow = blender.morphs().keySet();
        // morph channels posed last frame but absent this frame → neutral (value 0)
        for (Object id : lastMorphs) {
            if (!morphsNow.contains(id)) {
                morph.deactivateMorph(id);
            }
        }
        for (Map.Entry<Object, Blender.MorphAccum> entry : blender.morphs().entrySet()) {
            Blender.MorphAccum accum = entry.getValue();
            if (accum.unbounded) morph.activateWeight(entry.getKey(), accum.value());
            else morph.activateMorph(entry.getKey(), accum.value(), accum.factor());
        }

        Set<String> bonesNow = blender.bones().keySet();
        // bone channels posed last frame but absent this frame → bind pose (drop the override)
        for (String name : lastBones) {
            if (!bonesNow.contains(name)) {
                skeleton.reset(name);
            }
        }
        for (Map.Entry<String, Blender.BoneAccum> entry : blender.bones().entrySet()) {
            for (Blender.BoneWrite write : Blender.resolveBoneWrites(entry.getValue())) {
                applyBoneWrite(entry.getKey(), write.transform(), write.mode(), skeleton);
            }
        }

        flushVisibility(blender, skeleton);

        // IK switches are keyed by effective chain ID (the same ID the runtime and
        // IkTargetModule use), never by bone name; clearing restores the default enabled state.
        for (String name : lastIkChains) {
            if (!blender.ikEnabled().containsKey(name)) skeleton.clearIkEnabled(name);
        }
        lastIkChains.clear();
        blender.ikEnabled().forEach((name, value) -> {
            if (skeleton.setIkEnabled(name, value.enabled())) lastIkChains.add(name);
        });

        if (materialSet != null) {
            for (Map.Entry<Object, Blender.FrameAccum> entry : blender.frames().entrySet()) {
                int frame = entry.getValue().frame();
                if (frame < 0) {
                    continue;
                }
                Material material = materials.resolve(entry.getKey());
                if (material != null) {
                    materialSet.setCurrentMatFrame(material, frame);
                }
            }
        }

        // advance the recorded channels to this frame
        lastMorphs.clear();
        lastMorphs.addAll(morphsNow);
        lastBones.clear();
        lastBones.addAll(bonesNow);
    }

    private void flushVisibility(Blender blender, SkeletonInstance skeleton) {
        Map<String, Blender.SwitchAccum> visibility = blender.boneVisibility();
        for (String name : lastBoneVisibility) {
            if (!visibility.containsKey(name)) skeleton.setPoseBoneVisibility(name, null);
        }
        lastBoneVisibility.clear();
        visibility.forEach((name, value) -> {
            skeleton.setPoseBoneVisibility(name, value.enabled());
            lastBoneVisibility.add(name);
        });
    }

    /** Dispatch one resolved bone write by its {@link ApplyMode} onto the skeleton. */
    private static void applyBoneWrite(String name, Transform transform, ApplyMode mode, SkeletonInstance skeleton) {
        switch (mode) {
            case REPLACE -> skeleton.transform(name, transform);
            case MULTIPLY -> skeleton.mulTransform(name, transform);
            case ADD -> skeleton.offset(name, transform.getPosition());
        }
    }
}
