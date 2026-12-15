package cn.kycraft.lattice.testkit.internal.multiplayer;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

/** Common bootstrap contains no client class reference. Ordinary runs do not register this channel. */
@EventBusSubscriber(modid="lattice")
public final class MultiplayerMod {
    @SubscribeEvent public static void loaded(FMLLoadCompleteEvent event){MultiplayerRuntime.arm();}
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event){
        if(System.getProperty("lattice.mp.topologyRunId")==null)return;
        event.registrar(SessionPayload.PROTOCOL).executesOn(HandlerThread.NETWORK).playBidirectional(SessionPayload.TYPE,SessionPayload.CODEC,(payload,context)->{
            var runtime=MultiplayerRuntime.active;
            if(runtime!=null)runtime.packet(payload,context.connection(),context.player() instanceof net.minecraft.server.level.ServerPlayer player?player:null);
        });
    }
}
