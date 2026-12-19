package cn.kycraft.lattice.rendering.models.uml.dynamic.physics;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.BallJoint;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.Frames;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.PhysicsJoint;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RigidBodyWorld;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.SimBody;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One origin-local Box3D scene shared by several independently skinned models.
 * Bodies from different ragdolls collide in the same native world and may be
 * connected by generic Box3D joints.
 */
public final class ModelPhysicsScene implements AutoCloseable {
    /** Default subdivision count per fixed simulation step. */
    public static final int DEFAULT_SUBSTEP_COUNT = 8;

    private final RigidBodyWorld world;
    private final List<SkeletonRagdoll> ragdolls = new ArrayList<>();
    private final Map<SimBody, SkeletonRagdoll> ownerByBody = new IdentityHashMap<>();
    private int nextSelfCollisionGroup = -1;
    private boolean closed;
    private boolean stepping;

    private final RigidBodyWorld.KinematicDriver driver = new RigidBodyWorld.KinematicDriver() {
        @Override public void beginStep(RigidBodyWorld simulatedWorld) {
            for (SkeletonRagdoll state : ragdolls) {
                if (state.enabled()) state.modelInstance().getTickLoop().beforePhysicsStep();
            }
        }

        @Override
        public Frames.Pose kinematicTarget(SimBody body) {
            SkeletonRagdoll owner = ownerByBody.get(body);
            return owner == null ? new Frames.Pose(body.positionRef(), body.rotationRef())
                    : owner.sharedKinematicTarget(body);
        }
    };

    /**
     * Opens an empty shared scene with {@link #DEFAULT_SUBSTEP_COUNT} substeps.
     *
     * @param worldOrigin finite host-world point corresponding to the simulation origin
     * @throws NullPointerException if {@code worldOrigin} is null
     * @throws IllegalArgumentException if the origin is not finite
     */
    public ModelPhysicsScene(Vector3dc worldOrigin) {
        this(worldOrigin, DEFAULT_SUBSTEP_COUNT);
    }

    /**
     * Opens an empty native physics world shared by this scene's models.
     *
     * @param worldOrigin finite host-world point corresponding to the simulation origin, copied
     * @param substepCount subdivisions per fixed step, from 1 through 50
     * @throws NullPointerException if {@code worldOrigin} is null
     * @throws IllegalArgumentException if the origin is not finite or the substep count is out of range
     */
    public ModelPhysicsScene(Vector3dc worldOrigin, int substepCount) {
        world = new RigidBodyWorld(List.of(), List.of(), substepCount);
        world.setWorldOrigin(Objects.requireNonNull(worldOrigin, "worldOrigin"));
        // Each ragdoll receives a distinct negative Box3D group, disabling
        // self-contact without suppressing contact with other models.
        world.setSelfCollisionsEnabled(true);
    }

    /** @return an independent copy of the scene's host-world anchor */
    public Vector3d worldOrigin() { return world.worldOrigin(); }
    /**
     * Returns the live world for configuration and queries. The scene owns its
     * lifetime and coordinates stepping with its models' pose pipelines.
     *
     * @return the world used by all attached ragdolls
     */
    public RigidBodyWorld world() { return world; }
    /** @return an unmodifiable live view of the ragdolls currently attached to the scene */
    public List<SkeletonRagdoll> ragdolls() { return Collections.unmodifiableList(ragdolls); }
    /** @return whether the scene has been closed, including a close that failed during cleanup */
    public boolean closed() { return closed; }

    /**
     * Enables model physics in this scene. An existing ragdoll with the same
     * profile is moved here if necessary; a different profile replaces it.
     *
     * @param instance model that owns the skeletal state
     * @param profile ragdoll profile, or {@code null} for the default
     * @return the enabled ragdoll, or {@code null} if the native backend is unavailable
     * @throws NullPointerException if the model is null
     * @throws IllegalStateException if the scene or model is closed
     */
    public SkeletonRagdoll attach(ModelInstance instance, SkeletonRagdoll.Profile profile) {
        ensureOpen();
        return Objects.requireNonNull(instance, "instance").enablePhysics(this, profile);
    }

    /**
     * Enables model physics in this scene with the default ragdoll profile.
     *
     * @param instance model that owns the skeletal state
     * @return the enabled ragdoll, or {@code null} if the native backend is unavailable
     * @throws NullPointerException if the model is null
     * @throws IllegalStateException if the scene or model is closed
     */
    public SkeletonRagdoll attach(ModelInstance instance) {
        ensureOpen();
        return Objects.requireNonNull(instance, "instance").enablePhysics(this, null);
    }

    int allocateSelfCollisionGroup() {
        ensureOpen();
        if (nextSelfCollisionGroup == Integer.MIN_VALUE) {
            throw new IllegalStateException("shared scene exhausted Box3D self-collision groups");
        }
        return nextSelfCollisionGroup--;
    }

    void register(SkeletonRagdoll ragdoll) {
        ensureOpen();
        if (ragdolls.contains(ragdoll)) return;
        ragdolls.add(ragdoll);
        for (SkeletonRagdoll.Body body : ragdoll.allBodies()) {
            ownerByBody.put(body, ragdoll);
            world.add(body);
        }
        for (SkeletonRagdoll.Joint joint : ragdoll.allJoints()) world.add(joint);
    }

    void detach(SkeletonRagdoll ragdoll) {
        if (!ragdolls.remove(ragdoll)) return;
        for (SkeletonRagdoll.Body body : ragdoll.allBodies()) {
            ownerByBody.remove(body);
            world.remove(body);
        }
    }

    /**
     * Adds a joint between two registered ragdoll bodies. The bodies may be
     * owned by different models in this scene.
     *
     * @param joint constraint whose two bodies are attached here
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalArgumentException if either body is not registered with this scene
     * @throws IllegalStateException if the scene is closed
     */
    public void addJoint(PhysicsJoint joint) {
        ensureSharedBodies(joint.bodyA(), joint.bodyB());
        world.add(joint);
    }

    /**
     * Removes a joint from the shared world without detaching either body.
     * If the joint is absent, nothing changes.
     *
     * @param joint constraint to remove
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalStateException if the world is closed
     */
    public void removeJoint(PhysicsJoint joint) {
        world.remove(Objects.requireNonNull(joint, "joint"));
    }

    /**
     * Adds a joint between two registered ragdoll bodies. The bodies may be
     * owned by different models in this scene.
     *
     * @param joint constraint whose two bodies are attached here
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalArgumentException if either body is not registered with this scene
     * @throws IllegalStateException if the scene is closed
     */
    public void addJoint(BallJoint joint) {
        ensureSharedBodies(joint.bodyA(), joint.bodyB());
        world.add(joint);
    }

    /**
     * Removes a joint from the shared world without detaching either body.
     * If the joint is absent, nothing changes.
     *
     * @param joint constraint to remove
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalStateException if the world is closed
     */
    public void removeJoint(BallJoint joint) {
        world.remove(Objects.requireNonNull(joint, "joint"));
    }

    private void ensureSharedBodies(SimBody a, SimBody b) {
        ensureOpen();
        SkeletonRagdoll ownerA = ownerByBody.get(Objects.requireNonNull(a, "bodyA"));
        SkeletonRagdoll ownerB = ownerByBody.get(Objects.requireNonNull(b, "bodyB"));
        if (ownerA == null || ownerB == null) {
            throw new IllegalArgumentException("joint bodies must belong to this shared scene");
        }
    }

    /**
     * Evaluates attached models through their physics stages, dispatches one
     * shared world update, and commits their poses before post-physics stages.
     * The world update can run zero or more fixed steps.
     *
     * @param deltaSeconds elapsed seconds; nonpositive or non-finite values do not advance the scene
     * @throws IllegalStateException if the scene is closed or already stepping
     */
    public void step(float deltaSeconds) {
        ensureOpen();
        if (stepping) throw new IllegalStateException("shared physics scene cannot step recursively");
        if (!(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds)) return;
        stepping = true;
        try {
            var participants = ragdolls.stream().filter(state -> !state.modelInstance().isClosed())
                    .map(state -> state.modelInstance().getTickLoop()).toList();
            ModelTickLoop.tickSharedPhysics(participants, deltaSeconds, () -> world.step(deltaSeconds, driver));
        } finally {
            stepping = false;
        }
    }

    /**
     * Starts a fresh animation sample for each attached model, advances the
     * shared scene, and marks the resulting poses ready for rendering.
     *
     * @param partialTick finite interpolation parameter for the model's animation drivers
     * @param deltaSeconds elapsed seconds; nonpositive or non-finite values skip the whole frame
     * @throws IllegalArgumentException if {@code partialTick} is non-finite on a frame that advances
     * @throws IllegalStateException if the scene or an attached model is closed, or the scene is already stepping
     */
    public void evaluateFrame(float partialTick, float deltaSeconds) {
        ensureOpen();
        if (!(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds)) return;
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("partialTick must be finite");
        for (SkeletonRagdoll state : ragdolls) {
            state.modelInstance().beginFrameSample(partialTick);
        }
        step(deltaSeconds);
        for (SkeletonRagdoll state : ragdolls) {
            state.modelInstance().markFrameEvaluated();
        }
    }

    /**
     * Notifies attached ragdolls that the scene is closing, clears membership,
     * and closes the shared world. Repeated calls after closure do nothing.
     * Cleanup failures are propagated to the caller.
     */
    @Override
    public void close() {
        if (closed) return;
        RuntimeException failure = null;
        try {
            for (SkeletonRagdoll state : List.copyOf(ragdolls)) {
                try {
                    state.onSharedSceneClosed();
                } catch (RuntimeException exception) {
                    if (failure == null) failure = exception;
                    else failure.addSuppressed(exception);
                }
            }
        } finally {
            ragdolls.clear();
            ownerByBody.clear();
            try { world.close(); }
            finally { closed = true; }
        }
        if (failure != null) throw failure;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("shared physics scene is closed");
    }
}
