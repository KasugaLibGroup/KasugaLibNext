package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

/**
 * Applies a host command before the next observed logical step.
 * @param <T> host element type
 * @param <C> command type
 */
@FunctionalInterface
public interface ProxyCommandPort<T, C> {

    /**
     * Applies one queued command to its owning host before the session reads the next input.
     * @param element owning host
     * @param command command to apply
     */
    void accept(T element, C command);

    /**
     * Creates a port that accepts commands without changing the host.
     * @param <T> host element type
     * @param <C> command type
     * @return no-op command port
     */
    static <T, C> ProxyCommandPort<T, C> none() {
        return (element, command) -> {
        };
    }
}
