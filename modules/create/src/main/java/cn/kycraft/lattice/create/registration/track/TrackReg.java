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

public final class TrackReg<T extends TrackBlock> extends Reg<TrackReg<T>, T> {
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

    public TrackReg<T> withBlockProperties(UnaryOperator<BlockBehaviour.Properties> modifier) {
        withProperty(BlockBehaviour.Properties.class, modifier);
        return this;
    }

    public TrackReg<T> withItemProperties(UnaryOperator<Item.Properties> modifier) {
        withProperty(Item.Properties.class, modifier);
        return this;
    }

    public TrackMaterialReg getMaterialReg() {
        return material;
    }

    @Override
    public T getEntry() {
        return blockReg.getEntry();
    }

    public TrackBlockItem getItem() {
        return itemReg.getEntry();
    }
}
