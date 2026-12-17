package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DiamondDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofAxisLimit;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofState;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDofLimits;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.RotationDofLimits;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TranslationDofLimits;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.FailurePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.PosePolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SourceKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 严格的流式 JSON 解码器：只把调用方已提供的 JSON 文本映射为 canonical {@link IkAssetDefinition}。
 *
 * <p>实现刻意使用 {@link JsonReader} 的 token 遍历而不是 DOM/反射绑定：token 流能在任何覆盖发生前
 * 检测重复键，能在进入容器前执行深度上限，并能在每个字段上显式套用 snake_case 映射、默认值和
 * units 换算。所有几何/角度输入只在映射阶段转换一次；record 构造器抛出的不变量异常统一转成
 * {@link IkDiagnostic}，不会泄漏未分类异常。</p>
 */
final class IkAssetJsonDecoder {

    /** 16 pixel = 1 block 的源单位换算。 */
    private static final double PIXELS_PER_BLOCK = 16.0;
    /** 默认位置容差：0.01 pixel 的 canonical 值。 */
    private static final float DEFAULT_POSITION_TOLERANCE = 0.000625f;
    /** 默认朝向容差：0.1 degree 的 canonical 值。 */
    private static final float DEFAULT_ORIENTATION_TOLERANCE = (float) Math.toRadians(0.1);
    /** 默认旋转步长：45 degree 的 canonical 值。 */
    private static final float DEFAULT_MAX_ROTATION_STEP = (float) Math.toRadians(45.0);
    /** 默认 work unit 预算。 */
    private static final int DEFAULT_TOTAL_STEP_BUDGET = 256;
    /** Caliko 默认外循环次数。 */
    private static final int DEFAULT_CALIKO_OUTER_PASSES = 8;
    /** Caliko 默认 FABRIK 次数。 */
    private static final int DEFAULT_CALIKO_FABRIK_ITERATIONS = 16;

    private final IkParseOptions options;
    private final JsonReader reader;
    private int depth;

    private IkAssetJsonDecoder(String text, IkParseOptions options) {
        this.options = options;
        this.reader = new JsonReader(new StringReader(text));
        this.reader.setLenient(false);
    }

    /** 从已校验的 UTF-8 文本解码；调用方负责字节上限与文档级 unicode 校验。 */
    static IkAssetDefinition decode(String text, IkParseOptions options) {
        return new IkAssetJsonDecoder(text, options).run();
    }

    private IkAssetDefinition run() {
        try {
            JsonToken token = reader.peek();
            if (token != JsonToken.BEGIN_OBJECT) {
                throw ParseFailure.invalid("$", "top-level value must be a JSON object but was " + token);
            }
            RawAsset raw = readAsset();
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw ParseFailure.malformed("$", "trailing content after the top-level value");
            }
            return mapAsset(raw);
        } catch (ParseFailure failure) {
            throw failure;
        } catch (IOException exception) {
            // MalformedJsonException/EOFException 等词法错误；数值语法错误已就地分类。
            throw ParseFailure.malformed(reader.getPath(), describe(exception));
        } catch (RuntimeException exception) {
            throw ParseFailure.invalid("$", "unclassified decoding failure: " + describe(exception));
        }
    }

    // ------------------------------------------------------------------ 顶层

    private RawAsset readAsset() throws IOException {
        beginObject("$");
        Set<String> seen = new HashSet<>();
        RawAsset raw = new RawAsset();
        while (reader.hasNext()) {
            String name = nextName(seen, "$");
            String path = "$." + name;
            switch (name) {
                case "format_version" -> raw.formatVersion = readInt(path);
                case "units" -> raw.units = readUnits(path);
                case "roles" -> raw.roles = readStringArray(path);
                case "chains" -> raw.chains = readObjectArray(path, this::readChain);
                case "targets" -> raw.targets = readNullableObjectArray(path, this::readTarget);
                case "diamonds" -> raw.diamonds = readNullableObjectArray(path, this::readDiamond);
                default -> throw ParseFailure.unknownField(path, name);
            }
        }
        endObject("$");

        if (raw.formatVersion == null) {
            throw ParseFailure.missing("$", "format_version");
        }
        if (raw.formatVersion != 1) {
            throw ParseFailure.unsupportedVersion("$.format_version", raw.formatVersion);
        }
        if (raw.units == null) {
            throw ParseFailure.missing("$", "units");
        }
        if (raw.roles == null) {
            throw ParseFailure.missing("$", "roles");
        }
        if (raw.chains == null) {
            throw ParseFailure.missing("$", "chains");
        }
        if (raw.targets == null) {
            raw.targets = List.of();
        }
        if (raw.diamonds == null) {
            raw.diamonds = List.of();
        }
        return raw;
    }

    private RawUnits readUnits(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        String length = null;
        String angle = null;
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "length" -> length = readString(field);
                case "angle" -> angle = readString(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        if (length == null) {
            throw ParseFailure.missing(path, "length");
        }
        if (angle == null) {
            throw ParseFailure.missing(path, "angle");
        }
        if (!length.equals("pixel")) {
            throw ParseFailure.invalid(path + ".length", "length unit must be 'pixel' but was '" + length + "'");
        }
        if (!angle.equals("degree")) {
            throw ParseFailure.invalid(path + ".angle", "angle unit must be 'degree' but was '" + angle + "'");
        }
        return new RawUnits(length, angle);
    }

    // ------------------------------------------------------------------ chain

    private RawChain readChain(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawChain chain = new RawChain();
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "id" -> chain.id = readString(field);
                case "root" -> chain.root = readString(field);
                case "links" -> chain.links = readObjectArray(field, this::readJoint);
                case "effector_role" -> chain.effectorRole = readString(field);
                case "effector_offset" -> chain.effectorOffset = readNullablePose(field);
                case "terminal_joint" -> chain.terminalJoint = readNullableJoint(field);
                case "target_id" -> chain.targetId = readString(field);
                case "solver" -> chain.solver = readNullableSolver(field);
                case "failure_policy" -> chain.failurePolicy = readOptionalEnum(field, FailurePolicy.class);
                case "pose_policy" -> chain.posePolicy = readOptionalEnum(field, PosePolicy.class);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(chain.id, path, "id");
        require(chain.root, path, "root");
        require(chain.links, path, "links");
        require(chain.effectorRole, path, "effector_role");
        require(chain.targetId, path, "target_id");
        return chain;
    }

    private RawJoint readNullableJoint(String path) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return readJoint(path);
    }

    private RawJoint readJoint(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawJoint joint = new RawJoint();
        joint.fields = seen;
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "role" -> joint.role = readString(field);
                case "type" -> joint.type = readEnum(field, JointType.class);
                case "dof" -> joint.dof = readDof(field);
                case "reference" -> joint.reference = readOptionalEnum(field, JointReference.class);
                case "frame_orientation" -> joint.frameOrientation = readVector(field, 4, true);
                case "axis" -> joint.axis = readVector(field, 3, true);
                case "reference_direction" -> joint.referenceDirection = readVector(field, 3, true);
                case "min" -> joint.min = readDouble(field);
                case "max" -> joint.max = readDouble(field);
                case "legacy_euler_min" -> joint.legacyEulerMin = readVector(field, 3, true);
                case "legacy_euler_max" -> joint.legacyEulerMax = readVector(field, 3, true);
                case "cone_angle" -> joint.coneAngle = readDouble(field);
                case "twist_min" -> joint.twistMin = readNullableDouble(field);
                case "twist_max" -> joint.twistMax = readNullableDouble(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(joint.role, path, "role");
        require(joint.type, path, "type");
        return joint;
    }

    private RawDof readDof(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawDof dof = new RawDof();
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "rotation" -> dof.rotation = readDofAxes(field);
                case "translation" -> dof.translation = readDofAxes(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        if (dof.rotation == null && dof.translation == null) {
            throw ParseFailure.invalid(path, "dof requires rotation or translation");
        }
        return dof;
    }

    private RawAxis[] readDofAxes(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawAxis[] axes = new RawAxis[3];
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            int index = switch (name) {
                case "x" -> 0;
                case "y" -> 1;
                case "z" -> 2;
                default -> throw ParseFailure.unknownField(path + "." + name, name);
            };
            axes[index] = readDofAxis(path + "." + name);
        }
        endObject(path);
        for (int index = 0; index < 3; index++) {
            require(axes[index], path, List.of("x", "y", "z").get(index));
        }
        return axes;
    }

    private RawAxis readDofAxis(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawAxis axis = new RawAxis();
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "state" -> axis.state = readEnum(field, DofState.class);
                case "min" -> axis.min = readDouble(field);
                case "max" -> axis.max = readDouble(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(axis.state, path, "state");
        if (axis.state == DofState.LIMITED) {
            require(axis.min, path, "min");
            require(axis.max, path, "max");
        } else if (axis.min != null || axis.max != null) {
            throw ParseFailure.invalid(path, "only LIMITED permits min/max; FREE/LOCKED must omit them");
        }
        return axis;
    }

    // ------------------------------------------------------------------ solver

    private RawSolver readNullableSolver(String path) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return readSolver(path);
    }

    private RawSolver readSolver(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawSolver solver = new RawSolver();
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "algorithm" -> solver.algorithm = readString(field);
                case "position_tolerance" -> solver.positionTolerance = readDouble(field);
                case "orientation_tolerance" -> solver.orientationTolerance = readDouble(field);
                case "max_rotation_step" -> solver.maxRotationStep = readDouble(field);
                case "total_step_budget" -> solver.totalStepBudget = readInt(field);
                case "outer_passes" -> solver.outerPasses = readInt(field);
                case "fabrik_iterations" -> solver.fabrikIterations = readInt(field);
                case "iterations" -> solver.iterations = readInt(field);
                case "damping" -> solver.damping = readDouble(field);
                case "max_translation_step" -> solver.maxTranslationStep = readDouble(field);
                case "characteristic_length" -> solver.characteristicLength = readDouble(field);
                case "variable_scales" -> solver.variableScales = readVector(field, -1, true);
                case "seed_strategy" -> solver.seedStrategy = readNullableString(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(solver.algorithm, path, "algorithm");
        return solver;
    }

    // ------------------------------------------------------------------ target

    private RawTarget readTarget(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawTarget target = new RawTarget();
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "id" -> target.id = readString(field);
                case "mode" -> target.mode = readEnum(field, TargetMode.class);
                case "source_kind" -> target.sourceKind = readEnum(field, SourceKind.class);
                case "source_role" -> target.sourceRole = readNullableString(field);
                case "source_offset" -> target.sourceOffset = readNullablePose(field);
                case "constant_pose" -> target.constantPose = readNullablePose(field);
                case "constant_channels" -> target.constantChannels = readNullableMask(field);
                case "fallback_pose" -> target.fallbackPose = readNullablePose(field);
                case "mask" -> target.mask = readNullableMask(field);
                case "weights" -> target.weights = readNullableWeights(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(target.id, path, "id");
        require(target.mode, path, "mode");
        require(target.sourceKind, path, "source_kind");
        return target;
    }

    private RawMask readNullableMask(String path) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        beginObject(path);
        Set<String> seen = new HashSet<>();
        Boolean px = null;
        Boolean py = null;
        Boolean pz = null;
        Boolean rx = null;
        Boolean ry = null;
        Boolean rz = null;
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "px" -> px = readBoolean(field);
                case "py" -> py = readBoolean(field);
                case "pz" -> pz = readBoolean(field);
                case "rx" -> rx = readBoolean(field);
                case "ry" -> ry = readBoolean(field);
                case "rz" -> rz = readBoolean(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(px, path, "px");
        require(py, path, "py");
        require(pz, path, "pz");
        require(rx, path, "rx");
        require(ry, path, "ry");
        require(rz, path, "rz");
        return new RawMask(px, py, pz, rx, ry, rz);
    }

    private RawWeights readNullableWeights(String path) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        beginObject(path);
        Set<String> seen = new HashSet<>();
        Double position = null;
        Double orientation = null;
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "position" -> position = readDouble(field);
                case "orientation" -> orientation = readDouble(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(position, path, "position");
        require(orientation, path, "orientation");
        return new RawWeights(position, orientation);
    }

    // ------------------------------------------------------------------ pose / diamond

    private RawPose readNullablePose(String path) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        beginObject(path);
        Set<String> seen = new HashSet<>();
        double[] position = null;
        double[] orientation = null;
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "position" -> position = readVector(field, 3, false);
                case "orientation" -> orientation = readVector(field, 4, false);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(position, path, "position");
        require(orientation, path, "orientation");
        return new RawPose(position, orientation);
    }

    private RawDiamond readDiamond(String path) throws IOException {
        beginObject(path);
        Set<String> seen = new HashSet<>();
        RawDiamond diamond = new RawDiamond();
        while (reader.hasNext()) {
            String name = nextName(seen, path);
            String field = path + "." + name;
            switch (name) {
                case "id" -> diamond.id = readString(field);
                case "first_chain_id" -> diamond.firstChainId = readString(field);
                case "second_chain_id" -> diamond.secondChainId = readString(field);
                case "iterations" -> diamond.iterations = readInt(field);
                case "tolerance" -> diamond.tolerance = readDouble(field);
                default -> throw ParseFailure.unknownField(field, name);
            }
        }
        endObject(path);
        require(diamond.id, path, "id");
        require(diamond.firstChainId, path, "first_chain_id");
        require(diamond.secondChainId, path, "second_chain_id");
        require(diamond.iterations, path, "iterations");
        require(diamond.tolerance, path, "tolerance");
        return diamond;
    }

    // ------------------------------------------------------------------ 映射

    private IkAssetDefinition mapAsset(RawAsset raw) {
        if (raw.roles.isEmpty()) {
            throw ParseFailure.invalid("$.roles", "roles must be non-empty");
        }
        if (raw.chains.isEmpty()) {
            throw ParseFailure.invalid("$.chains", "chains must be non-empty");
        }
        List<ChainDefinition> chains = new ArrayList<>(raw.chains.size());
        for (int index = 0; index < raw.chains.size(); index++) {
            chains.add(mapChain(raw.chains.get(index), "$.chains[" + index + "]"));
        }
        List<TargetDefinition> targets = new ArrayList<>(raw.targets.size());
        for (int index = 0; index < raw.targets.size(); index++) {
            targets.add(mapTarget(raw.targets.get(index), "$.targets[" + index + "]"));
        }
        List<DiamondDefinition> diamonds = new ArrayList<>(raw.diamonds.size());
        for (int index = 0; index < raw.diamonds.size(); index++) {
            diamonds.add(mapDiamond(raw.diamonds.get(index), "$.diamonds[" + index + "]"));
        }
        try {
            return new IkAssetDefinition(1, raw.roles, chains, targets, diamonds);
        } catch (IllegalArgumentException exception) {
            throw ParseFailure.invalid("$", exception.getMessage());
        }
    }

    private ChainDefinition mapChain(RawChain raw, String path) {
        List<JointDefinition> links = new ArrayList<>(raw.links.size());
        for (int index = 0; index < raw.links.size(); index++) {
            links.add(mapJoint(raw.links.get(index), path + ".links[" + index + "]"));
        }
        JointDefinition terminalJoint = raw.terminalJoint == null ? null
                : mapJoint(raw.terminalJoint, path + ".terminal_joint");
        IkPose effectorOffset = raw.effectorOffset == null ? null
                : mapPose(raw.effectorOffset, path + ".effector_offset");
        SolverSettings solver = raw.solver == null ? null : mapSolver(raw.solver, path + ".solver");
        if (solver != null && solver.algorithm().equals("lattice:dls")) {
            int count = links.stream().mapToInt(link -> link.resolveDof().activeCount()).sum();
            if (solver.variableScales().length != count) {
                throw ParseFailure.invalid(path + ".solver.variable_scales",
                        "variable_scales length must equal compiled DOF count " + count);
            }
        }
        try {
            return new ChainDefinition(raw.id, raw.root, links, raw.effectorRole, effectorOffset,
                    terminalJoint, raw.targetId, solver, raw.failurePolicy, raw.posePolicy);
        } catch (IllegalArgumentException exception) {
            throw ParseFailure.invalid(path, exception.getMessage());
        }
    }

    private JointDefinition mapJoint(RawJoint raw, String path) {
        if (raw.dof != null) {
            for (String field : List.of("min", "max")) {
                if (raw.fields.contains(field)) {
                    throw ParseFailure.invalid(path + "." + field,
                            "dof and scalar min/max cannot coexist (dof 与标量 min/max 不能同时出现)");
                }
            }
            for (String field : List.of("legacy_euler_min", "legacy_euler_max", "cone_angle", "twist_min", "twist_max")) {
                if (raw.fields.contains(field)) {
                    throw ParseFailure.invalid(path + "." + field, "dof cannot coexist with preset limit fields");
                }
            }
            if (raw.reference == JointReference.INPUT) {
                throw ParseFailure.invalid(path + ".reference", "dof limits are relative to BIND; INPUT is not supported");
            }
        } else if (raw.type == JointType.HINGE || raw.type == JointType.PRISMATIC) {
            require(raw.min, path, "min");
            require(raw.max, path, "max");
        }
        float min = raw.min == null ? 0f : jointBound(raw.type, raw.min, path + ".min");
        float max = raw.max == null ? 0f : jointBound(raw.type, raw.max, path + ".max");
        JointDofLimits dof = raw.dof == null ? null : mapDof(raw.dof, path + ".dof");
        try {
            return new JointDefinition(raw.role, raw.type, raw.reference,
                    quaternion(raw.frameOrientation, path + ".frame_orientation"),
                    vector(raw.axis, path + ".axis"),
                    vector(raw.referenceDirection, path + ".reference_direction"),
                    min, max,
                    angleArray(raw.legacyEulerMin, path + ".legacy_euler_min"),
                    angleArray(raw.legacyEulerMax, path + ".legacy_euler_max"),
                    raw.coneAngle == null ? 0f : angle(path + ".cone_angle", raw.coneAngle),
                    raw.twistMin == null ? null : angle(path + ".twist_min", raw.twistMin),
                    raw.twistMax == null ? null : angle(path + ".twist_max", raw.twistMax), dof);
        } catch (IllegalArgumentException exception) {
            String location = exception.getMessage().startsWith("reference_direction") ? path + ".reference_direction"
                    : raw.dof != null && exception.getMessage().startsWith("axis") ? path + ".axis" : path;
            throw ParseFailure.invalid(location, exception.getMessage());
        }
    }

    private JointDofLimits mapDof(RawDof raw, String path) {
        DofAxisLimit[] rotation = mapDofAxes(raw.rotation, path + ".rotation", true);
        DofAxisLimit[] translation = mapDofAxes(raw.translation, path + ".translation", false);
        return new JointDofLimits(rotation == null ? null : new RotationDofLimits(rotation[0], rotation[1], rotation[2]),
                translation == null ? null : new TranslationDofLimits(translation[0], translation[1], translation[2]));
    }

    private DofAxisLimit[] mapDofAxes(RawAxis[] raw, String path, boolean rotation) {
        if (raw == null) { return null; }
        DofAxisLimit[] axes = new DofAxisLimit[3];
        for (int index = 0; index < 3; index++) {
            String field = path + "." + List.of("x", "y", "z").get(index);
            RawAxis axis = raw[index];
            if (axis.state == DofState.LIMITED && (axis.min > 0d || axis.max < 0d || axis.min >= axis.max)) {
                throw ParseFailure.invalid(field, "LIMITED bounds must contain zero and satisfy min < max");
            }
            if (axis.state == DofState.LIMITED && rotation && (axis.min < -180d || axis.max > 180d)) {
                throw ParseFailure.invalid(field, "rotation DOF bounds must be within [-180, 180] degrees");
            }
            float min = axis.min == null ? 0f : rotation ? angle(field + ".min", axis.min) : length(field + ".min", axis.min);
            float max = axis.max == null ? 0f : rotation ? angle(field + ".max", axis.max) : length(field + ".max", axis.max);
            try {
                axes[index] = new DofAxisLimit(axis.state, min, max);
            } catch (IllegalArgumentException exception) {
                throw ParseFailure.invalid(field, exception.getMessage());
            }
        }
        return axes;
    }

    private SolverSettings mapSolver(RawSolver raw, String path) {
        String algorithm = raw.algorithm;
        boolean caliko = algorithm.equals("lattice:caliko") || algorithm.equals("lattice:caliko_terminal");
        boolean dls = algorithm.equals("lattice:dls");
        if (dls) {
            require(raw.iterations, path, "iterations");
            require(raw.damping, path, "damping");
            require(raw.maxTranslationStep, path, "max_translation_step");
            require(raw.characteristicLength, path, "characteristic_length");
            require(raw.variableScales, path, "variable_scales");
            require(raw.seedStrategy, path, "seed_strategy");
        }
        float positionTolerance = raw.positionTolerance == null
                ? DEFAULT_POSITION_TOLERANCE : length(path + ".position_tolerance", raw.positionTolerance);
        float orientationTolerance = raw.orientationTolerance == null
                ? DEFAULT_ORIENTATION_TOLERANCE : angle(path + ".orientation_tolerance", raw.orientationTolerance);
        float maxRotationStep = raw.maxRotationStep == null
                ? DEFAULT_MAX_ROTATION_STEP : angle(path + ".max_rotation_step", raw.maxRotationStep);
        int totalStepBudget = raw.totalStepBudget == null ? DEFAULT_TOTAL_STEP_BUDGET : raw.totalStepBudget;
        int outerPasses = raw.outerPasses != null ? raw.outerPasses
                : caliko ? DEFAULT_CALIKO_OUTER_PASSES : 0;
        int fabrikIterations = raw.fabrikIterations != null ? raw.fabrikIterations
                : caliko ? DEFAULT_CALIKO_FABRIK_ITERATIONS : 0;
        int iterations = raw.iterations == null ? 0 : raw.iterations;
        float damping = raw.damping == null ? 0f : plainFloat(path + ".damping", raw.damping);
        float maxTranslationStep = raw.maxTranslationStep == null ? 0f
                : length(path + ".max_translation_step", raw.maxTranslationStep);
        float characteristicLength = raw.characteristicLength == null ? 0f
                : length(path + ".characteristic_length", raw.characteristicLength);
        float[] variableScales = raw.variableScales == null ? new float[0]
                : floatArray(raw.variableScales, path + ".variable_scales");
        for (float scale : variableScales) {
            if (!Float.isFinite(scale) || scale <= 0f) {
                throw ParseFailure.invalid(path + ".variable_scales", "variable_scales must be positive and finite");
            }
        }
        String seedStrategy = raw.seedStrategy == null ? "" : raw.seedStrategy;
        try {
            return new SolverSettings(algorithm, positionTolerance, orientationTolerance, maxRotationStep,
                    totalStepBudget, outerPasses, fabrikIterations, iterations, damping, maxTranslationStep,
                    characteristicLength, variableScales, seedStrategy);
        } catch (IllegalArgumentException exception) {
            throw ParseFailure.invalid(path, exception.getMessage());
        }
    }

    private TargetDefinition mapTarget(RawTarget raw, String path) {
        IkPose sourceOffset = raw.sourceOffset == null ? null : mapPose(raw.sourceOffset, path + ".source_offset");
        IkPose constantPose = raw.constantPose == null ? null : mapPose(raw.constantPose, path + ".constant_pose");
        IkPose fallbackPose = raw.fallbackPose == null ? null : mapPose(raw.fallbackPose, path + ".fallback_pose");
        IkTaskMask mask = raw.mask == null ? null
                : new IkTaskMask(raw.mask.px, raw.mask.py, raw.mask.pz, raw.mask.rx, raw.mask.ry, raw.mask.rz);
        IkTaskWeights weights = raw.weights == null ? null
                : mapWeights(raw.weights, path + ".weights");
        IkTaskMask constantChannels = raw.constantChannels == null ? null
                : new IkTaskMask(raw.constantChannels.px, raw.constantChannels.py, raw.constantChannels.pz,
                        raw.constantChannels.rx, raw.constantChannels.ry, raw.constantChannels.rz);
        try {
            return new TargetDefinition(raw.id, raw.mode, raw.sourceKind, raw.sourceRole, sourceOffset,
                    constantPose, fallbackPose, mask, weights, constantChannels);
        } catch (IllegalArgumentException exception) {
            String message = exception.getMessage();
            String location = message != null && message.startsWith("constant_channels") ? path + ".constant_channels"
                    : message != null && message.startsWith("constant_pose") ? path + ".constant_pose"
                    : path;
            throw ParseFailure.invalid(location, message);
        }
    }

    private IkTaskWeights mapWeights(RawWeights raw, String path) {
        float position = plainFloat(path + ".position", raw.position);
        float orientation = plainFloat(path + ".orientation", raw.orientation);
        try {
            return new IkTaskWeights(position, orientation);
        } catch (IllegalArgumentException exception) {
            throw ParseFailure.invalid(path, exception.getMessage());
        }
    }

    private DiamondDefinition mapDiamond(RawDiamond raw, String path) {
        float tolerance = length(path + ".tolerance", raw.tolerance);
        try {
            return new DiamondDefinition(raw.id, raw.firstChainId, raw.secondChainId, raw.iterations, tolerance);
        } catch (IllegalArgumentException exception) {
            throw ParseFailure.invalid(path, exception.getMessage());
        }
    }

    private IkPose mapPose(RawPose raw, String path) {
        Vector3f vector = new Vector3f(
                length(path + ".position[0]", raw.position[0]),
                length(path + ".position[1]", raw.position[1]),
                length(path + ".position[2]", raw.position[2]));
        Quaternionf quaternion = new Quaternionf(
                plainFloat(path + ".orientation[0]", raw.orientation[0]),
                plainFloat(path + ".orientation[1]", raw.orientation[1]),
                plainFloat(path + ".orientation[2]", raw.orientation[2]),
                plainFloat(path + ".orientation[3]", raw.orientation[3]));
        try {
            return new IkPose(vector, quaternion);
        } catch (IllegalArgumentException exception) {
            throw ParseFailure.invalid(path, exception.getMessage());
        }
    }

    // ------------------------------------------------------------------ 单位换算

    private static float jointBound(JointType type, double value, String path) {
        return switch (type) {
            case HINGE, LEGACY_HINGE -> angle(path, value);
            case PRISMATIC -> length(path, value);
            default -> plainFloat(path, value);
        };
    }

    /** 单位：block。pixel 输入只在这里除以 16 一次。 */
    private static float length(String path, double pixels) {
        return checkedFloat(path, pixels / PIXELS_PER_BLOCK);
    }

    /** 单位：radian。degree 输入只在这里转弧度一次。 */
    private static float angle(String path, double degrees) {
        return checkedFloat(path, Math.toRadians(degrees));
    }

    /** 单位：无。无单位数值（权重、quaternion、轴、尺度）原样收窄。 */
    private static float plainFloat(String path, double value) {
        return checkedFloat(path, value);
    }

    private static float checkedFloat(String path, double value) {
        float result = (float) value;
        if (!Float.isFinite(result)) {
            throw ParseFailure.invalid(path, "value overflows float: " + value);
        }
        return result;
    }

    private static float[] angleArray(double[] degrees, String path) {
        if (degrees == null) {
            return null;
        }
        float[] radians = new float[degrees.length];
        for (int index = 0; index < degrees.length; index++) {
            radians[index] = angle(path + "[" + index + "]", degrees[index]);
        }
        return radians;
    }

    private static float[] floatArray(double[] values, String path) {
        float[] result = new float[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = plainFloat(path + "[" + index + "]", values[index]);
        }
        return result;
    }

    private static Quaternionf quaternion(double[] values, String path) {
        if (values == null) {
            return null;
        }
        return new Quaternionf(
                plainFloat(path + "[0]", values[0]),
                plainFloat(path + "[1]", values[1]),
                plainFloat(path + "[2]", values[2]),
                plainFloat(path + "[3]", values[3]));
    }

    private static Vector3f vector(double[] values, String path) {
        if (values == null) {
            return null;
        }
        return new Vector3f(
                plainFloat(path + "[0]", values[0]),
                plainFloat(path + "[1]", values[1]),
                plainFloat(path + "[2]", values[2]));
    }

    // ------------------------------------------------------------------ token 读取

    private void beginObject(String path) throws IOException {
        JsonToken token = reader.peek();
        if (token != JsonToken.BEGIN_OBJECT) {
            throw ParseFailure.invalid(path, "expected object but was " + token);
        }
        enterContainer(path);
        reader.beginObject();
    }

    private void endObject(String path) throws IOException {
        reader.endObject();
        depth--;
    }

    private void beginArray(String path) throws IOException {
        JsonToken token = reader.peek();
        if (token != JsonToken.BEGIN_ARRAY) {
            throw ParseFailure.invalid(path, "expected array but was " + token);
        }
        enterContainer(path);
        reader.beginArray();
    }

    private void endArray(String path) throws IOException {
        reader.endArray();
        depth--;
    }

    private void enterContainer(String path) {
        depth++;
        if (depth > options.maximumDepth()) {
            throw ParseFailure.limit(path, "nesting depth exceeds maximumDepth " + options.maximumDepth());
        }
    }

    private String nextName(Set<String> seen, String objectPath) throws IOException {
        JsonToken token = reader.peek();
        if (token != JsonToken.NAME) {
            throw ParseFailure.invalid(objectPath, "expected object key but was " + token);
        }
        String name = reader.nextName();
        requireWellFormed(name, objectPath);
        if (!seen.add(name)) {
            throw ParseFailure.duplicate(objectPath + "." + name, name);
        }
        return name;
    }

    private String readString(String path) throws IOException {
        JsonToken token = reader.peek();
        if (token != JsonToken.STRING) {
            throw ParseFailure.invalid(path, "expected string but was " + token);
        }
        String value = reader.nextString();
        requireWellFormed(value, path);
        return value;
    }

    private String readNullableString(String path) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return readString(path);
    }

    private boolean readBoolean(String path) throws IOException {
        JsonToken token = reader.peek();
        if (token != JsonToken.BOOLEAN) {
            throw ParseFailure.invalid(path, "expected boolean but was " + token);
        }
        return reader.nextBoolean();
    }

    private int readInt(String path) throws IOException {
        JsonToken token = reader.peek();
        if (token != JsonToken.NUMBER) {
            throw ParseFailure.invalid(path, "expected integer but was " + token);
        }
        String literal = reader.nextString();
        try {
            return new BigDecimal(literal).intValueExact();
        } catch (NumberFormatException | ArithmeticException exception) {
            throw ParseFailure.invalid(path, "expected a 32-bit integer but was " + literal);
        }
    }

    private double readDouble(String path) throws IOException {
        JsonToken token = reader.peek();
        if (token != JsonToken.NUMBER) {
            throw ParseFailure.invalid(path, "expected number but was " + token);
        }
        double value;
        try {
            value = reader.nextDouble();
        } catch (NumberFormatException exception) {
            throw ParseFailure.invalid(path, "expected number but was " + exception.getMessage());
        }
        if (!Double.isFinite(value)) {
            throw ParseFailure.invalid(path, "number must be finite");
        }
        return value;
    }

    private Double readNullableDouble(String path) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return readDouble(path);
    }

    private <E extends Enum<E>> E readEnum(String path, Class<E> type) throws IOException {
        String value = readString(path);
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException exception) {
            throw ParseFailure.invalid(path, "unknown " + type.getSimpleName() + " value: " + value);
        }
    }

    private <E extends Enum<E>> E readOptionalEnum(String path, Class<E> type) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return readEnum(path, type);
    }

    /**
     * 读取定长数值数组。长度为 -1 表示任意长度（DLS variable_scales）。
     * nullable 为 true 时 JSON null 映射为 null；否则 null 是非法形状。
     */
    private double[] readVector(String path, int expectedLength, boolean nullable) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            if (!nullable) {
                throw ParseFailure.invalid(path, "expected an array of numbers but was NULL");
            }
            reader.nextNull();
            return null;
        }
        beginArray(path);
        List<Double> values = new ArrayList<>();
        while (reader.hasNext()) {
            int index = values.size();
            values.add(readDouble(path + "[" + index + "]"));
        }
        endArray(path);
        if (expectedLength >= 0 && values.size() != expectedLength) {
            throw ParseFailure.invalid(path,
                    "expected " + expectedLength + " number(s) but found " + values.size());
        }
        double[] result = new double[values.size()];
        for (int index = 0; index < result.length; index++) {
            result[index] = values.get(index);
        }
        return result;
    }

    private List<String> readStringArray(String path) throws IOException {
        beginArray(path);
        List<String> values = new ArrayList<>();
        while (reader.hasNext()) {
            values.add(readString(path + "[" + values.size() + "]"));
        }
        endArray(path);
        return values;
    }

    private <T> List<T> readObjectArray(String path, ObjectReader<T> elementReader) throws IOException {
        beginArray(path);
        List<T> values = new ArrayList<>();
        while (reader.hasNext()) {
            String elementPath = path + "[" + values.size() + "]";
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                throw ParseFailure.invalid(elementPath, "expected object but was " + reader.peek());
            }
            values.add(elementReader.read(elementPath));
        }
        endArray(path);
        return values;
    }

    private <T> List<T> readNullableObjectArray(String path, ObjectReader<T> elementReader) throws IOException {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull();
            return null;
        }
        return readObjectArray(path, elementReader);
    }

    private static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private static void require(Object value, String path, String field) {
        if (value == null) {
            throw ParseFailure.missing(path, field);
        }
    }

    /**
     * 单位：无。JSON 字符串内部不允许未转义的 U+0000..U+001F，也不允许反斜杠后跟非 JSON 转义字符。
     * Gson 的严格读取器接受原始控制字符，并且把反斜杠后紧跟 LF 或单引号当作合法转义，因此这里在
     * token 解析前做一次线性扫描：只跟踪“是否在字符串内”和“前一个字符是否为反斜杠”。字符串外的普通
     * 空白（含换行/制表）不受影响；JSON 转义集 {@code " \ / b f n r t u} 保持合法，u 转义的四位
     * 十六进制继续由 JsonReader 校验。
     */
    static void requireNoRawControlCharacters(String text) {
        boolean inString = false;
        boolean escaped = false;
        int line = 1;
        int column = 1;
        for (int index = 0; index < text.length(); index++) {
            char unit = text.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                    if (unit <= 0x1F) {
                        throw ParseFailure.malformed("$", "raw control character U+"
                                + String.format("%04X", (int) unit)
                                + " after a backslash inside a JSON string at line " + line
                                + " column " + column);
                    }
                    if (!isJsonEscape(unit)) {
                        throw ParseFailure.malformed("$", "invalid JSON escape sequence \\" + unit
                                + " inside a JSON string at line " + line + " column " + column);
                    }
                } else if (unit == '\\') {
                    escaped = true;
                } else if (unit == '"') {
                    inString = false;
                } else if (unit <= 0x1F) {
                    throw ParseFailure.malformed("$", "raw control character U+"
                            + String.format("%04X", (int) unit) + " inside a JSON string at line " + line
                            + " column " + column);
                }
            } else if (unit == '"') {
                inString = true;
            }
            if (unit == '\n') {
                line++;
                column = 1;
            } else {
                column++;
            }
        }
    }

    /** 单位：无。JSON 允许的转义字符；{@code u} 后的十六进制由 JsonReader 继续校验。 */
    private static boolean isJsonEscape(char unit) {
        return unit == '"' || unit == '\\' || unit == '/' || unit == 'b' || unit == 'f'
                || unit == 'n' || unit == 'r' || unit == 't' || unit == 'u';
    }

    /**
     * 单位：无。UTF-16 文本必须由完整代理对组成；未配对代理项无法表示为合法 UTF-8 输入。
     */
    static void requireWellFormed(String value, String path) {
        for (int index = 0; index < value.length(); index++) {
            char unit = value.charAt(index);
            if (Character.isHighSurrogate(unit)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    throw ParseFailure.invalid(path, "unpaired high surrogate at index " + index);
                }
                index++;
            } else if (Character.isLowSurrogate(unit)) {
                throw ParseFailure.invalid(path, "unpaired low surrogate at index " + index);
            }
        }
    }

    /** 单位：byte。计算 UTF-8 表示长度，同时校验代理项；不分配编码缓冲区。 */
    static long utf8Length(String value, String path) {
        long total = 0;
        for (int index = 0; index < value.length(); index++) {
            char unit = value.charAt(index);
            if (unit < 0x80) {
                total += 1;
            } else if (unit < 0x800) {
                total += 2;
            } else if (Character.isHighSurrogate(unit)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    throw ParseFailure.invalid(path, "unpaired high surrogate at index " + index);
                }
                total += 4;
                index++;
            } else if (Character.isLowSurrogate(unit)) {
                throw ParseFailure.invalid(path, "unpaired low surrogate at index " + index);
            } else {
                total += 3;
            }
        }
        return total;
    }

    /** 严格 UTF-8 解码；畸形和不可映射输入都拒绝，不做替换。 */
    static String decodeUtf8(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();
    }

    // ------------------------------------------------------------------ 内部载体

    @FunctionalInterface
    private interface ObjectReader<T> {
        T read(String path) throws IOException;
    }

    private static final class RawAsset {
        Integer formatVersion;
        RawUnits units;
        List<String> roles;
        List<RawChain> chains;
        List<RawTarget> targets;
        List<RawDiamond> diamonds;
    }

    private record RawUnits(String length, String angle) {
    }

    private static final class RawChain {
        String id;
        String root;
        List<RawJoint> links;
        String effectorRole;
        RawPose effectorOffset;
        RawJoint terminalJoint;
        String targetId;
        RawSolver solver;
        FailurePolicy failurePolicy;
        PosePolicy posePolicy;
    }

    private static final class RawJoint {
        Set<String> fields;
        RawDof dof;
        String role;
        JointType type;
        JointReference reference;
        double[] frameOrientation;
        double[] axis;
        double[] referenceDirection;
        Double min;
        Double max;
        double[] legacyEulerMin;
        double[] legacyEulerMax;
        Double coneAngle;
        Double twistMin;
        Double twistMax;
    }

    private static final class RawDof {
        RawAxis[] rotation;
        RawAxis[] translation;
    }

    private static final class RawAxis {
        DofState state;
        Double min;
        Double max;
    }

    private static final class RawSolver {
        String algorithm;
        Double positionTolerance;
        Double orientationTolerance;
        Double maxRotationStep;
        Integer totalStepBudget;
        Integer outerPasses;
        Integer fabrikIterations;
        Integer iterations;
        Double damping;
        Double maxTranslationStep;
        Double characteristicLength;
        double[] variableScales;
        String seedStrategy;
    }

    private static final class RawTarget {
        String id;
        TargetMode mode;
        SourceKind sourceKind;
        String sourceRole;
        RawPose sourceOffset;
        RawPose constantPose;
        RawPose fallbackPose;
        RawMask mask;
        RawWeights weights;
        RawMask constantChannels;
    }

    private record RawPose(double[] position, double[] orientation) {
    }

    private record RawMask(boolean px, boolean py, boolean pz, boolean rx, boolean ry, boolean rz) {
    }

    private record RawWeights(double position, double orientation) {
    }

    private static final class RawDiamond {
        String id;
        String firstChainId;
        String secondChainId;
        Integer iterations;
        Double tolerance;
    }

    /** 内部诊断异常：把分类和路径带到顶层，避免用字符串拼装控制流。 */
    static final class ParseFailure extends RuntimeException {
        private final IkDiagnostic diagnostic;

        private ParseFailure(IkDiagnostic diagnostic) {
            super(diagnostic.message(), null, false, false);
            this.diagnostic = diagnostic;
        }

        IkDiagnostic diagnostic() {
            return diagnostic;
        }

        static ParseFailure of(IkDiagnostic.Code code, String path, String message) {
            return new ParseFailure(new IkDiagnostic(IkDiagnostic.Severity.ERROR, code, path, message));
        }

        static ParseFailure malformed(String path, String message) {
            return of(IkDiagnostic.Code.MALFORMED_JSON, path, "malformed JSON: " + message);
        }

        static ParseFailure invalidUtf8(String path, String message) {
            return of(IkDiagnostic.Code.INVALID_UTF8, path, "invalid UTF-8: " + message);
        }

        static ParseFailure limit(String path, String message) {
            return of(IkDiagnostic.Code.LIMIT_EXCEEDED, path, message);
        }

        static ParseFailure duplicate(String path, String key) {
            return of(IkDiagnostic.Code.DUPLICATE_KEY, path, "duplicate object key: " + key);
        }

        static ParseFailure unknownField(String path, String key) {
            return of(IkDiagnostic.Code.UNKNOWN_FIELD, path, "unknown core field: " + key);
        }

        static ParseFailure unsupportedVersion(String path, int version) {
            return of(IkDiagnostic.Code.UNSUPPORTED_VERSION, path,
                    "unsupported format_version: " + version + " (expected 1)");
        }

        static ParseFailure invalid(String path, String message) {
            return of(IkDiagnostic.Code.INVALID_VALUE, path, message);
        }

        static ParseFailure missing(String path, String field) {
            return of(IkDiagnostic.Code.INVALID_VALUE, path + "." + field,
                    "missing required field: " + field);
        }
    }
}
