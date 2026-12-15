package lib.kasuga.rendering.models.uml.dynamic.ik.compat;

import java.util.*;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import lib.kasuga.rendering.models.uml.dynamic.ik.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.*;
import lib.kasuga.rendering.models.uml.loaders.SkeletonDynamicsBuilder;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.skeleton.*;
import lib.kasuga.rendering.models.uml.typo.miku_miku_dance.MmdSkeletonDynamicsReader;
import lib.kasuga.rendering.models.uml.typo.miku_miku_dance.data.bone.*;
import static org.junit.jupiter.api.Assertions.*;

class IkLegacyAdapterTest {
    @Test void copiesCanonicalFieldsOrderAndEveryLegacyJointWithoutReconversion() {
        Rig rig = rig();
        var bounds = new SkeletonDynamics.RotationLimit(new Vector3f(-.2f,-.3f,-.4f),new Vector3f(.2f,.3f,.4f));
        var hinge = new SkeletonDynamics.Hinge(new Vector3f(0,0,1),new Vector3f(1,0,0),-1,.25f);
        List<SkeletonDynamics.IkChain> old = new ArrayList<>();
        for (var joint : Arrays.asList(null,hinge,new SkeletonDynamics.Rotor(.375f)))
            old.add(new SkeletonDynamics.IkChain("chain-" + old.size(),rig.goal,rig.tip,
                    List.of(new SkeletonDynamics.IkLink(rig.base,bounds,joint)),7,.002f,.123f,true,SkeletonDynamics.TargetMode.DIRECTION));
        var imported = IkLegacyAdapter.importRig(rig.skeleton,new SkeletonDynamics(SkeletonDynamics.Physics.EMPTY,old,List.of()));
        assertEquals(List.of("legacy/bone/0","legacy/bone/1","legacy/bone/2","legacy/bone/3","legacy/bone/4"),imported.definition().roles());
        assertSame(rig.base,imported.roleBindings().get("legacy/bone/1"));
        for (int i=0;i<old.size();i++) {
            var chain=imported.definition().chains().get(i);
            assertEquals(old.get(i).name(),chain.id());
            assertEquals("legacy/bone/3",chain.effectorRole());
            assertEquals(7,chain.solver().outerPasses()); assertEquals(7,chain.solver().fabrikIterations());
            assertEquals(56,chain.solver().totalStepBudget());
            assertEquals(.002f,chain.solver().positionTolerance()); assertEquals(.123f,chain.solver().maxRotationStep());
            assertEquals(FailurePolicy.LEGACY_BEST_FINITE,chain.failurePolicy());
            assertEquals(PosePolicy.LEGACY_REPLACE_LOCAL,chain.posePolicy());
            assertEquals("kasuga:caliko",chain.solver().algorithm());
            var link=chain.links().getFirst();
            assertArrayEquals(new float[]{-.2f,-.3f,-.4f},link.legacyEulerMin());
            assertArrayEquals(new float[]{.2f,.3f,.4f},link.legacyEulerMax());
            assertEquals(JointReference.INPUT,link.reference());
            assertEquals(TargetMode.LEGACY_DIRECTION,imported.definition().targets().get(i).mode());
        }
        assertEquals(JointType.LEGACY_EULER,imported.definition().chains().get(0).links().getFirst().type());
        var h=imported.definition().chains().get(1).links().getFirst();
        assertEquals(JointType.LEGACY_HINGE,h.type()); assertEquals(hinge.axis(),h.axis());
        assertEquals(hinge.reference(),h.referenceDirection()); assertEquals(-1,h.min());assertEquals(.25f,h.max());
        var r=imported.definition().chains().get(2).links().getFirst();
        assertEquals(JointType.LEGACY_ROTOR,r.type());assertEquals(.375f,r.coneAngle());
        assertThrows(UnsupportedOperationException.class,() -> imported.roleBindings().clear());
        assertThrows(UnsupportedOperationException.class,() -> imported.definition().chains().clear());
        h.legacyEulerMin()[0]=100;h.axis().zero();assertEquals(-.2f,h.legacyEulerMin()[0]);
    }

    @Test void freeAndGenericDefaultsRetainOldBudgetsAndSameDefinitionAcrossSkeletons() {
        Rig a=rig(),b=rig();
        var first=imported(a); var second=imported(b);
        var chain=first.definition().chains().getFirst();
        assertEquals(32,chain.solver().outerPasses());assertEquals(32,chain.solver().fabrikIterations());
        assertEquals(1056,chain.solver().totalStepBudget());assertEquals(1e-4f,chain.solver().positionTolerance());
        assertEquals((float)Math.PI,chain.solver().maxRotationStep());assertEquals(PosePolicy.COMPOSE,chain.posePolicy());
        assertEquals(JointType.FREE_ROTATION,chain.links().getFirst().type());
        assertEquals(first.definition().roles(),second.definition().roles());
        assertNotSame(first.roleBindings().get(chain.root()),second.roleBindings().get(chain.root()));
        assertEquals(first.definition().chains().getFirst().id(),second.definition().chains().getFirst().id());
        var boundA=IkRigBinder.bind(first.definition(),a.skeleton,first.roleBindings());
        var boundB=IkRigBinder.bind(first.definition(),b.skeleton,second.roleBindings());
        assertTrue(boundA.isSuccess(),boundA.diagnostics().toString());
        assertTrue(boundB.isSuccess(),boundB.diagnostics().toString());
    }

    @Test void pmxReaderStillFiltersReversesInfersHingeCapsCcdAndSelectsDirection() {
        for (boolean direction : List.of(false,true)) {
            var flags=new PmxBoneFlags();
            var limit=new IKLimitation(new Vector3f(0,0,-1),new Vector3f(0,0,.25f));
            var links=direction ? new PmxIKChain[]{new PmxIKChain(1,true,limit)}
                    : new PmxIKChain[]{new PmxIKChain(2,true,limit),new PmxIKChain(-1,false,null),new PmxIKChain(1,false,null)};
            Bone root=pmx("root",0,0,null),base=pmx("base",0,0,null),mid=pmx("mid",.5f,0,null);
            Bone tip=pmx("tip",direction?1:.5f,0,null);
            Bone goal=pmx("pmx-name",1,0,new PmxIKBone(direction?2:3,300,-.123f,links));
            connect(root,base,goal);if(direction)connect(base,tip);else {connect(base,mid);connect(mid,tip);}
            var skeleton=new Skeleton(direction?new Bone[]{root,base,tip,goal}:new Bone[]{root,base,mid,tip,goal},root,new Anchor[0],null,new Transform());
            var builder=new SkeletonDynamicsBuilder(skeleton);MmdSkeletonDynamicsReader.readIk(builder);builder.attach();
            var old=skeleton.getDynamics().ikChains().getFirst();
            assertEquals(256,old.iterations());assertEquals(.123f,old.maxRotationStep());assertTrue(old.replaceAuthoredRotation());
            assertSame(base,old.links().getFirst().bone());
            assertTrue(old.links().getLast().joint() instanceof SkeletonDynamics.Hinge);
            assertEquals(direction?SkeletonDynamics.TargetMode.DIRECTION:SkeletonDynamics.TargetMode.POSITION,old.targetMode());
            var imported=IkLegacyAdapter.importRig(skeleton,skeleton.getDynamics());
            var chain=imported.definition().chains().getFirst();
            assertEquals(65792,chain.solver().totalStepBudget());
            assertEquals(direction?TargetMode.LEGACY_DIRECTION:TargetMode.POSITION,imported.definition().targets().getFirst().mode());
            assertTrue(IkRigBinder.bind(imported.definition(),skeleton,imported.roleBindings()).isSuccess());
        }
    }

    @Test void legacyAncestorGapsAndZeroSegmentsAreAcceptedWhileNewRigChecksStayStrict() {
        Rig rig=rig();var imported=imported(rig);
        assertTrue(IkRigBinder.bind(imported.definition(),rig.skeleton,imported.roleBindings()).isSuccess());
        rig.mid.setTransform(new Transform());rig.tip.setTransform(new Transform());
        Skeleton zero=new Skeleton(rig.skeleton.getBones(),rig.root,new Anchor[0],null,new Transform());
        var old=new SkeletonDynamics(SkeletonDynamics.Physics.EMPTY,List.of(new SkeletonDynamics.IkChain("old",rig.goal,rig.tip,
                List.of(new SkeletonDynamics.IkLink(rig.base),new SkeletonDynamics.IkLink(rig.mid)))),List.of());
        var data=IkLegacyAdapter.importRig(zero,old);
        assertTrue(IkRigBinder.bind(data.definition(),zero,data.roleBindings()).isSuccess());
    }

    @Test void rejectsForeignReferencesAndDiamondNameAndReferenceConflicts() {
        Rig rig=rig();
        var old=new SkeletonDynamics(SkeletonDynamics.Physics.EMPTY,List.of(new SkeletonDynamics.IkChain("bad",
                new Bone("foreign",new Transform(),null),rig.tip,List.of(new SkeletonDynamics.IkLink(rig.base)))),List.of());
        assertThrows(IllegalArgumentException.class,()->IkLegacyAdapter.importRig(rig.skeleton,old));
        var input=imported(rig);var legacy=IkRigBinder.bind(input.definition(),rig.skeleton,input.roleBindings()).rig().orElseThrow();
        assertThrows(IllegalArgumentException.class,()->IkRigMerger.merge(rig.skeleton,legacy,legacy));
        assertThrows(IllegalArgumentException.class,()->IkRigMerger.merge(rig().skeleton,legacy,null));
    }

    @Test void copiesDiamondFieldsAndRejectsSharedBranchesAndNameCollisions() {
        Rig rig=rig();
        var first=new SkeletonDynamics.IkChain("a",rig.goal,rig.tip,List.of(new SkeletonDynamics.IkLink(rig.base)));
        var second=new SkeletonDynamics.IkChain("b",rig.goal,rig.tip,List.of(new SkeletonDynamics.IkLink(rig.base)));
        var old=new SkeletonDynamics(SkeletonDynamics.Physics.EMPTY,List.of(first,second),List.of(
                new SkeletonDynamics.DiamondConstraint("embedded","a","b",64,.000625f),
                new SkeletonDynamics.DiamondConstraint("generic","a","b")));
        var imported=IkLegacyAdapter.importRig(rig.skeleton,old);
        assertEquals(List.of(new DiamondDefinition("embedded","a","b",64,.000625f),
                new DiamondDefinition("generic","a","b",32,1e-4f)),imported.definition().diamonds());
        var result=IkRigBinder.bind(imported.definition(),rig.skeleton,imported.roleBindings());
        assertFalse(result.isSuccess());assertEquals(lib.kasuga.rendering.models.uml.dynamic.ik.codec.IkDiagnostic.Code.INVALID_DIAMOND,
                result.diagnostics().getFirst().code());
        var collision=IkLegacyAdapter.importRig(rig.skeleton,new SkeletonDynamics(SkeletonDynamics.Physics.EMPTY,
                List.of(first,second),List.of(new SkeletonDynamics.DiamondConstraint("a","a","b"))));
        assertFalse(IkRigBinder.bind(collision.definition(),rig.skeleton,collision.roleBindings()).isSuccess());
    }

    private static IkLegacyImport imported(Rig rig) {
        return IkLegacyAdapter.importRig(rig.skeleton,new SkeletonDynamics(SkeletonDynamics.Physics.EMPTY,
                List.of(new SkeletonDynamics.IkChain("old",rig.goal,rig.tip,List.of(new SkeletonDynamics.IkLink(rig.base)))),List.of()));
    }
    private record Rig(Skeleton skeleton,Bone root,Bone base,Bone mid,Bone tip,Bone goal) {}
    private static Rig rig() {
        Bone root=bone("root",0,0),base=bone("base",0,0),mid=bone("mid",.5f,0),tip=bone("tip",.5f,0),goal=bone("goal",1,0);
        connect(root,base,goal);connect(base,mid);connect(mid,tip);
        return new Rig(new Skeleton(new Bone[]{root,base,mid,tip,goal},root,new Anchor[0],null,new Transform()),root,base,mid,tip,goal);
    }
    private static Bone pmx(String name,float x,float y,PmxIKBone ik) {
        return new Bone(name,new Transform().translate(x,y,0),new PmxBone(name,"",new Vector3f(),-1,0,new PmxBoneFlags(),new Vector3f(1,0,0),null,null,null,-1,ik));
    }
    private static Bone bone(String name,float x,float y) { return new Bone(name,new Transform().translate(x,y,0),null); }
    private static void connect(Bone parent,Bone...children) {parent.setChildren(children);for(Bone child:children)child.setParent(parent);}
}
