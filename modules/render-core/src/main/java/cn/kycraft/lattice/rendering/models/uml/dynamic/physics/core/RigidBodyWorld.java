package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.Frames.Pose;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Java ownership and fixed-step adapter for the native Box3D world.
 *
 * <p>This class intentionally contains no integrator, collision detection or
 * constraint solver. Java objects are configuration/state mirrors; Box3D is
 * the sole simulation engine.</p>
 */
public final class RigidBodyWorld implements AutoCloseable {
    private static final float EARTH_GRAVITY = 9.80665f;
    private static final float DEFAULT_SIMULATION_HERTZ = 120f;
    private static final int DEFAULT_MAX_FIXED_STEPS_PER_UPDATE = 12;
    private static final float DEFAULT_CONSTRAINT_HERTZ = 60f;
    private static final float DEFAULT_CONSTRAINT_DAMPING_RATIO = 2f;
    private static final float DEFAULT_MAX_LINEAR_SPEED = 100f;
    private static final float DEFAULT_MAX_ANGULAR_SPEED = 50f;

    public static final int DEFAULT_SUBSTEP_COUNT = 4;
    public static final int PROFILE_SUBSTEP_COUNT = 4;

    /** Supplies per-step control and target poses to the running world. */
    public interface KinematicDriver {
        /**
         * Runs once before each fixed step. Forces queued here apply to that
         * step; a single world update may execute multiple fixed steps.
         *
         * @param world world being stepped
         */
        void beginStep(RigidBodyWorld world);
        /**
         * Supplies the requested pose for an enabled kinematic body.
         *
         * @param body kinematic body whose target is being evaluated
         * @return non-null target position and rotation in simulation-local coordinates
         */
        Pose kinematicTarget(SimBody body);

        /**
         * @return driver that performs no per-step work and uses each kinematic body's current pose as its target
         */
        static KinematicDriver none() {
            return new KinematicDriver() {
                @Override public void beginStep(RigidBodyWorld world) {}
                @Override public Pose kinematicTarget(SimBody body) {
                    return new Pose(body.positionRef(), body.rotationRef());
                }
            };
        }
    }

    private final List<SimBody> bodies = new ArrayList<>();
    private final List<BallJoint> joints = new ArrayList<>();
    private final List<PhysicsJoint> physicsJoints = new ArrayList<>();
    private final Box3DBackend backend;
    private final Vector3f gravity = new Vector3f(0f, -EARTH_GRAVITY, 0f);
    private final Vector3d worldOrigin = new Vector3d();

    private int solverIterations = 1;
    private float simulationHertz = DEFAULT_SIMULATION_HERTZ;
    private int substepCount;
    private float constraintHertz = DEFAULT_CONSTRAINT_HERTZ;
    private float constraintDampingRatio = DEFAULT_CONSTRAINT_DAMPING_RATIO;
    private float maxLinearSpeed = DEFAULT_MAX_LINEAR_SPEED;
    private float maxAngularSpeed = DEFAULT_MAX_ANGULAR_SPEED;
    private int maxFixedStepsPerUpdate = DEFAULT_MAX_FIXED_STEPS_PER_UPDATE;
    private float accumulatedTime;
    private int lastFixedStepCount;
    private float droppedSimulationTime;
    private boolean sleepingEnabled = true;
    private boolean continuousCollisionEnabled = true;
    private boolean collisionsEnabled = true;
    private boolean selfCollisionsEnabled = true;
    private float restitutionThreshold = 1f;
    private boolean sleeping;
    private float sleepTime;
    private CollisionEnvironment collisionEnvironment;
    private DragSettings dragSettings = DragSettings.DEFAULT;
    private SimBody draggedBody;
    private boolean closed;

    /**
     * Creates a world and registers the initial bodies and ball joints. The
     * lists are copied; their objects serve as the world's registration handles.
     *
     * @param bodies bodies to register before creating joints
     * @param joints initial ball joints whose endpoints are in {@code bodies}
     * @param substepCount native subdivisions per fixed step, from 1 through 50
     * @throws NullPointerException if either list is null
     * @throws IllegalArgumentException if the substep count is out of range or a joint endpoint is not registered
     */
    public RigidBodyWorld(List<? extends SimBody> bodies,
                          List<? extends BallJoint> joints,
                          int substepCount) {
        if (substepCount < 1 || substepCount > 50) {
            throw new IllegalArgumentException("substepCount must be within [1, 50]");
        }
        this.substepCount = substepCount;
        this.bodies.addAll(Objects.requireNonNull(bodies, "bodies"));
        this.joints.addAll(Objects.requireNonNull(joints, "joints"));
        backend = new Box3DBackend(gravity, sleepingEnabled, continuousCollisionEnabled);
        backend.setRestitutionThreshold(restitutionThreshold);
        backend.setMaximumLinearSpeed(maxLinearSpeed);
        for (SimBody body : this.bodies) backend.addBody(body);
        for (BallJoint joint : this.joints) backend.addJoint(joint);
    }

    /**
     * Registers a body in this simulation unless it is already present.
     *
     * @param body body to register
     * @return true if the body was added, false if it was already registered
     * @throws NullPointerException if {@code body} is null
     * @throws IllegalStateException if the world is closed
     */
    public boolean add(SimBody body) {
        ensureOpen();
        Objects.requireNonNull(body, "body");
        if (bodies.contains(body)) return false;
        bodies.add(body);
        backend.addBody(body);
        return true;
    }

    /**
     * Unregisters a body and its attached joints. Ends an active drag on that
     * body before removing its native handle.
     *
     * @param body body to unregister
     * @return true if the body was removed, false if it was not registered
     * @throws NullPointerException if {@code body} is null
     * @throws IllegalStateException if the world is closed
     */
    public boolean remove(SimBody body) {
        ensureOpen();
        if (!bodies.remove(Objects.requireNonNull(body, "body"))) return false;
        if (draggedBody == body) endDrag();
        List<BallJoint> attachedJoints = joints.stream()
                .filter(joint -> joint.bodyA() == body || joint.bodyB() == body)
                .toList();
        for (BallJoint joint : attachedJoints) remove(joint);
        List<PhysicsJoint> attachedPhysicsJoints = physicsJoints.stream()
                .filter(joint -> joint.bodyA() == body || joint.bodyB() == body)
                .toList();
        for (PhysicsJoint joint : attachedPhysicsJoints) remove(joint);
        backend.removeBody(body);
        return true;
    }

    /**
     * Registers a ball joint between two bodies already in this world.
     *
     * @param joint ball joint to register; supply each joint only once
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalArgumentException if either endpoint is not registered
     * @throws IllegalStateException if the world is closed
     */
    public void add(BallJoint joint) {
        ensureOpen();
        BallJoint value = Objects.requireNonNull(joint, "joint");
        if (!bodies.contains(value.bodyA()) || !bodies.contains(value.bodyB())) {
            throw new IllegalArgumentException("joint bodies must belong to this world");
        }
        joints.add(value);
        backend.addJoint(value);
    }

    /**
     * Unregisters the joint without removing its bodies. If the joint is
     * absent, nothing changes.
     *
     * @param joint joint to remove
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalStateException if the world is closed
     */
    public void remove(BallJoint joint) {
        ensureOpen();
        BallJoint value = Objects.requireNonNull(joint, "joint");
        if (joints.remove(value)) backend.removeJoint(value);
    }

    /**
     * Registers a weld, distance, revolute or prismatic joint. An already
     * registered joint is ignored.
     *
     * @param joint joint whose two endpoints are registered bodies
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalArgumentException if either endpoint is not registered
     * @throws IllegalStateException if the world is closed
     */
    public void add(PhysicsJoint joint) {
        ensureOpen();
        PhysicsJoint value = Objects.requireNonNull(joint, "joint");
        if (physicsJoints.contains(value)) return;
        if (!bodies.contains(value.bodyA()) || !bodies.contains(value.bodyB())) {
            throw new IllegalArgumentException("joint bodies must belong to this world");
        }
        physicsJoints.add(value);
        backend.addJoint(value);
    }

    /**
     * Unregisters the joint without removing its bodies. If the joint is
     * absent, nothing changes.
     *
     * @param joint joint to remove
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalStateException if the world is closed
     */
    public void remove(PhysicsJoint joint) {
        ensureOpen();
        PhysicsJoint value = Objects.requireNonNull(joint, "joint");
        if (physicsJoints.remove(value)) backend.removeJoint(value);
    }

    /** @return an unmodifiable live view of registered bodies, including disabled ones */
    public List<SimBody> bodies() { return Collections.unmodifiableList(bodies); }
    /** @return an unmodifiable live view of registered ball joints */
    public List<BallJoint> joints() { return Collections.unmodifiableList(joints); }
    /** @return an unmodifiable live view of registered non-ball physics joints */
    public List<PhysicsJoint> physicsJoints() { return Collections.unmodifiableList(physicsJoints); }

    /** @return an independent copy of the double-precision anchor added to local Box3D positions */
    public Vector3d worldOrigin() { return new Vector3d(worldOrigin); }

    /**
     * Sets the anchor used for coordinate conversion without moving existing
     * native bodies in simulation-local space.
     *
     * @param origin new finite host-world anchor, copied on assignment
     * @throws NullPointerException if {@code origin} is null
     * @throws IllegalArgumentException if any component is non-finite
     */
    public void setWorldOrigin(Vector3dc origin) {
        Objects.requireNonNull(origin, "origin");
        if (!Double.isFinite(origin.x()) || !Double.isFinite(origin.y()) || !Double.isFinite(origin.z())) {
            throw new IllegalArgumentException("world origin must be finite");
        }
        worldOrigin.set(origin);
    }

    /**
     * Subtracts the world anchor in double precision before converting to floats.
     *
     * @param x host-world X coordinate
     * @param y host-world Y coordinate
     * @param z host-world Z coordinate
     * @return new simulation-local position
     */
    public Vector3f worldToLocal(double x, double y, double z) {
        return new Vector3f((float) (x - worldOrigin.x),
                (float) (y - worldOrigin.y), (float) (z - worldOrigin.z));
    }

    /**
     * Adds the world anchor to a simulation-local point.
     *
     * @param local point relative to the world anchor
     * @return new double-precision host-world position
     * @throws NullPointerException if {@code local} is null
     */
    public Vector3d localToWorld(Vector3f local) {
        Objects.requireNonNull(local, "local");
        return new Vector3d(worldOrigin).add(local.x, local.y, local.z);
    }

    public boolean applyImpulse(SimBody body, Vector3f impulse) {
        if (!ownsDynamicBody(body) || impulse == null || !impulse.isFinite()) return false;
        return backend.applyImpulse(body, impulse, null);
    }

    public boolean applyImpulse(SimBody body, Vector3f impulse, Vector3f worldPoint) {
        if (!ownsDynamicBody(body) || impulse == null || !impulse.isFinite()
                || worldPoint == null || !worldPoint.isFinite()) return false;
        return backend.applyImpulse(body, impulse, worldPoint);
    }

    public boolean applyAngularImpulse(SimBody body, Vector3f impulse) {
        return ownsDynamicBody(body) && impulse != null && impulse.isFinite()
                && backend.applyAngularImpulse(body, impulse);
    }

    /** Applies a continuous world-space force at the center of mass for the next Box3D step. */
    public boolean applyForce(SimBody body, Vector3f force) {
        return ownsDynamicBody(body) && force != null && force.isFinite()
                && backend.applyForce(body, force, null);
    }

    /** Applies a continuous world-space force at a point, including its torque. */
    public boolean applyForce(SimBody body, Vector3f force, Vector3f worldPoint) {
        return ownsDynamicBody(body) && force != null && force.isFinite()
                && worldPoint != null && worldPoint.isFinite()
                && backend.applyForce(body, force, worldPoint);
    }

    /** Applies a continuous world-space torque for the next Box3D step. */
    public boolean applyTorque(SimBody body, Vector3f torque) {
        return ownsDynamicBody(body) && torque != null && torque.isFinite()
                && backend.applyTorque(body, torque);
    }

    /** Sets Box3D's per-body gravity multiplier. Negative values invert gravity. */
    public boolean setGravityScale(SimBody body, float scale) {
        return ownsDynamicBody(body) && Float.isFinite(scale)
                && backend.setGravityScale(body, scale);
    }

    /** Returns the native gravity multiplier, or NaN when the body is not owned. */
    public float gravityScale(SimBody body) {
        return body != null && bodies.contains(body) ? backend.gravityScale(body) : Float.NaN;
    }

    /** Wakes or sleeps one dynamic Box3D body. */
    public boolean setAwake(SimBody body, boolean awake) {
        return ownsDynamicBody(body) && backend.setAwake(body, awake);
    }

    public boolean awake(SimBody body) {
        return body != null && bodies.contains(body) && backend.awake(body);
    }

    /** Enables or completely removes one body from native simulation without destroying it or its joints. */
    public boolean setBodyEnabled(SimBody body, boolean enabled) {
        return body != null && bodies.contains(body) && backend.setBodyEnabled(body, enabled);
    }

    public boolean bodyEnabled(SimBody body) {
        return body != null && bodies.contains(body) && backend.bodyEnabled(body);
    }

    private boolean ownsDynamicBody(SimBody body) {
        return body != null && bodies.contains(body) && backend.bodyEnabled(body)
                && body.inverseLinearMass() > 0f;
    }

    /**
     * Casts a ray in simulation-local space against the current native geometry
     * without refreshing the collision environment. A native hit on a collider
     * without a corresponding {@link SimBody} is not reported.
     *
     * @param origin ray start relative to the world anchor
     * @param direction ray direction; internally normalized without modifying the input
     * @param maximumDistance positive maximum ray length in simulation units
     * @return the hit on a registered body, or empty for a miss or invalid numeric input
     * @throws NullPointerException if {@code origin} or {@code direction} is null
     */
    public java.util.Optional<RayHit> raycast(Vector3f origin, Vector3f direction,
                                              float maximumDistance) {
        Objects.requireNonNull(origin, "origin");
        Vector3f normalized = new Vector3f(Objects.requireNonNull(direction, "direction"));
        if (!origin.isFinite() || !normalized.isFinite() || normalized.lengthSquared() <= Frames.EPSILON
                || !Float.isFinite(maximumDistance) || maximumDistance <= 0f) {
            return java.util.Optional.empty();
        }
        return backend.raycast(origin, normalized.normalize(), maximumDistance);
    }

    /**
     * Result of a capsule movement query, not a registered simulation body.
     *
     * @param feet mutable result vector giving the final feet position relative to the world anchor
     * @param grounded whether the native movement query found floor support
     */
    public record CharacterMotion(Vector3f feet, boolean grounded) {}

    /**
     * Slides an upright capsule along native collision geometry without advancing
     * the simulation clock. Before the query, an installed collision environment
     * receives the swept bounds in host-world coordinates.
     *
     * @param feet starting feet position relative to the world anchor
     * @param radius finite, positive capsule radius in simulation units
     * @param height finite total capsule height, at least twice the radius
     * @param floorNormalY minimum upward component of a floor normal, in {@code [0, 1]}
     * @param displacement requested finite movement in simulation-local axes
     * @return final feet position and floor-contact status
     * @throws NullPointerException if {@code feet} or {@code displacement} is null
     * @throws IllegalArgumentException if a numeric input is outside its supported range
     * @throws IllegalStateException if the world is closed or the native movement query fails
     */
    public CharacterMotion moveCharacter(Vector3fc feet, float radius, float height, float floorNormalY,
                                         Vector3fc displacement) {
        ensureOpen();
        Objects.requireNonNull(feet, "feet");
        Objects.requireNonNull(displacement, "displacement");
        if (!feet.isFinite() || !displacement.isFinite() || !Float.isFinite(radius) || radius <= 0
                || !Float.isFinite(height) || height < 2 * radius || !Float.isFinite(floorNormalY)
                || floorNormalY < 0 || floorNormalY > 1) {
            throw new IllegalArgumentException("Invalid capsule movement");
        }
        if (collisionEnvironment != null) {
            Vector3d start = new Vector3d(worldOrigin).add(feet.x(), feet.y(), feet.z());
            Vector3d end = new Vector3d(start).add(displacement.x(), displacement.y(), displacement.z());
            double width = radius + 0.05;
            Vector3d minimum = new Vector3d(start).min(end).sub(width, 0.05, width);
            Vector3d maximum = new Vector3d(start).max(end).add(width, height + 0.05, width);
            collisionEnvironment.updateQuery(this, minimum, maximum);
        }
        return backend.moveCharacter(feet, radius, height, floorNormalY, displacement);
    }

    public boolean beginDrag(SimBody body, Vector3f worldPoint) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(worldPoint, "worldPoint");
        if (!ownsDynamicBody(body) || !worldPoint.isFinite() || draggedBody != null) return false;
        if (!backend.beginDrag(body, worldPoint, dragSettings)) return false;
        draggedBody = body;
        return true;
    }

    public boolean beginDrag(RayHit hit) {
        return hit != null && beginDrag(hit.body(), hit.point());
    }

    public void updateDragTarget(Vector3f worldTarget, float frameSeconds) {
        Objects.requireNonNull(worldTarget, "worldTarget");
        if (draggedBody == null || !worldTarget.isFinite()) return;
        backend.updateDrag(worldTarget, frameSeconds);
    }

    public void endDrag() {
        backend.endDrag();
        draggedBody = null;
    }

    public boolean dragging() { return draggedBody != null; }
    public SimBody draggedBody() { return draggedBody; }
    public DragSettings dragSettings() { return dragSettings; }
    public void setDragSettings(DragSettings settings) {
        dragSettings = Objects.requireNonNull(settings, "dragSettings");
    }

    public PlaneCollider addPlaneCollider(Vector3f normal, float offset,
                                          float friction, float restitution) {
        Vector3f normalized = new Vector3f(Objects.requireNonNull(normal, "normal"));
        if (!normalized.isFinite() || normalized.lengthSquared() <= Frames.EPSILON) {
            throw new IllegalArgumentException("plane normal must be finite and non-zero");
        }
        PlaneCollider plane = new PlaneCollider(normalized.normalize(), offset,
                Math.max(0f, friction), Math.clamp(restitution, 0f, 1f));
        backend.addPlane(plane);
        return plane;
    }

    public PlaneCollider addGroundPlane(float y, float friction, float restitution) {
        return addPlaneCollider(new Vector3f(0f, 1f, 0f), y, friction, restitution);
    }

    public void removePlaneCollider(PlaneCollider plane) { backend.removePlane(plane); }
    public void clearPlaneColliders() { backend.clearPlanes(); }

    public StaticBoxCollider addStaticBoxCollider(Vector3f minimum, Vector3f maximum,
                                                  float friction, float restitution) {
        Objects.requireNonNull(minimum, "minimum");
        Objects.requireNonNull(maximum, "maximum");
        if (!minimum.isFinite() || !maximum.isFinite()
                || maximum.x <= minimum.x || maximum.y <= minimum.y || maximum.z <= minimum.z) {
            throw new IllegalArgumentException("static box bounds must be finite and ordered");
        }
        StaticBoxCollider box = new StaticBoxCollider(minimum, maximum,
                Math.max(0f, friction), Math.clamp(restitution, 0f, 1f));
        backend.addStaticBox(box);
        return box;
    }

    public void removeStaticBoxCollider(StaticBoxCollider box) { backend.removeStaticBox(box); }
    public void clearStaticBoxColliders() { backend.clearStaticBoxes(); }

    /**
     * Registers an initially empty static mesh. Its cells can be populated without
     * changing the registered handle.
     *
     * @param friction contact friction, clamped to at least zero
     * @param restitution bounce coefficient, clamped to {@code [0, 1]}
     * @return mesh handle used to edit the retained cells or detach the mesh
     */
    public StaticEnvironmentMesh addEnvironmentMesh(float friction, float restitution) {
        StaticEnvironmentMesh mesh = new StaticEnvironmentMesh(
                Math.max(0f, friction), Math.clamp(restitution, 0f, 1f));
        backend.addEnvironmentMesh(mesh);
        return mesh;
    }

    /**
     * Detaches the mesh and synchronizes native environment meshes.
     * The detached handle retains its Java-side cells.
     *
     * @param mesh mesh handle returned by {@link #addEnvironmentMesh(float, float)}
     */
    public void removeEnvironmentMesh(StaticEnvironmentMesh mesh) { backend.removeEnvironmentMesh(mesh); }
    /** @return the installed environment provider, or {@code null} if none is installed */
    public CollisionEnvironment collisionEnvironment() { return collisionEnvironment; }

    /**
     * Replaces the environment provider. When replacing or clearing an
     * {@link AutoCloseable} provider, closes it before installing the new one.
     * Setting the same instance again leaves it open.
     *
     * @param environment new provider, or {@code null} to detach the current one
     * @throws IllegalStateException if closing the previous provider throws an exception;
     *                               the replacement is not installed
     */
    public void setCollisionEnvironment(CollisionEnvironment environment) {
        if (collisionEnvironment == environment) return;
        if (collisionEnvironment instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception exception) {
                throw new IllegalStateException("Failed to detach the previous collision environment", exception);
            }
        }
        collisionEnvironment = environment;
    }

    public void excludePair(SimBody bodyA, SimBody bodyB) {
        backend.excludePair(Objects.requireNonNull(bodyA, "bodyA"),
                Objects.requireNonNull(bodyB, "bodyB"));
    }

    public Vector3f gravity() { return new Vector3f(gravity); }
    public void setGravity(Vector3f value) {
        gravity.set(Objects.requireNonNull(value, "gravity"));
        backend.setGravity(gravity);
    }

    /** Retained for source compatibility; Box3D uses substeps, not iteration counts. */
    public int solverIterations() { return solverIterations; }
    public void setSolverIterations(int value) {
        if (value < 1 || value > 128) throw new IllegalArgumentException("solverIterations must be within [1, 128]");
        solverIterations = value;
    }

    public boolean collisionsEnabled() { return collisionsEnabled; }
    public void setCollisionsEnabled(boolean enabled) {
        collisionsEnabled = enabled;
        backend.setCollisionsEnabled(enabled);
    }

    public boolean continuousCollisionEnabled() { return continuousCollisionEnabled; }
    public void setContinuousCollisionEnabled(boolean enabled) {
        continuousCollisionEnabled = enabled;
        backend.setContinuousEnabled(enabled);
    }

    public boolean selfCollisionsEnabled() { return selfCollisionsEnabled; }
    public void setSelfCollisionsEnabled(boolean enabled) {
        selfCollisionsEnabled = enabled;
        backend.setSelfCollisionsEnabled(enabled);
    }

    public int selfContactCount() { return backend.contactSummary().bodyContacts(); }
    public int staticContactBodyCount() { return backend.contactSummary().staticBodies(); }

    /** Contact points currently owned by Box3D for one registered body. */
    public List<BodyContact> contacts(SimBody body) {
        ensureOpen();
        if (body == null || !bodies.contains(body)) return List.of();
        return backend.contacts(body);
    }
    public float restitutionThreshold() { return restitutionThreshold; }
    public void setRestitutionThreshold(float threshold) {
        if (!Float.isFinite(threshold) || threshold < 0f) {
            throw new IllegalArgumentException("restitution threshold must be finite and non-negative");
        }
        restitutionThreshold = threshold;
        backend.setRestitutionThreshold(threshold);
    }

    public float simulationHertz() { return simulationHertz; }
    public void setSimulationHertz(float value) {
        if (!Float.isFinite(value) || value < 10f || value > 1000f) {
            throw new IllegalArgumentException("simulationHertz must be finite and within [10, 1000]");
        }
        simulationHertz = value;
        accumulatedTime = 0f;
    }

    public int substepCount() { return substepCount; }
    public void setSubstepCount(int value) {
        if (value < 1 || value > 50) throw new IllegalArgumentException("substepCount must be within [1, 50]");
        substepCount = value;
    }

    public float constraintHertz() { return constraintHertz; }
    public float constraintDampingRatio() { return constraintDampingRatio; }
    public void setConstraintTuning(float hertz, float dampingRatio) {
        if (!Float.isFinite(hertz) || hertz < 0f
                || !Float.isFinite(dampingRatio) || dampingRatio < 0f) {
            throw new IllegalArgumentException("constraint tuning must be finite and non-negative");
        }
        constraintHertz = hertz;
        constraintDampingRatio = dampingRatio;
        backend.setConstraintTuning(hertz, dampingRatio);
    }

    public void setSpeedLimits(float linear, float angular) {
        if (!Float.isFinite(linear) || linear <= 0f || !Float.isFinite(angular) || angular <= 0f) {
            throw new IllegalArgumentException("speed limits must be finite and positive");
        }
        maxLinearSpeed = linear;
        maxAngularSpeed = angular;
        backend.setMaximumLinearSpeed(linear);
    }

    public int maxFixedStepsPerUpdate() { return maxFixedStepsPerUpdate; }
    public void setMaxFixedStepsPerUpdate(int maximum) {
        if (maximum < 1 || maximum > 1000) {
            throw new IllegalArgumentException("maxFixedStepsPerUpdate must be within [1, 1000]");
        }
        maxFixedStepsPerUpdate = maximum;
    }

    public int lastFixedStepCount() { return lastFixedStepCount; }
    public float droppedSimulationTime() { return droppedSimulationTime; }
    public float interpolationAlpha() { return Math.clamp(accumulatedTime * simulationHertz, 0f, 1f); }
    public boolean sleeping() { return sleeping; }
    public float sleepTime() { return sleepTime; }
    public boolean sleepingEnabled() { return sleepingEnabled; }
    public void setSleepingEnabled(boolean enabled) {
        sleepingEnabled = enabled;
        backend.setSleepingEnabled(enabled);
        if (!enabled) wake();
    }

    /**
     * Maps the legacy linear/angular thresholds to Box3D's per-body point-velocity threshold.
     * Box3D owns its fixed sleep delay, so {@code delaySeconds} is validation-only.
     */
    public void setSleepingThresholds(float linearSpeed, float angularSpeed, float delaySeconds) {
        if (!Float.isFinite(linearSpeed) || linearSpeed < 0f
                || !Float.isFinite(angularSpeed) || angularSpeed < 0f
                || !Float.isFinite(delaySeconds) || delaySeconds < 0f) {
            throw new IllegalArgumentException("sleep thresholds must be finite and non-negative");
        }
        backend.setSleepingThresholds(linearSpeed, angularSpeed);
    }

    public void wake() {
        sleeping = false;
        sleepTime = 0f;
        backend.wake();
    }

    public void resetState() {
        accumulatedTime = 0f;
        lastFixedStepCount = 0;
        droppedSimulationTime = 0f;
        sleeping = false;
        sleepTime = 0f;
        endDrag();
    }

    /**
     * Accumulates elapsed time and runs the available fixed steps up to this
     * world's per-update limit, discarding excess elapsed time. Refreshes the
     * collision environment once before the first step of the update, if any.
     *
     * @param deltaSeconds elapsed seconds; a nonpositive or non-finite value advances no steps
     * @param driver controller hook invoked before each fixed step
     * @throws NullPointerException if {@code driver} is null
     * @throws IllegalStateException if the world is closed
     */
    public void step(float deltaSeconds, KinematicDriver driver) {
        ensureOpen();
        Objects.requireNonNull(driver, "driver");
        lastFixedStepCount = 0;
        if (bodies.isEmpty() || !(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds)) return;
        float fixedTimeStep = 1f / simulationHertz;
        accumulatedTime += deltaSeconds;
        float maximumAccepted = maxFixedStepsPerUpdate * fixedTimeStep;
        if (accumulatedTime > maximumAccepted) {
            float remainder = accumulatedTime % fixedTimeStep;
            if (fixedTimeStep - remainder <= Frames.EPSILON) remainder = 0f;
            droppedSimulationTime += Math.max(0f, accumulatedTime - maximumAccepted - remainder);
            accumulatedTime = maximumAccepted + remainder;
        }
        int count = Math.min((int)Math.floor((accumulatedTime + Frames.EPSILON) / fixedTimeStep),
                maxFixedStepsPerUpdate);
        accumulatedTime = Math.max(0f, accumulatedTime - count * fixedTimeStep);
        lastFixedStepCount = count;
        if (count == 0) return;

        if (collisionEnvironment != null) collisionEnvironment.update(this);
        for (int index = 0; index < count; index++) {
            // Controllers may enqueue Box3D forces, which are cleared after
            // each native step, so evaluate them once per fixed step too.
            driver.beginStep(this);
            for (SimBody body : bodies) {
                body.interpolationPositionRef().set(body.positionRef());
                body.interpolationRotationRef().set(body.rotationRef()).normalize();
            }
            backend.step(fixedTimeStep, substepCount, driver);
        }
        sleeping = sleepingEnabled && draggedBody == null && backend.sleeping();
        sleepTime = sleeping ? sleepTime + count * fixedTimeStep : 0f;
    }

    /**
     * Detaches the environment and releases the native world. Repeated calls
     * after successful closure have no effect.
     *
     * @throws IllegalStateException if detaching the previous environment fails
     */
    @Override
    public void close() {
        if (closed) return;
        setCollisionEnvironment(null);
        backend.close();
        closed = true;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("physics world is closed");
    }
}
