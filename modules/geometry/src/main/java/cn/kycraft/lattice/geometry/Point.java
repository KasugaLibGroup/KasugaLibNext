package cn.kycraft.lattice.geometry;

/** An immutable point in block-local float coordinates. */
public record Point(float x, float y, float z) {
    /**
     * Creates a point from block coordinates and canonicalizes signed zero.
     *
     * @param x block-local X coordinate
     * @param y block-local Y coordinate
     * @param z block-local Z coordinate
     * @throws GeometryException if a coordinate is nonfinite or outside ±4096 blocks
     */
    public Point {
        x = GeometrySupport.blockCoordinate(x, "x");
        y = GeometrySupport.blockCoordinate(y, "y");
        z = GeometrySupport.blockCoordinate(z, "z");
    }
}
