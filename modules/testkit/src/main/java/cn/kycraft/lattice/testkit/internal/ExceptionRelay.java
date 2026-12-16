package cn.kycraft.lattice.testkit.internal;

/** Rethrows checked callback failures without replacing their identity or cause chain. */
public final class ExceptionRelay {
    private ExceptionRelay() {}

    public static RuntimeException unchecked(Exception failure) {
        if (failure instanceof RuntimeException runtime) return runtime;
        return ExceptionRelay.<RuntimeException, RuntimeException>throwExactly(failure);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable, R> R throwExactly(Throwable failure) throws T {
        throw (T) failure;
    }
}
