package cn.kycraft.lattice.scripting.game;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Menu implementation with a matching client-side screen. */
public interface ScriptMenuProvider {
    boolean supports(ServerPlayer player);

    default boolean compositionAvailable() { return false; }

    default boolean supports(ServerPlayer player, ScriptMenuDefinition definition) { return supports(player); }

    int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
             BooleanSupplier valid, BiConsumer<Integer, String> action);

    default int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                     BooleanSupplier valid, BiConsumer<Integer, String> action, Function<String, Float> progress) {
        return open(player, definition, storage, valid, action);
    }

    default int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
                     BooleanSupplier valid, BiConsumer<Integer, String> action, Function<String, Float> progress,
                     BiConsumer<Integer, ScriptMenuDefinition.ControlInput> input) {
        return open(player, definition, storage, valid, action, progress);
    }
}
