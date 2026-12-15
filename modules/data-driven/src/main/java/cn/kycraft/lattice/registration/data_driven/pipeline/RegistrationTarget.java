package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.context.JsonRegistryGroup;
import cn.kycraft.lattice.registration.data_driven.context.RegBuildContext;

/**
 * Creates the mutable registration context used by one build session.
 */
@FunctionalInterface
public interface RegistrationTarget {
    RegBuildContext createContext(String hostModId, JsonRegistryGroup rootGroup, BuildOptions options);

    static RegistrationTarget standard() {
        return new RegistrationTarget() {
            @Override
            public RegBuildContext createContext(
                    String hostModId,
                    JsonRegistryGroup rootGroup,
                    BuildOptions options
            ) {
                return new RegBuildContext(hostModId, rootGroup, options.isStrict());
            }

            @Override
            public RegBuildContext createContext(
                    String hostModId,
                    JsonRegistryGroup rootGroup,
                    BuildOptions options,
                    PreparedArtifacts artifacts
            ) {
                return new RegBuildContext(hostModId, rootGroup, options.isStrict(), artifacts);
            }
        };
    }

    default RegBuildContext createContext(
            String hostModId,
            JsonRegistryGroup rootGroup,
            BuildOptions options,
            PreparedArtifacts artifacts
    ) {
        return createContext(hostModId, rootGroup, options);
    }
}
