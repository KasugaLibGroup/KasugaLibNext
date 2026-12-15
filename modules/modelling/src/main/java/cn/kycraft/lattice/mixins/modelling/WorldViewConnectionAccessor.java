package cn.kycraft.lattice.mixins.modelling;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(ClientPacketListener.class) public interface WorldViewConnectionAccessor {
    @Accessor("level") ClientLevel lattice$getLevel();
    @Accessor("level") void lattice$setLevel(ClientLevel level);
}
