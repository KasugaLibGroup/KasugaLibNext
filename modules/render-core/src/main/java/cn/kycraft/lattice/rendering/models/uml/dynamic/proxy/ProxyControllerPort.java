package cn.kycraft.lattice.rendering.models.uml.dynamic.proxy;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RuntimeController;

/**
 * Adapter between host input and a scope-owned controller. The scope invokes the controller
 * for its logical steps; this port prepares input and exposes committed output without
 * advancing the controller itself.
 * @param <I> observed input type
 * @param <O> committed output type
 */
public interface ProxyControllerPort<I, O> {

    /**
     * Receives the observation before the scope advances.
     * @param input observation read from the host
     */
    void prepare(I input);

    /**
     * Supplies the controller installed when constructing the logical scope.
     * @return scope-owned controller; host input is prepared separately
     */
    RuntimeController<Void> controller();

    /**
     * Reads the output after the logical advance reaches the publication path.
     * @return committed output, or null to skip host writeback
     */
    O output();

    /**
     * Creates a no-op controller port that never supplies writeback output.
     * @param <I> observed input type
     * @param <O> committed output type
     * @return no-op controller port
     */
    static <I, O> ProxyControllerPort<I, O> none() {
        return new ProxyControllerPort<>() {
            @Override
            public void prepare(I input) {
            }

            @Override
            public RuntimeController<Void> controller() {
                return RuntimeController.none();
            }

            @Override
            public O output() {
                return null;
            }
        };
    }
}
