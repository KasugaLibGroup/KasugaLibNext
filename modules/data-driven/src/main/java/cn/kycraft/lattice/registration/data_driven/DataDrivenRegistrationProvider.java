package cn.kycraft.lattice.registration.data_driven;

import cn.kycraft.lattice.registration.data_driven.context.JsonRegistryGroup;

/**
 * Host-owned replacement for the legacy mod-JAR data-driven scan.
 *
 * <p>The provider builds the JSON registration root for one mod during its registration callback.
 * Returning {@code null} leaves that mod without a JSON root; an exception propagates to the
 * callback caller.</p>
 */
@FunctionalInterface
public interface DataDrivenRegistrationProvider {
    /**
     * Builds the host mod's JSON registration root.
     *
     * @param hostModId id of the mod whose registrations are being built
     * @return the registration root, or {@code null} when the host contributes no JSON root
     */
    JsonRegistryGroup build(String hostModId);
}
