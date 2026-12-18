package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/** Six-axis authorization. An absent rotation channel has no active rotation axes. */
public record JointDofLimits(RotationDofLimits rotation, TranslationDofLimits translation) {
    public JointDofLimits {
        if (rotation == null && translation == null) {
            throw new IllegalArgumentException("dof requires rotation or translation");
        }
    }
}
