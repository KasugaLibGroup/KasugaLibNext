package cn.kycraft.lattice.rendering.models.mc.dynamic;

import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.ModelTickLoopModule;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import net.minecraft.client.multiplayer.ClientLevel;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Installs bone-attached lights on a Minecraft client model instance. The model's post-physics
 * tick samples each anchor and updates a level-scoped world light. Destroying the model's tick
 * module removes its lights.
 */
public final class ModelLightRuntime {
    /** Tick-loop key for the model instance's light module. */
    public static final String MODULE_ID = "lattice:model_lights";
    private static final Map<LightModule, Boolean> MODULES = new WeakHashMap<>();

    private ModelLightRuntime() {}

    /**
     * Installs the light module before the instance starts ticking. Repeated installation
     * keeps the existing module, and a component set without lights requires no module.
     *
     * @param instance instance whose post-physics pose will drive the lights
     * @param components component definitions to snapshot into the module
     */
    public static void install(ModelInstance instance, ModelComponents components) {
        if (components.lights().isEmpty() || module(instance) != null) return;
        LightModule module = new LightModule(components.lights());
        instance.getTickLoop().addPostPhysics(MODULE_ID, module);
        synchronized (MODULES) { MODULES.put(module, true); }
    }

    /**
     * Looks up the instance's installed light module.
     *
     * @param instance model instance to query
     * @return the module, or {@code null} if none is installed
     */
    public static LightModule module(ModelInstance instance) { return instance.getTickLoop().module(MODULE_ID, LightModule.class); }
    /**
     * Binds the installed module to the current client source level so subsequent ticks can
     * mount its lights. Call when the model is registered in the world.
     *
     * @param instance model instance to enable
     */
    public static void register(ModelInstance instance) {
        LightModule module = module(instance);
        if (module != null) module.enable(MinecraftWorldViews.sourceLevel());
    }
    /**
     * Removes the instance's active lights and leaves the module available for later registration.
     *
     * @param instance model instance to disable
     */
    public static void unregister(ModelInstance instance) {
        LightModule module = module(instance);
        if (module != null) module.disable();
    }
    /** Disables all tracked model light modules and removes their lights on client world teardown. */
    public static void clearWorldState() {
        List<LightModule> modules;
        synchronized (MODULES) { modules = new ArrayList<>(MODULES.keySet()); }
        for (LightModule module : modules) module.disable();
    }

    /**
     * Samples a definition using the skeleton's currently published anchor pose. This can be
     * used independently of the world effect pipeline for authoring previews.
     *
     * @param skeleton skeleton supplying the pose and world origin
     * @param definition light settings in anchor-local coordinates
     * @return a world light frame, or {@code null} when the anchor is unavailable or non-finite
     */
    public static LightFrame frame(SkeletonInstance skeleton, ModelComponents.LightDefinition definition) {
        Vector3d origin = skeleton.getWorldOrigin();
        Transform local = skeleton.anchorTransformRelative(definition.anchorName(), origin);
        if (local == null || !local.transform().isFinite()) return null;
        return new LightFrame(definition.source(), new Matrix4d().translation(origin)
                .mul(new Matrix4d(local.transform())));
    }

    /** Owns the runtime light handles for one model instance. */
    public static final class LightModule implements ModelTickLoopModule {
        private final List<ModelComponents.LightDefinition> definitions;
        private final List<EffectHandle<WorldLight>> handles;
        private ClientLevel level;
        private boolean closed;

        private LightModule(List<ModelComponents.LightDefinition> definitions) {
            this.definitions = List.copyOf(definitions);
            handles = new ArrayList<>();
            for (int index = 0; index < definitions.size(); index++) handles.add(null);
        }

        /** @return whether the owning model tick loop has destroyed this module */
        public synchronized boolean closed() { return closed; }
        /**
         * Binds an open module to a level for subsequent model ticks. Call {@link #disable()}
         * before switching levels to release the previous level's handles.
         *
         * @param value client level to bind; {@code null} suspends frame updates
         */
        public synchronized void enable(ClientLevel value) { if (!closed) level = value; }
        /** Unbinds the level and removes all current light handles. */
        public synchronized void disable() {
            level = null;
            for (int index = 0; index < handles.size(); index++) remove(index);
        }
        private void remove(int index) {
            EffectHandle<WorldLight> handle = handles.set(index, null);
            if (handle != null) handle.remove();
        }

        @Override public synchronized void tick(Model model, PendingTransform[] transforms, ModelTickLoop loop, float deltaTime) {
            if (closed || level == null) return;
            for (int index = 0; index < definitions.size(); index++) {
                ModelComponents.LightDefinition definition = definitions.get(index);
                LightFrame frame = definition.enabled() ? frame(loop.getInstance().getSkeletonInstance(), definition) : null;
                if (frame == null) { remove(index); continue; }
                EffectHandle<WorldLight> handle = handles.get(index);
                if (handle == null || !handle.isActive()) {
                    handle = WorldLights.spawn(level, definition.source());
                    handles.set(index, handle);
                }
                handle.effect().frame(frame);
            }
        }

        @Override public synchronized void destroy(Model model) {
            closed = true;
            disable();
            synchronized (MODULES) { MODULES.remove(this); }
        }
    }
}
