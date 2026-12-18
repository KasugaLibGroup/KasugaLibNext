package cn.kycraft.lattice.rendering.models.mc.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.sync.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.function.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonDeserializer;
import com.google.gson.annotations.JsonAdapter;
import cn.kycraft.lattice.utils.json.GsonBindings;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.Collection;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Built-in data-driven factories for FSM blocks, registered in a static block (idempotent
 * last-writer-wins): {@code fsm_block} → {@link FsmBlock} with a default block item; {@code fsm_be}
 * → {@link BlockEntityReg} of {@link AnimationBlockEntity}, reading {@code state_machine} /
 * {@code model} / {@code model_name} from the params channel (injected by
 * {@code BlockEntityTypeHandler.extractEmbedded} from the block's top-level {@code state_machine}
 * field) and capturing them into the block entity supplier.
 *
 * <p>Not a Micronaut {@code @Context} bean: the static block touches core's {@link FactoryRegistry},
 * absent from the modelling-only runtime classpath; registration is triggered explicitly by
 * {@code DataDrivenTestFactories.registerBuiltin()} where core is present.
 */
public final class FsmBlockEntityFactories {

    private static final Logger LOGGER = LogUtils.getLogger();

    static {
        registerBuiltin();
    }

    private FsmBlockEntityFactories() {}

    /** Register (or re-register) the built-in factories; idempotent. */
    public static void registerBuiltin() {
        FactoryRegistry.register(
                "fsm_block",
                (id, params) -> blockWithItem(id, FsmBlock::new),
                true
        );
        FactoryRegistry.registerBlockEntity("fsm_be", FsmBlockEntityFactories::createFsmBeReg);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Block> Reg<?, Block> blockWithItem(
            String id, Function<BlockBehaviour.Properties, T> blockSupplier) {
        return (Reg<?, Block>) (Reg<?, ?>) BlockReg.of(id, blockSupplier).withDefaultBlockItem(id);
    }

    private static Reg<?, ?> createFsmBeReg(String id, Supplier<Block[]> validBlocks, @Nullable JsonObject params) {
        Params input = params == null ? new Params() : GsonBindings.GSON.fromJson(params, Params.class);
        Id machineId = input.stateMachine == null ? null : Id.tryParse(input.stateMachine);
        if (machineId == null) {
            LOGGER.warn("[fsm_be] '{}' has no valid 'state_machine' param; its block entity will not run a machine", id);
        }
        ResourceLocation modelLoc = input.model == null ? null : ResourceLocation.tryParse(input.model);
        // Logic-only machines intentionally omit a model. A supplied but invalid id is still a warning.
        if (modelLoc == null && params != null && params.has("model")) {
            LOGGER.warn("[fsm_be] '{}' has no valid 'model' param; its block entity will not load a model", id);
        }
        String modelName = input.modelName;
        BlockEntityReg<AnimationBlockEntity> reg = new BlockEntityReg<>(id,
                r -> (pos, state) -> new AnimationBlockEntity(r.getEntry(), pos, state, machineId, modelLoc, modelName));
        reg.withProperty(Collection.class,
                col -> { col.addAll(Arrays.asList(validBlocks.get())); return col; });
        return reg;
    }

    private static final class Params {
        @JsonAdapter(PrimitiveString.class) String stateMachine;
        @JsonAdapter(PrimitiveString.class) String model;
        @JsonAdapter(PrimitiveString.class) String modelName;
    }
    private static final class PrimitiveString implements JsonDeserializer<String> {
        @Override public String deserialize(JsonElement json, java.lang.reflect.Type type,
                com.google.gson.JsonDeserializationContext context) {
            return json.isJsonPrimitive() ? context.deserialize(json, String.class) : null;
        }
    }
}
