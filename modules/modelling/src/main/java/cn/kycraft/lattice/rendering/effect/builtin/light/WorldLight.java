package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.effect.RenderEffect;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import org.joml.Matrix4d;
import org.joml.Vector3d;

/**
 * Level-scoped light instance managed by {@link WorldLights}.
 *
 * <p>The current {@link LightFrame} is immutable and safely published, so moving or animating
 * the light replaces a complete frame instead of exposing mutable transform state.</p>
 */
public final class WorldLight implements RenderEffect, AutoCloseable {
    private final ClientLevel level;
    private volatile LightFrame frame;
    private volatile boolean closed;

    /**
     * Creates a light tied to one client level.
     *
     * @param level level whose lifetime owns this effect
     * @param source light settings in world coordinates
     * @throws NullPointerException if {@code level} or {@code source} is {@code null}
     */
    public WorldLight(ClientLevel level, LightSource source) {
        this.level = Objects.requireNonNull(level, "level");
        this.frame = LightFrame.world(source);
    }

    /**
     * Returns the current immutable light settings.
     *
     * @return current settings
     */
    public LightSource source() { return frame.source(); }

    /**
     * Replaces the light settings while preserving the current transform.
     *
     * @param value new immutable settings
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public void source(LightSource value) { frame = new LightFrame(value, frame.transform()); }

    /**
     * Returns the current immutable light frame.
     *
     * @return current placement and settings
     */
    public LightFrame frame() { return frame; }

    /**
     * Replaces the complete light frame.
     *
     * @param value new frame
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public void frame(LightFrame value) { frame = Objects.requireNonNull(value, "frame"); }

    /**
     * Moves the transformed light origin to an absolute world-space position.
     *
     * @param x target world-space X coordinate
     * @param y target world-space Y coordinate
     * @param z target world-space Z coordinate
     */
    public void moveTo(double x, double y, double z) {
        Vector3d position = frame.position();
        moveBy(x - position.x, y - position.y, z - position.z);
    }
    /**
     * Applies a world-space translation to the current frame.
     *
     * @param x translation along world X
     * @param y translation along world Y
     * @param z translation along world Z
     */
    public void moveBy(double x, double y, double z) {
        LightFrame current = frame;
        Matrix4d translated = new Matrix4d().translation(x, y, z).mul(current.transform());
        frame = new LightFrame(current.source(), translated);
    }
    /**
     * Closes this light when the owning level is no longer current.
     *
     * @param currentLevel level currently being ticked
     */
    @Override public void tick(ClientLevel currentLevel) { if (currentLevel != level) close(); }

    /** @return {@code true} until this light is closed or its level changes */
    @Override public boolean isAlive() { return !closed; }

    /**
     * Tests level ownership, nonzero intensity and the shared effect visibility rules.
     *
     * @param context current world-render context
     * @param partialTick render interpolation fraction; visibility is evaluated from the current frame
     * @return whether this light should participate in the current world view
     */
    @Override public boolean isVisible(WorldRenderPipelineContext context, float partialTick) {
        boolean sameWorld = context.level() == level || (MinecraftWorldViews.sourceLevel() == level
                && context.level().dimension().equals(level.dimension()));
        return sameWorld && source().intensity() > 0 && RenderEffect.super.isVisible(context, partialTick);
    }

    /**
     * Returns the current world-space origin.
     *
     * @param partialTick render interpolation fraction, currently unused
     * @return light origin in Minecraft world coordinates
     */
    @Override public Vec3 position(float partialTick) {
        Vector3d position = frame.position();
        return new Vec3(position.x, position.y, position.z);
    }

    /**
     * Returns a conservative axis-aligned bound enclosing the transformed light influence.
     *
     * @param partialTick render interpolation fraction, currently unused
     * @return enclosing world-space bounds
     */
    @Override public AABB bounds(float partialTick) {
        LightFrame current = frame;
        Vector3d position = current.position();
        double radius = current.source().boundsRadius() * current.rangeScale();
        return new AABB(position.x - radius, position.y - radius, position.z - radius,
                position.x + radius, position.y + radius, position.z + radius);
    }

    /** Marks this effect closed; repeated calls are safe. */
    @Override public void close() { closed = true; }
}
