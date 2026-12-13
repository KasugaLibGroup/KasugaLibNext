package lib.kasuga.testkit.processor;

import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedSourceVersion;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;

/** Declares the compile-time KasugaTest processor entry point without implementing generation. */
@SupportedAnnotationTypes("lib.kasuga.testkit.KasugaTest")
@SupportedSourceVersion(SourceVersion.RELEASE_21)
public final class TestManifestProcessor extends AbstractProcessor implements Processor {
  /** Reserves manifest generation for KasugaTest declarations without loading their classes. */
  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnvironment) {
    throw new UnsupportedOperationException("signature freeze stub");
  }
}
