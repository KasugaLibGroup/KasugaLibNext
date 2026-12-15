package cn.kycraft.lattice.scripting.game;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Tracks package-requested paths on the game thread until they reach a terminal state. */
final class ScriptNavigation {
    private record Journey(ScriptGame owner, Vec3 destination, BlockPos target, long deadline, ScriptGame.Callback callback) {}
    private final Map<Mob, Journey> journeys = new HashMap<>();

    void start(ScriptGame owner, Mob mob, Vec3 destination, double speed, long deadline, ScriptGame.Callback callback) {
        cancel(mob, "superseded");
        PathNavigation navigation = mob.getNavigation();
        if (mob.isNoAi()) throw new IllegalStateException("Navigation requires an enabled mob AI");
        boolean accepted = navigation.moveTo(destination.x, destination.y, destination.z, speed);
        Path path = navigation.getPath();
        if (!accepted || path == null) {
            callback.complete(Map.of("status", closeEnough(mob, destination) ? "reached" : "blocked"), null);
            return;
        }
        journeys.put(mob, new Journey(owner, destination, path.getTarget(), deadline, callback));
    }

    void cancel(Mob mob, String status) {
        Journey journey = journeys.remove(mob);
        if (journey != null) journey.callback().complete(Map.of("status", status), null);
    }

    void tick(long tick) {
        Iterator<Map.Entry<Mob, Journey>> iterator = journeys.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Mob, Journey> entry = iterator.next();
            Mob mob = entry.getKey();
            Journey journey = entry.getValue();
            PathNavigation navigation = mob.getNavigation();
            Path path = navigation.getPath();
            String status;
            if (!mob.isAlive() || mob.isRemoved()) status = "unloaded";
            else if (path != null && !path.getTarget().equals(journey.target())) status = "superseded";
            else if (navigation.isDone()) status = closeEnough(mob, journey.destination()) ? "reached" : "blocked";
            else if (navigation.isStuck() || mob.isNoAi()) {
                navigation.stop();
                status = "blocked";
            } else if (journey.deadline() <= tick) {
                navigation.stop();
                status = "timed_out";
            } else continue;
            iterator.remove();
            journey.callback().complete(Map.of("status", status), null);
        }
    }

    void retire(ScriptGame owner) {
        Iterator<Map.Entry<Mob, Journey>> iterator = journeys.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Mob, Journey> entry = iterator.next();
            if (entry.getValue().owner() != owner) continue;
            PathNavigation navigation = entry.getKey().getNavigation();
            Path path = navigation.getPath();
            if (path != null && path.getTarget().equals(entry.getValue().target())) navigation.stop();
            iterator.remove();
        }
    }

    void unload(ServerLevel level) {
        Iterator<Map.Entry<Mob, Journey>> iterator = journeys.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Mob, Journey> entry = iterator.next();
            Mob mob = entry.getKey();
            if (mob.level() != level) continue;
            mob.getNavigation().stop();
            iterator.remove();
            entry.getValue().callback().complete(Map.of("status", "unloaded"), null);
        }
    }

    private static boolean closeEnough(Mob mob, Vec3 destination) {
        return mob.position().distanceToSqr(destination) <= 2.25;
    }
}
