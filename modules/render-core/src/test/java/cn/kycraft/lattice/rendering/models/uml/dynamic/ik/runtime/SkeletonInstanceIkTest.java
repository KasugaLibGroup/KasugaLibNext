package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkAssetParser;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.*;
import cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssembler;
import cn.kycraft.lattice.rendering.models.uml.loaders.assembly.ModelAssembly;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SkeletonInstanceIkTest {
    @Test void movingBoneTargetPublishesSolvedBonesOutsideTheDirtyBranch() {
        var rig = rig(true);
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            var pose = instance.getSkeletonInstance();
            Vector3f before = pose.getAbsoluteTransforms().get(rig.tip()).getPosition();
            long consumerVersion = pose.getVersion();
            // Only the target sibling is authored dirty; IK moves the separate arm subtree.
            assertTrue(pose.transform(rig.goal(), new Transform().translate(-2, 0, 0)));
            pose.updateTransform();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikResults().get("support").status());
            Vector3f after = pose.getAbsoluteTransforms().get(rig.tip()).getPosition();
            assertTrue(before.distance(after) > 1f);
            assertTrue(after.distance(pose.getAbsoluteTransforms().get(rig.goal()).getPosition()) < 1e-3f);
            assertTrue(pose.isLastFullUpdate());
            Map<Bone, Vector3f> consumed = new LinkedHashMap<>();
            pose.forEachChangedBone(consumerVersion, bone ->
                    consumed.put(bone, pose.getAbsoluteTransforms().get(bone).getPosition()));
            assertEquals(Set.of(rig.skeleton().getBones()), consumed.keySet());
            assertEquals(after, consumed.get(rig.tip()), "consumer receives the post-solve hierarchy");
        }
    }

    @Test void ordinaryFkPublishesOnlyDescendantsAndPreservesRetainedSnapshots() {
        var rig = rig(false);
        rig.skeleton().setIkRig(null);
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            var pose = instance.getSkeletonInstance();
            long consumerVersion = pose.getVersion();
            assertTrue(pose.transform(rig.arm(), new Transform().translate(1, 0, 0)));
            pose.updateTransform();
            assertFalse(pose.isLastFullUpdate());
            Set<Bone> retained = pose.getLastDirtyBones();
            assertEquals(Set.of(rig.arm(), rig.tip()), retained);
            Set<Bone> consumed = new java.util.HashSet<>();
            pose.forEachChangedBone(consumerVersion, consumed::add);
            assertEquals(retained, consumed);
            consumed.clear();
            pose.forEachChangedBone(pose.getVersion(), consumed::add);
            assertTrue(consumed.isEmpty());
            assertTrue(pose.transform(rig.goal(), new Transform().translate(-1, 0, 0)));
            pose.updateTransform();
            assertEquals(Set.of(rig.goal()), pose.getLastDirtyBones());
            assertEquals(Set.of(rig.arm(), rig.tip()), retained);
            // A consumer that missed the first delta must receive the complete current pose.
            pose.forEachChangedBone(consumerVersion, consumed::add);
            assertEquals(Set.of(rig.skeleton().getBones()), consumed);
        }
    }

    @Test @SuppressWarnings("unchecked") void cpuSkinningConsumesTheCorrectionOnAnOtherwiseIdleModel() {
        var rig = rig(true);
        Vertex vertex = new Vertex(new Vector3f(0, 1, 2), null);
        vertex.setBinding(new cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding(
                new cn.kycraft.lattice.structure.Pair[]{cn.kycraft.lattice.structure.Pair.of(rig.tip(), 1f)},
                cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc.BDEF, null));
        Model model = new Model(new Vertex[]{vertex}, new Mesh[0], rig.skeleton().getBones(), rig.skeleton(),
                new MaterialSet(List.of(), List.of()), MeshMode.QUADS, null, null);
        try (ModelInstance instance = ModelInstance.forSimulation(model, null)) {
            var pose = instance.getSkeletonInstance();
            assertFalse(pose.isBindPose());
            var adapter = new cn.kycraft.lattice.rendering.models.uml.framework.render.ModelGeometryAdapter() {
                public java.util.HashMap<Vertex, Vertex> transformVertices(Model source, SkeletonInstance skeleton, Vertex[] vertices) {
                    return skeleton.isBindPose() ? new java.util.HashMap<>() : skeleton.getVertexTransforms(source, this);
                }
                public Mesh[] transformMeshes(Model source, SkeletonInstance skeleton, Mesh[] meshes) { return meshes; }
                public cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc getBoneBindingFunc(
                        Model source, SkeletonInstance skeleton, Vertex input) { return input.getBinding().getFunc(); }
            };
            Vertex transformed = adapter.transformVertices(model, pose, model.getVertices()).get(vertex);
            assertNotNull(transformed);
            assertTrue(transformed.getPosition().distance(new Vector3f(1, 1, 1.5f)) < 1e-3);
            assertTrue(vertex.getPosition().distance(transformed.getPosition()) > 1);
            assertEquals(new Vector3f(0, 1, 2), vertex.getPosition());
        }
    }

    @Test void copyingPoseInputsPreservesTypedPersistentTargetsButNotFrameOverrides() {
        var rig = rig(false);
        Model model = model(rig.skeleton());
        try (ModelInstance first = ModelInstance.forSimulation(model, null);
             ModelInstance second = ModelInstance.forSimulation(model, null)) {
            var a = first.getSkeletonInstance(); var b = second.getSkeletonInstance();
            assertTrue(a.setIkTarget("goalTarget", RuntimeIkFixtures.input(1, 1, 1.5f)));
            assertTrue(a.setFrameIkTarget("support", RuntimeIkFixtures.input(-1, 1, 1.5f)));
            a.copyPoseInputsTo(b); b.evaluatePoseTarget();
            assertTrue(b.getAbsoluteTransforms().get(rig.tip()).getPosition().x > .9f);
            assertTrue(b.clearIkTarget("goalTarget")); b.evaluatePoseTarget();
            assertEquals(IkSolveStatus.NO_TARGET, b.ikRuntimeResults().get("support").status());
        }
    }

    @Test void mountedRigAcceptsTargetAndChangesPublishedBoneTransforms() {
        var rig = rig(false);
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            SkeletonInstance pose = instance.getSkeletonInstance();
            Vector3f goal = new Vector3f(1, 1, 1.5f);
            float before = pose.getAbsoluteTransforms().get(rig.tip()).getPosition().distance(goal);
            assertTrue(pose.setIkTarget("goalTarget", RuntimeIkFixtures.input(goal.x, goal.y, goal.z)));
            pose.evaluatePoseTarget();
            var result = pose.ikRuntimeResults().get("support");
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertTrue(result.positionResidualBlocks().orElseThrow() < before / 10);
            assertTrue(pose.getAbsoluteTransforms().get(rig.tip()).getPosition().distance(goal) < before / 10);
            assertFalse(pose.getIkTransforms().isEmpty());
            assertTrue(pose.isLastFullUpdate());
            assertTrue(pose.hasCurrentPoseTarget());
            assertFalse(pose.isBindPose(), "CPU rendering must consume IK correction");
            assertTrue(pose.ikSolveResults().isEmpty());
            assertEquals(new Transform().translate(0, 1, 0), rig.tip().getTransform());
        }
    }

    @Test void boneGoalRunsDuringConstructionAndFollowsAnimatedGoal() {
        var rig = rig(true);
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            var pose = instance.getSkeletonInstance();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikRuntimeResults().get("support").status());
            assertFalse(pose.isBindPose(), "BONE source needs skinning without animation or external inputs");
            Vector3f before = pose.getAbsoluteTransforms().get(rig.tip()).getPosition();
            pose.transform("goal", new Transform().translate(-.2f, .1f, 0));
            pose.evaluatePoseTarget();
            Vector3f goal = pose.getAbsoluteTransforms().get(rig.goal()).getPosition();
            assertTrue(pose.getAbsoluteTransforms().get(rig.tip()).getPosition().distance(goal) < 1e-3);
            assertTrue(before.distance(pose.getAbsoluteTransforms().get(rig.tip()).getPosition()) > .1f);
        }
    }

    @Test void unreachableGoalKeepsLastValidCorrectionAndActualPose() {
        var rig = rig(true);
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            var pose = instance.getSkeletonInstance();
            Transform accepted = pose.getAbsoluteTransforms().get(rig.tip()).copy();
            Transform correction = pose.getIkTransforms().get(rig.arm()).copy();
            assertTrue(pose.setIkTarget("goalTarget", RuntimeIkFixtures.input(10, 0, 0)));
            for (int repeat = 0; repeat < 2; repeat++) {
                pose.evaluatePoseTarget();
                var result = pose.ikRuntimeResults().get("support");
                assertNotEquals(IkSolveStatus.SATISFIED, result.status());
                assertEquals(IkPoseDisposition.REUSED_PREVIOUS, result.poseDisposition());
                assertEquals(correction, pose.getIkTransforms().get(rig.arm()));
                assertEquals(accepted, pose.getAbsoluteTransforms().get(rig.tip()));
                assertEquals(accepted.getPosition().distance(new Vector3f(10, 0, 0)),
                        result.positionResidualBlocks().orElseThrow(), 1e-3);
            }
        }
    }

    @Test void instancesSharingOneRigIsolateTargetsCorrectionsAndClose() {
        var rig = rig(false);
        Model model = model(rig.skeleton());
        try (ModelInstance first = ModelInstance.forSimulation(model, null);
             ModelInstance second = ModelInstance.forSimulation(model, null)) {
            var a = first.getSkeletonInstance(); var b = second.getSkeletonInstance();
            Transform before = b.getAbsoluteTransforms().get(rig.tip()).copy();
            assertTrue(a.setIkTarget("support", RuntimeIkFixtures.input(1, 1, 1.5f)));
            a.evaluatePoseTarget();
            b.evaluatePoseTarget();
            assertEquals(before, b.getAbsoluteTransforms().get(rig.tip()));
            assertNotEquals(a.getAbsoluteTransforms().get(rig.tip()), b.getAbsoluteTransforms().get(rig.tip()));
            first.close();
            assertTrue(b.setIkTarget("goalTarget", RuntimeIkFixtures.input(.5f, 1, 1.5f)));
            b.evaluatePoseTarget();
            assertEquals(IkSolveStatus.SATISFIED, b.ikRuntimeResults().get("support").status());
        }
    }

    @Test void modelCloseClosesSkeletonAndRejectsIkMutationsAndEvaluation() {
        ModelInstance instance = ModelInstance.forSimulation(model(rig(false).skeleton()), null);
        var pose = instance.getSkeletonInstance();
        instance.close(); instance.close(); pose.close();
        assertTrue(pose.isClosed());
        assertThrows(IllegalStateException.class, pose::evaluatePoseTarget);
        assertThrows(IllegalStateException.class, pose::updateTransformAfterPhysics);
        assertThrows(IllegalStateException.class, () -> pose.setIkTarget("support", RuntimeIkFixtures.input(1, 1, 1)));
        assertThrows(IllegalStateException.class, () -> pose.setIkTarget("support", new Vector3f(), 1));
        assertThrows(IllegalStateException.class, pose::clearFrameIkTargets);
    }

    @Test void frameInputOverridesPersistentAndClearRestoresPersistent() {
        var rig = rig(false);
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            var pose = instance.getSkeletonInstance();
            assertTrue(pose.setIkTarget("support", RuntimeIkFixtures.input(1, 1, 1.5f)));
            assertTrue(pose.setFrameIkTarget("support", RuntimeIkFixtures.input(-1, 1, 1.5f)));
            pose.evaluatePoseTarget();
            assertTrue(pose.getAbsoluteTransforms().get(rig.tip()).getPosition().x < -.9f);
            pose.beginPoseEvaluation(); pose.evaluatePoseTarget();
            assertTrue(pose.getAbsoluteTransforms().get(rig.tip()).getPosition().x > .9f);
            assertTrue(pose.setIkEnabled("support", false)); pose.evaluatePoseTarget();
            assertEquals(new Vector3f(0, 1, 2), pose.getAbsoluteTransforms().get(rig.tip()).getPosition());
            assertTrue(pose.isBindPose());
            assertTrue(pose.clearIkEnabled("support")); pose.evaluatePoseTarget();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikRuntimeResults().get("support").status());
        }
    }

    @Test void oldPositionApiSupportsNewChainsAndFloatingOrigin() {
        var rig = rig(false);
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            var pose = instance.getSkeletonInstance();
            pose.enableFloatingOrigin(new org.joml.Vector3d(1000, 0, 0));
            assertTrue(pose.setIkTarget("support", new Vector3f(1001, 1, 1.5f), 1));
            pose.evaluatePoseTarget();
            assertTrue(pose.getAbsoluteTransforms().get(rig.tip()).getPosition().distance(new Vector3f(1, 1, 1.5f)) < 1e-3);
            pose.updateTransformAfterPhysics();
            assertTrue(pose.getAbsoluteTransforms().get(rig.tip()).getPosition().distance(new Vector3f(1, 1, 1.5f)) < 1e-3);
            assertFalse(pose.setIkTarget("unknown", new Vector3f(), 1));
        }
    }

    @Test void sixHingeDlsMovesPositionAndOrientationThroughSkeletonInstance() {
        var rig = DlsFixtures.sixRig();
        var bound = IkRigBinder.bind(DlsFixtures.defaultAsset(), rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), bound.diagnostics().toString());
        rig.skeleton().setIkRig(bound.rig().orElseThrow());
        try (ModelInstance instance = ModelInstance.forSimulation(model(rig.skeleton()), null)) {
            var pose = instance.getSkeletonInstance();
            var goal = DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES);
            assertTrue(pose.setIkTarget("arm", DlsFixtures.fullPose(goal)));
            pose.evaluatePoseTarget();
            var result = pose.ikRuntimeResults().get("arm");
            assertEquals(IkSolveStatus.SATISFIED, result.status(), result.toString());
            assertTrue(result.positionResidualBlocks().orElseThrow() < .001);
            assertTrue(result.orientationResidualRadians().orElseThrow() < .001);
            Transform offset = new Transform().translate(DlsFixtures.NONZERO_OFFSET.position())
                    .mul(DlsFixtures.NONZERO_OFFSET.orientation());
            Transform actual = pose.getAbsoluteTransforms().get(rig.tip()).copy().mul(offset);
            assertTrue(actual.getPosition().distance(goal.position()) < .001);
            assertTrue(Math.abs(actual.getRotation().dot(goal.orientation())) > .99999f);
        }
    }

    @Test void assemblyRemapsRolesTargetsAndChainsAndBothPartsStillSolve() {
        var body = rig(false); var addon = rig(false);
        var assembly = ModelAssembler.standard().assemble(new ModelAssembly.Request(List.of(
                part("body", model(body.skeleton()), true), part("tool", model(addon.skeleton()), true)), 1e-4f));
        var output = assembly.model().getSkeleton();
        var rig = output.getIkRig();
        assertEquals(2, rig.chains().size());
        assertSame(assembly.part("tool").bone(addon.tip()), rig.roleBindings().get("tool/tip"));
        assertNotSame(addon.tip(), rig.roleBindings().get("tool/tip"));
        assertEquals("tool/support", assembly.part("tool").ikName("support"));
        try (ModelInstance instance = ModelInstance.forSimulation(assembly.model(), null)) {
            var pose = instance.getSkeletonInstance();
            assertTrue(pose.setIkTarget("goalTarget", RuntimeIkFixtures.input(1, 1, 1.5f)));
            assertTrue(pose.setIkTarget("tool/goalTarget", RuntimeIkFixtures.input(-1, 1, 1.5f)));
            pose.evaluatePoseTarget();
            assertEquals(IkSolveStatus.SATISFIED, pose.ikRuntimeResults().get("support").status());
            assertEquals(IkSolveStatus.SATISFIED, pose.ikRuntimeResults().get("tool/support").status());
            assertTrue(pose.getAbsoluteTransforms().get(rig.roleBindings().get("tool/tip")).getPosition().x < -.9f);
        }
        var optedOut = ModelAssembler.standard().assemble(new ModelAssembly.Request(List.of(
                part("body", model(body.skeleton()), true), part("tool", model(addon.skeleton()), false)), 1e-4f));
        assertEquals(1, optedOut.model().getSkeleton().getIkRig().chains().size());
    }

    @Test void assemblyAliasesRenamedRolesTargetsAndEffectiveChainIdsOnSharedBones() {
        var body = rig(true); var cloth = rig(true);
        String asset = RuntimeIkFixtures.BENT_ASSET;
        Map<String, Bone> renamedBindings = new LinkedHashMap<>();
        for (var entry : cloth.bindings().entrySet()) {
            asset = asset.replace("\"" + entry.getKey() + "\"", "\"renamed-" + entry.getKey() + "\"");
            renamedBindings.put("renamed-" + entry.getKey(), entry.getValue());
        }
        asset = asset.replace("goalTarget", "renamedTarget").replace("support", "renamedChain");
        var definition = IkAssetParser.parse(asset).definition().orElseThrow();
        var bound = IkRigBinder.bind(definition, cloth.skeleton(), renamedBindings, new IkBindOptions("source/"));
        assertTrue(bound.isSuccess(), bound.diagnostics().toString());
        cloth.skeleton().setIkRig(bound.rig().orElseThrow());
        var assembly = sharedAssembly(body, cloth);
        var output = assembly.model().getSkeleton().getIkRig();
        assertEquals(1, output.chains().size());
        assertEquals(1, output.definition().targets().size());
        assertEquals(body.bindings().size(), output.roleBindings().size());
        assertEquals("support", assembly.part("cloth").ikName("source/renamedChain"));
        assertSame(assembly.part("cloth").bone(cloth.tip()), output.roleBindings().get("tip"));
        try (ModelInstance instance = ModelInstance.forSimulation(assembly.model(), null)) {
            assertEquals(IkSolveStatus.SATISFIED, instance.getSkeletonInstance().ikResults().get("support").status());
        }
    }

    @Test void assemblyCanReuseAnEarlierNonBodyPartsRig() {
        var body = rig(true); var first = rig(true); var second = rig(true);
        body.skeleton().setIkRig(null);
        var assembly = ModelAssembler.standard().assemble(new ModelAssembly.Request(List.of(
                sharedPart("body", body), sharedPart("first", first), sharedPart("second", second)), 1e-4f));
        var output = assembly.model().getSkeleton().getIkRig();
        assertEquals(1, output.chains().size());
        assertEquals(1, output.definition().targets().size());
        assertEquals("first/support", assembly.part("second").ikName("support"));
        assertSame(assembly.part("second").bone(second.tip()), output.roleBindings().get("first/tip"));
    }

    @Test void assemblyComparesDlsVariableScalesByValueAndPreservesDifferentSettings() {
        for (boolean sameSettings : List.of(true, false)) {
            var body = DlsFixtures.sixRig(); var cloth = DlsFixtures.sixRig();
            var settings = DlsFixtures.defaultDls();
            float[] scales = DlsFixtures.unitScales(6);
            if (!sameSettings) scales[0] = 2f;
            var clothSettings = DlsFixtures.dlsSettings(settings.positionTolerance(), settings.orientationTolerance(),
                    settings.maxRotationStep(), settings.totalStepBudget(), settings.iterations(), settings.damping(),
                    settings.maxTranslationStep(), settings.characteristicLength(), scales, settings.seedStrategy());
            var first = IkRigBinder.bind(DlsFixtures.defaultAsset(), body.skeleton(), body.bindings());
            var second = IkRigBinder.bind(DlsFixtures.asset(DlsFixtures.sixJoints(), clothSettings, DlsFixtures.NONZERO_OFFSET),
                    cloth.skeleton(), cloth.bindings());
            assertTrue(first.isSuccess(), first.diagnostics().toString());
            assertTrue(second.isSuccess(), second.diagnostics().toString());
            body.skeleton().setIkRig(first.rig().orElseThrow());
            cloth.skeleton().setIkRig(second.rig().orElseThrow());
            var request = new ModelAssembly.Request(List.of(
                    new ModelAssembly.Part("body", new ModelAssembly.Source(model(body.skeleton()), 1),
                            Map.of(), Set.of(), true, true),
                    new ModelAssembly.Part("cloth", new ModelAssembly.Source(model(cloth.skeleton()), 1),
                            Map.of(), Set.of(), true, true)), 1e-4f);
            if (sameSettings) {
                var assembly = ModelAssembler.standard().assemble(request);
                assertEquals(1, assembly.model().getSkeleton().getIkRig().chains().size());
                assertEquals("arm", assembly.part("cloth").ikName("arm"));
            } else {
                var error = assertThrows(IllegalArgumentException.class, () -> ModelAssembler.standard().assemble(request));
                assertTrue(error.getMessage().contains("DRIVER_CONFLICT"), error.getMessage());
                assertTrue(error.getMessage().contains("cloth/arm"), error.getMessage());
            }
        }
    }

    @Test void assemblyKeepsDifferentTargetsAsIndependentChainsAndStillRejectsSharedNewDrivers() {
        var body = rig(false); var cloth = rig(true);
        var error = assertThrows(IllegalArgumentException.class, () -> sharedAssembly(body, cloth));
        assertTrue(error.getMessage().contains("DRIVER_CONFLICT"), error.getMessage());
        assertTrue(error.getMessage().contains("cloth/support"), error.getMessage());
    }

    @Test void overlappingLegacyAndInjectedDriversFailAtMountAndAssembly() {
        var rig = rig(true);
        var legacy = new IkLegacyDefinition(List.of(new IkLegacyChain("legacy", rig.goal(), rig.tip(), List.of(
                new IkLegacyLink(rig.base(), null), new IkLegacyLink(rig.arm(), null)),
                32, .001f, .5f, false, IkLegacyTargetMode.POSITION)), List.of());
        var error = assertThrows(IllegalArgumentException.class, () -> IkLegacyRigBuilder.mount(rig.skeleton(), legacy));
        assertTrue(error.getMessage().contains("IK driver conflict"),error.getMessage());
        var body = rig(false);
        body.skeleton().setIkRig(null);
        IkLegacyRigBuilder.mount(body.skeleton(), new IkLegacyDefinition(List.of(new IkLegacyChain("legacy",
                body.goal(), body.tip(), List.of(new IkLegacyLink(body.base()), new IkLegacyLink(body.arm()))))));
        var tool = rig(false);
        var toolPart = new ModelAssembly.Part("tool", new ModelAssembly.Source(model(tool.skeleton()), 1),
                Map.of(), Set.of(), true, true);
        assertThrows(IllegalArgumentException.class, () -> ModelAssembler.standard().assemble(new ModelAssembly.Request(
                List.of(part("body", model(body.skeleton()), true), toolPart), 1e-4f)));
    }

    private static RuntimeIkFixtures.BentRig rig(boolean boneTarget) {
        var rig = RuntimeIkFixtures.bentRig();
        var definition = RuntimeIkFixtures.parseBentAsset();
        if (!boneTarget) definition = new IkAssetDefinition(1, definition.roles(), definition.chains(),
                List.of(new TargetDefinition("goalTarget", TargetMode.POSITION, SourceKind.EXTERNAL,
                        null, null, null, null, null, null, null)), List.of());
        var bound = IkRigBinder.bind(definition, rig.skeleton(), rig.bindings());
        assertTrue(bound.isSuccess(), bound.diagnostics().toString());
        rig.skeleton().setIkRig(bound.rig().orElseThrow());
        return rig;
    }
    private static Model model(Skeleton skeleton) {
        return new Model(new Vertex[0], new Mesh[0], skeleton.getBones(), skeleton,
                new MaterialSet(List.of(), List.of()), MeshMode.QUADS, null, null);
    }
    private static ModelAssembly sharedAssembly(RuntimeIkFixtures.BentRig body, RuntimeIkFixtures.BentRig cloth) {
        return ModelAssembler.standard().assemble(new ModelAssembly.Request(
                List.of(sharedPart("body", body), sharedPart("cloth", cloth)), 1e-4f));
    }
    private static ModelAssembly.Part sharedPart(String id, RuntimeIkFixtures.BentRig rig) {
        return new ModelAssembly.Part(id, new ModelAssembly.Source(model(rig.skeleton()), 1),
                Map.of(), Set.of(), true, true);
    }
    private static ModelAssembly.Part part(String id, Model model, boolean dynamics) {
        return new ModelAssembly.Part(id, new ModelAssembly.Source(model, 1), Map.of(), Set.of(), false, dynamics);
    }
}
