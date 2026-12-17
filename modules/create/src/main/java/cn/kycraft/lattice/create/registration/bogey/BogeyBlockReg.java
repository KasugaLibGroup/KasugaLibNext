package cn.kycraft.lattice.create.registration.bogey;

import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.bogey.BogeySizes;
import cn.kycraft.lattice.create.registration.CreateRegistrationEvent;
import cn.kycraft.lattice.create.registration.CreateRegistrationStages;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import lombok.Getter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Registration for a Create bogey block bound to one {@link BogeySizeReg}.
 *
 * <p>The size must be registered (or registered earlier in the same ordered pass). Block
 * properties are inherited through the wrapped {@link BlockReg}.</p>
 *
 * @param <T> the bogey-block type
 */
public final class BogeyBlockReg<T extends AbstractBogeyBlock<?>> extends Reg<BogeyBlockReg<T>, T> {
    /** Creates the concrete bogey block from properties and its resolved size. */
    @FunctionalInterface
    public interface BogeyBlockFactory<T extends AbstractBogeyBlock<?>> {
        T create(BlockBehaviour.Properties properties, BogeySizes.BogeySize size);
    }

    private final BogeySizeReg size;
    @Getter
    private final BlockReg<T> blockReg;

    /** Creates a bogey-block registration for {@code size}. */
    public BogeyBlockReg(String name, BogeySizeReg size, BogeyBlockFactory<T> factory) {
        this.size = Objects.requireNonNull(size, "size");
        Objects.requireNonNull(factory, "factory");
        this.blockReg = new BlockReg<>(name, ignored -> properties -> factory.create(properties, size.getEntry()));
        this.blockReg.setParent(this);
    }

    /** Adds a modifier to the bogey block's {@link BlockBehaviour.Properties}. */
    public BogeyBlockReg<T> withBlockProperties(UnaryOperator<BlockBehaviour.Properties> modifier) {
        withProperty(BlockBehaviour.Properties.class, modifier);
        return this;
    }

    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(CreateRegistrationStages.PREPARE, event -> {
            ResourceLocation id = blockReg.resolveId();
            event.submit(
                    CreateRegistrationEvent.Phase.BOGEY_BLOCK,
                    id,
                    this,
                    () -> validate(event, id),
                    () -> { }
            );
        });
    }

    private void validate(CreateRegistrationEvent event, ResourceLocation id) {
        if (!size.isCommitted()
                && !event.contains(CreateRegistrationEvent.Phase.BOGEY_SIZE, size.resolveId(), size)) {
            throw new IllegalStateException("Bogey block " + id + " refers to an unregistered size");
        }
    }

    /** Returns the size registration this block uses. */
    public BogeySizeReg getSizeReg() {
        return size;
    }

    ResourceLocation resolveId() {
        return blockReg.resolveId();
    }

    boolean isRegistered() {
        return blockReg.getResourceLocation() != null;
    }

    @Override
    public T getEntry() {
        return blockReg.getEntry();
    }
}
