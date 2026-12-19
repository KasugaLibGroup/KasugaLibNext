package cn.kycraft.lattice.create.content.train.security;

/**
 * A monitoring host consumes acquisition inputs and drives only its own TCS monitor connection. It
 * does not return executable commands or carry vehicle execution responsibility.
 */
@FunctionalInterface
public interface TrainMonitoringCore {
    void accept(TrainSignalProvider.Input input);
}
