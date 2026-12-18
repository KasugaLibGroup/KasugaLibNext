package cn.kycraft.lattice.rendering.output.mc;
/** Native pool close retires borrowed packs only after their asynchronous job returns them. */
public interface CameraBufferPool {
    void lattice$own();
    void lattice$close();
}
