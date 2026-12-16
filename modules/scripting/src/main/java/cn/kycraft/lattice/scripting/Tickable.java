package cn.kycraft.lattice.scripting;

public interface Tickable {
    void tick();
    default void close() {}
}
