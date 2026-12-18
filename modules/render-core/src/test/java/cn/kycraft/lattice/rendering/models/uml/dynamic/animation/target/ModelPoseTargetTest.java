package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.target;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationTargetRef;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.Continuity;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.FrameInputSnapshot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.OutputState;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderFrameToken;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderSampleContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetPublication;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.ApplyMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Blender;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.ModelInstancePoseSink;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSetInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelPoseTargetTest {

    private static final float EPS = 1.0e-5f;

    @Test
    void sampleInterpolatesTheLatestPublicationIntoTheBoundModel() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        target.publish(publication(1, poseX(0f), poseX(8f), Continuity.INTERPOLATE));

        target.sample(context("frame-1", 0.25));

        assertEquals(2f, rootX(model), EPS);
    }

    @Test
    void repeatingAFrameTokenDoesNotApplyANewerPublicationAgain() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        RenderSampleContext context = context("frame-2", 0.0);
        target.publish(publication(1, poseX(0f), poseX(8f), Continuity.INTERPOLATE));
        target.sample(context);

        target.publish(publication(2, poseX(50f), poseX(80f), Continuity.INTERPOLATE));
        target.sample(context);

        assertEquals(0f, rootX(model), EPS);
    }

    @Test
    void rebindMovesWritesToAnotherModelWithoutResettingPublication() {
        ModelInstance first = minimalModel();
        ModelInstance second = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(first);
        target.publish(publication(1, poseX(0f), poseX(8f), Continuity.INTERPOLATE));
        target.sample(context("frame-3", 1.0));

        target.rebind(second);
        target.sample(context("frame-4", 0.5));

        assertEquals(8f, rootX(first), EPS);
        assertEquals(4f, rootX(second), EPS);
    }

    @Test
    void rebindingToTheSameModelPreservesTheSinksChannelResetState() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        target.publish(publication(1, null, poseX(8f), Continuity.SNAP));
        target.sample(context("frame-3", 1.0));

        target.rebind(model);
        target.publish(new TargetPublication<>(
                AnimationTargetRef.modelPose(), 2, new OutputState.Cleared<>("detached")));
        target.sample(context("frame-4", 1.0));

        assertNull(rootTransform(model));
    }

    @Test
    void clearedPublicationResetsChannelsPreviouslyWrittenByTheTarget() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        target.publish(publication(1, null, poseX(8f), Continuity.SNAP));
        target.sample(context("frame-5", 1.0));
        assertEquals(8f, rootX(model), EPS);

        target.publish(new TargetPublication<>(
                AnimationTargetRef.modelPose(), 2, new OutputState.Cleared<>("detached")));
        target.sample(context("frame-6", 1.0));

        assertNull(rootTransform(model));
    }

    @Test
    void closeIsIdempotentAndStopsWritingAfterReferencesAreReleased() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        target.publish(publication(1, null, poseX(8f), Continuity.SNAP));

        assertDoesNotThrow(() -> {
            target.close();
            target.close();
            target.sample(context("frame-7", 1.0));
        });

        assertNull(rootTransform(model));
    }

    @Test
    void closeClearsACommittedPoseBeforeReleasingTheModel() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        target.publish(publication(1, null, poseX(8f), Continuity.SNAP));
        target.sample(context("frame-before-close", 1.0));
        assertEquals(8f, rootX(model), EPS);

        target.close();

        assertNull(target.model());
        assertNull(rootTransform(model));
    }

    @Test
    void continuingSingleBoneUsesDestinationModeAndReleasesOwnershipOnClear() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        target.publish(publication(1, null, poseX(1), Continuity.SNAP));
        target.sample(context("install", 1));
        for (ApplyMode mode : ApplyMode.values()) {
            Pose end = Pose.bone(new String("root"), new Transform().translate(6, 0, 0), mode);
            target.publish(publication(2, poseX(2), end, Continuity.INTERPOLATE));
            float before = rootX(model);
            target.sample(context(mode.name(), 0.5));
            assertEquals((mode == ApplyMode.REPLACE ? 0 : before) + 4, rootX(model), EPS);
            end.bones().get("root").transform().setIdentity();
            assertEquals((mode == ApplyMode.REPLACE ? 0 : before) + 4, rootX(model), EPS);
        }
        target.close();
        assertNull(rootTransform(model));
    }

    @Test
    void onlyOwnedPureInteriorBlendsBypassGeneralResolution() {
        ModelInstance model = minimalModel();
        ModelInstancePoseSink sink = new ModelInstancePoseSink(model);
        Pose start = poseX(1);
        Pose end = poseX(5);
        assertFalse(sink.tryApplyBoneBlend(start, end, 0.5f));
        sink.applyPose(start);
        assertFalse(sink.tryApplyBoneBlend(start, end, 0f));
        assertFalse(sink.tryApplyBoneBlend(start, end, 1f));
        assertFalse(sink.tryApplyBoneBlend(start, end, Float.NaN));
        Pose other = Pose.bone("other", new Transform());
        assertFalse(sink.tryApplyBoneBlend(start, other, 0.5f));
        assertFalse(sink.tryApplyBoneBlend(other, other, 0.5f));
        for (Pose extra : new Pose[]{other, Pose.morph("m", 1),
                Pose.frame("f", 3), new Pose.Builder().ikEnabled("ik", false).build()}) {
            Pose mixed = new Pose.Builder().merge(start).merge(extra).build();
            assertFalse(sink.tryApplyBoneBlend(start, mixed, 0.5f));
            assertFalse(sink.tryApplyBoneBlend(mixed, end, 0.5f));
        }
        assertEquals(1f, rootX(model), EPS);
        assertTrue(sink.tryApplyBoneBlend(start, end, 0.5f));
        assertEquals(3f, rootX(model), EPS);
        Pose hidden = new Pose.Builder().merge(end).boneVisible("root", false).build();
        assertTrue(sink.tryApplyBoneBlend(start, hidden, .5f));
        assertFalse(model.getSkeletonInstance().isBoneVisible("root"));
        assertTrue(sink.tryApplyBoneBlend(start, hidden, Math.nextDown(.5f)));
        assertTrue(model.getSkeletonInstance().isBoneVisible("root"));
        sink.applyPose(null);
        sink.applyPose(Pose.empty());
        assertNull(rootTransform(model));
    }

    @Test
    void switchingBackFromVisibilityAndSnapCannotLeaveStaleState() {
        ModelInstance model = minimalModel();
        ModelPoseTarget target = new ModelPoseTarget(model);
        Pose hidden = new Pose.Builder().merge(poseX(2)).boneVisible("root", false).build();
        target.publish(publication(1, null, hidden, Continuity.SNAP));
        target.sample(context("hidden", 0.5));
        assertFalse(model.getSkeletonInstance().isBoneVisible("root"));
        target.publish(publication(2, poseX(0), poseX(8), Continuity.INTERPOLATE));
        target.sample(context("visible", 0.5));
        assertTrue(model.getSkeletonInstance().isBoneVisible("root"));
        assertEquals(4f, rootX(model), EPS);
        target.sample(context("steady", 0.25));
        assertEquals(2f, rootX(model), EPS);
        target.publish(publication(3, poseX(7), poseX(9), Continuity.HOLD_CURRENT));
        target.sample(context("held", 0.25));
        assertEquals(9f, rootX(model), EPS);
    }

    @Test
    void steadyTwoBoneBlendStagesBothWritesAndFallsBackWhenKeysChange() {
        ModelInstance model = minimalModel();
        ModelInstancePoseSink sink = new ModelInstancePoseSink(model);
        Bone child = model.getSkeletonInstance().getSkeleton().getBoneMap().get("child");
        Pose start = new Pose.Builder().merge(poseX(2)).bone("child", new Transform().translate(1, 0, 0), ApplyMode.REPLACE).build();
        Pose end = new Pose.Builder().merge(poseX(8)).bone("child", new Transform().translate(5, 0, 0), ApplyMode.ADD).build();
        sink.applyPose(start);
        assertTrue(sink.tryApplyBoneBlend(start, end, .5f));
        assertEquals(5, rootX(model), EPS);
        assertEquals(4, model.getSkeletonInstance().getTransforms().get(child).getPosition().x, EPS);

        Pose changed = new Pose.Builder().merge(poseX(20)).bone("other", new Transform(), ApplyMode.REPLACE).build();
        assertFalse(sink.tryApplyBoneBlend(start, changed, .5f));
        assertEquals(5, rootX(model), EPS);
        end.bones().get("child").transform().transform().m00(Float.POSITIVE_INFINITY);
        assertThrows(IllegalArgumentException.class, () -> sink.tryApplyBoneBlend(start, end, .5f));
        assertEquals(5, rootX(model), EPS);
        assertEquals(4, model.getSkeletonInstance().getTransforms().get(child).getPosition().x, EPS);
        sink.applyPose(poseX(3));
        assertNull(model.getSkeletonInstance().getTransforms().get(child));
        sink.apply(new Blender());
        assertFalse(sink.tryApplyBoneBlend(poseX(1), poseX(2), .5f));
        assertNull(rootTransform(model));
    }

    private static TargetPublication<PoseOutput> publication(
            long revision, Pose previous, Pose current, Continuity continuity) {
        return new TargetPublication<>(
                AnimationTargetRef.modelPose(),
                revision,
                new OutputState.Active<>(
                        previous == null ? null : new PoseOutput(previous),
                        new PoseOutput(current),
                        continuity));
    }

    private static Pose poseX(float x) {
        return Pose.bone("root", new Transform().translate(x, 0f, 0f));
    }

    private static RenderSampleContext context(String frame, double alpha) {
        return new RenderSampleContext(
                new RenderFrameToken(frame), alpha, FrameInputSnapshot.empty());
    }

    private static float rootX(ModelInstance model) {
        Transform transform = rootTransform(model);
        if (transform == null) {
            throw new AssertionError("root transform was not written");
        }
        return transform.getPosition().x;
    }

    private static Transform rootTransform(ModelInstance model) {
        Bone root = model.getSkeletonInstance().getSkeleton().getBoneMap().get("root");
        return model.getSkeletonInstance().getTransforms().get(root);
    }

    private static ModelInstance minimalModel() {
        Bone root = new Bone("root", new Transform(), null);
        Bone child = new Bone("child", new Transform(), null);
        child.setParent(root);
        root.setChildren(new Bone[]{child});
        Bone[] bones = {root, child};
        Skeleton skeleton = new Skeleton(bones, root, new Anchor[0], null, new Transform());
        Texture texture = new Texture("tex", 1f, 1f, null);
        Material material = new Material(new Texture[]{texture}, null);
        MaterialSet materialSet = new MaterialSet(texture, material);
        Model model = new Model(
                new Vertex[0], new Mesh[0], bones, skeleton, materialSet,
                MeshMode.TRIANGLES, null, null);
        return new ModelInstance(model, null, null, null, new MaterialSetInstance(materialSet), null);
    }
}
