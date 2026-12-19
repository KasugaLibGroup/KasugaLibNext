package cn.kycraft.lattice.create.compat;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent.Visitor;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;
import net.minecraft.server.MinecraftServer;

import java.util.UUID;

public final class SimurailWheelContacts {
    private SimurailWheelContacts() {}

    public static void visit(MinecraftServer server, Visitor visitor) {
        for (var level : server.getAllLevels()) {
            var container = SubLevelContainer.getContainer(level);
            if (container == null) continue;
            for (var body : container.getAllSubLevels()) {
                if (body.isRemoved()) continue;
                for (var actor : body.getPlot().getBlockEntityActors()) {
                    if (actor instanceof PhysicsBogeyBlockEntity bogey && !bogey.isRemoved()) {
                        visitAxle(body.getUniqueId(), bogey.getAxle(true), visitor);
                        visitAxle(body.getUniqueId(), bogey.getAxle(false), visitor);
                    }
                }
            }
        }
    }

    private static void visitAxle(UUID bodyId, PhysicsBogeyAxle axle, Visitor visitor) {
        if (axle == null || !axle.hasTrack()) return;
        var graph = axle.getTrackGraph();
        var point = axle.getTrackPoint();
        if (graph != null && point != null && point.edge != null)
            visitor.accept(RailContactOwner.simurail(bodyId), graph, point);
    }
}
