package lib.kasuga.create.client.sync;

import lib.kasuga.create.content.train.device.sync.TrainDeviceSyncClient;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

public final class TrainDeviceClientEvents {
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TrainDeviceSyncClient.clearAll();
    }
}
