package cn.kycraft.lattice.create.registration.track;

import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockItem;
import com.simibubi.create.content.trains.track.TrackMaterial;
import cn.kycraft.lattice.create.registration.CreateClientBridge;
import cn.kycraft.lattice.create.registration.CreateRegistrationStages;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.core.ScopeHelper;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import lombok.Getter;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Registration bundle for a Create track: a {@link TrackBlock}, its matching
 * {@link TrackBlockItem} and the referenced {@link TrackMaterialReg}.
 *
 * <p>The block and item are registered as child {@link Reg} nodes so block properties, item
 * properties and the created material are resolved in the dependency-ordered Create
 * registration pass.</p>
 *
 * @param <T> the track-block type
 */
public final class TrackReg<T extends TrackBlock> extends Reg<TrackReg<T>, T> {
    /** Creates the concrete track block from properties and the resolved material. */
    @FunctionalInterface
    public interface TrackBlockFactory<T extends TrackBlock> {
        T create(BlockBehaviour.Properties properties, TrackMaterial material);
    }

    private final TrackMaterialReg material;
    @Getter
    private final BlockReg<T> blockReg;
    @Getter
    private final ItemReg<TrackBlockItem> itemReg;
    private CreateClientBridge clientBridge = CreateClientBridge.noop();

    /** Creates a track registration bound to {@code material}. */
    public TrackReg(String name, TrackMaterialReg material, TrackBlockFactory<T> factory) {
        this.material = Objects.requireNonNull(material, "material");
        Objects.requireNonNull(factory, "factory");

        this.blockReg = new BlockReg<>(name, ignored -> properties -> {
            return factory.create(properties, material.getEntry());
        });
        this.blockReg.onRegistered(block -> clientBridge.trackBlockCreated(block));
        this.itemReg = new ItemReg<>(name, item -> properties ->
                new TrackBlockItem(item.transform(BlockReg.SCOPE, null), properties));

        configure(ScopeHelper.effect(BlockReg.SCOPE, blockReg::getEntry));
        blockReg.setParent(this);
        itemReg.setParent(this);
    }

    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(CreateRegistrationStages.PREPARE, event -> clientBridge = event.clientBridge());
    }

    /** Adds a modifier to the track block's {@link BlockBehaviour.Properties}. */
    public TrackReg<T> withBlockProperties(UnaryOperator<BlockBehaviour.Properties> modifier) {
        withProperty(BlockBehaviour.Properties.class, modifier);
        return this;
    }

    /** Adds a modifier to the track item's {@link Item.Properties}. */
    public TrackReg<T> withItemProperties(UnaryOperator<Item.Properties> modifier) {
        withProperty(Item.Properties.class, modifier);
        return this;
    }

    /** Returns the material registration used by this track. */
    public TrackMaterialReg getMaterialReg() {
        return material;
    }

    /** Returns the registered track block. */
    @Override
    public T getEntry() {
        return blockReg.getEntry();
    }

    /** Returns the registered track block item. */
    public TrackBlockItem getItem() {
        return itemReg.getEntry();
    }
}
