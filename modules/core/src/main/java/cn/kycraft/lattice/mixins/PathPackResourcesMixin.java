package cn.kycraft.lattice.mixins;

import net.minecraft.server.packs.PathPackResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.nio.file.Path;

@Mixin(PathPackResources.class)
public interface PathPackResourcesMixin {
    @Accessor()
    public Path getRoot();
}
