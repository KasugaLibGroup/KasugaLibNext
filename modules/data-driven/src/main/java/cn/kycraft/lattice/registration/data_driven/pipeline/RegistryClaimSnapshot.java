package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.RegistryGroup;
import cn.kycraft.lattice.registration.minecraft.common.MinecraftDeferRegistryReg;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Snapshot of registry entries already attached to a host registration tree.
 */
public final class RegistryClaimSnapshot {
    private RegistryClaimSnapshot() {
    }

    /**
     * Walks the registration tree and collects deferred Minecraft registry keys
     * using the entries' resolved IDs. Dispatch-disabled groups and their descendants
     * are skipped; this does not query the live Minecraft registries.
     *
     * @param root root of the host registration tree
     * @return an unmodifiable, deduplicated set with unspecified iteration order
     * @throws NullPointerException if the root is null
     */
    public static Set<RegistryClaim.RegistryKey> collect(Reg<?, ?> root) {
        Objects.requireNonNull(root, "root");
        Set<RegistryClaim.RegistryKey> claims = new LinkedHashSet<>();
        ArrayDeque<Reg<?, ?>> pending = new ArrayDeque<>();
        pending.add(root);
        while (!pending.isEmpty()) {
            Reg<?, ?> registration = pending.removeFirst();
            if (registration instanceof RegistryGroup group && !group.isDispatchEnabled()) {
                continue;
            }
            if (registration instanceof MinecraftDeferRegistryReg<?, ?, ?> deferred) {
                claims.add(new RegistryClaim.RegistryKey(
                        deferred.getRegistryKey(),
                        deferred.resolveId()
                ));
            }
            pending.addAll(registration.getChildren());
        }
        return Set.copyOf(claims);
    }
}
