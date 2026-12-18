package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.ApplyMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;

/**
 * Data-driven pose target: inline morph weights, bone transforms and material frames.
 */
public record PoseDefinition(
        Map<String, Float> morphs,
        List<BoneDefinition> bones,
        List<FrameDefinition> frames,
        Map<String, Boolean> ikEnabled,
        Map<String, Boolean> boneVisibility
) {

    public PoseDefinition(Map<String, Float> morphs, List<BoneDefinition> bones, List<FrameDefinition> frames) {
        this(morphs, bones, frames, Map.of());
    }

    public PoseDefinition(Map<String, Float> morphs, List<BoneDefinition> bones, List<FrameDefinition> frames,
                          Map<String, Boolean> ikEnabled) {
        this(morphs, bones, frames, ikEnabled, Map.of());
    }

    public static final PoseDefinition EMPTY = new PoseDefinition(Map.of(), List.of(), List.of());

    public static final Codec<PoseDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(Codec.STRING, Codec.FLOAT).optionalFieldOf("morphs", Map.of()).forGetter(PoseDefinition::morphs),
            BoneDefinition.CODEC.listOf().optionalFieldOf("bones", List.of()).forGetter(PoseDefinition::bones),
            FrameDefinition.CODEC.listOf().optionalFieldOf("frames", List.of()).forGetter(PoseDefinition::frames),
            Codec.unboundedMap(Codec.STRING, Codec.BOOL).optionalFieldOf("ik_enabled", Map.of()).forGetter(PoseDefinition::ikEnabled),
            Codec.unboundedMap(Codec.STRING, Codec.BOOL).optionalFieldOf("bone_visibility", Map.of())
                    .forGetter(PoseDefinition::boneVisibility)
    ).apply(instance, PoseDefinition::new));

    /** Compile the same static pose for a state machine or a directly controlled model. */
    public Pose toPose() {
        Pose.Builder pose = new Pose.Builder();
        ikEnabled.forEach(pose::ikEnabled);
        boneVisibility.forEach(pose::boneVisible);
        morphs.forEach((name, value) -> pose.morph(name, value, 1f));
        for (BoneDefinition bone : bones) {
            Vector3f translate = bone.transform().translate();
            Vector3f rotate = bone.transform().rotate();
            Vector3f scale = bone.transform().scale();
            Transform transform = new Transform().translate(translate.x, translate.y, translate.z)
                    .rotate(rotate.x, rotate.y, rotate.z, true).scale(scale.x, scale.y, scale.z);
            pose.bone(bone.name(), transform, ApplyMode.byName(bone.mode()));
        }
        for (FrameDefinition frame : frames) pose.frame(frame.material(), frame.frame());
        return pose.build();
    }

    public record BoneDefinition(
            String name,
            TransformDefinition transform,
            String mode
    ) {
        public static final Codec<BoneDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("name").forGetter(BoneDefinition::name),
                TransformDefinition.CODEC.fieldOf("transform").forGetter(BoneDefinition::transform),
                Codec.STRING.optionalFieldOf("mode", "replace").forGetter(BoneDefinition::mode)
        ).apply(instance, BoneDefinition::new));
    }

    public record FrameDefinition(
            String material,
            int frame
    ) {
        public static final Codec<FrameDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("material").forGetter(FrameDefinition::material),
                Codec.INT.fieldOf("frame").forGetter(FrameDefinition::frame)
        ).apply(instance, FrameDefinition::new));
    }
}
