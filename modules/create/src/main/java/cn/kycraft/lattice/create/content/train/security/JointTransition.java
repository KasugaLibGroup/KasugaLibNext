package cn.kycraft.lattice.create.content.train.security;

import net.minecraft.resources.ResourceLocation;

/**
 * Ordered explicit indication transition. First valid level and recovery establish a baseline only.
 */
public record JointTransition(long sequence, boolean previous, boolean current)
        implements TrainSignalMessage {
    public static final ResourceLocation TYPE =
            ResourceLocation.fromNamespaceAndPath("lattice", "insulated_joint_transition");

    public JointTransition {
        if (previous == current) throw new IllegalArgumentException("Not a transition");
    }

    @Override
    public ResourceLocation type() {
        return TYPE;
    }
}
