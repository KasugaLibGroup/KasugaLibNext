package cn.kycraft.lattice.rendering.models.uml.dynamic.physics;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.BallJoint;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.DragSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.Frames;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.PlaneCollider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RayHit;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RigidBodyWorld;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.SimBody;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.StaticBoxCollider;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.StaticEnvironmentMesh;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.RigidBody;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.Physics;
import cn.kycraft.lattice.rendering.models.uml.util.ModelProfiler;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Format-neutral skeleton adapter over the native Box3D-backed
 * {@link RigidBodyWorld}.
 *
 * <p>All integration, collision, joints, sleeping and dragging constraints
 * are solved by Box3D; this class only maps authored/generated
 * rigid bodies and joints onto it, drives kinematic bodies from animated
 * bones, and writes physical poses back. Kinematic bodies follow their bone;
 * dynamic bodies are simulated, and dynamic-rotation bodies preserve the
 * animated bone translation when their physical rotation is written back.
 * Authored limits map onto Box3D's spherical-joint cone/twist model.</p>
 */
public final class SkeletonRagdoll implements AutoCloseable {
    private static final int PROFILE_SECONDARY_SUBSTEP_COUNT = 8;
    private final ModelInstance instance;
    private final SkeletonInstance skeleton;
    private final Vector3f modelScale;
    private final Physics definition;
    private final Set<Bone> bindPoseFollowers;
    private final Map<Bone, Transform> followerBindWorlds;
    private final List<Body> bodies;
    private final List<Body> exposedBodies;
    private final List<Joint> joints;
    private final Map<Bone, Body> bodyByBone = new IdentityHashMap<>();
    private final Map<Integer, Body> bodyByRigidBodyIndex = new HashMap<>();
    private final Bone profileMotionRoot;
    private final Body profileRootBody;
    private RigidBodyWorld world;
    private ModelPhysicsScene physicsScene;
    private int sharedSelfCollisionGroup;
    private boolean sharedSelfCollisionsEnabled;
    private final Profile profile;
    private boolean enabled = true;
    private boolean closed;
    /** Mutation epoch of the skeleton at the last kinematic evaluation. */
    private long kinematicEvaluationEpoch = -1;
    /** False once physics writeback (or a step boundary) invalidated the evaluation. */
    private boolean kinematicEvaluationFresh;
    private final Set<Body> bodySet = Collections.newSetFromMap(new IdentityHashMap<>());

    // The animation/IK pose is evaluated once per step() and cached per body;
    // nothing mutates skeleton inputs during world.step, so re-evaluating per
    // fixed step (the previous behavior) recomputed identical hierarchies.
    private final RigidBodyWorld.KinematicDriver driver = new RigidBodyWorld.KinematicDriver() {
        @Override public void beginStep(RigidBodyWorld simulatedWorld) { instance.getTickLoop().beforePhysicsStep(); }

        @Override public Frames.Pose kinematicTarget(SimBody body) {
            return ((Body) body).animationTargetCache;
        }
    };

    public SkeletonRagdoll(ModelInstance instance) {
        this(instance, null, null);
    }

    /**
     * Creates a ragdoll from an explicit primary-body registration. A null
     * profile preserves the original PMX behavior and simulates every authored
     * rigid body, which is useful for small assets and compatibility tests.
     */
    public SkeletonRagdoll(ModelInstance instance, Profile profile) {
        this(instance, profile, null);
    }

    /** Creates a model participant owned and stepped by a shared physics scene. */
    public SkeletonRagdoll(ModelInstance instance, Profile profile, ModelPhysicsScene physicsScene) {
        this.instance = Objects.requireNonNull(instance, "instance");
        this.skeleton = instance.getSkeletonInstance();
        this.physicsScene = physicsScene;
        instance.requireOpen();
        if (skeleton.getRelaxation() != null) {
            throw new IllegalStateException("skeleton already has a relaxation adapter");
        }
        // Bone evaluation and Box3D share one origin-relative coordinate
        // system. The high-precision world anchor remains on the skeleton and
        // never enters float matrices or the native solver.
        if (physicsScene == null) this.skeleton.enableFloatingOrigin();
        else this.skeleton.rebaseFloatingOrigin(physicsScene.worldOrigin());
        instance.getTickLoop().evaluateTarget();
        this.profile = profile;
        this.definition = skeleton.getSkeleton().getDynamics().physics();
        this.modelScale = definition.unitScale();
        if (definition.bodies().isEmpty()) {
            throw new IllegalArgumentException("Skeleton has no rigid-body definitions");
        }
        if (profile == null && definition.profileRequired()) {
            throw new IllegalArgumentException("Skeleton body candidates require an explicit physics profile");
        }
        this.bindPoseFollowers = definition.bindPoseFollowers();
        Map<Bone, Transform> bindWorlds = new IdentityHashMap<>();
        for (Bone bone : skeleton.getSkeleton().getBones()) {
            Transform bind = skeleton.getAbsoluteTransforms().get(bone);
            if (bind != null) bindWorlds.put(bone, bind.copy());
        }
        this.followerBindWorlds = Collections.unmodifiableMap(bindWorlds);
        List<RigidBody> bodyDefinitions = definition.bodies();
        List<SkeletonDynamics.Joint> jointDefinitions = definition.joints();
        if (profile == null) {
            this.bodies = buildBodies(bodyDefinitions);
            this.joints = buildJoints(jointDefinitions);
            this.profileMotionRoot = null;
            this.profileRootBody = null;
        } else {
            RegisteredPhysics registered = buildRegisteredPhysics(bodyDefinitions, jointDefinitions, profile);
            this.bodies = registered.bodies();
            this.joints = registered.joints();
            this.profileMotionRoot = registered.motionRoot();
            this.profileRootBody = registered.rootBody();
            this.bodyByRigidBodyIndex.putAll(registered.bodyByDefinition());
        }
        this.exposedBodies = bodies.stream().filter(body -> !body.secondaryAnchorBody).toList();
        // Positions and collider dimensions are converted from PMX units into
        // world units by modelScale. Gravity stays in world units per second
        // squared so a 1/12-scale Minecraft model does not fall in slow motion.
        if (physicsScene == null) {
            this.world = new RigidBodyWorld(bodies, joints,
                    profile == null ? RigidBodyWorld.DEFAULT_SUBSTEP_COUNT
                            : profile.includeSecondaryBodies ? PROFILE_SECONDARY_SUBSTEP_COUNT
                            : RigidBodyWorld.PROFILE_SUBSTEP_COUNT);
            this.world.setWorldOrigin(skeleton.getWorldOrigin());
        } else {
            this.world = physicsScene.world();
            this.sharedSelfCollisionGroup = physicsScene.allocateSelfCollisionGroup();
            this.sharedSelfCollisionsEnabled = profile == null;
            for (Body body : bodies) {
                body.selfCollisionGroup = sharedSelfCollisionsEnabled ? 0 : sharedSelfCollisionGroup;
            }
        }
        // Box3D assigns every shape in one ragdoll a negative group index so
        // the character does not collide with itself. Authored PMX secondary
        // physics keeps its original per-body masks instead.
        if (profile != null && physicsScene == null) world.setSelfCollisionsEnabled(false);
        for (Body body : bodies) {
            body.wireWake(world::wake);
            if (body.bone != null && body.source.mode() != 0) bodyByBone.putIfAbsent(body.bone, body);
        }
        if (profile == null) {
            for (int index = 0; index < bodies.size(); index++) {
                bodyByRigidBodyIndex.put(index, bodies.get(index));
            }
        }
        bodySet.addAll(bodies);
        if (physicsScene != null) physicsScene.register(this);
        skeleton.attachRelaxation(this);
        // Authored colliders/joints are defined in bind space; enter relaxation at the current pose.
        reset();
    }

    /** @return the construction profile, or {@code null} for all authored bodies */
    public Profile profile() {
        return profile;
    }

    /** @return the shared scene, or {@code null} for a standalone simulation */
    public ModelPhysicsScene physicsScene() { return physicsScene; }

    List<Body> allBodies() { return bodies; }
    List<Joint> allJoints() { return joints; }
    ModelInstance modelInstance() { return instance; }

    /** @return the unmodifiable list of exposed bodies, excluding secondary anchor bodies */
    public List<Body> bodies() {
        return exposedBodies;
    }

    /** @return an unmodifiable view of the ragdoll's internal joints, not scene-added joints */
    public List<Joint> joints() {
        return Collections.unmodifiableList(joints);
    }

    /** High-precision world anchor for this origin-relative simulation. */
    public Vector3d worldOrigin() {
        return world.worldOrigin();
    }

    /**
     * Converts a host-world point to the current origin-relative simulation space.
     *
     * @param x host-world X coordinate
     * @param y host-world Y coordinate
     * @param z host-world Z coordinate
     * @return new float vector relative to the current world origin
     */
    public Vector3f worldToSimulation(double x, double y, double z) {
        return world.worldToLocal(x, y, z);
    }

    /**
     * Converts a local point using the current double-precision world origin.
     *
     * @param local simulation-relative position
     * @return new host-world position
     * @throws NullPointerException if {@code local} is null
     */
    public Vector3d simulationToWorld(Vector3f local) {
        return world.localToWorld(local);
    }

    /**
     * Reads a body owned by this ragdoll using the current physics pose, not
     * the interpolated render pose.
     *
     * @param body body whose position is requested
     * @return new double-precision host-world position
     * @throws NullPointerException if {@code body} is null
     * @throws IllegalArgumentException if the body belongs to another ragdoll
     */
    public Vector3d worldPosition(Body body) {
        if (!bodySet.contains(Objects.requireNonNull(body, "body"))) {
            throw new IllegalArgumentException("body does not belong to this ragdoll");
        }
        return world.localToWorld(body.pose.position);
    }

    /** Finds a body by its index in the shared physics definition. */
    public Optional<Body> body(int rigidBodyIndex) {
        return Optional.ofNullable(bodyByRigidBodyIndex.get(rigidBodyIndex));
    }

    /** Finds the dynamic body directly associated with a skeleton bone. */
    public Optional<Body> body(Bone bone) {
        return Optional.ofNullable(bodyByBone.get(Objects.requireNonNull(bone, "bone")));
    }

    /** Finds a body by bone name without exposing skeleton traversal to API callers. */
    public Optional<Body> body(String boneName) {
        Objects.requireNonNull(boneName, "boneName");
        return bodies.stream().filter(body -> body.bone != null && boneName.equals(body.bone.getName()))
                .findFirst();
    }

    /**
     * Reads the cached target without evaluating the model pipeline. Ordinary
     * bone targets come from the sampled animation and IK pose; follower
     * targets are built from the followed body's pose and the follow offset.
     *
     * @param body body owned by this ragdoll
     * @return independent copy of the cached target in simulation-local coordinates
     * @throws IllegalArgumentException if the body is null or not owned by this ragdoll
     */
    public Frames.Pose animationTarget(Body body) {
        if (!bodySet.contains(body)) throw new IllegalArgumentException("body does not belong to this ragdoll");
        return new Frames.Pose(body.animationTargetCache.position, body.animationTargetCache.rotation);
    }

    /**
     * Applies an instantaneous impulse at the center of mass.
     *
     * @param body target body in this physics world
     * @param impulse finite impulse vector in simulation axes
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyImpulse(Body body, Vector3f impulse) {
        return world.applyImpulse(body, impulse);
    }

    /**
     * Applies an instantaneous impulse at a point, including its angular effect.
     *
     * @param body target body in this physics world
     * @param impulse finite impulse vector in simulation axes
     * @param simulationPoint finite application point relative to the simulation origin
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyImpulse(Body body, Vector3f impulse, Vector3f simulationPoint) {
        return world.applyImpulse(body, impulse, simulationPoint);
    }

    /**
     * Applies an impulse at a host-world point, translating the point in double precision
     * before submitting it in simulation coordinates.
     *
     * @param body target body in this physics world
     * @param impulse finite impulse vector in simulation axes
     * @param pointX host-world X coordinate of the application point
     * @param pointY host-world Y coordinate of the application point
     * @param pointZ host-world Z coordinate of the application point
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyImpulseWorld(Body body, Vector3f impulse,
                                     double pointX, double pointY, double pointZ) {
        return world.applyImpulse(body, impulse, world.worldToLocal(pointX, pointY, pointZ));
    }

    /**
     * Applies an instantaneous angular impulse through the body's inertia tensor.
     *
     * @param body target body in this physics world
     * @param impulse finite angular impulse vector in simulation axes
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyAngularImpulse(Body body, Vector3f impulse) {
        return world.applyAngularImpulse(body, impulse);
    }

    /**
     * Applies a force at the body's center of mass for the next Box3D step.
     *
     * @param body target body in this physics world
     * @param force finite force vector in simulation axes
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyForce(Body body, Vector3f force) {
        return world.applyForce(body, force);
    }

    /**
     * Applies a force for the next Box3D step at a point, including its torque.
     *
     * @param body target body in this physics world
     * @param force finite force vector in simulation axes
     * @param simulationPoint finite application point relative to the simulation origin
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyForce(Body body, Vector3f force, Vector3f simulationPoint) {
        return world.applyForce(body, force, simulationPoint);
    }

    /**
     * Applies a force for the next Box3D step at a host-world point.
     *
     * @param body target body in this physics world
     * @param force finite force vector in simulation axes
     * @param pointX host-world X coordinate of the application point
     * @param pointY host-world Y coordinate of the application point
     * @param pointZ host-world Z coordinate of the application point
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyForceWorld(Body body, Vector3f force,
                                   double pointX, double pointY, double pointZ) {
        return world.applyForce(body, force, world.worldToLocal(pointX, pointY, pointZ));
    }

    /**
     * Applies a torque for the next Box3D step.
     *
     * @param body target body in this physics world
     * @param torque finite torque vector in simulation axes
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean applyTorque(Body body, Vector3f torque) {
        return world.applyTorque(body, torque);
    }

    /**
     * Changes the native gravity multiplier for one dynamic body.
     *
     * @param body target body in this physics world
     * @param scale finite multiplier; zero disables gravity and negative values reverse it
     * @return whether the backend accepts the input for a dynamic body in this physics world
     */
    public boolean setGravityScale(Body body, float scale) {
        return world.setGravityScale(body, scale);
    }

    /**
     * Reads the body's native gravity multiplier.
     *
     * @param body target body in this physics world
     * @return the gravity multiplier, or {@link Float#NaN} if the body is absent from the world
     */
    public float gravityScale(Body body) {
        return world.gravityScale(body);
    }

    /**
     * Queries the nearest shape in this physics world, including other bodies in a shared scene.
     * The world normalizes the ray direction; hit positions are relative to the simulation origin.
     *
     * @param origin ray origin relative to the simulation origin
     * @param direction finite, nonzero ray direction in simulation axes
     * @param maximumDistance finite positive search distance in simulation units
     * @return the hit when the nearest shape maps to a simulation body; otherwise empty
     * @throws NullPointerException if {@code origin} or {@code direction} is null
     */
    public Optional<RayHit> raycast(Vector3f origin, Vector3f direction, float maximumDistance) {
        return world.raycast(origin, direction, maximumDistance);
    }

    /**
     * Raycasts from a double-precision host-world position. Hit positions use the
     * simulation origin; convert with {@link #simulationToWorld(Vector3f)} for host coordinates.
     *
     * @param originX host-world X coordinate of the ray origin
     * @param originY host-world Y coordinate of the ray origin
     * @param originZ host-world Z coordinate of the ray origin
     * @param direction finite, nonzero ray direction in simulation axes
     * @param maximumDistance finite positive search distance in simulation units
     * @return the hit when the nearest shape maps to a simulation body; otherwise empty
     * @throws NullPointerException if {@code direction} is null
     */
    public Optional<RayHit> raycastWorld(double originX, double originY, double originZ,
                                         Vector3f direction, float maximumDistance) {
        return world.raycast(world.worldToLocal(originX, originY, originZ), direction, maximumDistance);
    }

    /**
     * Creates a soft drag constraint at a point on a dynamic body. The physics world,
     * including a shared scene, supports one active drag at a time.
     *
     * @param body target body in this physics world
     * @param simulationPoint finite attachment point relative to the simulation origin
     * @return whether the world started a drag for this body
     * @throws NullPointerException if either argument is null
     */
    public boolean beginDrag(Body body, Vector3f simulationPoint) {
        return world.beginDrag(body, simulationPoint);
    }

    /**
     * Starts a soft drag constraint using a double-precision host-world attachment point.
     *
     * @param body target body in this physics world
     * @param x host-world X coordinate of the attachment point
     * @param y host-world Y coordinate of the attachment point
     * @param z host-world Z coordinate of the attachment point
     * @return whether the world started a drag for this body
     * @throws NullPointerException if {@code body} is null
     */
    public boolean beginDragWorld(Body body, double x, double y, double z) {
        return world.beginDrag(body, world.worldToLocal(x, y, z));
    }

    /**
     * Starts a soft drag constraint at a simulation ray hit's point.
     *
     * @param hit hit from this physics world, or null when there is no hit
     * @return whether a drag started on the hit body
     */
    public boolean beginDrag(RayHit hit) {
        return world.beginDrag(hit);
    }

    /**
     * Moves the active drag target in simulation coordinates. Pass the time since the
     * previous target update; Box3D receives a minimum interval of one millisecond.
     *
     * @param worldTarget finite target point relative to the simulation origin
     * @param frameSeconds elapsed time in seconds between target updates
     * @throws NullPointerException if {@code worldTarget} is null
     */
    public void updateDragTarget(Vector3f worldTarget, float frameSeconds) {
        world.updateDragTarget(worldTarget, frameSeconds);
    }

    /**
     * Moves the active drag target using a double-precision host-world point.
     *
     * @param x host-world X coordinate of the drag target
     * @param y host-world Y coordinate of the drag target
     * @param z host-world Z coordinate of the drag target
     * @param frameSeconds elapsed time in seconds between target updates
     */
    public void updateDragTargetWorld(double x, double y, double z, float frameSeconds) {
        world.updateDragTarget(world.worldToLocal(x, y, z), frameSeconds);
    }

    /**
     * Ends the physics world's active drag, including in a shared scene.
     */
    public void endDrag() {
        world.endDrag();
    }

    /**
     * Reports the active drag state of the physics world, including in a shared scene.
     *
     * @return whether the world has an active drag
     */
    public boolean dragging() {
        return world.dragging();
    }

    /**
     * Reads the active drag's body from the physics world.
     *
     * @return the dragged {@link Body}, including one belonging to another ragdoll in the same scene,
     *     or null when no drag is active or the dragged body is a different simulation body type
     */
    public Body draggedBody() {
        SimBody dragged = world.draggedBody();
        try {
            return (Body) dragged;
        } catch (ClassCastException exception) {
            return null;
        }
    }

    /**
     * Reads the settings the physics world applies when creating a drag.
     *
     * @return shared world settings for future drag constraints
     */
    public DragSettings dragSettings() {
        return world.dragSettings();
    }

    /**
     * Sets the settings used for the next drag created by this physics world.
     *
     * @param dragSettings settings for future drag constraints
     * @throws NullPointerException if {@code dragSettings} is null
     */
    public void setDragSettings(DragSettings dragSettings) {
        world.setDragSettings(dragSettings);
    }

    public Vector3f gravity() {
        return world.gravity();
    }

    public void setGravity(Vector3f gravity) {
        world.setGravity(gravity);
    }

    public int solverIterations() {
        return world.solverIterations();
    }

    public void setSolverIterations(int solverIterations) {
        world.setSolverIterations(solverIterations);
    }

    public boolean collisionsEnabled() {
        return world.collisionsEnabled();
    }

    public void setCollisionsEnabled(boolean enabled) {
        world.setCollisionsEnabled(enabled);
    }

    public boolean continuousCollisionEnabled() {
        return world.continuousCollisionEnabled();
    }

    /** Enables swept collision detection for bodies that cross a collider within one substep. */
    public void setContinuousCollisionEnabled(boolean enabled) {
        world.setContinuousCollisionEnabled(enabled);
    }

    public boolean selfCollisionsEnabled() {
        return physicsScene == null ? world.selfCollisionsEnabled() : sharedSelfCollisionsEnabled;
    }

    /** Enables contacts between bodies belonging to this same ragdoll. */
    public void setSelfCollisionsEnabled(boolean enabled) {
        if (physicsScene == null) {
            world.setSelfCollisionsEnabled(enabled);
            return;
        }
        sharedSelfCollisionsEnabled = enabled;
        for (Body body : bodies) body.selfCollisionGroup = enabled ? 0 : sharedSelfCollisionGroup;
        // The native filters cache group indices; reapply the scene policy.
        world.setSelfCollisionsEnabled(true);
    }

    /** Unique body-to-body contacts from the latest Box3D step. */
    public int selfContactCount() {
        return world.selfContactCount();
    }

    /** Number of simulated bodies touching static geometry after the latest Box3D step. */
    public int staticContactBodyCount() {
        return world.staticContactBodyCount();
    }

    /** Impact speed below which restitution is suppressed (Box3D default: 1 m/s). */
    public float restitutionThreshold() {
        return world.restitutionThreshold();
    }

    public void setRestitutionThreshold(float threshold) {
        world.setRestitutionThreshold(threshold);
    }

    public float simulationHertz() {
        return world.simulationHertz();
    }

    /** Sets the fixed world-step frequency. Frame delta is accumulated, never used as a variable solver step. */
    public void setSimulationHertz(float simulationHertz) {
        world.setSimulationHertz(simulationHertz);
    }

    public int substepCount() {
        return world.substepCount();
    }

    public void setSubstepCount(int substepCount) {
        world.setSubstepCount(substepCount);
    }

    public float constraintHertz() {
        return world.constraintHertz();
    }

    public float constraintDampingRatio() {
        return world.constraintDampingRatio();
    }

    /** Box3D-style joint softness expressed as frequency and damping ratio. */
    public void setConstraintTuning(float hertz, float dampingRatio) {
        world.setConstraintTuning(hertz, dampingRatio);
    }

    /** Numerical safety limits; defaults are high enough not to cap ordinary falling motion. */
    public void setSpeedLimits(float maxLinearSpeed, float maxAngularSpeed) {
        world.setSpeedLimits(maxLinearSpeed, maxAngularSpeed);
    }

    public int maxFixedStepsPerUpdate() {
        return world.maxFixedStepsPerUpdate();
    }

    /**
     * Bounds catch-up work performed by one {@link #step(float)} call. Excess
     * accumulated time is discarded to prevent a persistent catch-up spiral.
     */
    public void setMaxFixedStepsPerUpdate(int maximum) {
        world.setMaxFixedStepsPerUpdate(maximum);
    }

    /** Number of fixed world steps completed by the latest update. */
    public int lastFixedStepCount() {
        return world.lastFixedStepCount();
    }

    /** Total wall-clock seconds discarded by the configured catch-up budget. */
    public float droppedSimulationTime() {
        return world.droppedSimulationTime();
    }

    /**
     * Adds an origin-local infinite static plane. The allowed half-space satisfies
     * {@code dot(point, normal) >= offset}.
     */
    public PlaneCollider addPlaneCollider(Vector3f normal, float offset,
                                          float friction, float restitution) {
        return world.addPlaneCollider(normal, offset, friction, restitution);
    }

    /** Convenience for an upward-facing plane at the supplied Y coordinate. */
    public PlaneCollider addGroundPlane(float y, float friction, float restitution) {
        return world.addGroundPlane(y, friction, restitution);
    }

    public PlaneCollider addGroundPlaneWorld(double y, float friction, float restitution) {
        return world.addGroundPlane((float) (y - world.worldOrigin().y), friction, restitution);
    }

    public void removePlaneCollider(PlaneCollider plane) {
        world.removePlaneCollider(plane);
    }

    public void clearPlaneColliders() {
        world.clearPlaneColliders();
    }

    /** Adds a static axis-aligned collision box in origin-local coordinates. */
    public StaticBoxCollider addStaticBoxCollider(Vector3f minimum, Vector3f maximum,
                                                  float friction, float restitution) {
        return world.addStaticBoxCollider(minimum, maximum, friction, restitution);
    }

    public StaticBoxCollider addStaticBoxColliderWorld(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            float friction, float restitution) {
        return world.addStaticBoxCollider(world.worldToLocal(minX, minY, minZ),
                world.worldToLocal(maxX, maxY, maxZ), friction, restitution);
    }

    public void removeStaticBoxCollider(StaticBoxCollider box) {
        world.removeStaticBoxCollider(box);
    }

    public void clearStaticBoxColliders() {
        world.clearStaticBoxColliders();
    }

    /**
     * Creates a stable, incrementally editable environment mesh. Callers may
     * replace individual cells without unregistering unchanged terrain.
     */
    public StaticEnvironmentMesh addEnvironmentMesh(float friction, float restitution) {
        return world.addEnvironmentMesh(friction, restitution);
    }

    public void removeEnvironmentMesh(StaticEnvironmentMesh mesh) {
        world.removeEnvironmentMesh(mesh);
    }

    public cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.CollisionEnvironment collisionEnvironment() {
        return world.collisionEnvironment();
    }

    /** Installs an optional environment that refreshes static colliders once per physics frame. */
    public void setCollisionEnvironment(
            cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.CollisionEnvironment environment) {
        world.setCollisionEnvironment(environment);
    }

    /**
     * Migrates the ragdoll and its internal joints to another world, rebasing
     * local positions to the new origin. Leaving a shared scene removes the old
     * world's joints attached to these bodies; scene-added joints are not remounted.
     * Leaving standalone mode closes the old standalone world.
     *
     * @param newScene destination scene, or {@code null} to run standalone
     * @throws IllegalStateException if the ragdoll or destination is closed
     */
    public void moveTo(ModelPhysicsScene newScene) {
        ensureOpen();
        if (newScene != null && newScene.closed()) throw new IllegalStateException("shared physics scene is closed");
        if (this.physicsScene == newScene) return;
        boolean selfCollisions = selfCollisionsEnabled();
        Vector3d oldOrigin = world.worldOrigin();
        if (this.physicsScene != null) {
            this.physicsScene.detach(this);
        } else if (this.world != null) {
            this.world.close();
        }

        this.physicsScene = newScene;
        if (newScene == null) {
            this.skeleton.enableFloatingOrigin();
            rebaseBodyPoses(oldOrigin, skeleton.getWorldOrigin());
            this.world = new RigidBodyWorld(bodies, joints,
                    profile == null ? RigidBodyWorld.DEFAULT_SUBSTEP_COUNT
                            : profile.includeSecondaryBodies ? PROFILE_SECONDARY_SUBSTEP_COUNT
                            : RigidBodyWorld.PROFILE_SUBSTEP_COUNT);
            this.world.setWorldOrigin(skeleton.getWorldOrigin());
            if (profile != null) this.world.setSelfCollisionsEnabled(false);
            for (Body body : bodies) {
                body.wireWake(world::wake);
                body.selfCollisionGroup = 0;
            }
        } else {
            this.skeleton.rebaseFloatingOrigin(newScene.worldOrigin());
            rebaseBodyPoses(oldOrigin, newScene.worldOrigin());
            this.world = newScene.world();
            this.sharedSelfCollisionGroup = newScene.allocateSelfCollisionGroup();
            this.sharedSelfCollisionsEnabled = profile == null;
            for (Body body : bodies) {
                body.wireWake(world::wake);
                body.selfCollisionGroup = sharedSelfCollisionsEnabled ? 0 : sharedSelfCollisionGroup;
            }
            newScene.register(this);
            if (!enabled) {
                for (Body body : bodies) world.setBodyEnabled(body, false);
            }
        }
        setSelfCollisionsEnabled(selfCollisions);
        evaluateAnimationTarget();
        this.world.wake();
    }

    private void rebaseBodyPoses(Vector3d oldOrigin, Vector3d newOrigin) {
        Vector3f offset = new Vector3f(
                (float) (oldOrigin.x - newOrigin.x),
                (float) (oldOrigin.y - newOrigin.y),
                (float) (oldOrigin.z - newOrigin.z));
        if (offset.lengthSquared() == 0f) return;
        for (Body body : bodies) {
            body.pose.position.add(offset);
            body.previousPose.position.add(offset);
            body.interpolationPose.position.add(offset);
            body.animationTargetCache.position.add(offset);
        }
    }

    /**
     * Disables physics and releases this adapter from the skeleton. Closes an
     * owned standalone world, but only detaches the ragdoll from a shared world.
     * Repeated calls after closure have no effect.
     */
    @Override
    public void close() {
        if (closed) return;
        try {
            setEnabled(false);
        } finally {
            try {
                if (physicsScene == null) world.close();
                else physicsScene.detach(this);
            } finally {
                closed = true;
                skeleton.releaseRelaxation(this);
            }
        }
    }

    /** @return whether this adapter was closed directly or by its owning scene */
    public boolean closed() { return closed; }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("skeleton relaxation is closed");
    }

    /** @return whether physics is enabled on this adapter, independently of world sleep state */
    public boolean enabled() {
        return enabled;
    }

    /** @return whether the underlying world is sleeping, including when it is shared */
    public boolean sleeping() {
        return world.sleeping();
    }

    /** Seconds accumulated toward automatic sleeping, for diagnostics. */
    public float sleepTime() {
        return world.sleepTime();
    }

    /** @return whether automatic sleeping is enabled in the underlying world */
    public boolean sleepingEnabled() {
        return world.sleepingEnabled();
    }

    /**
     * Controls automatic sleeping for the underlying world, including other bodies in a shared
     * scene. Disabling it also wakes the world.
     *
     * @param enabled whether automatic sleeping is enabled
     */
    public void setSleepingEnabled(boolean enabled) {
        world.setSleepingEnabled(enabled);
    }

    /**
     * Updates the underlying world's automatic sleep thresholds. Box3D combines the two speeds
     * into a per-body point speed threshold and uses its built-in sleep delay.
     *
     * @param linearSpeed linear threshold in world units per second
     * @param angularSpeed angular threshold in radians per second
     * @param delaySeconds legacy delay argument in seconds, validated for Box3D compatibility
     * @throws IllegalArgumentException if any argument is negative or non-finite
     */
    public void setSleepingThresholds(float linearSpeed, float angularSpeed, float delaySeconds) {
        world.setSleepingThresholds(linearSpeed, angularSpeed, delaySeconds);
    }

    /** Wakes the underlying world after an external state change, including other bodies if shared. */
    public void wake() {
        world.wake();
    }

    /**
     * Enables or disables physical pose writeback without detaching the adapter.
     * Disabling clears the physical pose and disables these bodies in a shared
     * world; enabling resets them from the current animation and IK target.
     *
     * @param enabled desired state; an unchanged value is a no-op on an open adapter
     * @throws IllegalStateException if the ragdoll is closed
     */
    public void setEnabled(boolean enabled) {
        ensureOpen();
        if (this.enabled == enabled) return;
        instance.invalidatePreparedFrame();
        this.enabled = enabled;
        if (!enabled) {
            if (bodySet.contains(world.draggedBody())) world.endDrag();
            if (physicsScene != null) {
                for (Body body : bodies) world.setBodyEnabled(body, false);
            }
            skeleton.clearPhysicsTransforms();
            if (!instance.isClosed()) instance.getTickLoop().evaluateTarget();
        } else {
            reset();
            if (physicsScene != null) {
                for (Body body : bodies) world.setBodyEnabled(body, true);
                world.wake();
            }
        }
    }

    /**
     * Resets the ragdoll's bodies to their current cached or freshly evaluated
     * targets, clears linear and angular velocity, and writes the pose to the
     * skeleton. A standalone world also resets its step state; a shared world
     * is woken without resetting its clock.
     *
     * @throws IllegalStateException if closed or if targets were invalidated after IK in an active pipeline
     */
    public void reset() {
        ensureOpen();
        if (physicsScene == null) world.resetState();
        else world.wake();
        evaluateAnimationTarget();
        for (Body body : bodies) {
            Frames.Pose target = body.animationTargetCache;
            body.pose.set(target);
            body.previousPose.set(target);
            body.interpolationPose.set(target);
            body.linearVelocityRef().zero();
            body.angularVelocityRef().zero();
        }
        applyToSkeleton(1f);
        kinematicEvaluationFresh = false;
    }

    /**
     * Advances a standalone ragdoll through its owning model pipeline.
     * Advance a shared ragdoll through {@link ModelPhysicsScene#step(float)} instead.
     *
     * @param deltaSeconds elapsed seconds; disabled adapters and nonpositive or non-finite values do not step
     * @throws IllegalStateException if the adapter is closed or is attached to a shared scene
     */
    public void step(float deltaSeconds) {
        ensureOpen();
        if (physicsScene != null) {
            throw new IllegalStateException("shared skeletons must be stepped through ModelPhysicsScene.step");
        }
        if (!enabled || !(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds)) return;
        instance.tick(deltaSeconds);
    }

    /**
     * Integrates a standalone ragdoll from the standard physics stage after IK has completed.
     * Call {@link #step(float)} to advance the owning model pipeline from outside that stage.
     *
     * @param deltaSeconds elapsed seconds; integration requires an enabled adapter and a positive, finite value
     * @throws IllegalStateException if closed, shared or outside the standalone physics stage
     */
    public void stepPrepared(float deltaSeconds) {
        ensureOpen();
        if (!instance.getTickLoop().isEvaluating() || instance.getTickLoop().isSharedPhysics()
                || physicsScene != null) {
            throw new IllegalStateException("standalone integration requires the standard physics stage");
        }
        if (!enabled || !(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds)) return;
        long profileStart = ModelProfiler.start();
        captureAnimationTarget();
        world.step(deltaSeconds, driver);
        applyToSkeleton(world.interpolationAlpha());
        kinematicEvaluationFresh = false;
        if (profileStart != 0L) {
            ModelProfiler.record("physics.skeleton.step", profileStart,
                    "bodies=" + bodies.size() + " joints=" + joints.size()
                            + " fixedSteps=" + world.lastFixedStepCount()
                            + " substeps=" + world.lastFixedStepCount() * world.substepCount());
        }
    }

    Frames.Pose sharedKinematicTarget(SimBody body) {
        if (!(body instanceof Body value) || !bodySet.contains(value)) {
            return new Frames.Pose(body.positionRef(), body.rotationRef());
        }
        return value.animationTargetCache;
    }

    /**
     * Writes the interpolated physics pose to the skeleton at the shared
     * physics barrier without advancing the world again.
     *
     * @throws IllegalStateException if closed or outside the shared physics barrier
     */
    public void finishSharedStep() {
        ensureOpen();
        if (!instance.getTickLoop().isSharedPhysics()) {
            throw new IllegalStateException("shared writeback requires the standard physics barrier");
        }
        finishSharedStep(world.interpolationAlpha());
    }

    void finishSharedStep(float interpolationAlpha) {
        applyToSkeleton(interpolationAlpha);
        kinematicEvaluationFresh = false;
    }

    void onSharedSceneClosed() {
        enabled = false;
        skeleton.clearPhysicsTransforms();
        try {
            if (!instance.isClosed()) instance.getTickLoop().evaluateTarget();
        } finally {
            kinematicEvaluationFresh = false;
            closed = true;
            skeleton.releaseRelaxation(this);
        }
    }

    /**
     * Compatibility target refresh through the standard input/apply/IK stages.
     * Controllers within an evaluating pipeline consume captureAnimationTarget instead;
     * they never schedule another hierarchy solve.
     *
     * @throws IllegalStateException if closed or if targets were invalidated after IK in an active pipeline
     */
    public void evaluateAnimationTarget() {
        ensureOpen();
        if (!skeleton.hasCurrentPoseTarget()) {
            if (instance.getTickLoop().isEvaluating()) {
                throw new IllegalStateException("pose inputs changed after IK; write targets in a pre-IK module");
            }
            instance.getTickLoop().evaluateTarget();
        }
        captureAnimationTarget();
    }

    /**
     * Refreshes per-body target buffers using the already evaluated pose and
     * follower relationships. Reuses a current cache without re-solving IK or
     * changing skeleton inputs.
     *
     * @throws IllegalStateException if closed or if the standard IK target is not current
     */
    public void captureAnimationTarget() {
        ensureOpen();
        if (!skeleton.hasCurrentPoseTarget()) {
            throw new IllegalStateException("a standard IK target must be evaluated before physics");
        }
        long epoch = skeleton.getMutationEpoch();
        if (kinematicEvaluationFresh && epoch == kinematicEvaluationEpoch) return;
        for (Body body : bodies) {
            Frames.Pose target = body.kinematicFollowBody == null
                    ? bodyTarget(body)
                    : Frames.compose(body.kinematicFollowBody.pose, body.kinematicFollowOffset);
            body.animationTargetCache.set(target);
        }
        kinematicEvaluationEpoch = epoch;
        kinematicEvaluationFresh = true;
    }

    private Frames.Pose bodyTarget(Body body) {
        if (body.bone == null) return body.pose;
        Transform boneTransform = skeleton.getAbsoluteTransforms().get(body.bone);
        return boneTransform == null ? body.pose : Frames.compose(Frames.poseOf(boneTransform), body.boneToBody);
    }

    private Frames.Pose modelPose(Vector3f position, Quaternionf rotation) {
        Transform root = skeleton.getTransform();
        return new Frames.Pose(root.copy().apply(position),
                root.getRotation().mul(rotation, new Quaternionf()).normalize());
    }

    /** Interpolates the completed physics pose for rendering. */
    private void applyToSkeleton(float interpolationAlpha) {
        Map<Bone, Frames.Pose> desired = new IdentityHashMap<>();
        for (Map.Entry<Bone, Body> entry : bodyByBone.entrySet()) {
            Body body = entry.getValue();
            Frames.Pose renderedBody = Frames.interpolate(body.interpolationPose, body.pose, interpolationAlpha);
            Frames.Pose bonePose = Frames.compose(renderedBody, Frames.inverse(body.boneToBody));
            desired.put(entry.getKey(), bonePose);
        }
        if (profileMotionRoot != null && profileRootBody != null) {
            Frames.Pose physicalRoot = desired.get(profileRootBody.bone);
            Transform animatedBody = skeleton.getAbsoluteTransforms().get(profileRootBody.bone);
            Transform animatedMotionRoot = skeleton.getAbsoluteTransforms().get(profileMotionRoot);
            if (physicalRoot != null && animatedBody != null && animatedMotionRoot != null) {
                // Move the skeleton root by the complete physical-root delta,
                // not translation alone. PMX rigs often place a non-physical
                // waist/common parent above both upper- and lower-body branches;
                // without this rotation those branches occupy different frames
                // and vertices weighted across them tear into long triangles.
                Frames.Pose physicalDelta = Frames.compose(physicalRoot,
                        Frames.inverse(Frames.poseOf(animatedBody)));
                desired.put(profileMotionRoot,
                        Frames.compose(physicalDelta, Frames.poseOf(animatedMotionRoot)));
            }
        }
        Map<Bone, Transform> physicsPose = new IdentityHashMap<>();
        if (definition.affineWriteback()) {
            Map<Bone, Transform> affineDesired = new IdentityHashMap<>();
            desired.forEach((bone, pose) -> affineDesired.put(bone,
                    preserveAffine(skeleton.getAbsoluteTransforms().get(bone), pose)));
            followBindPoseBones(affineDesired);
            collectAffinePhysicsPose(skeleton.getSkeleton().getRoot(), null, affineDesired, physicsPose);
        } else {
            if (profile != null) followNonPhysicalBones(desired);
            collectRigidPhysicsPose(skeleton.getSkeleton().getRoot(), null, desired, physicsPose);
        }
        skeleton.applyPhysicsTransforms(physicsPose);
        skeleton.updateTransformAfterPhysics();
    }

    /**
     * Every helper bone keeps its
     * animated world-space relation to the nearest physical ancestor. This
     * avoids re-evaluating PMX grant/IK helpers on top of an already physical
     * parent, which otherwise separates the rendered joint from its body
     * anchor and appears as skeletal stretching.
     */
    private void followNonPhysicalBones(Map<Bone, Frames.Pose> desired) {
        for (Bone bone : skeleton.getSkeleton().getBones()) {
            if (desired.containsKey(bone) || bodyByBone.containsKey(bone)) continue;
            Bone physicalAncestor = nearestPhysicalAncestor(bone);
            if (physicalAncestor == null) continue;
            Body ancestorBody = bodyByBone.get(physicalAncestor);
            if (ancestorBody != null && ancestorBody.authoredSecondaryBody) {
                // Terminal/helper bones below a skirt or hair body already
                // inherit that body's rotation through the ordinary skeleton
                // hierarchy. Giving them an independent world-space target
                // would reintroduce the profile-root delta and stretch the
                // final unbodied segment away from its parent.
                continue;
            }
            Frames.Pose physicalPose = desired.get(physicalAncestor);
            Transform animatedAncestor = skeleton.getAbsoluteTransforms().get(physicalAncestor);
            Transform animatedBone = skeleton.getAbsoluteTransforms().get(bone);
            if (physicalPose == null || animatedAncestor == null || animatedBone == null) continue;
            desired.put(bone, Frames.compose(physicalPose,
                    Frames.relative(Frames.poseOf(animatedAncestor), Frames.poseOf(animatedBone))));
        }
    }

    private Bone nearestPhysicalAncestor(Bone bone) {
        for (Bone current = bone.getParent(); current != null; current = current.getParent()) {
            if (bodyByBone.containsKey(current)) return current;
        }
        return null;
    }

    /**
     * Applies the exact glTF skin-joint rule used by the source runtime:
     * {@code currentPhysical * inverse(bindPhysical) * bindJoint}.
     *
     * <p>Using a decomposed translation/rotation relationship here loses the
     * affine part of the bind transform. The error is especially visible on
     * facial, eye and hair joints, and opens seams at elbows and knees once a
     * physical ancestor rotates.</p>
     */
    private void followBindPoseBones(Map<Bone, Transform> desired) {
        for (Bone bone : bindPoseFollowers) {
            if (desired.containsKey(bone) || bodyByBone.containsKey(bone)) continue;
            Bone physicalAncestor = nearestPhysicalAncestor(bone);
            if (physicalAncestor == null) continue;
            Transform physicalWorld = desired.get(physicalAncestor);
            Transform bindPhysical = followerBindWorlds.get(physicalAncestor);
            Transform bindJoint = followerBindWorlds.get(bone);
            if (physicalWorld == null || bindPhysical == null || bindJoint == null) continue;
            desired.put(bone, physicalWorld.copy().mul(bindPhysical.copy().invert()).mul(bindJoint));
        }
    }

    /** Original scale-free PMX path, kept exact to preserve its solver/writeback numerics. */
    private void collectRigidPhysicsPose(Bone bone, Frames.Pose parentWorld,
                                         Map<Bone, Frames.Pose> desired,
                                         Map<Bone, Transform> physicsPose) {
        Frames.Pose base = parentWorld == null
                ? Frames.compose(Frames.poseOf(skeleton.getTransform()), Frames.poseOf(bone.getTransform()))
                : Frames.compose(parentWorld, Frames.poseOf(bone.getTransform()));
        Frames.Pose local;
        Frames.Pose desiredWorld = desired.get(bone);
        if (desiredWorld != null) {
            local = Frames.relative(base, desiredWorld);
            Body body = bodyByBone.get(bone);
            boolean rotationOnly = bone != profileMotionRoot
                    && body != null && body.writeback == BoneWriteback.ROTATION_ONLY;
            if (rotationOnly) {
                Transform animationLocal = skeleton.getEvaluatedTransforms().get(bone);
                local.position.set(animationLocal == null
                        ? new Vector3f() : animationLocal.getPosition());
            }
            physicsPose.put(bone, Frames.transformOf(local));
        } else {
            Transform animationLocal = skeleton.getEvaluatedTransforms().get(bone);
            local = animationLocal == null ? new Frames.Pose() : Frames.poseOf(animationLocal);
        }
        Frames.Pose world = Frames.compose(base, local);
        if (bone.getChildren() == null) return;
        for (Bone child : bone.getChildren()) {
            if (child != null) collectRigidPhysicsPose(child, world, desired, physicsPose);
        }
    }

    private void collectAffinePhysicsPose(Bone bone, Transform parentWorld,
                                          Map<Bone, Transform> desired,
                                          Map<Bone, Transform> physicsPose) {
        // Keep the complete affine hierarchy here. Frames.Pose intentionally
        // carries only rigid TR data; using it for this conversion discarded
        // glTF root/node scale, so the local translation was solved in an
        // unscaled parent frame and then scaled again by SkeletonInstance.
        Transform base = parentWorld == null
                ? skeleton.getTransform().copy().mul(bone.getTransform())
                : parentWorld.copy().mul(bone.getTransform());
        Transform local;
        Transform desiredWorld = desired.get(bone);
        if (desiredWorld != null) {
            local = base.copy().invert().mul(desiredWorld.copy());
            Body body = bodyByBone.get(bone);
            boolean rotationOnly = bone != profileMotionRoot
                    && body != null && body.writeback == BoneWriteback.ROTATION_ONLY;
            if (rotationOnly) {
                Transform animationLocal = skeleton.getEvaluatedTransforms().get(bone);
                local.setPosition(animationLocal == null
                        ? new Vector3f() : animationLocal.getPosition());
            }
            physicsPose.put(bone, local);
        } else {
            Transform animationLocal = skeleton.getEvaluatedTransforms().get(bone);
            local = animationLocal == null ? new Transform() : animationLocal.copy();
        }
        Transform world = base.copy().mul(local);
        if (bone.getChildren() == null) return;
        for (Bone child : bone.getChildren()) {
            if (child != null) collectAffinePhysicsPose(child, world, desired, physicsPose);
        }
    }

    /** Replaces an animated world's rigid pose while retaining its scale/shear remainder. */
    private static Transform preserveAffine(Transform animatedWorld, Frames.Pose desiredWorld) {
        Matrix4f desiredRigid = new Matrix4f().translationRotate(
                desiredWorld.position, desiredWorld.rotation);
        if (animatedWorld == null) return new Transform().set(desiredRigid);
        Matrix4f animatedRigidInverse = new Matrix4f().translationRotate(
                animatedWorld.getPosition(), animatedWorld.getRotation()).invert();
        Matrix4f affineRemainder = animatedRigidInverse.mul(animatedWorld.transform());
        return new Transform().set(desiredRigid.mul(affineRemainder));
    }

    private Vector3f scaled(Vector3f value) {
        return new Vector3f(value).mul(modelScale);
    }

    // ------------------------------------------------------------------
    // Topology construction
    // ------------------------------------------------------------------

    private List<Body> buildBodies(List<RigidBody> definitions) {
        List<Body> result = new ArrayList<>(definitions.size());
        for (RigidBody source : definitions) {
            result.add(buildBody(source));
        }
        return result;
    }

    private Body buildBody(RigidBody source) {
        return buildBody(source, false);
    }

    private Body buildBody(RigidBody source, boolean authoredSecondaryBody) {
        if (authoredSecondaryBody) {
            // Keep PMX's 16 authored collision layers, but move them away from
            // the generated humanoid's layers. Secondary chains still collide
            // with each other according to their original mask and with the
            // environment, while they cannot feed contact impulses back into
            // the primary capsules.
            source = new RigidBody(source.name(), source.alias(), source.bone(),
                    source.collisionGroup() + 16, source.nonCollisionMask() << 16,
                    source.shape(), source.size(), source.position(), source.rotation(), source.mass(),
                    Math.max(source.linearDamping(), 2f), Math.max(source.angularDamping(), 4f),
                    source.restitution(),
                    source.friction(), source.mode());
        }
        Bone bone = source.bone();
        Frames.Pose pose = modelPose(scaled(source.position()), Frames.quaternionFromEuler(source.rotation()));
        Frames.Pose boneToBody = bone == null
                ? new Frames.Pose()
                : Frames.relative(Frames.poseOf(skeleton.getTransform().copy()
                        .mul(skeleton.getSkeleton().getBindingAbsolute(bone))), pose);
        return new Body(source, bone, pose, boneToBody,
                source.mode() == 2 || authoredSecondaryBody
                        ? BoneWriteback.ROTATION_ONLY : BoneWriteback.FULL_POSE,
                new Vector3f(source.size()).mul(modelScale), false, false, authoredSecondaryBody);
    }

    private record RegisteredPhysics(List<Body> bodies, List<Joint> joints,
                                     Map<Integer, Body> bodyByDefinition,
                                     Bone motionRoot, Body rootBody) {}

    private RegisteredPhysics buildRegisteredPhysics(List<RigidBody> definitions,
                                                      List<SkeletonDynamics.Joint> authoredJoints,
                                                      Profile profile) {
        List<Body> registeredBodies = new ArrayList<>(profile.bodies.size());
        Map<Integer, Body> bodyByDefinition = new HashMap<>();
        Map<Body, Registration> registrationByBody = new IdentityHashMap<>();
        Map<Bone, Registration> registrationByBone = new IdentityHashMap<>();
        Map<Registration, RigidBody> definitionByRegistration = new IdentityHashMap<>();

        for (Registration registration : profile.bodies) {
            if (registration.rigidBodyIndex < 0 || registration.rigidBodyIndex >= definitions.size()) {
                throw new IllegalArgumentException("registered rigid body index is outside skeleton physics data: "
                        + registration.rigidBodyIndex);
            }
            RigidBody authored = definitions.get(registration.rigidBodyIndex);
            if (bodyByDefinition.containsKey(registration.rigidBodyIndex)) {
                throw new IllegalArgumentException("duplicate registered rigid body index: "
                        + registration.rigidBodyIndex);
            }
            Bone bone = authored.bone();
            if (bone == null) {
                throw new IllegalArgumentException("registered rigid body has no skeleton bone: "
                        + registration.rigidBodyIndex);
            }
            if (registrationByBone.put(bone, registration) != null) {
                throw new IllegalArgumentException("multiple registered bodies use bone: " + bone.getName());
            }
            definitionByRegistration.put(registration, authored);
            // Reserve the authored index while the complete physical topology
            // is collected. Body construction happens in the second pass.
            bodyByDefinition.put(registration.rigidBodyIndex, null);
        }

        for (Registration registration : profile.bodies) {
            RigidBody authored = definitionByRegistration.get(registration);
            Bone bone = authored.bone();
            Transform boneTransform = skeleton.getAbsoluteTransforms().get(bone);
            Frames.Pose bonePose = Frames.poseOf(boneTransform);
            Vector3f start = new Vector3f(bonePose.position);
            Bone primaryChild = selectPrimaryPhysicalChild(bone, registration.role, registrationByBone);
            Vector3f end;
            if (primaryChild != null) {
                end = new Vector3f(skeleton.getAbsoluteTransforms().get(primaryChild).getPosition());
            } else {
                Bone parent = nearestRegisteredAncestor(bone, registrationByBone);
                if (parent == null) {
                    end = new Vector3f(start).add(0f, 0.08f, 0f);
                } else {
                    Vector3f parentPosition = skeleton.getAbsoluteTransforms().get(parent).getPosition();
                    Vector3f direction = new Vector3f(start).sub(parentPosition);
                    float parentLength = direction.length();
                    if (parentLength > Frames.EPSILON) direction.div(parentLength);
                    else direction.set(0f, 1f, 0f);
                    end = new Vector3f(start).fma(Math.max(parentLength * 0.55f, 0.045f), direction);
                }
            }
            Vector3f axis = new Vector3f(end).sub(start);
            float length = axis.length();
            if (length <= Frames.EPSILON) {
                axis.set(0f, 1f, 0f);
                length = 0.08f;
                end.set(start).fma(length, axis);
            } else {
                axis.div(length);
            }
            Vector3f center = new Vector3f(start).add(end).mul(0.5f);
            Quaternionf rotation = new Quaternionf().rotationTo(new Vector3f(0f, 1f, 0f), axis);
            // PMX bone positions have already been converted into world units
            // before the skeleton is built. glTF keeps its import scale as
            // model metadata, so only that path still needs the radius scaled.
            float profileScale = definition.profileRadiusScale();
            float radius = Math.min(profileRadius(registration.role) * profileScale,
                    Math.max(0.026f * profileScale, length * 0.32f));
            float mass = profileMass(registration.role, length, radius);

            // Primary humanoid bodies are generated from the actual skeleton
            // segment. PMX rigid bodies are authored
            // mostly for secondary motion and are often poor human colliders.
            RigidBody dynamic = new RigidBody(
                    authored.name(), authored.alias(), authored.bone(),
                    authored.collisionGroup(), authored.nonCollisionMask() | 0xffff0000, 2,
                    authored.size(), authored.position(), authored.rotation(),
                    mass, 0f, 0f,
                    authored.restitution(), authored.friction(), 1);
            Frames.Pose bodyPose = new Frames.Pose(center, rotation);
            // A generated profile describes passive joint limits. Pulling every
            // joint toward its bind rotation adds an active torque in RELAXED
            // mode and can hold a loaded chain outside its soft limits. Pose
            // tracking belongs to the explicit skeleton drive/controller.
            Body body = new Body(dynamic, bone, bodyPose,
                    Frames.relative(bonePose, bodyPose), BoneWriteback.FULL_POSE,
                    new Vector3f(radius, length, 0f), true);
            registeredBodies.add(body);
            bodyByDefinition.put(registration.rigidBodyIndex, body);
            registrationByBody.put(body, registration);
        }

        List<Joint> registeredJoints = new ArrayList<>(Math.max(0, registeredBodies.size() - 1));
        Map<Bone, Body> registeredBodyByBone = new IdentityHashMap<>();
        for (Body body : registeredBodies) registeredBodyByBone.put(body.bone, body);
        for (Body child : registeredBodies) {
            Registration childRegistration = registrationByBody.get(child);
            Body parent = nearestPhysicalAncestor(child.bone, registeredBodyByBone);
            // PMX humanoids sometimes split the upper and lower body below an
            // unregistered waist helper. Keep the authored parent as an
            // explicit bridge only when the skeleton has no physical ancestor.
            if (parent == null && childRegistration.parentRigidBodyIndex >= 0) {
                parent = bodyByDefinition.get(childRegistration.parentRigidBodyIndex);
                if (parent == null) {
                    throw new IllegalArgumentException("registered parent rigid body is missing: "
                            + childRegistration.parentRigidBodyIndex);
                }
            }
            if (parent == null) continue;
            Vector3f anchor = skeleton.getSkeleton().getBindingAbsolute(child.bone).getPosition()
                    .div(modelScale);
            Vector3f minimum = childRegistration.rotationMinimum();
            Vector3f maximum = childRegistration.rotationMaximum();
            SkeletonDynamics.Joint source = new SkeletonDynamics.Joint(
                    child.bone.getName(), child.bone.getName(),
                    registeredBodies.indexOf(parent), registeredBodies.indexOf(child),
                    anchor, new Vector3f(), new Vector3f(), new Vector3f(),
                    minimum, maximum, new Vector3f(), new Vector3f());
            Frames.Pose worldFrame = Frames.poseOf(skeleton.getAbsoluteTransforms().get(child.bone));
            Vector3f twistAxis = child.pose.rotation.transform(new Vector3f(0f, 1f, 0f));
            new Quaternionf(worldFrame.rotation).invert().transform(twistAxis).normalize();
            registeredJoints.add(new Joint(source, parent, child,
                    Frames.relative(parent.pose, worldFrame), Frames.relative(child.pose, worldFrame),
                    new Vector3f(), new Vector3f(), minimum, maximum,
                    new Vector3f(), new Vector3f(),
                    childRegistration.swingTwistLimit(), twistAxis));
        }
        Set<Body> childBodies = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Joint joint : registeredJoints) childBodies.add((Body) joint.bodyB());
        Body rootBody = null;
        for (Body body : registeredBodies) {
            if (!childBodies.contains(body)) {
                if (rootBody != null) {
                    throw new IllegalArgumentException("profile must contain exactly one root body");
                }
                rootBody = body;
            }
        }
        if (rootBody == null) throw new IllegalArgumentException("profile must contain a root body");
        // Global ragdoll motion belongs at the skeleton root. Applying it to
        // an internal common ancestor ("腰" in the active PMX) visibly stretches
        // the edge from that ancestor to the model's center/root bones.
        Bone motionRoot = skeleton.getSkeleton().getRoot();

        // A humanoid profile replaces only its explicitly registered primary
        // bodies. PMX skirt/hair/accessory chains retain their authored shapes,
        // damping and joints when secondary motion is requested. glTF has no
        // PMX rigid-body table, so its generated node placeholders are never
        // treated as authored secondary physics.
        if (profile.includeSecondaryBodies && !definition.profileRequired()) {
            Set<Bone> primaryBones = Collections.newSetFromMap(new IdentityHashMap<>());
            primaryBones.addAll(registrationByBone.keySet());
            for (int index = 0; index < definitions.size(); index++) {
                if (bodyByDefinition.containsKey(index)) continue;
                RigidBody definition = definitions.get(index);
                Bone bone = definition.bone();
                if (bone != null && primaryBones.contains(bone)) continue;
                Body secondary = buildBody(definition, true);
                registeredBodies.add(secondary);
                bodyByDefinition.put(index, secondary);
            }
            for (SkeletonDynamics.Joint authoredJoint : authoredJoints) {
                Body a = bodyByDefinition.get(authoredJoint.rigidBodyA());
                Body b = bodyByDefinition.get(authoredJoint.rigidBodyB());
                if (a == null || b == null) continue;
                boolean bothPrimary = a.profiledRagdollBody && b.profiledRagdollBody;
                if (bothPrimary) continue;
                if (a.profiledRagdollBody) {
                    a = secondaryAnchor(definitions.get(authoredJoint.rigidBodyA()), a,
                            registeredBodies);
                }
                if (b.profiledRagdollBody) {
                    b = secondaryAnchor(definitions.get(authoredJoint.rigidBodyB()), b,
                            registeredBodies);
                }
                registeredJoints.add(buildJoint(authoredJoint, a, b));
            }
        }
        return new RegisteredPhysics(registeredBodies, registeredJoints,
                Map.copyOf(bodyByDefinition), motionRoot, rootBody);
    }

    private Body secondaryAnchor(RigidBody authored, Body primary, List<Body> allBodies) {
        for (Body candidate : allBodies) {
            if (candidate.secondaryAnchorBody && candidate.kinematicFollowBody == primary) return candidate;
        }
        Frames.Pose pose = modelPose(scaled(authored.position()),
                Frames.quaternionFromEuler(authored.rotation()));
        RigidBody source = new RigidBody(
                authored.name() + "#secondary-anchor",
                authored.alias() + "#secondary-anchor", authored.bone(),
                63, -1, SimBody.SHAPE_SPHERE,
                new Vector3f(1.0e-4f), authored.position(), authored.rotation(),
                0f, 0f, 0f, 0f, 0f, 0);
        Body anchor = new Body(source, null, pose, new Frames.Pose(), BoneWriteback.FULL_POSE,
                new Vector3f(1.0e-4f), false, false, true);
        anchor.secondaryAnchorBody = true;
        anchor.kinematicFollowBody = primary;
        anchor.kinematicFollowOffset = Frames.relative(primary.pose, pose);
        primary.kinematicFollowers.add(anchor);
        allBodies.add(anchor);
        return anchor;
    }

    private Bone selectPrimaryPhysicalChild(Bone parent, BodyRole parentRole,
                                            Map<Bone, Registration> registrationByBone) {
        Bone bestPreferred = null;
        Bone bestFallback = null;
        float preferredDistance = -1f;
        float fallbackDistance = -1f;
        Vector3f parentPosition = skeleton.getAbsoluteTransforms().get(parent).getPosition();
        // Symmetric hips/shoulders can have equal lengths. Skeleton order gives a stable
        // tie-break; IdentityHashMap iteration used to flip the generated capsule across runs.
        for (Bone child : skeleton.getSkeleton().getBones()) {
            Registration childRegistration = registrationByBone.get(child);
            if (childRegistration == null) continue;
            if (nearestRegisteredAncestor(child, registrationByBone) != parent) continue;
            float distance = parentPosition.distanceSquared(
                    skeleton.getAbsoluteTransforms().get(child).getPosition());
            if (distance > fallbackDistance) {
                fallbackDistance = distance;
                bestFallback = child;
            }
            if (continues(parentRole, childRegistration.role) && distance > preferredDistance) {
                preferredDistance = distance;
                bestPreferred = child;
            }
        }
        return bestPreferred != null ? bestPreferred : bestFallback;
    }

    private static Bone nearestRegisteredAncestor(Bone bone,
                                                  Map<Bone, Registration> registrationByBone) {
        for (Bone current = bone.getParent(); current != null; current = current.getParent()) {
            if (registrationByBone.containsKey(current)) return current;
        }
        return null;
    }

    private static boolean continues(BodyRole parent, BodyRole child) {
        return switch (parent) {
            case PELVIS -> child == BodyRole.SPINE || child == BodyRole.CHEST;
            case SPINE -> child == BodyRole.SPINE || child == BodyRole.CHEST || child == BodyRole.NECK;
            case CHEST -> child == BodyRole.NECK || child == BodyRole.HEAD;
            case NECK -> child == BodyRole.HEAD;
            case SHOULDER -> child == BodyRole.UPPER_ARM;
            case UPPER_ARM -> child == BodyRole.LOWER_ARM;
            case LOWER_ARM -> child == BodyRole.HAND;
            case UPPER_LEG -> child == BodyRole.LOWER_LEG;
            case LOWER_LEG -> child == BodyRole.FOOT;
            case FOOT -> child == BodyRole.TOE;
            default -> false;
        };
    }

    private static float profileRadius(BodyRole role) {
        return switch (role) {
            case HEAD -> 0.105f;
            case PELVIS, SPINE, CHEST -> 0.09f;
            case UPPER_LEG -> 0.065f;
            case LOWER_LEG -> 0.055f;
            case FOOT -> 0.05f;
            case TOE -> 0.035f;
            case SHOULDER, UPPER_ARM -> 0.05f;
            case LOWER_ARM -> 0.045f;
            case HAND -> 0.048f;
            case NECK -> 0.052f;
        };
    }

    private static float profileMass(BodyRole role, float length, float radius) {
        float anatomicalScale = switch (role) {
            case PELVIS, SPINE, CHEST -> 4.5f;
            case HEAD -> 2.2f;
            case UPPER_LEG -> 2.8f;
            case LOWER_LEG -> 1.8f;
            case UPPER_ARM -> 1.5f;
            default -> 1f;
        };
        return Math.max(0.2f, anatomicalScale * Math.max(0.08f, length + radius * 2f));
    }

    private static Body nearestPhysicalAncestor(Bone bone, Map<Bone, Body> registeredBodyByBone) {
        for (Bone current = bone.getParent(); current != null; current = current.getParent()) {
            Body body = registeredBodyByBone.get(current);
            if (body != null) return body;
        }
        return null;
    }

    private List<Joint> buildJoints(List<SkeletonDynamics.Joint> definitions) {
        List<Joint> result = new ArrayList<>(definitions.size());
        for (SkeletonDynamics.Joint source : definitions) {
            if (source.rigidBodyA() < 0 || source.rigidBodyA() >= bodies.size()
                    || source.rigidBodyB() < 0 || source.rigidBodyB() >= bodies.size()) continue;
            Body a = bodies.get(source.rigidBodyA());
            Body b = bodies.get(source.rigidBodyB());
            result.add(buildJoint(source, a, b));
        }
        return result;
    }

    private Joint buildJoint(SkeletonDynamics.Joint source, Body a, Body b) {
        Frames.Pose worldFrame = modelPose(scaled(source.position()),
                Frames.quaternionFromEuler(source.rotation()));
        return new Joint(source, a, b,
                Frames.relative(a.pose, worldFrame), Frames.relative(b.pose, worldFrame),
                scaled(source.positionMin()), scaled(source.positionMax()),
                new Vector3f(source.rotationMin()), new Vector3f(source.rotationMax()),
                new Vector3f(source.positionSpring()), new Vector3f(source.rotationSpring()),
                null, new Vector3f(0f, 1f, 0f));
    }

    // ------------------------------------------------------------------
    // Configuration records
    // ------------------------------------------------------------------

    /** Semantic primary-body roles used by explicit humanoid registrations. */
    public enum BodyRole {
        PELVIS(30f, 35f, 30f),
        SPINE(25f, 30f, 25f),
        CHEST(30f, 35f, 30f),
        NECK(35f, 45f, 35f),
        HEAD(40f, 55f, 40f),
        SHOULDER(55f, 55f, 55f),
        UPPER_ARM(110f, 90f, 110f),
        LOWER_ARM(100f, 20f, 20f),
        HAND(45f, 45f, 45f),
        UPPER_LEG(100f, 50f, 50f),
        LOWER_LEG(110f, 15f, 15f),
        FOOT(40f, 35f, 35f),
        TOE(20f, 7f, 7f);

        private final Vector3f extent;

        BodyRole(float xDegrees, float yDegrees, float zDegrees) {
            this.extent = new Vector3f((float) Math.toRadians(xDegrees),
                    (float) Math.toRadians(yDegrees), (float) Math.toRadians(zDegrees));
        }

        Vector3f rotationMinimum() { return new Vector3f(extent).negate(); }
        Vector3f rotationMaximum() { return new Vector3f(extent); }
        SwingTwistLimit swingTwistLimit() {
            return new SwingTwistLimit(Math.max(extent.x, extent.z), -extent.y, extent.y, 0.58f);
        }
    }

    /**
     * Cone swing and signed twist limits for a joint's relative rotation.
     *
     * @param maxSwing maximum cone angle in radians, from zero through pi
     * @param minTwist signed lower twist bound in radians
     * @param maxTwist signed upper twist bound in radians; the ordered twist interval lies within [-pi, pi]
     * @param stiffness correction weight from zero through one; not used to blend the result of {@link #clamp}
     */
    public record SwingTwistLimit(float maxSwing, float minTwist, float maxTwist,
                                  float stiffness) implements BallJoint.RotationLimiter {
        /**
         * Validates the angular bounds and correction weight.
         *
         * @throws IllegalArgumentException if a component is non-finite or outside its documented range
         */
        public SwingTwistLimit {
            if (!Float.isFinite(maxSwing) || maxSwing < 0f || maxSwing > Math.PI
                    || !Float.isFinite(minTwist) || !Float.isFinite(maxTwist)
                    || minTwist < -Math.PI || maxTwist > Math.PI || minTwist > maxTwist
                    || !Float.isFinite(stiffness) || stiffness < 0f || stiffness > 1f) {
                throw new IllegalArgumentException("invalid swing/twist limit");
            }
        }

        /**
         * Clamps swing and signed twist separately and recomposes the rotation.
         *
         * @param relativeRotation relative joint rotation to constrain
         * @param twistAxis unit axis in the same joint frame
         * @return new constrained quaternion; neither input is modified
         */
        @Override
        public Quaternionf clamp(Quaternionf relativeRotation, Vector3f twistAxis) {
            Quaternionf deviation = Frames.canonical(relativeRotation);
            Quaternionf twist = Frames.decomposeTwist(deviation, twistAxis);
            Quaternionf swing = Frames.canonical(new Quaternionf(deviation)
                    .mul(new Quaternionf(twist).invert()));
            float swingAngle = Frames.quaternionAngle(swing);
            if (swingAngle > maxSwing) {
                Vector3f axis = Frames.quaternionAxis(swing);
                swing.rotationAxis(maxSwing, axis);
            }
            float clampedTwist = Math.clamp(Frames.signedTwistAngle(twist, twistAxis),
                    minTwist, maxTwist);
            return Frames.canonical(swing.mul(new Quaternionf().rotationAxis(clampedTwist, twistAxis)));
        }

        /**
         * Measures the largest excess over the swing and twist bounds.
         *
         * @param relativeRotation relative joint rotation to measure
         * @param twistAxis unit axis in the same joint frame
         * @return angular excess in radians, or zero when the rotation is within both limits
         */
        @Override
        public float violation(Quaternionf relativeRotation, Vector3f twistAxis) {
            Quaternionf canonical = Frames.canonical(relativeRotation);
            Quaternionf twist = Frames.decomposeTwist(canonical, twistAxis);
            Quaternionf swing = Frames.canonical(new Quaternionf(canonical)
                    .mul(new Quaternionf(twist).invert()));
            float twistAngle = Frames.signedTwistAngle(twist, twistAxis);
            return Math.max(Math.max(0f, Frames.quaternionAngle(swing) - maxSwing),
                    Math.max(minTwist - twistAngle, twistAngle - maxTwist));
        }

        /** @return maximum native cone angle in radians */
        @Override public float box3dConeAngle() { return maxSwing; }
        /** @return lower native twist limit in radians */
        @Override public float box3dLowerTwistAngle() { return minTwist; }
        /** @return upper native twist limit in radians */
        @Override public float box3dUpperTwistAngle() { return maxTwist; }

        /** @return configured correction weight, in the interval from zero to one */
        @Override
        public float stiffness() {
            return stiffness;
        }
    }

    /**
     * Selects one primary rigid body by its index in the physics definition
     * and configures its connection to the parent.
     *
     * @param rigidBodyIndex nonnegative index of the selected body
     * @param parentRigidBodyIndex fallback parent body index, or -1 if none is specified
     * @param role anatomical role used to choose default limits
     * @param rotationMinimum lower Euler bounds in radians, copied on construction
     * @param rotationMaximum upper Euler bounds in radians, copied on construction
     * @param swingTwistLimit optional cone and axial limit; {@code null} retains the Euler-box limit
     */
    public record Registration(int rigidBodyIndex, int parentRigidBodyIndex, BodyRole role,
                               Vector3f rotationMinimum, Vector3f rotationMaximum,
                               SwingTwistLimit swingTwistLimit) {
        /**
         * Copies the Euler limits and validates the registration's local fields.
         * Model membership is checked when building the ragdoll.
         *
         * @throws NullPointerException if the role or either Euler limit is null
         * @throws IllegalArgumentException if an index is invalid or an Euler bound is non-finite
         */
        public Registration {
            if (rigidBodyIndex < 0) throw new IllegalArgumentException("rigidBodyIndex must be non-negative");
            if (parentRigidBodyIndex < -1 || parentRigidBodyIndex == rigidBodyIndex) {
                throw new IllegalArgumentException("parentRigidBodyIndex must be -1 or a different body");
            }
            Objects.requireNonNull(role, "role");
            rotationMinimum = new Vector3f(Objects.requireNonNull(rotationMinimum, "rotationMinimum"));
            rotationMaximum = new Vector3f(Objects.requireNonNull(rotationMaximum, "rotationMaximum"));
            if (!rotationMinimum.isFinite() || !rotationMaximum.isFinite()) {
                throw new IllegalArgumentException("rotation limits must be finite");
            }
        }

        /**
         * Uses the role's default angular limits.
         *
         * @param rigidBodyIndex index of the selected body
         * @param parentRigidBodyIndex fallback parent body index, or -1
         * @param role anatomical role supplying the limit defaults
         */
        public Registration(int rigidBodyIndex, int parentRigidBodyIndex, BodyRole role) {
            this(rigidBodyIndex, parentRigidBodyIndex, role,
                    role.rotationMinimum(), role.rotationMaximum(), role.swingTwistLimit());
        }

        /**
         * Uses authored Euler bounds without a swing/twist constraint.
         *
         * @param rigidBodyIndex index of the selected body
         * @param parentRigidBodyIndex fallback parent body index, or -1
         * @param role anatomical role of the selected body
         * @param rotationMinimum lower Euler bounds in radians
         * @param rotationMaximum upper Euler bounds in radians
         */
        public Registration(int rigidBodyIndex, int parentRigidBodyIndex, BodyRole role,
                            Vector3f rotationMinimum, Vector3f rotationMaximum) {
            this(rigidBodyIndex, parentRigidBodyIndex, role,
                    rotationMinimum, rotationMaximum, null);
        }

        /**
         * Uses role defaults for Euler bounds and an explicit cone and axial limit.
         *
         * @param rigidBodyIndex index of the selected body
         * @param parentRigidBodyIndex fallback parent body index, or -1
         * @param role anatomical role supplying the Euler defaults
         * @param swingTwistLimit non-null angular limit for the joint
         */
        public Registration(int rigidBodyIndex, int parentRigidBodyIndex, BodyRole role,
                            SwingTwistLimit swingTwistLimit) {
            this(rigidBodyIndex, parentRigidBodyIndex, role,
                    role.rotationMinimum(), role.rotationMaximum(),
                    Objects.requireNonNull(swingTwistLimit, "swingTwistLimit"));
        }

        /**
         * Uses role defaults without supplying a fallback parent.
         *
         * @param rigidBodyIndex index of the selected body
         * @param role anatomical role supplying the limit defaults
         */
        public Registration(int rigidBodyIndex, BodyRole role) {
            this(rigidBodyIndex, -1, role);
        }

        /** @return an independent copy of the lower Euler bounds in radians */
        @Override public Vector3f rotationMinimum() { return new Vector3f(rotationMinimum); }
        /** @return an independent copy of the upper Euler bounds in radians */
        @Override public Vector3f rotationMaximum() { return new Vector3f(rotationMaximum); }
    }

    /**
     * Explicit main-ragdoll selection. PMX profiles may additionally retain
     * every unregistered authored body/joint as secondary cloth, hair and
     * accessory motion. glTF profiles ignore that flag because glTF itself
     * does not define rigid-body physics.
     *
     * @param bodies nonempty list of primary registrations, copied into an unmodifiable list
     * @param includeSecondaryBodies whether to keep compatible unregistered authored bodies and joints
     */
    public record Profile(List<Registration> bodies, boolean includeSecondaryBodies) {
        /**
         * Copies the registration list; model-specific validation is deferred
         * until constructing the ragdoll.
         *
         * @throws NullPointerException if the list or an entry is null
         * @throws IllegalArgumentException if the list is empty
         */
        public Profile {
            bodies = List.copyOf(Objects.requireNonNull(bodies, "bodies"));
            if (bodies.isEmpty()) throw new IllegalArgumentException("profile must register at least one body");
        }

        /**
         * Creates a profile that simulates only the selected primary bodies.
         *
         * @param bodies nonempty list of primary registrations
         */
        public Profile(List<Registration> bodies) {
            this(bodies, false);
        }

        /**
         * Creates a primary-only profile from one or more registrations.
         *
         * @param bodies registrations to snapshot
         * @return profile with secondary bodies disabled
         * @throws NullPointerException if the array or an entry is null
         * @throws IllegalArgumentException if no registrations are supplied
         */
        public static Profile of(Registration... bodies) {
            return new Profile(List.of(bodies));
        }

        /**
         * @return profile retaining compatible secondary bodies, or this instance if already enabled
         */
        public Profile withSecondaryBodies() {
            return includeSecondaryBodies ? this : new Profile(bodies, true);
        }
    }

    private enum BoneWriteback {
        FULL_POSE,
        ROTATION_ONLY
    }

    // ------------------------------------------------------------------
    // Body and joint views
    // ------------------------------------------------------------------

    /**
     * One simulated rigid body backed by a skeleton definition or a generated profile shape.
     * Pose and velocity getters return snapshots of the fixed-step state. The {@code *Ref} methods
     * expose live solver storage; use the snapshot getters to inspect state and the setters or
     * {@link #teleport(Vector3f, Quaternionf)} to update it while waking the simulation.
     */
    public static final class Body implements SimBody {
        private final RigidBody source;
        private final Bone bone;
        private final Frames.Pose pose;
        private final Frames.Pose previousPose;
        private final Frames.Pose interpolationPose;
        private final Frames.Pose boneToBody;
        private final BoneWriteback writeback;
        private final Vector3f shapeSize;
        private final boolean profiledRagdollBody;
        private final boolean ragdollAlignmentSpring;
        private final boolean authoredSecondaryBody;
        private int selfCollisionGroup;
        private boolean secondaryAnchorBody;
        private Body kinematicFollowBody;
        private Frames.Pose kinematicFollowOffset;
        private final List<Body> kinematicFollowers = new ArrayList<>();
        private Runnable wake = () -> {};
        private final float inverseLinearMass;
        private final Vector3f linearVelocity = new Vector3f();
        private final Vector3f angularVelocity = new Vector3f();
        /** Kinematic/force target captured by the last {@code evaluateAnimationTarget()}; reused storage. */
        private final Frames.Pose animationTargetCache = new Frames.Pose();

        private Body(RigidBody source, Bone bone, Frames.Pose pose, Frames.Pose boneToBody,
                     BoneWriteback writeback, Vector3f shapeSize, boolean profiledRagdollBody) {
            this(source, bone, pose, boneToBody, writeback, shapeSize,
                    profiledRagdollBody, false, false);
        }

        private Body(RigidBody source, Bone bone, Frames.Pose pose, Frames.Pose boneToBody,
                     BoneWriteback writeback, Vector3f shapeSize, boolean profiledRagdollBody,
                     boolean ragdollAlignmentSpring) {
            this(source, bone, pose, boneToBody, writeback, shapeSize,
                    profiledRagdollBody, ragdollAlignmentSpring, false);
        }

        private Body(RigidBody source, Bone bone, Frames.Pose pose, Frames.Pose boneToBody,
                     BoneWriteback writeback, Vector3f shapeSize, boolean profiledRagdollBody,
                     boolean ragdollAlignmentSpring, boolean authoredSecondaryBody) {
            this.source = source;
            this.bone = bone;
            this.pose = pose;
            this.previousPose = new Frames.Pose().set(pose);
            this.interpolationPose = new Frames.Pose().set(pose);
            this.boneToBody = boneToBody;
            this.writeback = writeback;
            this.shapeSize = shapeSize;
            this.profiledRagdollBody = profiledRagdollBody;
            this.ragdollAlignmentSpring = ragdollAlignmentSpring;
            this.authoredSecondaryBody = authoredSecondaryBody;
            float mass = source.mass();
            float inverseMass = mass > 1e-7f ? 1f / mass : 0f;
            this.inverseLinearMass = source.mode() == 0 ? 0f : inverseMass;
        }

        /** @return the body definition used to create this simulation body */
        public RigidBody source() { return source; }
        /** @return the associated skeleton bone, or {@code null} for an unbound body */
        public Bone bone() { return bone; }
        /** @return a copy of the current physics position relative to the simulation origin */
        public Vector3f position() { return new Vector3f(pose.position); }
        /** @return a copy of the current rotation from body-local to simulation axes */
        public Quaternionf rotation() { return new Quaternionf(pose.rotation); }
        /** @return a copy of the primitive dimensions in the layout described by {@link SimBody#shapeSizeRef()} */
        public Vector3f shapeSize() { return new Vector3f(shapeSize); }
        /** @return a copy of the current linear velocity in simulation axes, in simulation units per second */
        public Vector3f linearVelocity() { return new Vector3f(linearVelocityRef()); }
        /** @return a copy of the current angular velocity in simulation axes, in radians per second */
        public Vector3f angularVelocity() { return new Vector3f(angularVelocityRef()); }

        /**
         * Transforms a body-local point by the current physics pose. The result uses the
         * simulation origin; use {@link SkeletonRagdoll#simulationToWorld(Vector3f)} to get host coordinates.
         *
         * @param localPoint point relative to the body
         * @return a new origin-relative simulation point
         */
        public Vector3f toWorldPoint(Vector3f localPoint) {
            return pose.rotation.transform(new Vector3f(localPoint)).add(pose.position);
        }

        /**
         * Applies the inverse of the current physics pose to an origin-relative point.
         * Use {@link SkeletonRagdoll#worldToSimulation(double, double, double)} to convert host coordinates first.
         *
         * @param worldPoint point in origin-relative simulation coordinates
         * @return a new point relative to this body
         */
        public Vector3f toLocalPoint(Vector3f worldPoint) {
            return new Quaternionf(pose.rotation).invert()
                    .transform(new Vector3f(worldPoint).sub(pose.position));
        }

        /**
         * Wakes the simulation, moves this body and its kinematic followers, and aligns
         * their previous and interpolation poses with the new poses. Their velocities reset to zero.
         *
         * @param position new body origin in simulation coordinates
         * @param rotation new body-to-simulation orientation
         * @throws NullPointerException if either argument is null
         */
        public void teleport(Vector3f position, Quaternionf rotation) {
            wake.run();
            teleportPose(new Frames.Pose(Objects.requireNonNull(position, "position"),
                    Objects.requireNonNull(rotation, "rotation")));
            for (Body follower : kinematicFollowers) {
                follower.teleportPose(Frames.compose(pose, follower.kinematicFollowOffset));
            }
        }

        private void teleportPose(Frames.Pose target) {
            pose.set(target);
            previousPose.set(pose);
            interpolationPose.set(pose);
            linearVelocity.zero();
            angularVelocity.zero();
        }

        /**
         * Wakes the simulation and copies a new linear velocity into this body.
         *
         * @param velocity velocity in simulation axes, in simulation units per second
         * @throws NullPointerException if {@code velocity} is null
         */
        public void setLinearVelocity(Vector3f velocity) {
            wake.run();
            linearVelocity.set(Objects.requireNonNull(velocity, "velocity"));
        }

        /**
         * Wakes the simulation and copies a new angular velocity into this body.
         *
         * @param velocity angular velocity in simulation axes, in radians per second
         * @throws NullPointerException if {@code velocity} is null
         */
        public void setAngularVelocity(Vector3f velocity) {
            wake.run();
            angularVelocity.set(Objects.requireNonNull(velocity, "velocity"));
        }

        @Override public int shape() { return source.shape(); }
        @Override public Vector3f shapeSizeRef() { return shapeSize; }
        @Override public float friction() { return source.friction(); }
        @Override public float restitution() { return source.restitution(); }
        @Override public float rollingResistance() { return profiledRagdollBody ? 0.2f : 0f; }
        @Override public boolean profiledRagdollBody() { return profiledRagdollBody; }
        @Override public boolean authoredSecondaryBody() { return authoredSecondaryBody; }
        @Override public int selfCollisionGroup() { return selfCollisionGroup; }
        public boolean secondaryAnchorBody() { return secondaryAnchorBody; }
        @Override public boolean ragdollAlignmentSpring() { return ragdollAlignmentSpring; }
        @Override public int collisionGroup() { return source.collisionGroup(); }
        @Override public int nonCollisionMask() { return source.nonCollisionMask(); }
        @Override public boolean kinematic() { return source.mode() == 0; }
        @Override public float linearDamping() { return source.linearDamping(); }
        @Override public float angularDamping() { return source.angularDamping(); }
        @Override public float inverseLinearMass() { return inverseLinearMass; }

        /** @return live solver storage for the body's current origin-relative position */
        @Override public Vector3f positionRef() { return pose.position; }
        /** @return live solver storage for the origin-relative position at the previous physics state */
        @Override public Vector3f previousPositionRef() { return previousPose.position; }
        /** @return live solver storage for the current body-to-simulation orientation */
        @Override public Quaternionf rotationRef() { return pose.rotation; }
        /** @return live solver storage for the body-to-simulation orientation at the previous physics state */
        @Override public Quaternionf previousRotationRef() { return previousPose.rotation; }
        /** @return live storage for the origin-relative position at the start of render interpolation */
        @Override public Vector3f interpolationPositionRef() { return interpolationPose.position; }
        /** @return live storage for the orientation at the start of render interpolation */
        @Override public Quaternionf interpolationRotationRef() { return interpolationPose.rotation; }
        /** @return live solver storage for linear velocity in simulation axes */
        @Override public Vector3f linearVelocityRef() { return linearVelocity; }
        /** @return live solver storage for angular velocity in simulation axes */
        @Override public Vector3f angularVelocityRef() { return angularVelocity; }

        void wireWake(Runnable wakeCallback) {
            this.wake = wakeCallback;
        }
    }

    /** Joint view keeping the common skeleton definition alongside its Box3D mapping. */
    public static final class Joint extends BallJoint {
        private final SkeletonDynamics.Joint source;

        @SuppressWarnings("NullAway")
        Joint(SkeletonDynamics.Joint source, SimBody bodyA, SimBody bodyB, Frames.Pose localA, Frames.Pose localB,
              Vector3f positionMin, Vector3f positionMax,
              Vector3f rotationMinimum, Vector3f rotationMaximum,
              Vector3f springLinear, Vector3f springAngular,
              BallJoint.RotationLimiter rotationLimiter, Vector3f twistAxis) {
            super(bodyA, bodyB, localA, localB, positionMin, positionMax,
                    rotationMinimum, rotationMaximum, springLinear, springAngular,
                    rotationLimiter, twistAxis);
            this.source = source;
        }

        /** The common definition, including synthesized profile joints. */
        public SkeletonDynamics.Joint source() { return source; }
    }
}
