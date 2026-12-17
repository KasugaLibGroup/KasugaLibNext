package cn.kycraft.lattice.create.registration.bogey;

import com.simibubi.create.content.trains.bogey.BogeySizes;
import cn.kycraft.lattice.create.registration.CreateRegistrationEvent;
import cn.kycraft.lattice.create.registration.CreateRegistrationStages;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.core.ResourceLocationModifiers;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * Registration for a Create bogey wheel size.
 *
 * <p>The wheel radius is validated as finite and positive. The size is committed before styles
 * that refer to it, and styles verified against the committed size during their validation
 * pass.</p>
 */
public final class BogeySizeReg extends Reg<BogeySizeReg, BogeySizes.BogeySize> {
    private final String name;
    private float wheelRadius;
    private BogeySizes.BogeySize delegate;

    /** Creates a size registration with a 1.0-block wheel radius. */
    public BogeySizeReg(String name) {
        this(name, 1.0f);
    }

    /** Creates a size registration with an explicit wheel radius. */
    public BogeySizeReg(String name, float wheelRadius) {
        this.name = Objects.requireNonNull(name, "name");
        this.wheelRadius = validateRadius(wheelRadius);
    }

    /** Changes the wheel radius for subsequent validation and commit. */
    public BogeySizeReg size(float wheelRadius) {
        this.wheelRadius = validateRadius(wheelRadius);
        return this;
    }

    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(CreateRegistrationStages.PREPARE, event -> {
            ResourceLocation id = resolveId();
            event.submit(
                    CreateRegistrationEvent.Phase.BOGEY_SIZE,
                    id,
                    this,
                    () -> validate(id),
                    () -> commit(id)
            );
        });
    }

    private void validate(ResourceLocation id) {
        if (delegate != null) {
            throw new IllegalStateException("Bogey size already committed: " + id);
        }
        if (BogeySizes.all().containsKey(id)) {
            throw new IllegalStateException("Bogey size ID is already registered: " + id);
        }
    }

    private void commit(ResourceLocation id) {
        BogeySizes.BogeySize size = new BogeySizes.BogeySize(id, wheelRadius);
        BogeySizes.register(size);
        BogeyMetadataIndex.put(size, new BogeyMetadataIndex.SizeMetadata(id, wheelRadius));
        delegate = size;
    }

    ResourceLocation resolveId() {
        ResourceLocation id = transform(
                ResourceLocationModifiers.ID,
                ResourceLocation.withDefaultNamespace(name)
        );
        return applyProperties(ResourceLocation.class, id);
    }

    private static float validateRadius(float radius) {
        if (!Float.isFinite(radius) || radius <= 0) {
            throw new IllegalArgumentException("Bogey wheel radius must be finite and positive");
        }
        return radius;
    }

    /** Returns the committed size, or fails before registration has run. */
    @Override
    public BogeySizes.BogeySize getEntry() {
        if (delegate == null) {
            throw new IllegalStateException("Bogey size has not been committed: " + name);
        }
        return delegate;
    }

    /** Returns the authored size name. */
    public String getName() {
        return name;
    }

    boolean isCommitted() {
        return delegate != null;
    }
}
