package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import au.edu.federation.caliko.FabrikBone3D;
import au.edu.federation.caliko.FabrikJoint3D;
import au.edu.federation.caliko.FabrikChain3D;
import au.edu.federation.utils.Vec3f;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapabilityRequirements;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveAttempt;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 单链 Caliko 位置求解器。每个外层 pass 从候选 scratch 重建 FabrikChain3D，把解出的段方向
 * 逆映射为每个 link 的局部旋转，按 maxRotationStep 限步，并按需做 legacy Euler clamp。
 * 内层库迭代上限不作为实际步数上报；预算在启动每个 pass 前保守预留 {@code fabrikIterations + 1}。
 */
final class CalikoPositionSolver implements IkSolver {

    private static final float ZERO_SEGMENT_DISTANCE_SQUARED = 1.0e-12f;
    private static final float MIN_ROTATION_ANGLE = 1.0e-6f;

    private final cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain chain;
    private boolean closed;

    CalikoPositionSolver(cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain chain) {
        this.chain = chain;
    }

    @Override
    public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
        if (closed) {
            throw new IllegalStateException("solver is closed");
        }
        if (request.chain() != chain) {
            throw new IllegalArgumentException("request does not belong to this solver's bound chain");
        }
        var settings = request.settings();
        var target = request.target();
        var requirements = IkCapabilityRequirements.forChainInput(chain.definition(),
                target.mask(), target.weights());
        for (IkCapability required : requirements) {
            if (!CalikoPositionSolverProvider.CAPABILITIES.contains(required)) {
                return new IkSolveAttempt(IkSolveStatus.UNSUPPORTED, 0, 0,
                        List.of(diagnostic(IkDiagnostic.Code.UNSUPPORTED_TASK,
                                "caliko position solver cannot honour required capability " + required)));
            }
        }

        Vector3f goal = target.pose().position();
        float tolerance = settings.positionTolerance();
        float residual = measureEffectorDistance(pose, goal);
        // A neutral, already-satisfied chain must not be re-bent by FABRIK.
        if (residual <= tolerance) {
            return new IkSolveAttempt(IkSolveStatus.SATISFIED, 0, 0, List.of());
        }

        int workReserved = 0;
        int passes = 0;
        float previousResidual = Float.POSITIVE_INFINITY;
        IkSolveStatus status = IkSolveStatus.STALLED;
        for (int pass = 0; pass < settings.outerPasses(); pass++) {
            long reserve = (long) settings.fabrikIterations() + 1L;
            if ((long) workReserved + reserve > request.workBudget()) {
                status = IkSolveStatus.BUDGET_EXHAUSTED;
                break;
            }
            workReserved = (int) ((long) workReserved + reserve);
            passes++;
            if (!solvePass(pose, candidate, goal, settings, tolerance)) {
                status = IkSolveStatus.STALLED;
                break;
            }
            residual = measureEffectorDistance(pose, goal);
            if (residual <= tolerance) {
                status = IkSolveStatus.SATISFIED;
                break;
            }
            if (Math.abs(previousResidual - residual) < tolerance * 0.01f) {
                status = IkSolveStatus.STALLED;
                break;
            }
            previousResidual = residual;
        }
        return new IkSolveAttempt(status, passes, workReserved, List.of());
    }

    /**
     * 一个外层 pass：从候选 scratch 重建链、解算、把方向逆映射到每个 link 的局部旋转。
     * 返回 false 表示没有可解段（全部零段）。
     */
    private boolean solvePass(IkPoseAccess pose, IkPoseWriter candidate, Vector3f goal,
            cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings settings, float tolerance) {
        FabrikChain3D fabrik = new FabrikChain3D();
        fabrik.setMaxIterationAttempts(settings.fabrikIterations());
        fabrik.setSolveDistanceThreshold(tolerance);
        fabrik.setMinIterationChange(tolerance * 0.1f);

        List<Bone> activeLinks = new ArrayList<>();
        List<Bone> endpoints = new ArrayList<>();
        List<JointDefinition> activeJoints = new ArrayList<>();
        List<Bone> links = chain.links();
        for (int index = 0; index < links.size(); index++) {
            Bone link = links.get(index);
            Bone endpoint = index + 1 < links.size() ? links.get(index + 1) : chain.effector();
            Vector3f start = position(pose, link);
            Vector3f end = position(pose, endpoint);
            if (start.distanceSquared(end) < ZERO_SEGMENT_DISTANCE_SQUARED) {
                continue;
            }
            JointDefinition joint = chain.definition().links().get(index);
            FabrikBone3D segment = new FabrikBone3D(vec(start), vec(end));
            configureJoint(segment, joint, link, activeLinks.isEmpty(), pose);
            fabrik.addBone(segment);
            if (activeLinks.isEmpty()) configureBase(fabrik, joint, link, start, end, pose);
            activeLinks.add(link);
            endpoints.add(endpoint);
            activeJoints.add(chain.definition().links().get(index));
        }
        if (activeLinks.isEmpty()) {
            return false;
        }
        fabrik.solveForTarget(vec(goal));

        for (int index = 0; index < activeLinks.size(); index++) {
            Bone link = activeLinks.get(index);
            Bone endpoint = endpoints.get(index);
            Vector3f current = position(pose, endpoint).sub(position(pose, link));
            Vec3f solved = fabrik.getBone(index).getDirectionUV();
            Vector3f desired = new Vector3f(solved.x, solved.y, solved.z);
            Matrix4f inverse = absolute(pose, link).invertTransform();
            inverse.transformDirection(current);
            inverse.transformDirection(desired);
            if (current.lengthSquared() < ZERO_SEGMENT_DISTANCE_SQUARED
                    || desired.lengthSquared() < ZERO_SEGMENT_DISTANCE_SQUARED) {
                continue;
            }
            Quaternionf delta = new Quaternionf().rotationTo(current.normalize(), desired.normalize());
            clampStep(delta, settings.maxRotationStep());
            Transform correction = pose.readCorrection(link, new Transform());
            correction.mul(delta);
            JointDefinition joint = activeJoints.get(index);
            if (joint.legacyEulerMin() != null) {
                clampEuler(correction, joint);
            }
            candidate.setCorrection(link, correction);
            candidate.refreshFrom(link);
        }
        return true;
    }

    private static Quaternionf referenceRotation(IkPoseAccess pose, Bone link) {
        return absolute(pose, link).mul(pose.readCorrection(link, new Transform()).invert()).getRotation();
    }

    private static void configureJoint(FabrikBone3D segment, JointDefinition joint, Bone link,
            boolean base, IkPoseAccess pose) {
        if (base) return;
        if (joint.type() == JointType.LEGACY_ROTOR) {
            segment.setBallJointConstraintDegs((float) Math.toDegrees(joint.coneAngle()));
        } else if (joint.type() == JointType.LEGACY_HINGE) {
            Quaternionf rotation = referenceRotation(pose, link);
            Vector3f axis = rotation.transform(joint.axis());
            Vector3f reference = rotation.transform(joint.referenceDirection());
            float midpoint = (joint.min() + joint.max()) * 0.5f;
            new Quaternionf().rotationAxis(midpoint, axis).transform(reference);
            float halfRange = (float) Math.toDegrees((joint.max() - joint.min()) * 0.5f);
            FabrikJoint3D constraint = new FabrikJoint3D();
            constraint.setAsGlobalHinge(vec(axis), halfRange, halfRange, vec(reference));
            segment.setJoint(constraint);
        }
    }

    private static void configureBase(FabrikChain3D fabrik, JointDefinition joint, Bone link,
            Vector3f start, Vector3f end, IkPoseAccess pose) {
        if (joint.type() == JointType.LEGACY_ROTOR) {
            Vector3f direction = absolute(pose, link).invertTransform().transformDirection(new Vector3f(end).sub(start));
            referenceRotation(pose, link).transform(direction).normalize();
            fabrik.setRotorBaseboneConstraint(FabrikChain3D.BaseboneConstraintType3D.GLOBAL_ROTOR,
                    vec(direction), (float) Math.toDegrees(joint.coneAngle()));
        } else if (joint.type() == JointType.LEGACY_HINGE) {
            Quaternionf rotation = referenceRotation(pose, link);
            Vector3f axis = rotation.transform(joint.axis());
            Vector3f reference = rotation.transform(joint.referenceDirection());
            float midpoint = (joint.min() + joint.max()) * 0.5f;
            new Quaternionf().rotationAxis(midpoint, axis).transform(reference);
            float halfRange = (float) Math.toDegrees((joint.max() - joint.min()) * 0.5f);
            fabrik.setGlobalHingedBasebone(vec(axis), halfRange, halfRange, vec(reference));
        }
    }

    private float measureEffectorDistance(IkPoseAccess pose, Vector3f goal) {
        Transform effectorFrame = absolute(pose, chain.effector());
        return effectorFrame.getPosition().distance(goal);
    }

    private static void clampStep(Quaternionf delta, float maxRotationStep) {
        float angle = 2f * (float) Math.acos(Math.clamp(Math.abs(delta.w), 0f, 1f));
        if (angle > maxRotationStep && angle > MIN_ROTATION_ANGLE) {
            delta.set(new Quaternionf().slerp(delta, maxRotationStep / angle));
        }
    }

    private static void clampEuler(Transform correction, JointDefinition joint) {
        float[] min = joint.legacyEulerMin();
        float[] max = joint.legacyEulerMax();
        if (min == null || max == null || min.length != 3 || max.length != 3) {
            return;
        }
        Vector3f euler = correction.getRotation().getEulerAnglesXYZ(new Vector3f());
        euler.set(Math.clamp(euler.x, min[0], max[0]),
                Math.clamp(euler.y, min[1], max[1]),
                Math.clamp(euler.z, min[2], max[2]));
        correction.set(new Matrix4f().rotationXYZ(euler.x, euler.y, euler.z));
    }

    private static Vector3f position(IkPoseAccess pose, Bone bone) {
        return absolute(pose, bone).getPosition();
    }

    private static Transform absolute(IkPoseAccess pose, Bone bone) {
        return pose.readAbsolute(bone, new Transform());
    }

    private static Vec3f vec(Vector3f value) {
        return new Vec3f(value.x, value.y, value.z);
    }

    private static IkDiagnostic diagnostic(IkDiagnostic.Code code, String message) {
        return new IkDiagnostic(IkDiagnostic.Severity.ERROR, code, "$.chains", message);
    }

    @Override
    public void close() {
        closed = true;
    }
}
