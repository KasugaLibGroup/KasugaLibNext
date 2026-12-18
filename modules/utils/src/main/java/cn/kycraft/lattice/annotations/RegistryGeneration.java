package cn.kycraft.lattice.annotations;

/**
 * Marker namespace for annotations consumed by Lattice's registration code generator.
 *
 * <p>Annotations with these names are declared on registration classes or their modifiers and
 * are expanded into generated configuration interfaces at build time. They carry no runtime
 * behavior and should not be referenced from hand-written code.</p>
 */
public interface RegistryGeneration {
    /** Marks a value that modifies an existing registration property. */
    public @interface Modifier {}
    /** Marks a method exposed on a generated fluent configuration interface. */
    public @interface Configure {}
}
