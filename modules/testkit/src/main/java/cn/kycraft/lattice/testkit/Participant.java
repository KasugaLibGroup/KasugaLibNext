package cn.kycraft.lattice.testkit;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares one member and its explicit capabilities. */
@Retention(RetentionPolicy.RUNTIME)
@Target({})
public @interface Participant {
    ParticipantRole role();
    int index();
    ParticipantCapability[] requires();
}
