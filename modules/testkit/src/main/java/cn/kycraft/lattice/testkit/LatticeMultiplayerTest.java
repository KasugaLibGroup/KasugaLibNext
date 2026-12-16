package cn.kycraft.lattice.testkit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares a dedicated server and an exact, fixed client roster. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface LatticeMultiplayerTest {
    String id();
    String fixtureId();
    int clients();
    Participant[] participants();
    String[] barriers();
    String[] tags() default {};
}
