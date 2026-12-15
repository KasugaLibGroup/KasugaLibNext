package cn.kycraft.lattice.rendering.effect.post.graph;

@FunctionalInterface
public interface PostProcessGraphPass {
    void execute(PostProcessGraphContext context);
}
