package cn.kycraft.lattice.testkit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares the capability preconditions checked before a facade method runs. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RequiresCapability {
    /** Returns the capability preconditions for the annotated method. */
    TestCapability[] value();
}
