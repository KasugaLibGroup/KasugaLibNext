package cn.kycraft.lattice.scripting.mixins;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import cn.kycraft.lattice.scripting.game.ScriptGameEventBridge;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerMenuClickMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/inventory/AbstractContainerMenu;suppressRemoteUpdates()V"), cancellable = true)
    private void lattice$beforeMenuClick(ServerboundContainerClickPacket packet, CallbackInfo callback,
                                        @Share("clickedMenu") LocalRef<AbstractContainerMenu> clickedMenu,
                                        @Share("clickLevel") LocalRef<ServerLevel> clickLevel) {
        AbstractContainerMenu menu = player.containerMenu;
        ServerLevel level = player.serverLevel();
        if (ScriptGameEventBridge.menuClick(level, player, menu, packet, true)) {
            menu.broadcastFullState();
            callback.cancel();
            return;
        }
        clickedMenu.set(menu);
        clickLevel.set(level);
    }

    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target =
            "Lnet/minecraft/world/inventory/AbstractContainerMenu;clicked(IILnet/minecraft/world/inventory/ClickType;Lnet/minecraft/world/entity/player/Player;)V"),
            cancellable = true)
    private void lattice$afterMenuClick(ServerboundContainerClickPacket packet, CallbackInfo callback,
                                       @Share("clickedMenu") LocalRef<AbstractContainerMenu> clickedMenu,
                                       @Share("clickLevel") LocalRef<ServerLevel> clickLevel) {
        AbstractContainerMenu menu = clickedMenu.get();
        if (player.containerMenu != menu) {
            // The prediction belongs to the original menu. The new menu already sent its initial state.
            menu.resumeRemoteUpdates();
            callback.cancel();
        }
        ScriptGameEventBridge.menuClick(clickLevel.get(), player, menu, packet, false);
    }
}
