package cn.kycraft.lattice.create.mixins;

import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = StationBlockEntity.class, remap = false)
public interface StationAssemblyAccessor {
    @Accessor("lastException") @Nullable AssemblyException lattice$assemblyError();
    @Accessor("failedCarriageIndex") int lattice$failedCarriage();
}
