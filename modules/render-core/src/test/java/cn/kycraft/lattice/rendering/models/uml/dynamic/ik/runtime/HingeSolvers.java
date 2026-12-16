package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkCapability;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveAttempt;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolveRequest;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverProvider;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * Deterministic custom HINGE backend. It derives each correction from known literal bind, frame,
 * axis and q values, not from the runtime projection under test.
 */
final class HingeSolvers {

    enum Mode {
        PURE,
        OFF_AXIS,
        THROW
    }

    static final Set<IkCapability> CAPABILITIES = Set.of(IkCapability.POSITION, IkCapability.HINGE,
            IkCapability.BIND_REFERENCE, IkCapability.JOINT_FRAME);

    private HingeSolvers() {
    }

    static final class Provider implements IkSolverProvider {

        private final String id;
        private final Map<String, Float> angles;
        private final Supplier<Mode> mode;

        Provider(String id, Map<String, Float> angles, Supplier<Mode> mode) {
            this.id = id;
            this.angles = angles;
            this.mode = mode;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public Set<IkCapability> capabilities() {
            return CAPABILITIES;
        }

        @Override
        public IkSolver create(BoundIkChain chain) {
            return new Solver(chain, angles, mode);
        }
    }

    static final class Solver implements IkSolver {

        private final BoundIkChain chain;
        private final Map<String, Float> angles;
        private final Supplier<Mode> mode;

        Solver(BoundIkChain chain, Map<String, Float> angles, Supplier<Mode> mode) {
            this.chain = chain;
            this.angles = angles;
            this.mode = mode;
        }

        @Override
        public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
            Mode current = mode.get();
            if (current == Mode.THROW) {
                throw new IllegalStateException("scripted hinge failure");
            }
            List<JointDefinition> joints = chain.definition().links();
            for (int index = 0; index < chain.links().size(); index++) {
                JointDefinition joint = joints.get(index);
                if (joint.type() != JointType.HINGE) {
                    continue;
                }
                Bone bone = chain.links().get(index);
                float q = angles.getOrDefault(joint.role(), 0f);
                Quaternionf frame = joint.frameOrientation();
                Vector3f axis = joint.axis();
                Quaternionf axisRotation = new Quaternionf().rotationAxis(q, axis);
                Quaternionf inFrame = new Quaternionf(frame)
                        .mul(axisRotation)
                        .mul(new Quaternionf(frame).conjugate());
                Quaternionf desired = new Quaternionf(
                        pose.readBindLocal(bone, new Transform()).getRotation()).mul(inFrame);
                if (current == Mode.OFF_AXIS) {
                    desired.mul(new Quaternionf().rotationAxis(0.2f, new Vector3f(1f, 0f, 0f)));
                }
                Quaternionf base = pose.readBaseLocal(bone, new Transform()).getRotation();
                Quaternionf correction = new Quaternionf(base).conjugate().mul(desired).normalize();
                candidate.setCorrection(bone, new Transform().mul(correction));
            }
            candidate.refreshFrom(chain.root());
            return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
        }

        @Override
        public void close() {
        }
    }
}
