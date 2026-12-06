package lib.kasuga.scripting.game;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;

/** Optional native menu implementation supplied by the LDLib2 adapter. */
public interface ScriptMenuProvider {
    boolean supports(ServerPlayer player);

    int open(ServerPlayer player, ScriptMenuDefinition definition, @Nullable Container storage,
             BooleanSupplier valid, BiConsumer<Integer, String> action);
}
