package cn.kycraft.lattice.registration.data_driven;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Process-wide installation point for host registration providers.
 *
 * <p>Install each host's provider before its registration callback runs. A host can have only one
 * active provider at a time; closing the returned attachment removes that exact installation.</p>
 */
public final class DataDrivenRegistrationProviders {
    private static final Map<String, Attachment> PROVIDERS = new ConcurrentHashMap<>();

    /**
     * Installs a provider for one host mod.
     *
     * @param hostModId id of the host mod
     * @param provider provider that builds the host's registration root
     * @return an attachment that removes this installation when closed
     * @throws IllegalArgumentException if {@code hostModId} is null or blank
     * @throws IllegalStateException if the host already has an active provider
     */
    public static Attachment install(String hostModId, DataDrivenRegistrationProvider provider) {
        String id = requireHostId(hostModId);
        Objects.requireNonNull(provider, "provider");
        Attachment attachment = new Attachment(id, provider);
        if (PROVIDERS.putIfAbsent(id, attachment) != null) {
            throw new IllegalStateException(
                    "A data-driven registration provider is already installed for mod '" + id + "'");
        }
        return attachment;
    }

    /**
     * Looks up the provider currently installed for a host mod.
     *
     * @param hostModId id of the host mod
     * @return the provider, or an empty optional when the host has no installation
     * @throws IllegalArgumentException if {@code hostModId} is null or blank
     */
    public static Optional<DataDrivenRegistrationProvider> find(String hostModId) {
        String id = requireHostId(hostModId);
        Attachment attachment = PROVIDERS.get(id);
        return attachment == null ? Optional.empty() : Optional.of(attachment.provider);
    }

    private static String requireHostId(String hostModId) {
        if (hostModId == null || hostModId.isBlank()) {
            throw new IllegalArgumentException("hostModId must not be blank");
        }
        return hostModId;
    }

    private DataDrivenRegistrationProviders() {
    }

    /**
     * Handle for one provider installation. Closing it is idempotent and cannot remove a later
     * installation for the same host.
     */
    public static final class Attachment implements AutoCloseable {
        private final String hostModId;
        private final DataDrivenRegistrationProvider provider;

        private Attachment(String hostModId, DataDrivenRegistrationProvider provider) {
            this.hostModId = hostModId;
            this.provider = provider;
        }

        @Override
        public void close() {
            PROVIDERS.remove(hostModId, this);
        }
    }
}
