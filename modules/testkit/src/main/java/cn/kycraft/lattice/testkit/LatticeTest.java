package cn.kycraft.lattice.testkit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares a test class, its supported backends, and its required capabilities. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface LatticeTest {
    /** Returns the stable test identifier. */
    String id();

    /** Returns the ordered execution backends. */
    ExecutionEnvironment[] backends();

    /** Returns the explicitly declared capability union. */
    TestCapability[] requires();

    /** Returns optional test selection tags. */
    String[] tags() default {};

    /** Returns the optional preloaded fixture identifier. */
    String fixtureId() default "";
}
