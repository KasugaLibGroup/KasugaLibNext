package cn.kycraft.lattice.rendering.models.uml.dynamic.physics;

import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.structure.Pair;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Bind-pose collision bounds shared by instances of one model. Each bone with
 * contributing geometry has its own axis-aligned box in bone-local coordinates.
 */
public final class BoneCollisionBounds {
    private static final float MINIMUM_HALF_THICKNESS = 0.00005f;

    /**
     * An axis-aligned box. The coordinate space is supplied by the producer:
     * {@link Entry#localBounds()} uses bone-local coordinates, while sampled
     * boxes use world coordinates.
     *
     * @param minX lower X extent
     * @param minY lower Y extent
     * @param minZ lower Z extent
     * @param maxX upper X extent
     * @param maxY upper Y extent
     * @param maxZ upper Z extent
     */
    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        private boolean matches(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            return Double.compare(this.minX, minX) == 0 && Double.compare(this.minY, minY) == 0
                    && Double.compare(this.minZ, minZ) == 0 && Double.compare(this.maxX, maxX) == 0
                    && Double.compare(this.maxY, maxY) == 0 && Double.compare(this.maxZ, maxZ) == 0;
        }
    }

    /**
     * Associates a bone with the bounds of its contributing bind-pose geometry.
     *
     * @param bone bone whose inverse bind transform defines the local space
     * @param localBounds box in that bone's local coordinates
     */
    public record Entry(Bone bone, Box localBounds) {}

    private final Skeleton skeleton;
    private final List<Entry> entries;

    private BoneCollisionBounds(Skeleton skeleton, List<Entry> entries) {
        this.skeleton = skeleton;
        this.entries = List.copyOf(entries);
    }

    /**
     * Builds one local box for each bone with contributing vertices. A vertex
     * contributes in full to every bone for which its skin weight is positive;
     * vertices with no weights contribute to the root.
     *
     * @param model model supplying the vertices, skeleton and inverse bind transforms
     * @return reusable collision bounds for instances of the model's skeleton
     * @throws IllegalArgumentException if a contributing vertex transforms to a non-finite position
     */
    public static BoneCollisionBounds from(Model model) {
        Skeleton skeleton = model.getSkeleton();
        Vector3f local = new Vector3f();
        List<Entry> entries = new ArrayList<>();
        for (Bone bone : skeleton.getBones()) {
            Matrix4fc inverseBind = skeleton.getBindingInverse(bone).transform();
            Vector3f minimum = new Vector3f(Float.POSITIVE_INFINITY);
            Vector3f maximum = new Vector3f(Float.NEGATIVE_INFINITY);
            for (Vertex vertex : model.getVertexByBone(bone)) {
                if (hasWeight(vertex, bone)) include(vertex, inverseBind, local, minimum, maximum);
            }
            if (bone == skeleton.getRoot()) {
                for (Vertex vertex : model.getVertices()) {
                    if (vertex.getBinding().getWeights().length == 0) {
                        include(vertex, inverseBind, local, minimum, maximum);
                    }
                }
            }
            if (minimum.isFinite() && maximum.isFinite()) entries.add(new Entry(bone, box(minimum, maximum)));
        }
        return new BoneCollisionBounds(skeleton, entries);
    }

    private static boolean hasWeight(Vertex vertex, Bone bone) {
        for (Pair<Bone, Float> weight : vertex.getBinding().getWeights()) {
            if (weight.getFirst() == bone && weight.getSecond() > 0) return true;
        }
        return false;
    }

    private static void include(Vertex vertex, Matrix4fc inverseBind, Vector3f local,
                                Vector3f minimum, Vector3f maximum) {
        inverseBind.transformPosition(vertex.getPosition(), local);
        if (!local.isFinite()) throw new IllegalArgumentException("Non-finite vertex in collision bind pose");
        minimum.min(local);
        maximum.max(local);
    }

    private static Box box(Vector3f minimum, Vector3f maximum) {
        return new Box(minimum.x, minimum.y, minimum.z, maximum.x, maximum.y, maximum.z);
    }

    /** @return immutable list of bones with collision geometry, in the source skeleton's bone order */
    public List<Entry> entries() {
        return entries;
    }

    /**
     * Encloses each local box in world axes using the pose's current absolute
     * bone transforms and world origin. This method does not evaluate animation
     * or IK. For repeated samples, reuse a {@link WorldSampler}.
     *
     * @param pose pose using the same skeleton object as the source model
     * @return immutable world-space boxes in {@link #entries()} order
     * @throws IllegalArgumentException if the pose uses a different skeleton
     * @throws IllegalStateException if a transformed box has non-finite bounds
     */
    public List<Box> worldBounds(SkeletonInstance pose) {
        return newWorldSampler().sample(pose);
    }

    /** @return independent sampler with reusable scratch storage for repeated pose sampling */
    public WorldSampler newWorldSampler() {
        return new WorldSampler();
    }

    /** Thread-confined sampler that reuses the last immutable snapshot while the world bounds are unchanged. */
    public final class WorldSampler {
        private final Vector3d origin = new Vector3d();
        private final Vector3f minimum = new Vector3f();
        private final Vector3f maximum = new Vector3f();
        private List<Box> previous = List.of();

        private WorldSampler() {}

        /**
         * Samples the current pose and adds the world origin. Thin axes are
         * padded after the box is transformed to keep planar geometry collidable.
         * An unchanged sample returns the previous immutable list.
         *
         * @param pose pose using the same skeleton object as the source model
         * @return immutable world-space boxes in {@link BoneCollisionBounds#entries()} order
         * @throws IllegalArgumentException if the pose uses a different skeleton
         * @throws IllegalStateException if a transformed box has non-finite bounds
         */
        public List<Box> sample(SkeletonInstance pose) {
            if (pose.getSkeleton() != skeleton) throw new IllegalArgumentException("Pose belongs to a different skeleton");
            pose.getWorldOrigin(origin);
            List<Box> next = previous.size() == entries.size() ? null : new ArrayList<>(entries.size());
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                Box box = sampleBox(pose, entry, i < previous.size() ? previous.get(i) : null);
                if (next == null && box != previous.get(i)) {
                    next = new ArrayList<>(entries.size());
                    next.addAll(previous.subList(0, i));
                }
                if (next != null) next.add(box);
            }
            if (next != null) previous = List.copyOf(next);
            return previous;
        }

        private Box sampleBox(SkeletonInstance pose, Entry entry, Box previousBox) {
            Transform absolute = pose.getAbsoluteTransforms().get(entry.bone());
            Box local = entry.localBounds();
            absolute.transform().transformAab((float) local.minX(), (float) local.minY(), (float) local.minZ(),
                    (float) local.maxX(), (float) local.maxY(), (float) local.maxZ(), minimum, maximum);
            if (!minimum.isFinite() || !maximum.isFinite()) {
                throw new IllegalStateException("Non-finite collision pose for bone " + entry.bone().getName());
            }
            // Keep planar geometry collidable after conversion to a voxel shape.
            double padX = padding(minimum.x, maximum.x);
            double padY = padding(minimum.y, maximum.y);
            double padZ = padding(minimum.z, maximum.z);
            double minX = origin.x + minimum.x - padX;
            double minY = origin.y + minimum.y - padY;
            double minZ = origin.z + minimum.z - padZ;
            double maxX = origin.x + maximum.x + padX;
            double maxY = origin.y + maximum.y + padY;
            double maxZ = origin.z + maximum.z + padZ;
            if (previousBox != null && previousBox.matches(minX, minY, minZ, maxX, maxY, maxZ)) return previousBox;
            return new Box(minX, minY, minZ, maxX, maxY, maxZ);
        }
    }

    private static double padding(float min, float max) {
        return Math.max(0, MINIMUM_HALF_THICKNESS - ((double) max - min) * 0.5);
    }
}
