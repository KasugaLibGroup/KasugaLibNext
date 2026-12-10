package lib.kasuga.rendering.output.mc;

/** Invalidates a camera terrain mesh by its packed world section coordinate. */
public interface CameraTerrainSections {
    void kasuga$invalidateTerrainSection(long section);
}
