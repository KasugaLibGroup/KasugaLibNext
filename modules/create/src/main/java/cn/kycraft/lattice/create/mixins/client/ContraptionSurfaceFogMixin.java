package cn.kycraft.lattice.create.mixins.client;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import cn.kycraft.lattice.create.client.weather.ContraptionWeatherEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContraptionEntity.class)
abstract class ContraptionSurfaceFogMixin {
    @Inject(method = "handleBlockChange", at = @At("RETURN"), remap = false)
    private void lattice$invalidateSurfaceFog(BlockPos position, BlockState state, CallbackInfo callback) {
        Contraption contraption = ((AbstractContraptionEntity) (Object) this).getContraption();
        if (contraption != null) ContraptionWeatherEffects.invalidateExterior(contraption);
    }
}
