package cn.kycraft.lattice.rendering.models.uml.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModelProfilerTest {
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void profilingStillObservesPropertyChangesAndKeepsEnvironmentPrecedence() {
        String name = "lattice.profileModel";
        String previous = System.getProperty(name);
        String environment = System.getenv("LATTICE_PROFILE_MODEL");
        boolean overridden = environment != null && !environment.isBlank();
        try {
            for (String setting : new String[]{null, "TrUe", "false", "", " "}) {
                if (setting == null) System.clearProperty(name);
                else System.setProperty(name, setting);
                assertEquals(Boolean.parseBoolean(overridden ? environment : setting), ModelProfiler.enabled());
            }
        } finally {
            if (previous == null) System.clearProperty(name);
            else System.setProperty(name, previous);
        }
    }
}
