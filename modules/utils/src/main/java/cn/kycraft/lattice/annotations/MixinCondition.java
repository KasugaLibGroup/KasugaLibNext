package cn.kycraft.lattice.annotations;

@FunctionalInterface
public interface MixinCondition {
    public boolean shouldEnableMixin();
}
