package cn.kycraft.lattice.rendering.effect.post;

@FunctionalInterface
public interface PostProcessPass {
    void process(PostProcessContext context);
}
