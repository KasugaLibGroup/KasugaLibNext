package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import cn.kycraft.lattice.content.device.GlobalDeviceManager;
import cn.kycraft.lattice.content.graph.GraphCycleDetector;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import org.jgrapht.GraphPath;
import org.jgrapht.alg.shortestpath.DijkstraShortestPath;
import org.jgrapht.graph.DefaultDirectedWeightedGraph;
import org.jgrapht.graph.DefaultWeightedEdge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ScriptDeviceGraph implements ReusableScriptHandle {
    private final ScriptGame game;
    private final String id;
    private DefaultDirectedWeightedGraph<UUID, DefaultWeightedEdge> graph = newGraph();

    ScriptDeviceGraph(ScriptGame game, String id) {
        this.game = game;
        this.id = id;
    }

    @Api public String id() { return id; }

    @Api public void replace(ScriptValue definition, ScriptFunction done) throws ScriptException {
        JsonObject json = StrictResourceJson.object(GameData.json(definition, 65_536));
        JsonElement nodes = json.remove("nodes");
        JsonElement edges = json.remove("edges");
        new ScriptContentDefinitions.Options(json).finish();
        if (nodes == null || !nodes.isJsonArray() || nodes.getAsJsonArray().size() > 128
                || edges == null || !edges.isJsonArray() || edges.getAsJsonArray().size() > 256) {
            throw new IllegalArgumentException("Expected up to 128 nodes and 256 directed edges");
        }
        DefaultDirectedWeightedGraph<UUID, DefaultWeightedEdge> next = newGraph();
        for (JsonElement node : nodes.getAsJsonArray()) {
            if (!node.isJsonPrimitive() || !node.getAsJsonPrimitive().isString()
                    || !next.addVertex(UUID.fromString(node.getAsString()))) {
                throw new IllegalArgumentException("Expected distinct device UUIDs");
            }
        }
        for (JsonElement edge : edges.getAsJsonArray()) {
            ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(StrictResourceJson.object(edge));
            UUID from = UUID.fromString(fields.string("from", ""));
            UUID to = UUID.fromString(fields.string("to", ""));
            double cost = fields.numberInRange("cost", 1, 0, 1_000_000);
            fields.finish();
            if (from.equals(to)) throw new IllegalArgumentException("A device cannot route to itself");
            DefaultWeightedEdge link = next.addEdge(from, to);
            if (link == null) throw new IllegalArgumentException("Duplicate directed device link");
            next.setEdgeWeight(link, cost);
        }
        game.call(done, () -> {
            if (!game.runtime.deviceManager().getDeviceIds().containsAll(next.vertexSet())) {
                throw new IllegalArgumentException("Unknown device UUID in graph");
            }
            graph = next;
            return true;
        });
    }

    @Api public void path(String from, String to, ScriptFunction done) throws ScriptException {
        UUID source = UUID.fromString(from);
        UUID target = UUID.fromString(to);
        game.call(done, () -> {
            removeDeletedDevices();
            if (!graph.containsVertex(source) || !graph.containsVertex(target)) return null;
            GraphPath<UUID, DefaultWeightedEdge> path = DijkstraShortestPath.findPathBetween(graph, source, target);
            return path == null ? null : Map.of("devices", path.getVertexList().stream().map(game.devices()::getFromHost).toList(),
                    "cost", path.getWeight());
        });
    }

    @Api public void topology(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            removeDeletedDevices();
            GraphCycleDetector.TopoResult<UUID> result = GraphCycleDetector.topologicalSort(graph.vertexSet(), this::dependencies);
            return Map.of("ordered", result.getSorted().stream().map(game.devices()::getFromHost).toList(),
                    "blocked", result.getNodesNotSorted().stream().sorted().map(game.devices()::getFromHost).toList());
        });
    }

    private List<UUID> dependencies(UUID node) {
        List<UUID> sources = new ArrayList<>();
        for (DefaultWeightedEdge edge : graph.incomingEdgesOf(node)) sources.add(graph.getEdgeSource(edge));
        return sources;
    }

    private void removeDeletedDevices() {
        GlobalDeviceManager devices = game.runtime.deviceManager();
        for (UUID id : List.copyOf(graph.vertexSet())) {
            if (devices.getDevice(id) == null) graph.removeVertex(id);
        }
    }

    private static DefaultDirectedWeightedGraph<UUID, DefaultWeightedEdge> newGraph() {
        return new DefaultDirectedWeightedGraph<>(DefaultWeightedEdge.class);
    }
}
