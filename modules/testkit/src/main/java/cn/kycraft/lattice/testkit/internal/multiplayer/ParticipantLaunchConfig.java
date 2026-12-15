package cn.kycraft.lattice.testkit.internal.multiplayer;

import java.nio.file.Path;
import java.util.Set;
import cn.kycraft.lattice.testkit.*;

record ParticipantLaunchConfig(String runId,String topologyRunId,String testId,String manifestDigest,String sessionToken,
                               ParticipantId participant,ParticipantEnvironment environment,Path evidenceDirectory,
                               Path world,int dataVersion,Set<String> dimensions,int port,MultiplayerManifest.Entry entry){
    static ParticipantLaunchConfig read()throws Exception{
        if(System.getProperty("lattice.mp.topologyRunId")==null)return null;
        String digest=required("manifestDigest"),id=required("testId");
        var loader=Thread.currentThread().getContextClassLoader();
        byte[] bytes;try(var input=loader.getResourceAsStream("META-INF/lattice/test-manifest-v2.json")){if(input==null)throw new IllegalArgumentException("MANIFEST_V2_MISSING");bytes=input.readAllBytes();}
        var entry=MultiplayerManifest.read(bytes,digest,id);
        var participant=ParticipantId.parse(required("participant"));
        var supplied=TestCapabilities.backendCapabilities(participant.role()).stream().map(Enum::name).sorted().toList();
        var launchCaps=java.util.Arrays.stream(required("backendCapabilities").split(",")).sorted().toList();
        if(!supplied.equals(launchCaps))throw new IllegalArgumentException("ROLE_POLICY_DIGEST_MISMATCH");
        Class<?> type=Class.forName(entry.className(),false,loader);MultiplayerManifest.verifyAnnotation(entry,type);
        return new ParticipantLaunchConfig(required("runId"),required("topologyRunId"),id,digest,required("sessionToken"),participant,
                ParticipantEnvironment.valueOf(required("environment").toUpperCase(java.util.Locale.ROOT)),Path.of(required("evidenceDirectory")),
                Path.of(required("world")),Integer.parseInt(required("dataVersion")),Set.of(required("dimensions").split(",")),Integer.parseInt(required("port")),entry);
    }
    static String required(String key){String value=System.getProperty("lattice.mp."+key);if(value==null||value.isBlank())throw new IllegalArgumentException("MISSING_PROPERTY: lattice.mp."+key);return value;}
}
