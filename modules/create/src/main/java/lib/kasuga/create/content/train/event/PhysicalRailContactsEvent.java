package lib.kasuga.create.content.train.event;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import lib.kasuga.create.compat.LoconauticsWheelContacts;
import lib.kasuga.create.compat.SimurailWheelContacts;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.ModList;

import java.util.UUID;

/** Fired on the server after the railway tick clears derived segment state. */
public final class PhysicalRailContactsEvent extends Event {
    @FunctionalInterface
    public interface Visitor {
        void accept(UUID ownerId, TrackGraph graph, TravellingPoint point);
    }

    private final MinecraftServer server;

    public PhysicalRailContactsEvent(MinecraftServer server) {
        this.server = server;
    }

    public static boolean providesContactsFor(Train train) {
        return ModList.get().isLoaded("loconautics") && LoconauticsWheelContacts.isShadow(train);
    }

    public void forEachContact(Visitor visitor) {
        ModList mods = ModList.get();
        boolean simurail = mods.isLoaded("simurail");
        if (mods.isLoaded("loconautics")) {
            LoconauticsWheelContacts.visit(server, visitor);
            if (simurail) {
                LoconauticsWheelContacts.visitSimurailForCircuits(server, visitor);
            }
        } else if (simurail) {
            SimurailWheelContacts.visit(server, visitor);
        }
    }
}
