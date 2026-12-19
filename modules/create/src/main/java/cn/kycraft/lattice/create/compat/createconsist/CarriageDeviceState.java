package cn.kycraft.lattice.create.compat.createconsist;

import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/** State is owned by the physical Carriage and travels with it, never by a global train table. */
public interface CarriageDeviceState {
    Store lattice$deviceState();

    final class Store {
        private final Map<String, Object> runtime = new HashMap<>();
        private final Map<String, Supplier<CompoundTag>> writers = new HashMap<>();
        private CompoundTag saved = new CompoundTag();

        @SuppressWarnings("unchecked")
        public <T> T get(String key, Supplier<T> factory) {
            return (T) runtime.computeIfAbsent(key, k -> factory.get());
        }

        public CompoundTag saved(String key) {
            return saved.getCompound(key).copy();
        }

        public void persist(String key, Supplier<CompoundTag> writer) {
            writers.put(key, writer);
        }

        public void remove(String key) {
            runtime.remove(key);
            writers.remove(key);
            saved.remove(key);
        }

        public CompoundTag write() {
            CompoundTag result = saved.copy();
            writers.forEach((k, v) -> result.put(k, v.get()));
            return result;
        }

        public void read(CompoundTag tag) {
            runtime.clear();
            writers.clear();
            saved = tag.copy();
        }
    }
}
