package cn.kycraft.lattice.create.compat;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.rail.RailCarriage;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.lycoris.loconautics.trainphysics.state.SableTrainRegistry;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent.Visitor;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;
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
            var owner = consistId(cart);
            if (car.bogeys().isEmpty()) {
                visitRail(car.carriage(), owner, visitor);
                continue;
            }
            for (var bogey : car.bogeys()) {
                if (!cart.isBogeyOffTrack(bogey.localPos())) visitRail(bogey.rail(), owner, visitor);
            }
        }
    }

    private static RailContactOwner consistId(SableTrain cart) {
        var shadow = CreateTrainShadow.of(cart.id());
        return shadow == null ? RailContactOwner.loconautics(cart.id()) : RailContactOwner.create(shadow.id);
    }

    private static void visitRail(RailCarriage rail, RailContactOwner owner, Visitor visitor) {
        if (rail == null || rail.graph() == null) return;
        visitPoint(rail, owner, rail.leading(), visitor);
        visitPoint(rail, owner, rail.trailing(), visitor);
    }

    private static void visitPoint(RailCarriage rail, RailContactOwner owner, TravellingPoint point, Visitor visitor) {
        if (point != null && point.edge != null) visitor.accept(owner, rail.graph(), point);
    }

    public static void visitSimurailForCircuits(MinecraftServer server, Visitor visitor) {
        var bodyOwners = new HashMap<UUID, RailContactOwner>();
        for (var cart : SableTrainRegistry.all()) {
            if (cart.car() != null && cart.level() != null && cart.level().getServer() == server)
                bodyOwners.put(cart.car().subLevelId(), consistId(cart));
        }
        SimurailWheelContacts.visit(server, (body, graph, point) ->
                visitor.accept(bodyOwners.getOrDefault(body.id(), body), graph, point));
    }
}
