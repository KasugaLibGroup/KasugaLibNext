package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;

import com.google.gson.JsonParser;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.uml.loaders.SkeletonDynamicsBuilder;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.*;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.*;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.*;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.MmdSkeletonDynamicsReader;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.bone.*;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Golden observations captured at ccfaca41, before changing the production solve path. */
class LegacyIkBaselineTest {
    private final SortedMap<String, String> observations = new TreeMap<>();

    @Test void matchesOriginalCalikoGeometryAndFacade() throws Exception {
        for (String kind : List.of("free", "euler", "hinge", "rotor", "composite", "replace",
                "pmx-position", "pmx-direction", "pmx-budget", "neutral", "skip", "shared", "root-scale", "inherit")) {
            Skeleton skeleton = arm(kind);
            try (ModelInstance first = ModelInstance.forSimulation(model(skeleton), kind.equals("root-scale") ? new Transform().translate(4,2,3).mul(new Quaternionf().rotationY(.7f)).scale(2,2,2) : null);
                 ModelInstance second = ModelInstance.forSimulation(model(skeleton), null)) {
                var pose = first.getSkeletonInstance();
                record(kind + "/initial", pose);
                pose.transform("base", new Transform().translate(.125f, -.25f, .0625f)
                        .mul(new Quaternionf().rotationXYZ(.1f, -.2f, .3f)));
                pose.setIkTarget(chain(skeleton), new Vector3f(.3f, .7f, .15f), .375f);
                pose.evaluatePoseTarget(); record(kind + "/weighted", pose);
                pose.setFrameIkTarget(chain(skeleton), new Vector3f(-.25f, .5f, .2f), 1);
                pose.evaluatePoseTarget(); record(kind + "/frame", pose);
                pose.beginPoseEvaluation(); pose.evaluatePoseTarget(); record(kind + "/clear-frame", pose);
                pose.setIkTarget(chain(skeleton), new Vector3f(4, -3, 2), 1);
                pose.evaluatePoseTarget(); record(kind + "/unreachable", pose);
                pose.setIkEnabled(chain(skeleton), false); pose.evaluatePoseTarget();
                record(kind + "/disabled", pose);
                pose.clearIkEnabled(chain(skeleton)); pose.clearIkTargets();
                pose.transform("controller", new Transform().mul(new Quaternionf().rotateZ(.65f)));
                pose.evaluatePoseTarget(); record(kind + "/controller", pose);
                record(kind + "/isolated", second.getSkeletonInstance());
                pose.copyPoseInputsTo(second.getSkeletonInstance()); second.getSkeletonInstance().evaluatePoseTarget();
                record(kind + "/copied", second.getSkeletonInstance());
                pose.enableFloatingOrigin(new Vector3d(10000, -20000, 30000));
                pose.setIkTarget(chain(skeleton), new Vector3f(10000.5f, -19999.5f, 30000.25f), .5f);
                pose.evaluatePoseTarget(); record(kind + "/origin", pose);
            }
        }
        for (boolean locked : List.of(false, true)) {
            Skeleton skeleton = diamond(locked);
            try (ModelInstance instance = ModelInstance.forSimulation(model(skeleton), null)) {
                var pose = instance.getSkeletonInstance();
                record("diamond-" + locked + "/initial", pose);
                pose.setIkTarget("a", new Vector3f(1, 2, .25f), .5f);
                pose.setIkTarget("b", new Vector3f(-1, 1, -.25f), .75f);
                pose.evaluatePoseTarget(); record("diamond-" + locked + "/weighted", pose);
                pose.setIkEnabled("b", false); pose.evaluatePoseTarget();
                record("diamond-" + locked + "/disabled", pose);
            }
        }
        var components = ModelComponents.parse(JsonParser.parseString(COMPONENTS));
        Skeleton embedded = components.createSkeleton(); components.apply(embedded);
        try (ModelInstance instance = ModelInstance.forSimulation(model(embedded), null)) {
            record("components/initial", instance.getSkeletonInstance());
            instance.getSkeletonInstance().setIkTarget("tip-id", new Vector3f(.375f, .75f, .125f), .5f);
            instance.getSkeletonInstance().evaluatePoseTarget();
            record("components/weighted", instance.getSkeletonInstance());
        }
        try (var stream=getClass().getResourceAsStream("/models/embedded_ik.bbmodel")) {
            var input=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            var extension=input.getAsJsonObject("lattice"); extension.remove("ik");
            extension.getAsJsonArray("bones").get(2).getAsJsonObject().getAsJsonObject("components").add("ik",JsonParser.parseString("{\"target\":\"goal-uuid\",\"links\":[{\"bone\":\"base-uuid\"},{\"bone\":\"arm-uuid\"}]}"));
            var bbmodel=cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader.buildSkeletonAndGeometry(
                    cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.BbModelDefinition.parse(input.toString()),Map.of(),new MaterialSet(List.of(),List.of()));
            try(var instance=ModelInstance.forSimulation(bbmodel,null)) { record("bbmodel/initial",instance.getSkeletonInstance()); }
        }
        String actual = serialize(observations);
        String capture = System.getenv("LEGACY_IK_CAPTURE");
        if (capture != null) {
            Files.writeString(Path.of(capture), actual);
            return;
        }
        assertEquals(35304,observations.size());
        String report = System.getenv("LEGACY_IK_COMPARE");
        if (report != null) {
            Files.writeString(Path.of(report + "-actual.tsv"), actual);
            String expected = Files.readString(Path.of(report).resolveSibling("legacy-ik-baseline.tsv"));
            var baseline = parse(expected);
            assertEquals(baseline.keySet(), observations.keySet());
            List<String> differences = new ArrayList<>();
            double max = 0; int exact = 0;
            for (var entry : baseline.entrySet()) {
                String key = entry.getKey(), old = entry.getValue(), now = observations.get(key);
                if (old.equals(now)) { exact++; continue; }
                if (key.contains("/matrix/") || key.endsWith("/residual")) {
                    double delta = Math.abs(Float.intBitsToFloat((int) Long.parseLong(old, 16))
                            - Float.intBitsToFloat((int) Long.parseLong(now, 16)));
                    max = Math.max(max, delta); differences.add(key + "\t" + delta);
                } else differences.add(key + "\t" + old + " -> " + now);
            }
            Files.writeString(Path.of(report + "-diff.tsv"), "observations=" + baseline.size()
                    + " exact=" + exact + " max=" + max + "\n" + String.join("\n", differences));
            assertTrue(differences.isEmpty(), () -> String.join("\n",differences.stream().limit(12).toList()));
        }
        // The portable gate pins all 35,304 raw-bit observations; bulky baseline/data stay outside the repository.
        String digest = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(actual.getBytes(StandardCharsets.UTF_8)));
        assertEquals("9a19ca07556a1b86dcd010017029a7334a2c20a628c3e2f63feb9a0942a76be9",digest,
                "legacy geometry/facade changed; set LEGACY_IK_COMPARE to export per-field differences against the original baseline");
    }

    private void record(String label, SkeletonInstance pose) {
        observations.put(label + "/results", String.join(",", new TreeSet<>(pose.ikSolveResults().keySet())));
        observations.put(label + "/corrections", pose.getIkTransforms().keySet().stream()
                .map(Bone::getName).sorted().reduce((a,b) -> a + "," + b).orElse(""));
        pose.ikSolveResults().forEach((name, result) -> {
            observations.put(label + "/" + name + "/residual", bits(result.residual()));
            observations.put(label + "/" + name + "/satisfied", Boolean.toString(result.satisfied()));
        });
        for (Bone bone : pose.getSkeleton().getBones()) {
            // The golden capture predates the product rename. Keep its synthetic-root
            // observation label while comparing the actual Lattice pose's raw bits.
            String observationName = bone.getName().equals("__lattice_root")
                    ? "__kasuga_root" : bone.getName();
            for (String kind : List.of("absolute", "local", "correction")) {
                Transform value = switch (kind) {
                    case "absolute" -> pose.getAbsoluteTransforms().get(bone);
                    case "local" -> pose.getEvaluatedTransforms().get(bone);
                    default -> pose.getIkTransforms().getOrDefault(bone, new Transform());
                };
                float[] matrix = value.transform().get(new float[16]);
                for (int i = 0; i < 16; i++) observations.put(label + "/matrix/" + kind + "/"
                        + observationName + "/" + i, bits(matrix[i]));
            }
        }
    }
    private static String bits(float value) { return Integer.toUnsignedString(Float.floatToRawIntBits(value),16); }
    private static String serialize(Map<String,String> values) {
        StringBuilder result = new StringBuilder(); values.forEach((k,v) -> result.append(k).append('\t').append(v).append('\n'));
        return result.toString();
    }
    private static SortedMap<String,String> parse(String text) {
        var result = new TreeMap<String,String>(); text.lines().forEach(line -> {
            int tab = line.indexOf('\t'); result.put(line.substring(0,tab),line.substring(tab+1));
        }); return result;
    }
    private static String chain(Skeleton skeleton) { return skeleton.getIkRig().chains().getFirst().id(); }
    private static Skeleton arm(String kind) {
        boolean pmx = kind.startsWith("pmx");
        Bone root = bone("root",0,0,0), base = bone("base",0,0,0);
        Bone mid = bone("mid",.5f,.125f,0), tip = bone("tip",.5f,-.125f,0);
        Bone controller = bone("controller",1,0,0);
        if (kind.equals("skip")) mid = bone("mid",0,0,0);
        boolean single = List.of("hinge","rotor","composite","pmx-direction").contains(kind);
        if (single) { tip = bone("tip",1,0,0); connect(base,tip); }
        else { connect(base,mid); connect(mid,tip); }
        connect(root,base,controller);
        Skeleton skeleton = skeleton(single ? new Bone[]{root,base,tip,controller} : new Bone[]{root,base,mid,tip,controller},root);
        IkLegacyRotationLimit limit = List.of("euler","composite").contains(kind)
                ? new IkLegacyRotationLimit(new Vector3f(-.4f,-.2f,-.7f),new Vector3f(.4f,.2f,.7f)) : null;
        IkLegacyJoint joint = switch(kind) {
            case "hinge","composite" -> new IkLegacyHinge(new Vector3f(0,0,1),new Vector3f(1,0,0),-1.2f,.3f);
            case "rotor" -> new IkLegacyRotor(.4f); default -> null;
        };
        SkeletonDynamicsBuilder builder;
        if (pmx) {
            Bone[] bones = skeleton.getBones();
            for (int i=0;i<bones.length;i++) {
                boolean target = bones[i] == controller;
                var links = single ? new PmxIKChain[]{new PmxIKChain(1,true,
                        new IKLimitation(new Vector3f(0,0,-1.2f),new Vector3f(0,0,.3f)))}
                        : new PmxIKChain[]{new PmxIKChain(2,true,new IKLimitation(new Vector3f(0,0,-1.2f),
                        new Vector3f(0,0,.3f))),new PmxIKChain(-1,false,null),new PmxIKChain(1,false,null)};
                bones[i] = new Bone(bones[i].getName(), bones[i].getTransform(), new PmxBone(bones[i].getName(),"",new Vector3f(),-1,0,new PmxBoneFlags(),
                        new Vector3f(1,0,0),null,null,null,-1,target
                        ? new PmxIKBone(single ? 2 : 3,kind.equals("pmx-budget")?300:7,-.18f,links):null));
            }
            root=bones[0]; base=bones[1]; tip=bones[single?2:3]; controller=bones[bones.length-1];
            connect(root,base,controller);
            if(single) connect(base,tip); else {mid=bones[2]; connect(base,mid);connect(mid,tip);}
            skeleton=skeleton(bones,root); builder=new SkeletonDynamicsBuilder(skeleton);
            MmdSkeletonDynamicsReader.readIk(builder);
        } else {
            builder=new SkeletonDynamicsBuilder(skeleton);
            List<IkLegacyLink> links = single ? List.of(new IkLegacyLink(base,limit,joint))
                    : List.of(new IkLegacyLink(base,limit,joint),new IkLegacyLink(mid));
            if (kind.equals("neutral")) links = List.of(new IkLegacyLink(base),new IkLegacyLink(mid,
                    new IkLegacyRotationLimit(new Vector3f(0,0,-3),new Vector3f(0,0,-.0001f))));
            List<IkLegacyChain> chains = new ArrayList<>();
            if (kind.equals("replace")) chains.add(new IkLegacyChain("arm",controller,tip,links,32,1e-4f,
                    (float)Math.PI,true,IkLegacyTargetMode.POSITION));
            else chains.add(new IkLegacyChain("arm",controller,tip,links));
            if (kind.equals("shared")) chains.add(new IkLegacyChain("later",controller,tip,links));
            IkLegacyRigBuilder.mount(skeleton, new IkLegacyDefinition(chains, List.of()));
        }
        if(kind.equals("inherit")) builder.pose(new BonePoseConstraint(mid, new TransformInheritance(base,.3f,true,true),null));
        builder.attach(); return skeleton;
    }
    private static Skeleton diamond(boolean locked) {
        Bone root=bone("root",0,0,0),goal=bone("controller",0,2,0);
        Bone a=bone("a-base",0,0,0),am=bone("a-mid",1,1,0),at=bone("a-tip",1,-1,0);
        Bone b=bone("b-base",0,0,0),bm=bone("b-mid",-1,1,0),bt=bone("b-tip",-1,-1,0);
        connect(root,a,b,goal);connect(a,am);connect(am,at);connect(b,bm);connect(bm,bt);
        Skeleton skeleton=skeleton(new Bone[]{root,a,am,at,b,bm,bt,goal},root);
        IkLegacyRotationLimit limit=locked?new IkLegacyRotationLimit(new Vector3f(),new Vector3f()):null;
        new SkeletonDynamicsBuilder(skeleton).attach();
        IkLegacyRigBuilder.mount(skeleton, new IkLegacyDefinition(List.of(
                new IkLegacyChain("a",goal,at,List.of(new IkLegacyLink(a,limit),new IkLegacyLink(am,limit))),
                new IkLegacyChain("b",goal,bt,List.of(new IkLegacyLink(b,limit),new IkLegacyLink(bm,limit)))),
                List.of(new IkLegacyDiamond("diamond","a","b",8,1e-4f))));
        return skeleton;
    }
    private static Skeleton skeleton(Bone[] bones,Bone root) { return new Skeleton(bones,root,new Anchor[0],null,new Transform()); }
    private static Bone bone(String name,float x,float y,float z) { return new Bone(name,new Transform().translate(x,y,z),null); }
    private static void connect(Bone parent,Bone...children) { parent.setChildren(children);for(Bone child:children)child.setParent(parent); }
    private static Model model(Skeleton skeleton) { return new Model(new Vertex[0],new Mesh[0],skeleton.getBones(),skeleton,
            new MaterialSet(List.of(),List.of()),MeshMode.TRIANGLES,null,null); }
    private static final String COMPONENTS = """
        {"version":1,"bones":[
        {"id":"base-id","name":"base","parent":null,"pivot":[0,0,0],"components":{}},
        {"id":"mid-id","name":"mid","parent":"base-id","pivot":[0,8,0],"components":{}},
        {"id":"tip-id","name":"tip","parent":"mid-id","pivot":[0,16,0],"components":{"ik":{"target":"goal-id","links":[{"bone":"base-id"},{"bone":"mid-id","min":[-90,-45,-30],"max":[90,45,30]}]}}},
        {"id":"goal-id","name":"controller","parent":null,"pivot":[8,8,0],"components":{}}],
        "bindings":[],"emitters":[]}
        """;
}
