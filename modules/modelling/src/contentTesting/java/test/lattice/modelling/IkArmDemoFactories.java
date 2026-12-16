package test.lattice.modelling;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.FsmRegistries;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVar;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.Collection;
import java.util.function.Function;
import java.util.function.Supplier;

/** Data-driven registration for the IK arm demo block ({@code lattice:ik_arm_demo}). */
@Context
public class IkArmDemoFactories {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final ResourceLocation BLOCK_ID =
            ResourceLocation.fromNamespaceAndPath("lattice", "ik_arm_demo");
    public static final ResourceLocation BE_ID =
            ResourceLocation.fromNamespaceAndPath("lattice", "ik_arm_demo_be");
    public static final String BLOCK_TYPE = "ik_arm_block";
    public static final String BE_TYPE = "ik_arm_be";

    public static final String DEFAULT_MODEL = "lattice:models/components/ik_arm.bbmodel";
    public static final String DEFAULT_CHAIN = "arm";
    public static final Id DEFAULT_STATE_MACHINE =
            Id.fromNamespaceAndPath("lattice", "ik_arm_demo");

    /** Tick-scoped trigger that advances the arm machine one pose along its cycle. */
    public static final StateVar<Boolean> NEXT =
            StateVar.trigger(Id.fromNamespaceAndPath("lattice", "ik_arm/next"));

    @PostConstruct
    public void init() {
        FsmRegistries.GLOBAL.vars().register(NEXT);
        FactoryRegistry.register(BLOCK_TYPE, (id, params) -> blockWithItem(id,
                props -> new IkArmBlock(props, () -> BuiltInRegistries.BLOCK_ENTITY_TYPE.get(BE_ID))), true);
        FactoryRegistry.registerBlockEntity(BE_TYPE, IkArmDemoFactories::createIkArmBeReg);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Block> Reg<?, Block> blockWithItem(
            String id, Function<BlockBehaviour.Properties, T> blockSupplier) {
        return (Reg<?, Block>) (Reg<?, ?>) BlockReg.of(id, blockSupplier)
                .withDefaultBlockItem(id);
    }

    private static Reg<?, ?> createIkArmBeReg(String id, Supplier<Block[]> validBlocks, @Nullable JsonObject params) {
        ResourceLocation model = readResourceLocation(params, "model");
        if (model == null) {
            model = ResourceLocation.tryParse(DEFAULT_MODEL);
            if (params != null && params.has("model")) {
                LOGGER.warn("[ik_arm_be] '{}' has an invalid 'model' param; falling back to {}", id, DEFAULT_MODEL);
            }
        }
        String chain = readString(params, "chain");
        if (chain == null || chain.isBlank()) {
            chain = DEFAULT_CHAIN;
            if (params != null && params.has("chain")) {
                LOGGER.warn("[ik_arm_be] '{}' has an invalid 'chain' param; falling back to '{}'", id, DEFAULT_CHAIN);
            }
        }
        Id stateMachine = readStateMachine(params, id);
        ResourceLocation finalModel = model;
        String finalChain = chain;
        BlockEntityReg<IkArmBlockEntity> reg = new BlockEntityReg<>(id,
                r -> (pos, state) -> new IkArmBlockEntity(
                        r.getEntry(), pos, state, finalModel, finalChain, stateMachine));
        reg.withProperty(Collection.class,
                col -> { col.addAll(Arrays.asList(validBlocks.get())); return col; });
        return reg;
    }

    private static Id readStateMachine(@Nullable JsonObject params, String id) {
        String value = readString(params, "state_machine");
        if (value == null) {
            return DEFAULT_STATE_MACHINE;
        }
        Id parsed = Id.tryParse(value);
        if (parsed == null) {
            if (params != null && params.has("state_machine")) {
                LOGGER.warn("[ik_arm_be] '{}' has an invalid 'state_machine' param; falling back to {}",
                        id, DEFAULT_STATE_MACHINE);
            }
            return DEFAULT_STATE_MACHINE;
        }
        return parsed;
    }

    @Nullable
    private static ResourceLocation readResourceLocation(@Nullable JsonObject params, String key) {
        String value = readString(params, key);
        return value == null ? null : ResourceLocation.tryParse(value);
    }

    @Nullable
    private static String readString(@Nullable JsonObject params, String key) {
        if (params == null || !params.has(key) || !params.get(key).isJsonPrimitive()) {
            return null;
        }
        return params.get(key).getAsString();
    }
}
