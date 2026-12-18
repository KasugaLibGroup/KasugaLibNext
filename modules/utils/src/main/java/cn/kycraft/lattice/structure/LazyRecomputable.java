package cn.kycraft.lattice.structure;

import java.util.function.Supplier;

/**
 * Thread-unaware lazy cache that computes its value once and can be invalidated.
 *
 * <p>Use one instance per owner or thread. {@link #clear()} discards the cached value; the next
 * {@link #get()} recomputes it from the supplier. The nested {@link PredictableLazyRecomputable}
 * additionally clears itself whenever a prediction supplier becomes false, which is convenient
 * for values keyed to frame or tick state.</p>
 *
 * @param <T> the cached value type
 */
public class LazyRecomputable<T> {
    private final Supplier<T> supplier;
    private T cachedValue;
    private boolean isCached;

    /** Creates a lazy cache backed by {@code supplier}. */
    public LazyRecomputable(Supplier<T> supplier) {
        this.supplier = supplier;
    }

    /** Creates a lazy cache backed by {@code supplier}. */
    public static <T> LazyRecomputable<T> of(Supplier<T> supplier){
        return new LazyRecomputable<>(supplier);
    }

    /** Invalidates the cached value. */
    public void clear(){
        this.isCached = false;
        this.cachedValue = null;
    }

    /** Returns the cached value, computing it on first access or after invalidation. */
    public T get(){
        if(!isCached){
            this.cachedValue = supplier.get();
            this.isCached = true;
        }
        return this.cachedValue;
    }

    /** Creates a cache that clears itself whenever {@code predict} returns false. */
    public static <T> PredictableLazyRecomputable<T> predictable(Supplier<T> supplier, Supplier<Boolean> predict){
        return new PredictableLazyRecomputable<>(supplier,predict);
    }

    /** Lazy cache whose validity is checked by a caller-supplied predicate. */
    public static class PredictableLazyRecomputable<T> extends LazyRecomputable<T>{
        private final Supplier<Boolean> predict;

        public PredictableLazyRecomputable(Supplier<T> supplier, Supplier<Boolean> predict) {
            super(supplier);
            this.predict = predict;
        }

        @Override
        public T get() {
            if(!predict.get())
                this.clear();
            return super.get();
        }
    }
}
