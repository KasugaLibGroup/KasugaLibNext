package lib.kasuga.create.compat;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.rail.RailCarriage;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.lycoris.loconautics.trainphysics.state.SableTrainRegistry;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import lib.kasuga.create.content.train.event.PhysicalRailContactsEvent.Visitor;
import net.minecraft.server.MinecraftServer;

import java.util.HashMap;
import java.util.UUID;

public final class LoconauticsWheelContacts {
    private LoconauticsWheelContacts() {}

    public static boolean isShadow(Train train) {
        return CreateTrainShadow.isShadow(train);
    }

    public static void visit(MinecraftServer server, Visitor visitor) {
        for (var cart : SableTrainRegistry.all()) {
            var car = cart.car();
            if (car == null || cart.level() == null || cart.level().getServer() != server || cart.isDerailed())
                continue;
            UUID owner = consistId(cart);
            if (car.bogeys().isEmpty()) {
                visitRail(car.carriage(), owner, visitor);
                continue;
            }
            for (var bogey : car.bogeys()) {
                if (!cart.isBogeyOffTrack(bogey.localPos())) visitRail(bogey.rail(), owner, visitor);
            }
        }
    }

    private static UUID consistId(SableTrain cart) {
        var shadow = CreateTrainShadow.of(cart.id());
        return shadow == null ? cart.id() : shadow.id;
    }

    private static void visitRail(RailCarriage rail, UUID owner, Visitor visitor) {
        if (rail == null || rail.graph() == null) return;
        visitPoint(rail, owner, rail.leading(), visitor);
        visitPoint(rail, owner, rail.trailing(), visitor);
    }

    private static void visitPoint(RailCarriage rail, UUID owner, TravellingPoint point, Visitor visitor) {
        if (point != null && point.edge != null) visitor.accept(owner, rail.graph(), point);
    }

    public static void visitSimurailForCircuits(MinecraftServer server, Visitor visitor) {
        var bodyOwners = new HashMap<UUID, UUID>();
        for (var cart : SableTrainRegistry.all()) {
            if (cart.car() != null && cart.level() != null && cart.level().getServer() == server)
                bodyOwners.put(cart.car().subLevelId(), consistId(cart));
        }
        SimurailWheelContacts.visit(server, (body, graph, point) ->
                visitor.accept(bodyOwners.getOrDefault(body, body), graph, point));
    }
}
