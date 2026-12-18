package cn.kycraft.lattice.testkit.processor;

import com.google.gson.JsonParser;
import cn.kycraft.lattice.testkit.ParticipantContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.tools.*;
import java.io.StringWriter;
import java.net.URI;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MultiplayerManifestProcessorTest {
    @TempDir Path directory;
    private String source(String clientCapability,boolean omitSecond){
        return "package sample; import cn.kycraft.lattice.testkit.*;"
            +"@LatticeMultiplayerTest(id=\"mp\",fixtureId=\"world\",clients=2,barriers={\"ready\"},participants={"
            +"@Participant(role=ParticipantRole.SERVER,index=0,requires={ParticipantCapability.SERVER_READ}),"
            +"@Participant(role=ParticipantRole.CLIENT,index=0,requires={ParticipantCapability."+clientCapability+"})"
            +(omitSecond?"":",@Participant(role=ParticipantRole.CLIENT,index=1,requires={ParticipantCapability.NETWORK_BARRIER})")
            +"}) public final class Mp extends LatticeMultiplayerTestCase { protected void execute(ParticipantContext c) {} }";
    }
    private record Result(boolean success,String diagnostics){}
    private Result compile(String source)throws Exception{
        Path classes=directory.resolve("classes");Files.createDirectories(classes);
        Path main=Path.of(ParticipantContext.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path processor=main.getParent().resolve("processor");
        assertTrue(Files.isRegularFile(processor.resolve("cn/kycraft/lattice/testkit/processor/MultiplayerManifestProcessor.class")));
        var unit=new SimpleJavaFileObject(URI.create("string:///sample/Mp.java"),JavaFileObject.Kind.SOURCE){
            @Override public CharSequence getCharContent(boolean ignored){return source;}
        };
        var compiler=ToolProvider.getSystemJavaCompiler();var diagnostics=new DiagnosticCollector<JavaFileObject>();var output=new StringWriter();
        boolean success;
        try(var manager=compiler.getStandardFileManager(diagnostics,null,null)){
            success=compiler.getTask(output,manager,diagnostics,List.of("--release","21","-classpath",System.getProperty("java.class.path"),"-processorpath",processor.toString(),"-processor","cn.kycraft.lattice.testkit.processor.TestManifestProcessor,cn.kycraft.lattice.testkit.processor.MultiplayerManifestProcessor","-d",classes.toString()),null,List.of(unit)).call();
        }
        diagnostics.getDiagnostics().forEach(d->output.append(d.toString()).append('\n'));
        return new Result(success,output.toString());
    }
    @Test void emitsExactV2RosterAndSeparateLegacyManifest()throws Exception{
        var result=compile(source("CLIENT_WORLD_READ",false));assertTrue(result.success,result.diagnostics);
        var manifest=JsonParser.parseString(Files.readString(directory.resolve("classes/META-INF/lattice/test-manifest-v2.json"))).getAsJsonObject();
        assertEquals(2,manifest.get("schemaVersion").getAsInt());
        var entry=manifest.getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals(2,entry.getAsJsonObject("topology").get("clientCount").getAsInt());
        assertEquals(3,entry.getAsJsonArray("participants").size());
        assertEquals("server",entry.getAsJsonArray("participants").get(0).getAsJsonObject().get("role").getAsString());
        var legacy=JsonParser.parseString(Files.readString(directory.resolve("classes/META-INF/lattice/test-manifest-v1.json"))).getAsJsonObject();
        assertEquals(1,legacy.get("schemaVersion").getAsInt());assertEquals(0,legacy.getAsJsonArray("entries").size());
        assertTrue(Files.isRegularFile(directory.resolve("classes/META-INF/lattice/topology-capabilities-v1.json")));
    }
    @Test void rejectsIncompleteRoster()throws Exception{
        var result=compile(source("CLIENT_WORLD_READ",true));assertFalse(result.success);assertTrue(result.diagnostics.contains("PARTICIPANT_SET_MISMATCH"),result.diagnostics);
    }
    @Test void rejectsCapabilityThatBelongsToServer()throws Exception{
        var result=compile(source("SERVER_READ",false));assertFalse(result.success);assertTrue(result.diagnostics.contains("ROLE_CAPABILITY_NOT_AVAILABLE"),result.diagnostics);
    }
    @Test void mixedSourceSetListsSingleTestsOnlyOnceInEachVersion()throws Exception{
        String mixed=source("CLIENT_WORLD_READ",false);
        mixed=mixed.substring(0,mixed.length()-1)+" @LatticeTest(id=\"single\",backends={ExecutionEnvironment.HEADLESS_CLIENT},requires={}) public static class Single extends LatticeTestCase { protected void execute(TestContext c) {} } }";
        var result=compile(mixed);assertTrue(result.success,result.diagnostics);
        var v2=JsonParser.parseString(Files.readString(directory.resolve("classes/META-INF/lattice/test-manifest-v2.json"))).getAsJsonObject();
        assertEquals(2,v2.getAsJsonArray("entries").size());
        var single=v2.getAsJsonArray("entries").get(1).getAsJsonObject();
        assertEquals("single",single.get("kind").getAsString());assertFalse(single.has("participants"));
        var v1=JsonParser.parseString(Files.readString(directory.resolve("classes/META-INF/lattice/test-manifest-v1.json"))).getAsJsonObject();
        assertEquals(1,v1.getAsJsonArray("entries").size());
    }
}
