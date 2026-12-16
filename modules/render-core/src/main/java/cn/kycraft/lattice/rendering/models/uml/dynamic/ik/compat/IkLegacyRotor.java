package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

/** Legacy cone rotor; angle is the half-angle in radians. */
public record IkLegacyRotor(float angle) implements IkLegacyJoint {
    public IkLegacyRotor {
        if (!Float.isFinite(angle) || angle < 0 || angle > (float) Math.PI) {
            throw new IllegalArgumentException("rotor angle must be within [0, pi]");
        }
    }
}
