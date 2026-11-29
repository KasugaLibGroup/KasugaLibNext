package lib.kasuga.create.client.sync;

import lib.kasuga.KasugaLib;
import lib.kasuga.create.content.train.device.sync.TrainDeviceSyncClient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = KasugaLib.MODID, value = Dist.CLIENT)
public final class TrainDeviceClientEvents {
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TrainDeviceSyncClient.clearAll();
    }
}
