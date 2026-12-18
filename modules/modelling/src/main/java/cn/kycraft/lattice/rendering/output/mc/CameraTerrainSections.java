package cn.kycraft.lattice.rendering.output.mc;

/** Invalidates a camera terrain mesh by its packed world section coordinate. */
public interface CameraTerrainSections {
    void lattice$invalidateTerrainSection(long section);
}
