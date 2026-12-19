package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.context.JsonRegistryGroup;
import cn.kycraft.lattice.registration.data_driven.context.RegBuildContext;

/**
 * Creates the mutable registration context used by one build session.
 */
@FunctionalInterface
public interface RegistrationTarget {
    /**
     * Creates the mutable context for apply without explicit prepared artifacts.
     *
     * @param hostModId mod that owns the session
     * @param rootGroup new root group to populate
     * @param options build policy for the session
     * @return the context used to apply the selected definitions
     */
    RegBuildContext createContext(String hostModId, JsonRegistryGroup rootGroup, BuildOptions options);

    /**
     * Returns a target that forwards the strictness policy and, when supplied, the
     * prepared artifacts to the registration context.
     *
     * @return a standard registration target
     */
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

    /**
     * Creates the context for applying a prepared session. The default implementation
     * delegates to the three-argument factory and ignores artifacts. Override this
     * method if handlers on this target need artifacts during apply.
     *
     * @param hostModId mod that owns the session
     * @param rootGroup new root group to populate
     * @param options build policy for the session
     * @param artifacts objects prepared before the apply phase
     * @return the context used by the apply phase
     */
    default RegBuildContext createContext(
            String hostModId,
            JsonRegistryGroup rootGroup,
            BuildOptions options,
            PreparedArtifacts artifacts
    ) {
        return createContext(hostModId, rootGroup, options);
    }
}
