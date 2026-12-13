package lib.kasuga.rendering.models.mc.component;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lib.kasuga.rendering.models.uml.dynamic.ik.IkRuntime;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import lib.kasuga.rendering.models.uml.dynamic.ik.codec.IkAssetParser;
import lib.kasuga.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import lib.kasuga.rendering.models.uml.structure.skeleton.Bone;
import lib.kasuga.rendering.models.uml.structure.skeleton.Skeleton;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Reads an already decoded bbmodel extension; UUIDs never enter the core asset parser. */
public final class EmbeddedIkReader {
    private static final String PATH = "$.kasuga_lib.ik";

    private EmbeddedIkReader() {}

    public record Result(Optional<BoundIkRig> rig, List<IkDiagnostic> diagnostics) {
        public Result {
            rig = java.util.Objects.requireNonNull(rig);
            diagnostics = List.copyOf(diagnostics);
        }
    }

    /** Missing IK is a normal, empty result; malformed embedded content is a diagnostic. */
    public static Result read(JsonObject bbmodel, Skeleton skeleton) {
        try {
            return readComponents(bbmodel == null ? null : object(bbmodel.get("kasuga_lib")), skeleton);
        } catch (RuntimeException failure) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, PATH, message(failure));
        }
    }

    /** Entry point for BbModelDefinition.components(), which already contains kasuga_lib. */
    public static Result readComponents(JsonObject components, Skeleton skeleton) {
        if (components == null || !components.has("ik")) return new Result(Optional.empty(), List.of());
        try {
            if (!skeleton.getDynamics().ikChains().isEmpty()) {
                return new Result(Optional.empty(), List.of(new IkDiagnostic(IkDiagnostic.Severity.WARNING,
                        IkDiagnostic.Code.UNSUPPORTED, PATH, "embedded IK ignored because legacy IK chains are present")));
            }
            JsonObject ik = requiredObject(components.get("ik"));
            JsonObject asset = requiredObject(ik.get("asset"));
            var parsed = IkAssetParser.parse(asset.toString());
            List<IkDiagnostic> diagnostics = new ArrayList<>();
            for (IkDiagnostic diagnostic : parsed.diagnostics()) {
                diagnostics.add(new IkDiagnostic(diagnostic.severity(), diagnostic.code(),
                        PATH + ".asset" + diagnostic.path().substring(1), diagnostic.message()));
            }
            if (!parsed.isSuccess()) return new Result(Optional.empty(), diagnostics);
            JsonObject roles = requiredObject(ik.get("role_bindings"));
            Map<String, String> namesById = new HashMap<>();
            JsonElement bones = components.get("bones");
            if (bones == null || !bones.isJsonArray()) throw new IllegalArgumentException("bones must be an array");
            for (JsonElement value : bones.getAsJsonArray()) {
                JsonObject bone = requiredObject(value);
                String id = string(bone.get("id")), name = string(bone.get("name"));
                if (namesById.putIfAbsent(id, name) != null)
                    return failure(IkDiagnostic.Code.ROLE_BINDING_MISMATCH, PATH + ".role_bindings", "duplicate bone UUID: " + id);
            }
            Map<String, Bone> bindings = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> role : roles.entrySet()) {
                String id = string(role.getValue()), name = namesById.get(id);
                if (name == null) return failure(IkDiagnostic.Code.ROLE_BINDING_MISMATCH,
                        PATH + ".role_bindings." + role.getKey(), "missing bone UUID: " + id);
                Bone match = null;
                for (Bone bone : skeleton.getBones()) if (bone.getName().equals(name)) {
                    if (match != null) return failure(IkDiagnostic.Code.ROLE_BINDING_MISMATCH,
                            PATH + ".role_bindings." + role.getKey(), "ambiguous skeleton bone name: " + name);
                    match = bone;
                }
                if (match == null) return failure(IkDiagnostic.Code.ROLE_BINDING_MISMATCH,
                        PATH + ".role_bindings." + role.getKey(), "missing skeleton bone name: " + name);
                bindings.put(role.getKey(), match);
            }
            var bound = IkRigBinder.bind(parsed.definition().orElseThrow(), skeleton, bindings);
            for (IkDiagnostic diagnostic : bound.diagnostics()) diagnostics.add(new IkDiagnostic(
                    diagnostic.severity(), diagnostic.code(), PATH + diagnostic.path().substring(1), diagnostic.message()));
            if (!bound.isSuccess()) return new Result(Optional.empty(), diagnostics);
            // Binding also supports future features. Reject those unavailable to the current runtime here,
            // so bad content cannot defer an exception until a model instance is constructed.
            try (IkRuntime ignored = IkRuntime.create(bound.rig().orElseThrow(), IkSolverRegistry.defaults())) {
                return new Result(bound.rig(), diagnostics);
            }
        } catch (UnsupportedOperationException failure) {
            return failure(IkDiagnostic.Code.NOT_IMPLEMENTED, PATH, message(failure));
        } catch (RuntimeException failure) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, PATH, message(failure));
        }
    }

    private static Result failure(IkDiagnostic.Code code, String path, String message) {
        return new Result(Optional.empty(), List.of(new IkDiagnostic(IkDiagnostic.Severity.ERROR, code, path, message)));
    }
    private static JsonObject object(JsonElement value) {
        return value == null || value.isJsonNull() ? null : requiredObject(value);
    }
    private static JsonObject requiredObject(JsonElement value) {
        if (value == null || !value.isJsonObject()) throw new IllegalArgumentException("expected JSON object");
        return value.getAsJsonObject();
    }
    private static String string(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().isBlank()) throw new IllegalArgumentException("expected nonblank string");
        return value.getAsString();
    }
    private static String message(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank()
                ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
