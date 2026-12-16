package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.runtime;

import java.util.*;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigBinder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.*;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.*;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.*;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import static org.junit.jupiter.api.Assertions.*;

class LegacyDlsCoexistenceTest {
    @Test void legacyPartialSolutionAndSixHingeKeepLastValidRemainIndependent() {
        var six=DlsFixtures.sixRig();
        Bone base=RuntimeIkFixtures.bone("old-base",0,0,0),tip=RuntimeIkFixtures.bone("old-tip",1,0,0),
                goal=RuntimeIkFixtures.bone("old-goal",1,0,0);
        RuntimeIkFixtures.attach(six.rig(),base);RuntimeIkFixtures.attach(base,tip);RuntimeIkFixtures.attach(six.rig(),goal);
        var bones=new ArrayList<>(Arrays.asList(six.skeleton().getBones()));bones.addAll(List.of(base,tip,goal));
        Skeleton skeleton=new Skeleton(bones.toArray(Bone[]::new),six.rig(),new Anchor[0],null,new Transform());
        IkLegacyRigBuilder.mount(skeleton,new IkLegacyDefinition(List.of(new IkLegacyChain("legacy",goal,tip,
                List.of(new IkLegacyLink(base)))),List.of()));
        var binding=IkRigBinder.bind(DlsFixtures.defaultAsset(),skeleton,six.bindings());
        assertTrue(binding.isSuccess(),binding.diagnostics().toString());skeleton.addIkRig(binding.rig().orElseThrow());
        Model model=new Model(new Vertex[0],new Mesh[0],skeleton.getBones(),skeleton,
                new MaterialSet(List.of(),List.of()),MeshMode.TRIANGLES,null,null);
        try(var instance=ModelInstance.forSimulation(model,null)) {
            var pose=instance.getSkeletonInstance();
            assertEquals(IkSolveStatus.NO_TARGET,pose.ikResults().get("arm").status());
            assertTrue(pose.setIkTarget("arm",DlsFixtures.fullPose(DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES))));
            assertTrue(pose.setIkTarget("legacy",new Vector3f(0,1,0),1));pose.evaluatePoseTarget();
            assertEquals(IkSolveStatus.SATISFIED,pose.ikResults().get("arm").status(),pose.ikResults().get("arm").toString());
            assertEquals(IkSolveStatus.SATISFIED,pose.ikResults().get("legacy").status());
            Map<Bone,Transform> accepted=new IdentityHashMap<>();six.links().forEach(b -> accepted.put(b,pose.getIkTransforms().get(b).copy()));
            assertTrue(pose.setIkTarget("arm",DlsFixtures.fullPose(new IkPose(new Vector3f(100,100,100),DlsFixtures.effectorPose(DlsFixtures.KNOWN_ANGLES).orientation()))));
            pose.setIkTarget("legacy",new Vector3f(4,-3,2),1);pose.evaluatePoseTarget();
            assertEquals(IkPoseDisposition.REUSED_PREVIOUS,pose.ikResults().get("arm").poseDisposition());
            accepted.forEach((bone,correction) -> assertTrue(correction.transform().equals(pose.getIkTransforms().get(bone).transform(),1e-6f),
                    bone.getName() + " changed beyond quaternion revalidation roundoff"));
            assertEquals(IkPoseDisposition.APPLIED_CANDIDATE,pose.ikResults().get("legacy").poseDisposition());
            assertFalse(pose.ikSolveResults().get("legacy").satisfied());
            assertEquals(Set.of("legacy"),pose.ikSolveResults().keySet());
            for(int i=0;i<six.links().size();i++) {
                var modelJoint=cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.HingeJointModel.from(six.links().get(i).getTransform(),DlsFixtures.sixJoints().get(i));
                assertTrue(modelJoint.isLegalLocalRotation(pose.getEvaluatedTransforms().get(six.links().get(i)).getRotation(),0));
            }
        }
    }
}
