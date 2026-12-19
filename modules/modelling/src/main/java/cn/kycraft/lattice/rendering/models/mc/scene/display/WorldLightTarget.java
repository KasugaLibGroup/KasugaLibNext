package cn.kycraft.lattice.rendering.models.mc.scene.display;

import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Objects;

/**
 * A light node owned by a {@link WorldDisplayScene} or mounted directly in the world. The source's
 * position is in node-local blocks. The node transform maps those coordinates into the parent
 * frame, and scene placement maps them into world space. Edit the node on the client render thread.
 */
public final class WorldLightTarget extends WorldDisplayTarget {
    private LightSource source;

    /**
     * Creates a light node with local light settings.
     *
     * <p>The source position is relative to this display target. Parent transforms are applied
     * when the owning scene collects the light.</p>
     *
     * @param source local light settings
     * @throws NullPointerException if {@code source} is {@code null}
     */
    public WorldLightTarget(LightSource source) { this.source = Objects.requireNonNull(source); }

    /**
     * Returns the current immutable local light settings.
     *
     * @return this node's settings in its local coordinates
     */
    public LightSource source() { return source; }

    /**
     * Replaces the local light settings.
     *
     * @param value new settings
     * @return this target
     * @throws IllegalStateException if this target has been closed
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public WorldLightTarget source(LightSource value) { requireOpen(); source = Objects.requireNonNull(value); return this; }

    /**
     * Sets the light origin in this target's local coordinates.
     *
     * @param value finite target-local position in blocks
     * @return this target
     * @throws IllegalStateException if this target has been closed
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the position is non-finite
     */
    public WorldLightTarget position(Vec3 value) {
        return source(source.toBuilder().position(value.x, value.y, value.z).build());
    }

    /**
     * Translates the light by an offset in this target's local coordinates.
     *
     * @param x node-local X offset in blocks
     * @param y node-local Y offset in blocks
     * @param z node-local Z offset in blocks
     * @return this target
     * @throws IllegalStateException if this target has been closed
     * @throws IllegalArgumentException if the resulting position is non-finite
     */
    public WorldLightTarget moveBy(double x, double y, double z) {
        return source(source.toBuilder().position(source.x() + x, source.y() + y, source.z() + z).build());
    }

    /** Returns {@code null}; a light node has no model geometry of its own. */
    @Override protected Snapshot contentSnapshot(LayerLayout layout, float partialTick) { return null; }

    /** Returns this light in the target's local coordinate frame. */
    @Override protected List<Light> contentLights() { return List.of(new Light(this, source, new Matrix4f())); }

    /** Releases resources owned by this node; currently there are none. */
    @Override protected void closeContent() {}
}
