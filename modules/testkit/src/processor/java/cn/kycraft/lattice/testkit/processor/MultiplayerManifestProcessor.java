package cn.kycraft.lattice.testkit.processor;

import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedSourceVersion;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.tools.Diagnostic;
import javax.tools.StandardLocation;

/** JDK-only compiler model reader; emits manifest v2 alongside the unchanged legacy processor. */
@SupportedAnnotationTypes("*")
@SupportedSourceVersion(SourceVersion.RELEASE_21)
public final class MultiplayerManifestProcessor extends AbstractProcessor {
    private static final String MP="cn.kycraft.lattice.testkit.LatticeMultiplayerTest",SINGLE="cn.kycraft.lattice.testkit.LatticeTest";
    private final Map<String,Map<String,Object>> entries=new LinkedHashMap<>();
    private final Set<String> ids=new HashSet<>();
    private boolean failed,written;
    @Override public boolean process(Set<? extends TypeElement> annotations,RoundEnvironment round){
        if(round.processingOver()){
            if(!written && !failed){written=true;write();}
            return false;
        }
        for(String annotation:List.of(SINGLE,MP)){
            var type=processingEnv.getElementUtils().getTypeElement(annotation);
            if(type!=null)for(Element e:round.getElementsAnnotatedWith(type))collect((TypeElement)e,annotation);
        }
        return false;
    }
    private void collect(TypeElement type,String annotation){
        try{
            Map<String,Object> a=values(type.getAnnotationMirrors().stream().filter(m->m.getAnnotationType().toString().equals(annotation)).findFirst().orElseThrow());
            String id=(String)a.get("id"),name=processingEnv.getElementUtils().getBinaryName(type).toString();
            if(entries.containsKey(name))return;
            if(id.isBlank()||!ids.add(id))throw new IllegalArgumentException("empty or duplicate test id: "+id);
            Map<String,Object> entry=new LinkedHashMap<>();entry.put("kind",annotation.equals(MP)?"multiplayer":"single");entry.put("id",id);entry.put("class",name);entry.put("tags",a.get("tags"));entry.put("fixtureId",a.get("fixtureId"));
            if(annotation.equals(SINGLE)){entry.put("backends",lower((List<?>)a.get("backends")));entry.put("requires",a.get("requires"));}
            else{
                var base=processingEnv.getElementUtils().getTypeElement("cn.kycraft.lattice.testkit.LatticeMultiplayerTestCase");
                if(type.getModifiers().contains(Modifier.ABSTRACT)||!type.getModifiers().contains(Modifier.PUBLIC)||base==null||!processingEnv.getTypeUtils().isSubtype(type.asType(),base.asType()))throw new IllegalArgumentException("multiplayer test must be public, concrete and extend LatticeMultiplayerTestCase");
                boolean constructor=type.getEnclosedElements().stream().filter(e->e.getKind()==ElementKind.CONSTRUCTOR).map(e->(ExecutableElement)e).anyMatch(e->e.getParameters().isEmpty()&&e.getModifiers().contains(Modifier.PUBLIC));
                if(!constructor)throw new IllegalArgumentException("public no-argument constructor required");
                if(type.getEnclosingElement() instanceof TypeElement && !type.getModifiers().contains(Modifier.STATIC))throw new IllegalArgumentException("nested multiplayer class must be static");
                int clients=((Number)a.get("clients")).intValue();if(clients<1)throw new IllegalArgumentException("CLIENT_COUNT_INVALID");
                List<Map<String,Object>> members=new ArrayList<>();Set<String> actual=new HashSet<>();
                for(Object raw:(List<?>)a.get("participants")){
                    @SuppressWarnings("unchecked") Map<String,Object> p=(Map<String,Object>)raw;
                    String role=((String)p.get("role")).toLowerCase(java.util.Locale.ROOT);int index=((Number)p.get("index")).intValue();
                    if(index<0 || !actual.add(role+":"+index))throw new IllegalArgumentException("duplicate or invalid participant");
                    @SuppressWarnings("unchecked") List<String> requires=(List<String>)p.get("requires");
                    if(new HashSet<>(requires).size()!=requires.size()||!policy(role).containsAll(requires))throw new IllegalArgumentException("ROLE_CAPABILITY_NOT_AVAILABLE: "+role+":"+index);
                    members.add(Map.of("role",role,"index",index,"requires",requires));
                }
                Set<String> expected=new HashSet<>();expected.add("server:0");for(int i=0;i<clients;i++)expected.add("client:"+i);
                if(!expected.equals(actual))throw new IllegalArgumentException("PARTICIPANT_SET_MISMATCH: expected="+expected+" actual="+actual);
                List<?> barriers=(List<?>)a.get("barriers");if(barriers.isEmpty()||new HashSet<>(barriers).size()!=barriers.size()||barriers.stream().anyMatch(b->b.toString().isBlank()))throw new IllegalArgumentException("BARRIERS_INVALID");
                if(((String)a.get("fixtureId")).isBlank())throw new IllegalArgumentException("fixtureId required for dedicated topology");
                members.sort(Comparator.comparingInt(p->p.get("role").equals("server")?-1:((Number)p.get("index")).intValue()));
                entry.put("topology",Map.of("kind","dedicated","serverCount",1,"clientCount",clients));entry.put("participants",members);entry.put("barriers",barriers);
            }
            entries.put(name,entry);
        }catch(Exception e){failed=true;processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,e.getMessage(),type);}
    }
    private List<String> policy(String role){
        var type=processingEnv.getElementUtils().getTypeElement("cn.kycraft.lattice.testkit.TestCapabilities");
        String key=role.equals("server")?"SERVER_NAMES":"CLIENT_NAMES";
        String text=type.getEnclosedElements().stream().filter(e->e.getSimpleName().contentEquals(key)).map(e->(String)((VariableElement)e).getConstantValue()).findFirst().orElseThrow();
        return List.of(text.split(","));
    }
    private Map<String,Object> values(AnnotationMirror mirror){
        Map<String,Object> result=new HashMap<>();processingEnv.getElementUtils().getElementValuesWithDefaults(mirror).forEach((k,v)->result.put(k.getSimpleName().toString(),value(v)));return result;
    }
    private Object value(AnnotationValue a){Object v=a.getValue();if(v instanceof List<?> l)return l.stream().map(x->value((AnnotationValue)x)).toList();if(v instanceof AnnotationMirror m)return values(m);if(v instanceof VariableElement e)return e.getSimpleName().toString();return v;}
    private List<String> lower(List<?> values){return values.stream().map(v->v.toString().toLowerCase(java.util.Locale.ROOT)).toList();}
    private void write(){try{
        List<Map<String,Object>> sorted=entries.values().stream().sorted(Comparator.comparing(e->e.get("class").toString())).toList();
        resource("META-INF/lattice/test-manifest-v2.json",Map.of("schemaVersion",2,"entries",sorted));
        if(sorted.stream().anyMatch(e->e.get("kind").equals("multiplayer")))resource("META-INF/lattice/topology-capabilities-v1.json",Map.of("schemaVersion",1,"server",policy("server"),"client",policy("client")));
    }catch(Exception e){processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,"manifest v2 write failed: "+e);}}
    private void resource(String path,Object value)throws Exception{try(Writer writer=processingEnv.getFiler().createResource(StandardLocation.CLASS_OUTPUT,"",path).openWriter()){writer.write(json(value)+"\n");}}
    private static String json(Object v){
        if(v instanceof String s)return "\""+s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r").replace("\t","\\t")+"\"";
        if(v instanceof Number||v instanceof Boolean)return v.toString();
        if(v instanceof List<?> l)return "["+String.join(",",l.stream().map(MultiplayerManifestProcessor::json).toList())+"]";
        if(v instanceof Map<?,?> m)return "{"+String.join(",",m.entrySet().stream().sorted(Comparator.comparing(e->e.getKey().toString())).map(e->json(e.getKey())+":"+json(e.getValue())).toList())+"}";
        throw new IllegalArgumentException("unsupported manifest value");
    }
}
