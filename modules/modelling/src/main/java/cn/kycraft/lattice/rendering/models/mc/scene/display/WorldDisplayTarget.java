package cn.kycraft.lattice.rendering.models.mc.scene.display;

import cn.kycraft.lattice.rendering.models.mc.scene.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.*;
import net.minecraft.client.gui.components.Renderable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import java.util.*;

/**
 * Client-thread owner of a display subtree: model, UI and proxy controllers share one lifecycle.
 *
 * <p>Snapshots never advance time. A host ticks only the root; children use the same tick identity.
 */
public abstract class WorldDisplayTarget implements MinecraftModelSource {
    /**
     * A light source attached to a node in this display tree.
     *
     * @param target node that owns the light
     * @param source immutable light settings in the node's local coordinates
     * @param transform node-local transform relative to this display target
     */
    public record Light(WorldLightTarget target, cn.kycraft.lattice.rendering.lighting.LightSource source, Matrix4f transform) {
        /**
         * Validates the placement and stores a copy of its transform.
         *
         * @param target node that owns the light
         * @param source immutable light settings in the node's local coordinates
         * @param transform node-local transform relative to this display target
         * @throws NullPointerException if any argument is {@code null}
         */
        public Light { Objects.requireNonNull(target); Objects.requireNonNull(source); transform = new Matrix4f(transform); }

        /**
         * Returns a copy so callers cannot mutate the stored placement.
         *
         * @return a mutable copy of the transform
         */
        @Override public Matrix4f transform() { return new Matrix4f(transform); }
    }

    /**
     * A weather-filter volume attached to a node in this display tree.
     *
     * @param target node that owns the filter
     * @param volume filter settings in the node's local coordinates
     * @param transform node-local transform relative to this display target
     */
    public record WeatherFilter(WorldWeatherFilterTarget target, cn.kycraft.lattice.rendering.weather.WeatherFilterVolume volume, Matrix4f transform) {
        /**
         * Validates the placement and stores a copy of its transform.
         *
         * @param target node that owns the filter
         * @param volume filter settings in the node's local coordinates
         * @param transform node-local transform relative to this display target
         * @throws NullPointerException if any argument is {@code null}
         */
        public WeatherFilter { Objects.requireNonNull(target); Objects.requireNonNull(volume); transform = new Matrix4f(transform); }

        /**
         * Returns a copy so callers cannot mutate the stored placement.
         *
         * @return a mutable copy of the transform
         */
        @Override public Matrix4f transform() { return new Matrix4f(transform); }
    }

    /**
     * A UI renderable attached to a node in this display tree.
     *
     * @param view renderable to draw
     * @param transform local transform relative to this display target
     */
    public record Panel(Renderable view, Matrix4f transform) {
        /**
         * Stores a copy of the panel transform.
         *
         * @param view renderable to draw
         * @param transform local transform relative to this display target
         * @throws NullPointerException if either argument is {@code null}
         */
        public Panel { Objects.requireNonNull(view); transform = new Matrix4f(transform); }

        /**
         * Returns a copy so callers cannot mutate the stored placement.
         *
         * @return a mutable copy of the transform
         */
        @Override public Matrix4f transform() { return new Matrix4f(transform); }
    }
    private Matrix4f transform = new Matrix4f();
    private boolean visible = true;
    private boolean closed;
    private Object owner;
    private Long lastTick;
    private final List<RuntimeController<Void>> controllers = new ArrayList<>();
    private ProxySession<WorldDisplayTarget, Void, Void, Runnable, Float> proxy;

    /** Creates a visible target with an identity transform and no owner. */
    public WorldDisplayTarget() {}

    /**
     * Replaces this target's local transform.
     *
     * @param value finite, affine, invertible transform relative to the parent
     * @return this target
     * @throws IllegalArgumentException if the transform is non-finite, non-affine or singular
     * @throws IllegalStateException if this target is closed
     */
    public final WorldDisplayTarget transform(Matrix4fc value) {
        if (!value.isFinite() || !value.isAffine() || value.determinant() == 0) throw new IllegalArgumentException("Invalid display transform");
        requireOpen(); transform = new Matrix4f(value); return this;
    }
    /**
     * Returns a copy of this target's local transform.
     *
     * @return mutable copy of the local transform
     */
    public final Matrix4f transform() { return new Matrix4f(transform); }

    /**
     * Sets whether this target subtree participates in snapshots and placement sampling.
     *
     * @param value {@code true} to make the subtree visible
     * @return this target
     * @throws IllegalStateException if this target is closed
     */
    public final WorldDisplayTarget visible(boolean value) { requireOpen(); visible = value; return this; }

    /**
     * Checks whether this target is visible and open.
     *
     * @return {@code true} when visible and not closed
     */
    public final boolean visible() { return visible && !closed; }

    /**
     * Checks whether this target has been closed.
     *
     * @return {@code true} after {@link #close()} has been called
     */
    public final boolean isClosed() { return closed; }

    /**
     * Throws when an operation requires an open target.
     *
     * @throws IllegalStateException if this target is closed
     */
    protected final void requireOpen() { if (closed) throw new IllegalStateException("Display is closed"); }

    /**
     * Assigns this target to an owning scene, mount or parent target.
     *
     * @param nextOwner non-null owner
     * @throws IllegalArgumentException if ownership would create a target cycle
     * @throws IllegalStateException if this target is closed or already owned
     * @throws NullPointerException if {@code nextOwner} is {@code null}
     */
    public final void claim(Object nextOwner) {
        requireOpen(); Objects.requireNonNull(nextOwner);
        for(Object node=nextOwner; node instanceof WorldDisplayTarget target; node=target.owner)
            if(target==this)throw new IllegalArgumentException("Display ownership cycle");
        if (owner != null) throw new IllegalStateException("Display already has an owner");
        owner = nextOwner;
    }
    /**
     * Returns the current owner.
     *
     * @return owner, or {@code null} before this target is claimed
     */
    protected final Object owner() { return owner; }

    /**
     * Checks whether the root of this target tree is owned by an external host.
     *
     * @return {@code true} when the root has an owner outside this target tree
     */
    public final boolean isHosted() {
        WorldDisplayTarget root=this;
        while(root.owner instanceof WorldDisplayTarget parent)root=parent;
        return root.owner!=null;
    }

    /**
     * Adds a model or FSM controller before the first proxy session is created.
     *
     * <p>All controllers participate in the shared scope transaction and rollback protocol.</p>
     *
     * @param controller controller to evaluate on each logical step
     * @return this target
     * @throws IllegalStateException if this target is closed or its proxy session already exists
     * @throws NullPointerException if {@code controller} is {@code null}
     */
    public final WorldDisplayTarget controller(RuntimeController<Void> controller) {
        requireOpen(); if (proxy != null) throw new IllegalStateException("Controllers are fixed after attachment");
        controllers.add(Objects.requireNonNull(controller)); return this;
    }
    /**
     * Returns the lazily created proxy session that coordinates this target's controllers.
     *
     * @return this target's proxy session
     * @throws IllegalStateException if this target is closed before the session is created
     */
    public final ProxySession<WorldDisplayTarget, Void, Void, Runnable, Float> proxySession() {
        if (proxy == null) {
            requireOpen();
            var runtime = new ProxyRuntime();
            RuntimeController<Void> composite = new RuntimeController<>() {
                @Override public ControllerCheckpoint beginStep() {
                    var checkpoints = new ArrayList<ControllerCheckpoint>();
                    try { for (var c : controllers) checkpoints.add(c.beginStep()); }
                    catch (RuntimeException e) {
                        for (int i=checkpoints.size()-1;i>=0;i--) try { checkpoints.get(i).rollback(); } catch(RuntimeException cleanup) { e.addSuppressed(cleanup); }
                        throw e;
                    }
                    return new ControllerCheckpoint() {
                        @Override public void rollback() { for(int i=checkpoints.size()-1;i>=0;i--) checkpoints.get(i).rollback(); }
                        @Override public void commit() { for(var checkpoint:checkpoints) checkpoint.commit(); }
                    };
                }
                @Override public ControlFrame<Void> evaluate(ControlEvaluationRequest<Void> request) {
                    var commands = new ArrayList<PlaybackCommand>(); var events = new ArrayList<ControlEvent>();
                    for (var c : controllers) {
                        var frame=c.evaluate(request); commands.addAll(frame.commands()); events.addAll(frame.events());
                    }
                    return new ControlFrame<>(null, commands, events);
                }
            };
            var port = new ProxyControllerPort<Void,Void>() {
                @Override public void prepare(Void input) {}
                @Override public RuntimeController<Void> controller() { return composite; }
                @Override public Void output() { return null; }
            };
            var definition = new ProxyDefinition<WorldDisplayTarget,Void,Void,Runnable,Float>(
                    ProxyKey.external("lattice","world_display"), target -> ProxyComposition.of(
                    LogicalStepPolicy.fixed(.05, 200), ignored -> null, port, (ignored, output) -> {},
                    (ignored, command) -> command.run(), ProxyVisualPort.none(), List.of()));
            runtime.register(definition);
            proxy = runtime.attach(definition, this, ProxyAttachToken.random()).orElseThrow();
        }
        return proxy;
    }
    /**
     * Advances this target once for the supplied tick identity.
     *
     * <p>Repeated calls with the same tick value and calls after close are ignored. Child targets
     * are advanced after this target's proxy transaction commits.</p>
     *
     * @param tick identity shared by all targets advanced in the same game tick
     * @param deltaSeconds elapsed time in seconds
     * @throws IllegalArgumentException if {@code deltaSeconds} is negative or non-finite
     */
    public final void tick(long tick, double deltaSeconds) {
        if (!Double.isFinite(deltaSeconds) || deltaSeconds < 0) throw new IllegalArgumentException("Invalid display time step");
        if (closed || Objects.equals(lastTick, tick)) return;
        var outcome = proxySession().tick(tick, deltaSeconds);
        if (outcome.aborted()) throw outcome.failure();
        lastTick=tick; tickChildren(tick,deltaSeconds);
    }
    /**
     * Advances child targets after this target's logical step commits.
     *
     * @param tick identity of the current game tick
     * @param deltaSeconds elapsed time in seconds
     */
    protected void tickChildren(long tick, double deltaSeconds) {}

    /**
     * Builds the model snapshot owned by this target.
     *
     * @param layout layer layout requested by the viewer
     * @param partialTick interpolation fraction for the current render frame
     * @return model snapshot, or {@code null} when this target has no model geometry
     */
    protected abstract Snapshot contentSnapshot(LayerLayout layout, float partialTick);

    /**
     * Supplies UI panels owned directly by this target.
     *
     * @return directly owned panels, or an empty list
     */
    protected List<Panel> contentPanels() { return List.of(); }
    /**
     * Supplies light placements owned directly by this target.
     *
     * <p>Overrides return local placements; {@link #lights()} composes this target's transform.</p>
     *
     * @return directly owned light placements, or an empty list
     */
    protected List<Light> contentLights() { return List.of(); }
    /**
     * Supplies weather-filter placements owned directly by this target.
     *
     * @return directly owned filter placements, or an empty list
     */
    protected List<WeatherFilter> contentWeatherFilters() { return List.of(); }
    /**
     * Returns the visible light placements after composing this target's transform.
     *
     * <p>The returned list and placement matrices are detached snapshots. Sampling does not
     * advance controllers or scene time; a hidden or closed target returns an empty list.</p>
     *
     * @return immutable snapshot of this subtree's local light placements
     */
    public final List<Light> lights() {
        if (!visible()) return List.of();
        List<Light> result = new ArrayList<>();
        for (Light light : contentLights()) {
            result.add(new Light(light.target(), light.source(), new Matrix4f(transform).mul(light.transform())));
        }
        return List.copyOf(result);
    }
    /**
     * Returns visible weather-filter placements after composing this target's transform.
     *
     * <p>Sampling does not advance controllers or scene time. A hidden or closed target returns
     * an empty list.</p>
     *
     * @return immutable snapshot of the subtree's local filter placements
     */
    public final List<WeatherFilter> weatherFilters() {
        if (!visible()) return List.of();
        List<WeatherFilter> result = new ArrayList<>();
        for (WeatherFilter filter : contentWeatherFilters()) {
            result.add(new WeatherFilter(filter.target(), filter.volume(), new Matrix4f(transform).mul(filter.transform())));
        }
        return List.copyOf(result);
    }
    /** Releases resources owned by the concrete target when it is closed. */
    protected abstract void closeContent();

    @Override public final Snapshot snapshot(LayerLayout layout, float partialTick) {
        if (!visible()) return null;
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("Invalid partial tick");
        var frame=contentSnapshot(layout,partialTick);
        return frame == null ? null : placed(frame,transform,"");
    }
    /**
     * Returns visible UI panels after composing this target's transform.
     *
     * @return immutable snapshot of the subtree's panel placements
     */
    public final List<Panel> panels() {
        if (!visible()) return List.of();
        return contentPanels().stream().map(p -> new Panel(p.view(),new Matrix4f(transform).mul(p.transform()))).toList();
    }
    /**
     * Creates a borrowed model view over this target.
     *
     * <p>Closing a viewer that uses this view does not close the mounted target.</p>
     *
     * @return a model-source adapter that delegates to this target
     */
    public final MinecraftModelSource borrowedSource() {
        return new MinecraftModelSource() {
            @Override public Snapshot snapshot(LayerLayout layout,float partial) { return WorldDisplayTarget.this.snapshot(layout,partial); }
            @Override public List<Integer> layerCoordinates(LayerLayout.Axis axis) { return WorldDisplayTarget.this.layerCoordinates(axis); }
            @Override public Map<Integer,Map<net.minecraft.resources.ResourceLocation,Integer>> blockStatistics(LayerLayout.Axis axis) { return WorldDisplayTarget.this.blockStatistics(axis); }
        };
    }
    /**
     * Applies a placement transform and identifier prefix to every part in a snapshot.
     *
     * @param frame snapshot to place
     * @param matrix finite placement matrix
     * @param prefix prefix added to each part identifier
     * @return a snapshot with transformed bounds, rendering and picking
     */
    public static Snapshot placed(Snapshot frame, Matrix4fc matrix, String prefix) {
        var placement=new Matrix4f(matrix);
        return new Snapshot(frame.bounds().transform(placement),frame.parts().stream().map(p -> new Part(
                prefix+p.id(),p.layer(),p.bounds().transform(placement),context -> {
                    context.pose().pushPose();
                    try { context.pose().mulPose(placement); p.renderer().render(context); }
                    finally { context.pose().popPose(); }
                },MinecraftModelSource.placedPicker(placement,p.picker()))).toList());
    }
    @Override public final void close() {
        if(closed) return; closed=true;
        try { if(proxy != null) proxy.close(); }
        finally { closeContent(); }
    }
}
