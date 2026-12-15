package lib.kasuga.rendering.models.uml.dynamic.ik.compat;

import java.util.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import lib.kasuga.rendering.models.uml.dynamic.ik.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.*;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.*;
import static org.junit.jupiter.api.Assertions.*;

class LegacyPoseMultiplicationTest {
    @Test void rootMorphRetainsOriginalHostMultiplicationBitsInsideCandidateAndOutput() {
        Bone root=new Bone("root",new Transform().translate(.137f,.233f,-.411f)
                .mul(new Quaternionf().rotationXYZ(.17f,.38f,-.23f)),null);
        Bone tip=new Bone("tip",new Transform().translate(1,.3f,-.2f),null);
        Bone target=new Bone("target",new Transform().translate(2,0,0),null);
        root.setChildren(new Bone[]{tip,target});tip.setParent(root);target.setParent(root);
        Skeleton skeleton=new Skeleton(new Bone[]{root,tip,target},root,new Anchor[0],null,new Transform());
        var old=new SkeletonDynamics(SkeletonDynamics.Physics.EMPTY,List.of(new SkeletonDynamics.IkChain("root-chain",
                target,tip,List.of(new SkeletonDynamics.IkLink(root)))),List.of());
        Transform world=new Transform().translate(4.23f,2.53f,-7.31f).mul(new Quaternionf().rotationY(.7f)).scale(1.3f,1.3f,1.3f);
        Transform morph=new Transform().translate(.3f,-.13f,.2f).mul(new Quaternionf().rotationX(.27f));
        Transform authored=new Transform().translate(.09f,-.17f,.05f).mul(new Quaternionf().rotationZ(-.11f));
        Transform correction=new Transform().mul(new Quaternionf().rotationXYZ(.12f,-.21f,.31f));
        // This is the original SkeletonInstance root expression: world * bind, then morph, then evaluated local.
        Transform rootFrame=world.copy().mul(root.getTransform()).mul(morph);
        Transform expected=rootFrame.copy().mul(authored.copy().mul(correction));
        Map<Bone,Transform> corrections=new IdentityHashMap<>(),absolutes=new IdentityHashMap<>();
        class Host implements IkLegacyPoseAccess,IkPoseWriter {
            public Transform readLegacyRootFrame(Transform out) {return out.set(rootFrame);}
            public Transform readLegacyBindMorph(Bone bone,Transform out) {
                out.set(bone.getTransform());return bone==root?out.mul(morph):out;
            }
            public Transform readLegacyAuthored(Bone bone,Transform out) {return out.set(bone==root?authored:new Transform());}
            public Transform readAbsolute(Bone bone,Transform out) {return out.set(absolutes.get(bone));}
            public Transform readBindLocal(Bone bone,Transform out) {return out.set(bone.getTransform());}
            public Transform readBaseLocal(Bone bone,Transform out) {return readLegacyBindMorph(bone,out).mul(bone==root?authored:new Transform());}
            public Transform readCorrection(Bone bone,Transform out) {return out.set(corrections.getOrDefault(bone,new Transform()));}
            public void setCorrection(Bone bone,Transform value) {corrections.put(bone,value.copy());}
            public void refreshFrom(Bone bone) {
                Transform current=rootFrame.copy().mul(authored.copy().mul(corrections.getOrDefault(root,new Transform())));
                absolutes.put(root,current);absolutes.put(tip,current.copy().mul(tip.getTransform()));
                absolutes.put(target,current.copy().mul(target.getTransform()));
            }
        }
        Host host=new Host();host.refreshFrom(root);
        List<Transform> candidateRoots=new ArrayList<>();
        IkSolverProvider provider=new IkSolverProvider() {
            public String id() {return "kasuga:caliko";}
            public Set<IkCapability> capabilities() {return Set.of(IkCapability.POSITION,IkCapability.FREE_ROTATION);}
            public IkSolver create(BoundIkChain chain) {return new IkSolver() {
                public IkSolveAttempt solve(IkSolveRequest request,IkPoseAccess pose,IkPoseWriter writer) {
                    writer.setCorrection(root,correction);writer.refreshFrom(root);
                    candidateRoots.add(pose.readAbsolute(root,new Transform()));
                    return new IkSolveAttempt(IkSolveStatus.STALLED,1,1,List.of());
                }
                public void close() {}
            };}
        };
        var registry=IkSolverRegistry.empty().with(provider);var imported=IkLegacyAdapter.importRig(skeleton,old);
        var binding=IkRigBinder.bind(imported.definition(),skeleton,imported.roleBindings(),IkBindOptions.defaults(),registry);
        assertTrue(binding.isSuccess(),binding.diagnostics().toString());
        try(var runtime=IkRuntime.create(binding.rig().orElseThrow(),registry)) {
            runtime.setChainTarget("root-chain",new IkTargetInput(new IkPose(new Vector3f(20,0,0),new Quaternionf()),
                    IkTaskMask.forMode(TargetMode.POSITION),IkTaskWeights.forMode(TargetMode.POSITION)));
            runtime.evaluate(host);
            assertEquals(1,candidateRoots.size());
            assertEquals(expected,candidateRoots.getFirst());
            assertEquals(expected,absolutes.get(root));
            assertEquals(expected.copy().mul(tip.getTransform()),absolutes.get(tip));
        }
    }
}
