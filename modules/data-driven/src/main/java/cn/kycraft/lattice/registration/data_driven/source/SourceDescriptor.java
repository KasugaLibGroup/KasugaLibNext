package cn.kycraft.lattice.registration.data_driven.source;

import cn.kycraft.lattice.core.resource.source.ResourceSourceDescriptor;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Registration-specific metadata layered on the shared resource provider identity.
 *
 * <p>The four-component constructor remains the legacy adapter contract and permits its historical
 * diagnostic source identifiers. Sources created from the shared resource platform use
 * {@link #of(ResourceSourceDescriptor, Collection, String)} and retain owner, root, rank and origin.
 *
 * @param sourceId nonblank source identity
 * @param ownerId nonblank provider owner identity
 * @param namespaces nonempty set of declared resource namespaces, copied in lexical order
 * @param diagnosticLabel display label for diagnostics
 * @param resource shared provider descriptor, or {@code null} for a legacy source
 */
public record SourceDescriptor(
        String sourceId,
        String ownerId,
        Set<String> namespaces,
        String diagnosticLabel,
        ResourceSourceDescriptor resource
) {
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");

    /**
     * Creates a legacy descriptor without a shared provider.
     *
     * @param sourceId nonblank source identity
     * @param ownerId nonblank owner identity
     * @param namespaces nonempty collection of declared resource namespaces
     * @param diagnosticLabel display label for diagnostics
     */
    public SourceDescriptor(
            String sourceId,
            String ownerId,
            Collection<String> namespaces,
            String diagnosticLabel
    ) {
        this(sourceId, ownerId, stableNamespaces(namespaces), diagnosticLabel, null);
    }

    /**
     * Creates a descriptor using the shared provider's exact source and owner IDs.
     *
     * @param resource shared provider descriptor to retain
     * @param namespaces nonempty collection of declared resource namespaces
     * @param diagnosticLabel display label for diagnostics
     */
    public SourceDescriptor(
            ResourceSourceDescriptor resource,
            Collection<String> namespaces,
            String diagnosticLabel
    ) {
        this(
                resource.sourceId(),
                resource.ownerId(),
                stableNamespaces(namespaces),
                diagnosticLabel,
                resource
        );
    }

    /**
     * Validates identity, namespace spelling, and the diagnostic label.
     *
     * @throws NullPointerException if a required component is null
     * @throws IllegalArgumentException if an identity or label is blank, the shared
     *                                  provider identities differ, or namespace validation fails
     */
    public SourceDescriptor {
        sourceId = requireNonBlank(sourceId, "sourceId");
        ownerId = requireNonBlank(ownerId, "ownerId");
        Objects.requireNonNull(namespaces, "namespaces");
        if (resource != null
                && (!resource.sourceId().equals(sourceId)
                || !resource.ownerId().equals(ownerId))) {
            throw new IllegalArgumentException(
                    "resource descriptor does not match registration source identity");
        }
        if (namespaces.isEmpty()) {
            throw new IllegalArgumentException("a source descriptor must declare at least one namespace");
        }
        for (String namespace : namespaces) {
            if (namespace == null || !NAMESPACE.matcher(namespace).matches()) {
                throw new IllegalArgumentException("invalid resource namespace: " + namespace);
            }
        }
        namespaces = Collections.unmodifiableSet(new LinkedHashSet<>(new TreeSet<>(namespaces)));
        diagnosticLabel = requireNonBlank(diagnosticLabel, "diagnosticLabel");
    }

    /**
     * Creates a legacy descriptor with an automatically formatted diagnostic label.
     *
     * @param sourceId nonblank source identity
     * @param ownerId nonblank owner identity
     * @param namespaces nonempty collection of declared resource namespaces
     * @return a descriptor labeled with the owner and source IDs
     */
    public static SourceDescriptor of(String sourceId, String ownerId, Collection<String> namespaces) {
        return new SourceDescriptor(sourceId, ownerId, namespaces, ownerId + " [" + sourceId + "]");
    }

    /**
     * Creates a registration view of a shared provider's identity.
     *
     * @param resource shared provider descriptor
     * @param namespaces nonempty collection of declared resource namespaces
     * @param diagnosticLabel display label for diagnostics
     * @return a descriptor retaining the shared provider
     */
    public static SourceDescriptor of(
            ResourceSourceDescriptor resource,
            Collection<String> namespaces,
            String diagnosticLabel
    ) {
        return new SourceDescriptor(resource, namespaces, diagnosticLabel);
    }

    /**
     * Returns the shared provider root ID, falling back to the source ID.
     *
     * @return root identity
     */
    public String rootId() {
        return resource == null ? sourceId : resource.rootId();
    }

    /**
     * Returns the rank contributed by the shared provider descriptor.
     *
     * @return the shared rank, or zero for legacy descriptors
     */
    public int rank() {
        return resource == null ? 0 : resource.rank();
    }

    /**
     * Returns the source origin.
     *
     * @return the shared origin, or {@code EXTERNAL} for legacy descriptors
     */
    public ResourceSourceDescriptor.Origin origin() {
        return resource == null
                ? ResourceSourceDescriptor.Origin.EXTERNAL
                : resource.origin();
    }

    private static Set<String> stableNamespaces(Collection<String> namespaces) {
        Objects.requireNonNull(namespaces, "namespaces");
        return Collections.unmodifiableSet(new LinkedHashSet<>(new TreeSet<>(namespaces)));
    }

    private static String requireNonBlank(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }
}
