package cn.kycraft.lattice.testkit.processor;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.FilerException;
import javax.annotation.processing.Processor;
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
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import javax.tools.FileObject;
import javax.tools.StandardLocation;

/**
 * Generates the complete schema-v1 test manifest from compiler model elements. Wildcard support keeps
 * this processor active for an annotation-free compile so a previous non-empty manifest is replaced.
 */
@SupportedAnnotationTypes("*")
@SupportedSourceVersion(SourceVersion.RELEASE_21)
public final class TestManifestProcessor extends AbstractProcessor implements Processor {
  private static final String TEST_ANNOTATION = "cn.kycraft.lattice.testkit.LatticeTest";
  private static final String TEST_BASE = "cn.kycraft.lattice.testkit.LatticeTestCase";
  private static final String MANIFEST_PATH = "META-INF/lattice/test-manifest-v1.json";
  private final Map<String, ManifestEntry> entries = new LinkedHashMap<>();
  private final Map<String, String> ids = new HashMap<>();
  private final Set<String> duplicateIds = new HashSet<>();
  private boolean failed;
  private boolean generated;

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnvironment) {
    if (roundEnvironment.processingOver()) {
      if (!generated) {
        generated = true;
        if (!failed) writeManifest();
      }
      return true;
    }
    TypeElement annotation = processingEnv.getElementUtils().getTypeElement(TEST_ANNOTATION);
    if (annotation == null) return false;
    for (Element element : roundEnvironment.getElementsAnnotatedWith(annotation)) collect(element);
    return false;
  }

  private void collect(Element element) {
    if (!(element instanceof TypeElement type) || element.getKind() != ElementKind.CLASS) {
      error(element, "@LatticeTest is only valid on a concrete class");
      return;
    }
    AnnotationMirror mirror = annotation(type);
    if (mirror == null) { error(type, "unable to read @LatticeTest values"); return; }
    Map<String, AnnotationValue> explicit = values(mirror, false);
    Map<String, AnnotationValue> all = values(mirror, true);
    if (!explicit.containsKey("requires")) error(type, "@LatticeTest.requires must be explicitly declared");

    String id = string(all.get("id"), type, "id");
    String fixtureId = string(all.get("fixtureId"), type, "fixtureId");
    List<String> tags = stringArray(all.get("tags"), type, "tags");
    List<String> backends = enumArray(all.get("backends"), type, "backends", true);
    List<String> requires = enumArray(all.get("requires"), type, "requires", false);
    if (id == null || id.isBlank()) error(type, "@LatticeTest.id must be non-empty");
    if (fixtureId != null && !fixtureId.isEmpty() && fixtureId.isBlank()) error(type, "@LatticeTest.fixtureId must be empty or non-blank");
    if (backends != null && backends.isEmpty()) error(type, "@LatticeTest.backends must not be empty");
    unique(backends, type, "backends");
    unique(requires, type, "requires");
    for (String tag : tags == null ? List.<String>of() : tags) if (tag.isBlank()) error(type, "@LatticeTest.tags must not contain blank values");

    boolean validClass = validateTestClass(type);
    if (id == null || id.isBlank() || fixtureId == null || tags == null || backends == null || requires == null || !validClass || backends.isEmpty()) return;
    String className = processingEnv.getElementUtils().getBinaryName(type).toString();
    String previous = ids.putIfAbsent(id, className);
    if (previous != null && !previous.equals(className)) {
      error(type, "duplicate @LatticeTest.id '" + id + "' also declared by " + previous);
      duplicateIds.add(id);
      entries.remove(previous);
      return;
    }
    if (duplicateIds.contains(id)) return;
    entries.putIfAbsent(className, new ManifestEntry(id, className, tags, fixtureId, backends, requires));
  }

  private boolean validateTestClass(TypeElement type) {
    boolean valid = true;
    if (type.getModifiers().contains(Modifier.ABSTRACT)) { error(type, "@LatticeTest class must not be abstract"); valid = false; }
    if (!type.getModifiers().contains(Modifier.PUBLIC)) { error(type, "@LatticeTest class must be public and instantiable"); valid = false; }
    if (!type.getTypeParameters().isEmpty()) { error(type, "@LatticeTest class must not declare type parameters"); valid = false; }
    Element enclosing = type.getEnclosingElement();
    if (enclosing instanceof TypeElement && !type.getModifiers().contains(Modifier.STATIC)) {
      error(type, "nested @LatticeTest class must be static"); valid = false;
    }
    for (Element owner = enclosing; owner instanceof TypeElement parent; owner = parent.getEnclosingElement()) {
      if (!parent.getModifiers().contains(Modifier.PUBLIC)) {
        error(type, "enclosing test class must be public"); valid = false;
        break;
      }
    }
    TypeElement base = processingEnv.getElementUtils().getTypeElement(TEST_BASE);
    if (base == null) { error(type, "LatticeTestCase is unavailable on the compilation classpath"); return false; }
    TypeMirror erasedType = processingEnv.getTypeUtils().erasure(type.asType());
    TypeMirror erasedBase = processingEnv.getTypeUtils().erasure(base.asType());
    if (!processingEnv.getTypeUtils().isSubtype(erasedType, erasedBase)) {
      error(type, "@LatticeTest class must extend LatticeTestCase"); valid = false;
    }
    boolean sawConstructor = false;
    for (Element member : type.getEnclosedElements()) {
      if (member.getKind() != ElementKind.CONSTRUCTOR) continue;
      sawConstructor = true;
      ExecutableElement constructor = (ExecutableElement) member;
      if (constructor.getParameters().isEmpty() && constructor.getModifiers().contains(Modifier.PUBLIC)) return valid;
    }
    if (!sawConstructor && type.getModifiers().contains(Modifier.PUBLIC)) return valid;
    error(type, "@LatticeTest class must have a public no-argument constructor");
    return false;
  }

  private AnnotationMirror annotation(TypeElement type) {
    for (AnnotationMirror mirror : type.getAnnotationMirrors()) {
      if (mirror.getAnnotationType().toString().equals(TEST_ANNOTATION)) return mirror;
    }
    return null;
  }

  private Map<String, AnnotationValue> values(AnnotationMirror mirror, boolean defaults) {
    Map<String, AnnotationValue> result = new HashMap<>();
    Map<? extends ExecutableElement, ? extends AnnotationValue> source = defaults
        ? processingEnv.getElementUtils().getElementValuesWithDefaults(mirror) : mirror.getElementValues();
    for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry : source.entrySet()) {
      result.put(entry.getKey().getSimpleName().toString(), entry.getValue());
    }
    return result;
  }

  private String string(AnnotationValue annotationValue, Element element, String member) {
    if (annotationValue == null || !(annotationValue.getValue() instanceof String value)) {
      error(element, "@LatticeTest." + member + " must be a string");
      return null;
    }
    return value;
  }

  private List<String> stringArray(AnnotationValue annotationValue, Element element, String member) {
    if (annotationValue == null || !(annotationValue.getValue() instanceof List<?> values)) {
      error(element, "@LatticeTest." + member + " must be a string array");
      return null;
    }
    List<String> result = new ArrayList<>();
    for (Object item : values) {
      Object value = ((AnnotationValue) item).getValue();
      if (!(value instanceof String text)) { error(element, "@LatticeTest." + member + " entries must be strings"); return null; }
      result.add(text);
    }
    return List.copyOf(result);
  }

  private List<String> enumArray(AnnotationValue annotationValue, Element element, String member, boolean lowerCase) {
    if (annotationValue == null || !(annotationValue.getValue() instanceof List<?> values)) {
      error(element, "@LatticeTest." + member + " must be explicitly present as an enum array");
      return null;
    }
    List<String> result = new ArrayList<>();
    for (Object item : values) {
      Object value = ((AnnotationValue) item).getValue();
      if (!(value instanceof VariableElement constant)) { error(element, "@LatticeTest." + member + " entries must be enum constants"); return null; }
      String name = constant.getSimpleName().toString();
      result.add(lowerCase ? name.toLowerCase(Locale.ROOT) : name);
    }
    return List.copyOf(result);
  }

  private void unique(List<String> values, Element element, String member) {
    if (values != null && new HashSet<>(values).size() != values.size()) error(element, "@LatticeTest." + member + " must not contain duplicates");
  }

  private void writeManifest() {
    List<ManifestEntry> sorted = entries.values().stream().sorted(Comparator.comparing(ManifestEntry::className)).toList();
    StringBuilder json = new StringBuilder("{\"schemaVersion\":1,\"entries\":[");
    for (int i = 0; i < sorted.size(); i++) {
      if (i != 0) json.append(',');
      ManifestEntry entry = sorted.get(i);
      json.append("{\"id\":").append(quote(entry.id()))
          .append(",\"class\":").append(quote(entry.className()))
          .append(",\"tags\":").append(stringsJson(entry.tags()))
          .append(",\"fixtureId\":").append(quote(entry.fixtureId()))
          .append(",\"backends\":").append(stringsJson(entry.backends()))
          .append(",\"requires\":").append(stringsJson(entry.requires())).append('}');
    }
    json.append("]}\n");
    try {
      FileObject resource = processingEnv.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", MANIFEST_PATH);
      try (Writer writer = resource.openWriter()) { writer.write(json.toString()); }
    } catch (FilerException ex) {
      error(null, "could not replace generated test manifest: " + ex.getMessage());
    } catch (IOException ex) {
      error(null, "could not write generated test manifest: " + ex.getMessage());
    }
  }

  private static String stringsJson(List<String> values) {
    StringBuilder out = new StringBuilder("[");
    for (int i = 0; i < values.size(); i++) { if (i != 0) out.append(','); out.append(quote(values.get(i))); }
    return out.append(']').toString();
  }

  private static String quote(String value) {
    StringBuilder out = new StringBuilder("\"");
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> { if (c < 0x20) out.append(String.format("\\u%04x", (int)c)); else out.append(c); }
      }
    }
    return out.append('"').toString();
  }

  private void error(Element element, String message) {
    failed = true;
    if (element == null) processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message);
    else processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
  }

  private record ManifestEntry(String id, String className, List<String> tags, String fixtureId,
      List<String> backends, List<String> requires) {}
}
