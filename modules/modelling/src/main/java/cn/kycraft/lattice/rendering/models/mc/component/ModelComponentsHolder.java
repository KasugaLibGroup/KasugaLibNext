package cn.kycraft.lattice.rendering.models.mc.component;

/** Model data that carries the immutable Lattice extension parsed from a resource. */
public interface ModelComponentsHolder extends cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData {
    ModelComponents components();

    @Override
    default void configureInstance(cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance instance) {
        var definition = components();
        if (definition != null && !definition.emitters().isEmpty())
            cn.kycraft.lattice.rendering.models.mc.dynamic.ModelParticleRuntime.install(instance, definition);
        if (definition != null && !definition.lights().isEmpty())
            cn.kycraft.lattice.rendering.models.mc.dynamic.ModelLightRuntime.install(instance, definition);
    }
}
