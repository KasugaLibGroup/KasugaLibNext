package lib.kasuga.rendering.models.uml.dynamic.ik.compat;

import java.util.*;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import lib.kasuga.rendering.models.uml.dynamic.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.binding.*;
import lib.kasuga.rendering.models.uml.dynamic.ik.solver.*;
import lib.kasuga.rendering.models.uml.loaders.SkeletonDynamicsBuilder;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.Model;
import lib.kasuga.rendering.models.uml.structure.basic.*;
import lib.kasuga.rendering.models.uml.structure.material.MaterialSet;
import lib.kasuga.rendering.models.uml.structure.skeleton.*;
import lib.kasuga.rendering.models.uml.util.MeshMode;
import static org.junit.jupiter.api.Assertions.*;

class LegacyRuntimeIntegrationTest {
    @Test void disjointLegacyAndInjectedRigRunThroughOneRegistryAndOneEvaluation() {
        Rig rig=rig(false); CountingProvider provider=new CountingProvider();
        var registry=IkSolverRegistry.empty().with(provider);
        BoundIkRig injected=bind(rig,"new","new/",registry);
        try(var host=ModelInstance.forSimulation(model(rig.skeleton),null);
            var pose=new SkeletonInstance(host,rig.skeleton,null,null,injected,registry)) {
            assertEquals(Map.of("old",1,"new/new",1),provider.creations);
            assertEquals(Map.of("old",1,"new/new",1),provider.calls);
            assertEquals(Set.of("old","new/new"),pose.ikResults().keySet());
            assertEquals(Set.of("old"),pose.ikSolveResults().keySet());
            assertTrue(pose.setIkTarget("old",new Vector3f(0,1,0),1));
            assertTrue(pose.setIkTarget("new/new",new Vector3f(0,0,1),1));
            pose.evaluatePoseTarget();
            assertEquals(Map.of("old",2,"new/new",2),provider.calls);
            assertEquals(IkSolveStatus.SATISFIED,pose.ikResults().get("old").status());
            assertEquals(IkSolveStatus.SATISFIED,pose.ikResults().get("new/new").status());
            assertTrue(pose.getAbsoluteTransforms().get(rig.oldTip).getPosition().distance(new Vector3f(0,1,0))<1e-6);
            assertTrue(pose.getAbsoluteTransforms().get(rig.newTip).getPosition().distance(new Vector3f(0,0,1))<1e-4);
            var retained=pose.getIkSolver().results();
            pose.setIkEnabled("old",false);pose.evaluatePoseTarget();assertTrue(retained.isEmpty());
            assertEquals(2,provider.calls.get("old"));assertEquals(3,provider.calls.get("new/new"));
            assertTrue(pose.getAbsoluteTransforms().get(rig.oldTip).getPosition().distance(new Vector3f(1,0,0))<1e-6);
        }
        assertEquals(Map.of("old",1,"new/new",1),provider.closes);
    }

    @Test void diamondBranchesAreOnlySolvedByRuntimeGroupAndCanCoexistWithInjectedRig() {
        Rig rig=rig(true); CountingProvider provider=new CountingProvider();
        var registry=IkSolverRegistry.empty().with(provider);
        var injected=bind(rig,"new","",registry);
        try(var host=ModelInstance.forSimulation(model(rig.skeleton),null);
            var pose=new SkeletonInstance(host,rig.skeleton,null,null,injected,registry)) {
            assertEquals(Map.of("old",1,"other",1,"new",1),provider.calls);
            assertEquals(Set.of("old","other","closed"),pose.ikSolveResults().keySet());
            assertEquals(0,pose.ikSolveResults().get("closed").residual());
            assertTrue(pose.ikSolveResults().get("closed").satisfied());
            pose.setIkEnabled("other",false);pose.evaluatePoseTarget();
            assertEquals(Map.of("old",1,"other",1,"new",2),provider.calls);
            assertTrue(pose.ikSolveResults().isEmpty());
        }
    }

    @Test void constructorRejectsDuplicateNamesDriverOverlapAndGroupNameCollisions() {
        Rig rig=rig(true);var registry=IkSolverRegistry.defaults();
        try(var host=ModelInstance.forSimulation(model(rig.skeleton),null)) {
            var duplicate=bind(rig,"old","",registry);
            assertTrue(assertThrows(IllegalArgumentException.class,()->new SkeletonInstance(host,rig.skeleton,null,null,duplicate,registry))
                    .getMessage().contains("chain conflict"));
            var groupCollision=bind(rig,"closed","",registry);
            assertTrue(assertThrows(IllegalArgumentException.class,()->new SkeletonInstance(host,rig.skeleton,null,null,groupCollision,registry))
                    .getMessage().contains("diamond name"));
            var data=asset("new");
            var overlap=IkRigBinder.bind(data,rig.skeleton,Map.of("base",rig.oldBase,"tip",rig.oldTip,"goal",rig.goal)).rig().orElseThrow();
            assertTrue(assertThrows(IllegalArgumentException.class,()->new SkeletonInstance(host,rig.skeleton,null,null,overlap,registry))
                    .getMessage().contains("driver conflict"));
        }
    }

    @Test void oldConstructorAndFacadeUseRuntimeAndFrameTargetsNeverCopy() {
        Rig rig=rig(false);
        try(var first=ModelInstance.forSimulation(model(rig.skeleton),null);var second=ModelInstance.forSimulation(model(rig.skeleton),null)) {
            var a=first.getSkeletonInstance();var b=second.getSkeletonInstance();
            assertNotNull(a.ikRuntime());
            a.setIkTarget("old",new Vector3f(0,1,0),1);
            a.setFrameIkTarget("old",new Vector3f(0,-1,0),1);
            a.copyPoseInputsTo(b);b.evaluatePoseTarget();
            assertTrue(b.getAbsoluteTransforms().get(rig.oldTip).getPosition().distance(new Vector3f(0,1,0))<1e-6);
            a.getIkSolver().solve();
            assertTrue(a.getAbsoluteTransforms().get(rig.oldTip).getPosition().distance(new Vector3f(0,-1,0))<1e-6);
            a.beginPoseEvaluation();a.evaluatePoseTarget();
            assertTrue(a.getAbsoluteTransforms().get(rig.oldTip).getPosition().distance(new Vector3f(0,1,0))<1e-6);
            assertFalse(a.setIkTarget("unknown",new Vector3f(),1));
            assertFalse(a.setIkEnabled("unknown",false));
            a.ikRuntime().setChainEnabled("old",false);a.copyPoseInputsTo(b);b.evaluatePoseTarget();
            assertEquals(IkSolveStatus.DISABLED,b.ikResults().get("old").status());
            a.setIkEnabled("old",true);a.copyPoseInputsTo(b);b.evaluatePoseTarget();
            assertEquals(IkSolveStatus.SATISFIED,b.ikResults().get("old").status());
        }
    }

    private static BoundIkRig bind(Rig rig,String id,String prefix,IkSolverRegistry registry) {
        var result=IkRigBinder.bind(asset(id),rig.skeleton,Map.of("base",rig.newBase,"tip",rig.newTip,"goal",rig.goal),new IkBindOptions(prefix),registry);
        assertTrue(result.isSuccess(),result.diagnostics().toString());return result.rig().orElseThrow();
    }
    private static IkAssetDefinition asset(String id) {
        var free=new JointDefinition("base",JointType.FREE_ROTATION,null,null,null,null,0,0,null,null,0,null,null);
        var chain=new ChainDefinition(id,"base",List.of(free),"tip",null,null,"goalTarget",null,null,null);
        var target=new TargetDefinition("goalTarget",TargetMode.POSITION,SourceKind.BONE,"goal",null,null,null,null,null);
        return new IkAssetDefinition(1,List.of("base","tip","goal"),List.of(chain),List.of(target),List.of());
    }
    private record Rig(Skeleton skeleton,Bone oldBase,Bone oldTip,Bone newBase,Bone newTip,Bone goal) {}
    private static Rig rig(boolean diamond) {
        Bone root=bone("root",0,0,0),old=bone("old-base",0,0,0),tip=bone("old-tip",1,0,0);
        Bone base=bone("new-base",0,0,0),tcp=bone("new-tip",1,0,0),goal=bone("goal",1,0,0);
        Bone other=bone("other-base",0,0,0),end=bone("other-tip",1,0,0);
        connect(root,old,base,goal,other);connect(old,tip);connect(base,tcp);connect(other,end);
        Skeleton skeleton=new Skeleton(new Bone[]{root,old,tip,base,tcp,goal,other,end},root,new Anchor[0],null,new Transform());
        var builder=new SkeletonDynamicsBuilder(skeleton).ik(new SkeletonDynamics.IkChain("old",goal,tip,List.of(new SkeletonDynamics.IkLink(old))));
        if(diamond)builder.ik(new SkeletonDynamics.IkChain("other",goal,end,List.of(new SkeletonDynamics.IkLink(other))))
                .diamond(new SkeletonDynamics.DiamondConstraint("closed","old","other"));
        builder.attach();return new Rig(skeleton,old,tip,base,tcp,goal);
    }
    private static Bone bone(String name,float x,float y,float z) {return new Bone(name,new Transform().translate(x,y,z),null);}
    private static void connect(Bone parent,Bone...children) {parent.setChildren(children);for(Bone child:children)child.setParent(parent);}
    private static Model model(Skeleton skeleton) {return new Model(new Vertex[0],new Mesh[0],skeleton.getBones(),skeleton,
            new MaterialSet(List.of(),List.of()),MeshMode.TRIANGLES,null,null);}
    private static final class CountingProvider implements IkSolverProvider {
        private final CalikoPositionSolverProvider delegate=new CalikoPositionSolverProvider();
        final Map<String,Integer> creations=new HashMap<>(),calls=new HashMap<>(),closes=new HashMap<>();
        public String id() {return delegate.id();}
        public Set<IkCapability> capabilities() {return delegate.capabilities();}
        public IkSolver create(BoundIkChain chain) {
            creations.merge(chain.id(),1,Integer::sum);IkSolver solver=delegate.create(chain);
            return new IkSolver() {
                public IkSolveAttempt solve(IkSolveRequest request,IkPoseAccess pose,IkPoseWriter writer) {
                    calls.merge(chain.id(),1,Integer::sum);return solver.solve(request,pose,writer);
                }
                public void close() {closes.merge(chain.id(),1,Integer::sum);solver.close();}
            };
        }
    }
}
