package cn.kycraft.lattice.create.content.train.device;

import com.simibubi.create.content.trains.graph.*;

import java.util.*;

/**
 * Server track index. Only the actual axle may constrain an outgoing edge. Register during
 * pre-train point tick, commit side effects through notifyAxlePassage.
 */
public interface AxleJunction {
    TrackNodeLocation select(
            TrackGraph graph, TrackNodeLocation from, TrainDeviceManager owner, AxleReference axle);

    final class Index {
        private static final Map<TrackGraph, Map<TrackNodeLocation, AxleJunction>> sites =
                new WeakHashMap<>();

        private Index() {}

        public static void put(TrackGraph graph, TrackNodeLocation site, AxleJunction handler) {
            sites.computeIfAbsent(graph, g -> new HashMap<>()).put(site, handler);
        }

        public static AxleJunction get(TrackGraph graph, TrackNodeLocation site) {
            var map = sites.get(graph);
            return map == null ? null : map.get(site);
        }

        public static void remove(TrackGraph graph, TrackNodeLocation site, AxleJunction handler) {
            var map = sites.get(graph);
            if (map != null) map.remove(site, handler);
        }
    }
}
