package cn.kycraft.lattice.rendering.models.mc.proxies;

import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;

/**
 * Immutable block-state observation passed to a proxy-model controller.
 * @param state non-null state observed by the host
 */
public record ProxyModelInput(BlockState state) {

    /**
     * Creates an observation of the supplied state.
     * @throws NullPointerException if the state is null
     */
    public ProxyModelInput {
        Objects.requireNonNull(state, "state");
    }
}
