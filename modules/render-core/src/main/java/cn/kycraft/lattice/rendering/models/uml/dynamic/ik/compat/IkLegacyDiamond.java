package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat;

/** Two independently driven legacy branches whose endpoints meet, forming a closed diamond. */
public record IkLegacyDiamond(String name, String firstChain, String secondChain,
                              int iterations, float tolerance) {
    public IkLegacyDiamond {
        if (name == null || name.isBlank() || firstChain == null || secondChain == null
                || firstChain.equals(secondChain) || iterations < 1 || iterations > 256
                || !Float.isFinite(tolerance) || tolerance <= 0) {
            throw new IllegalArgumentException("invalid diamond constraint");
        }
    }
    public IkLegacyDiamond(String name, String firstChain, String secondChain) {
        this(name, firstChain, secondChain, 32, 1e-4f);
    }
}
