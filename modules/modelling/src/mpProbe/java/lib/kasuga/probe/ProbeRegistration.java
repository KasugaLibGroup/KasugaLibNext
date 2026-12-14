package lib.kasuga.probe;

import net.minecraft.network.protocol.PacketFlow;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

@EventBusSubscriber(modid="kasuga_lib",bus=EventBusSubscriber.Bus.MOD)
public final class ProbeRegistration {
    @SubscribeEvent public static void loaded(FMLLoadCompleteEvent e) { ProbeRuntime.boot(); }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("mp-probe-1").executesOn(HandlerThread.NETWORK)
            .playBidirectional(ProbeWire.TYPE,ProbeWire.CODEC,(p,c)->{
                if(!p.runId().equals(ProbeRuntime.RUN)) { ProbeRuntime.fail("wrong_run","unknown"); return; }
                if(c.flow()==PacketFlow.SERVERBOUND) ProbeServer.receive(p,c);
                else ProbeClient.receive(p,c);
            });
        if(ProbeSyncWire.enabled()) e.registrar("mp-probe-sync-1").executesOn(HandlerThread.NETWORK)
            .playBidirectional(ProbeSyncWire.TYPE,ProbeSyncWire.CODEC,(p,c)->{
                if(!p.runId().equals(ProbeRuntime.RUN)) { ProbeRuntime.fail("wrong_sync_run","unknown"); return; }
                if(c.flow()==PacketFlow.SERVERBOUND) ProbeSyncServer.receive(p,c);
                else ProbeSyncClient.receive(p);
            });
    }
}
