package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

/**
 * Reads an immutable host observation for the next logical step.
 * @param <T> host element type
 * @param <I> immutable observation type
 */
@FunctionalInterface
public interface ProxyInputPort<T, I> {

    /**
     * Reads the host after queued commands are applied and before the controller prepares its input.
     * @param element host to observe
     * @return observation to pass to the controller
     */
    I observe(T element);
}
