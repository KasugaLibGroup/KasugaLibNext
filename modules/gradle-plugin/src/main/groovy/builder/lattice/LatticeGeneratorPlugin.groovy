package builder.lattice

import org.gradle.api.Plugin
import org.gradle.api.Project

class LatticeGeneratorPlugin implements Plugin<Project> {
    @Override
    void apply(Project target) {
        target.ext.useGenerator = {
            LatticeGenerator.useGenerator(target);
        }
    }
}
