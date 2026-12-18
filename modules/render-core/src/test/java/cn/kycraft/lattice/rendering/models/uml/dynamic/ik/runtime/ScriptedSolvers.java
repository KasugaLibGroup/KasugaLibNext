package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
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

/** Deterministic custom backends for runtime isolation/rollback tests. */
final class ScriptedSolvers {

    enum Mode {
        WRITE_VALID,
        THROW,
        NONFINITE,
        FOREIGN,
        PROJECTIVE,
        BAD_NORMAL,
        NULL_ATTEMPT,
        OVER_BUDGET,
        FOREIGN_ANCESTOR
    }

    static final Set<IkCapability> POSITION_CAPS = Set.of(
            IkCapability.POSITION, IkCapability.FREE_ROTATION);

    private ScriptedSolvers() {
    }

    /** Provider whose solver behaviour is controlled per evaluate. */
    static final class Provider implements IkSolverProvider {

        private final String id;
        private final Set<IkCapability> capabilities;
        private final Supplier<Mode> mode;
        final List<Solver> created = new ArrayList<>();

        Provider(String id, Set<IkCapability> capabilities, Supplier<Mode> mode) {
            this.id = id;
            this.capabilities = capabilities;
            this.mode = mode;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public Set<IkCapability> capabilities() {
            return capabilities;
        }

        @Override
        public IkSolver create(BoundIkChain chain) {
            Solver solver = new Solver(chain, mode);
            created.add(solver);
            return solver;
        }
    }

    static final class Solver implements IkSolver {

        private final BoundIkChain chain;
        private final Supplier<Mode> mode;
        boolean closed;

        Solver(BoundIkChain chain, Supplier<Mode> mode) {
            this.chain = chain;
            this.mode = mode;
        }

        @Override
        public IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate) {
            switch (mode.get()) {
                case WRITE_VALID -> {
                    Transform correction = new Transform().mul(new Quaternionf().rotateY((float) Math.PI / 2f));
                    candidate.setCorrection(chain.links().get(0), correction);
                    candidate.refreshFrom(chain.links().get(0));
                    return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
                }
                case THROW -> throw new IllegalStateException("scripted backend failure");
                case NONFINITE -> {
                    Matrix4f matrix = new Matrix4f();
                    matrix.m00(Float.NaN);
                    candidate.setCorrection(chain.links().get(0),
                            new Transform(matrix, new Matrix3f()));
                    return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
                }
                case FOREIGN -> {
                    candidate.setCorrection(chain.effector(),
                            new Transform().mul(new Quaternionf().rotateX(0.2f)));
                    return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
                }
                case PROJECTIVE -> {
                    Matrix4f matrix = new Matrix4f();
                    matrix.m03(1f);
                    candidate.setCorrection(chain.links().get(0), new Transform(matrix, new Matrix3f()));
                    return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
                }
                case BAD_NORMAL -> {
                    Matrix3f normal = new Matrix3f();
                    normal.m00(Float.NaN);
                    candidate.setCorrection(chain.links().get(0), new Transform(new Matrix4f(), normal));
                    return IkSolveAttempt.of(IkSolveStatus.SATISFIED);
                }
                case NULL_ATTEMPT -> {
                    return null;
                }
                case OVER_BUDGET -> {
                    return new IkSolveAttempt(IkSolveStatus.SATISFIED, 0,
                            request.workBudget() + 1, List.of());
                }
                case FOREIGN_ANCESTOR -> {
                    Bone ancestor = chain.root().getParent();
                    if (ancestor != null) {
                        candidate.setCorrection(ancestor,
                                new Transform().mul(new Quaternionf().rotateY(0.8f)));
                    }
                    return IkSolveAttempt.of(IkSolveStatus.BACKEND_ERROR);
                }
            }
            throw new IllegalStateException("unreachable");
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    /** Provider that returns a solver for the first chain and fails creating the second. */
    static final class FailingCreateProvider implements IkSolverProvider {

        final List<Solver> created = new ArrayList<>();
        private int calls;

        @Override
        public String id() {
            return "test:failing";
        }

        @Override
        public Set<IkCapability> capabilities() {
            return POSITION_CAPS;
        }

        @Override
        public IkSolver create(BoundIkChain chain) {
            if (calls++ > 0) {
                throw new IllegalStateException("scripted constructor failure");
            }
            Solver solver = new Solver(chain, () -> Mode.WRITE_VALID);
            created.add(solver);
            return solver;
        }
    }
}
