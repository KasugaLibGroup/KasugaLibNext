package cn.kycraft.lattice.registration.data_driven;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Process-wide registry of handlers for registration-phase JSON content.
 *
 * <p>Handlers are indexed by {@link TypeHandler#getTypeName()} and retain registration order.
 * Register handlers during startup before a build begins. This process-wide registry is not
 * synchronized; registering an existing type name replaces its handler without moving its position.
 */
public class TypeHandlerRegistry {

    private static final Map<String, TypeHandler<?>> HANDLERS = new LinkedHashMap<>();

    /**
     * Registers or replaces the handler for its declared top-level content type.
     *
     * @param handler handler to install; its type name is the registry key
     * @param <T> parsed definition type
     */
    public static <T> void register(TypeHandler<T> handler) {
        HANDLERS.put(handler.getTypeName(), handler);
    }

    /**
     * Returns the handler for a top-level content type, or {@code null} when it is unknown.
     *
     * @param typeName top-level field name
     * @return the registered handler, or {@code null}
     */
    public static TypeHandler<?> get(String typeName) {
        return HANDLERS.get(typeName);
    }

    /**
     * Returns a read-only view of registered handlers in registration order.
     *
     * <p>The view is backed by the process-wide registry and reflects later registrations.</p>
     *
     * @return read-only collection in registration order
     */
    public static Collection<TypeHandler<?>> all() {
        return java.util.Collections.unmodifiableCollection(HANDLERS.values());
    }

    /**
     * Returns the first handler embedded in the named parent type, or {@code null} if none exists.
     * A parent type can therefore have only one embedded handler in this registry.
     *
     * @param parentType parent handler's top-level field name
     * @return first matching embedded handler, or {@code null}
     */
    public static TypeHandler<?> findByParent(String parentType) {
        for (TypeHandler<?> handler : HANDLERS.values()) {
            if (parentType.equals(handler.getParentTypeName())) {
                return handler;
            }
        }
        return null;
    }

    private TypeHandlerRegistry() {}
}
