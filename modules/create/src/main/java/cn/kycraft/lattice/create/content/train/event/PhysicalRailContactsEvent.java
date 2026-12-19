package cn.kycraft.lattice.create.content.train.event;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import cn.kycraft.lattice.create.compat.LoconauticsWheelContacts;
import cn.kycraft.lattice.create.compat.SimurailWheelContacts;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.ModList;


/** Fired on the server after the railway tick clears derived segment state. */
public final class PhysicalRailContactsEvent extends Event {
    @FunctionalInterface
    public interface Visitor {
        void accept(RailContactOwner owner, TrackGraph graph, TravellingPoint point);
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
