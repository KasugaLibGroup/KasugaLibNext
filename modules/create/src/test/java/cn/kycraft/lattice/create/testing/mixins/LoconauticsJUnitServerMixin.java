package cn.kycraft.lattice.create.testing.mixins;

import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the level-less FML JUnit fixture usable with the native adapter installed. */
@Mixin(targets = "com.lycoris.loconautics.trainphysics.state.SableTrainPersistence", remap = false)
public abstract class LoconauticsJUnitServerMixin {
    @Inject(method = "onServerStarted", at = @At("HEAD"), cancellable = true, require = 1)
    private static void lattice$skipPersistenceWithoutLevels(ServerStartedEvent event, CallbackInfo ci) {
        if (event.getServer().overworld() == null) ci.cancel();
    }
}
