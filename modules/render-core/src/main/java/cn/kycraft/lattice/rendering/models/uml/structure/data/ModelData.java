package cn.kycraft.lattice.rendering.models.uml.structure.data;

public interface ModelData {

    boolean isMeshTriangles();

    /** Optional format-reader hook, run while constructing a model, before any instance exists. */
    default void configureSkeleton(cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton skeleton) {}

    /** Registers converted subsystems after the shared model has been fully initialized. */
    default void configureModel(cn.kycraft.lattice.rendering.models.uml.structure.Model model) {}

    /** Installs per-instance subsystems after its canonical skeleton and tick loop exist. */
    default void configureInstance(cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance instance) {}
}
