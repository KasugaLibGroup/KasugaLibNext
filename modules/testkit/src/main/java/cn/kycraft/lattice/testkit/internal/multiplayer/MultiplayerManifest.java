package cn.kycraft.lattice.testkit.internal.multiplayer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import cn.kycraft.lattice.testkit.*;

/** Runtime verification of the exact compiler bytes and current annotation. */
public final class MultiplayerManifest {
    public record Member(ParticipantId id,Set<ParticipantCapability> requires){}
    public record Entry(String id,String className,String fixtureId,int clients,List<String> barriers,List<Member> members) {
        public Member member(ParticipantId id){return members.stream().filter(m->m.id.equals(id)).findFirst().orElseThrow();}
    }
    private MultiplayerManifest(){}
    public static String digest(byte[] bytes){try{return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
    public static Entry read(byte[] bytes,String expectedDigest,String testId){
        if(!digest(bytes).equals(expectedDigest))throw new IllegalArgumentException("MANIFEST_DIGEST_MISMATCH");
        JsonObject root=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
        if(root.get("schemaVersion").getAsInt()!=2)throw new IllegalArgumentException("MANIFEST_VERSION_MISMATCH: expected=2");
        JsonObject e=null;
        for(var raw:root.getAsJsonArray("entries")){var object=raw.getAsJsonObject();if(object.get("id").getAsString().equals(testId)){if(e!=null)throw new IllegalArgumentException("DUPLICATE_TEST_ID");e=object;}}
        if(e==null || !e.get("kind").getAsString().equals("multiplayer"))throw new IllegalArgumentException("MULTIPLAYER_TEST_NOT_FOUND");
        int clients=e.getAsJsonObject("topology").get("clientCount").getAsInt();
        var members=new java.util.ArrayList<Member>();
        for(var raw:e.getAsJsonArray("participants")){
            var p=raw.getAsJsonObject();var id=ParticipantId.parse(p.get("role").getAsString()+":"+p.get("index").getAsInt());
            var caps=new HashSet<ParticipantCapability>();for(var c:p.getAsJsonArray("requires"))if(!caps.add(ParticipantCapability.valueOf(c.getAsString())))throw new IllegalArgumentException("DUPLICATE_CAPABILITY");
            TestCapabilities.validate(id,caps);members.add(new Member(id,Set.copyOf(caps)));
        }
        if(!new HashSet<>(members.stream().map(Member::id).toList()).equals(new HashSet<>(new TestTopology(clients).participants())) || members.size()!=clients+1)throw new IllegalArgumentException("PARTICIPANT_SET_MISMATCH");
        List<String> barriers=java.util.stream.StreamSupport.stream(e.getAsJsonArray("barriers").spliterator(),false).map(v->v.getAsString()).toList();
        if(barriers.isEmpty()||new HashSet<>(barriers).size()!=barriers.size())throw new IllegalArgumentException("BARRIERS_INVALID");
        members.sort(java.util.Comparator.comparing(Member::id));
        return new Entry(testId,e.get("class").getAsString(),e.get("fixtureId").getAsString(),clients,barriers,List.copyOf(members));
    }
    public static void verifyAnnotation(Entry entry,Class<?> type){
        var a=type.getAnnotation(LatticeMultiplayerTest.class);
        if(a==null||!a.id().equals(entry.id)||a.clients()!=entry.clients||!a.fixtureId().equals(entry.fixtureId)||!List.of(a.barriers()).equals(entry.barriers))throw new IllegalArgumentException("MANIFEST_ANNOTATION_MISMATCH");
        var declared=new java.util.HashMap<ParticipantId,Set<ParticipantCapability>>();
        for(var p:a.participants())declared.put(new ParticipantId(p.role(),p.index()),Set.copyOf(Arrays.asList(p.requires())));
        if(declared.size()!=entry.members.size()||entry.members.stream().anyMatch(m->!m.requires.equals(declared.get(m.id))))throw new IllegalArgumentException("MANIFEST_ANNOTATION_MISMATCH");
    }
}
