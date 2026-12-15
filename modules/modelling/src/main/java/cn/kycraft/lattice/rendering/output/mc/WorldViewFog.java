package cn.kycraft.lattice.rendering.output.mc;

import cn.kycraft.lattice.mixins.modelling.WorldViewFogAccessor;

/** Vanilla's water-biome transition history belongs to a camera, not the whole frame. */
record WorldViewFog(float red, float green, float blue, int target, int previous, long changedAt) {
    static WorldViewFog initial() { return new WorldViewFog(0, 0, 0, -1, -1, -1); }
    static WorldViewFog capture() {
        return new WorldViewFog(WorldViewFogAccessor.lattice$red(), WorldViewFogAccessor.lattice$green(),
                WorldViewFogAccessor.lattice$blue(), WorldViewFogAccessor.lattice$target(),
                WorldViewFogAccessor.lattice$previous(), WorldViewFogAccessor.lattice$changedAt());
    }
    void install() {
        WorldViewFogAccessor.lattice$red(red); WorldViewFogAccessor.lattice$green(green);
        WorldViewFogAccessor.lattice$blue(blue); WorldViewFogAccessor.lattice$target(target);
        WorldViewFogAccessor.lattice$previous(previous); WorldViewFogAccessor.lattice$changedAt(changedAt);
    }
}
