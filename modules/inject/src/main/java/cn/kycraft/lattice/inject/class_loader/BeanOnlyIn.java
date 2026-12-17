package cn.kycraft.lattice.inject.class_loader;

import io.micronaut.context.annotation.Requires;

import java.lang.annotation.*;

/**
 * Micronaut bean conditions tied to the running Minecraft distribution.
 *
 * <p>These annotations wrap {@link io.micronaut.context.annotation.Requires} with Lattice's
 * distribution checks so client-only beans are never instantiated on a dedicated server.</p>
 */
public @interface BeanOnlyIn {
    /** Bean exists only on the physical client. */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.METHOD})
    @Requires(condition = MinecraftDist.IsClient.class)
    public @interface Client {}

    /** Bean exists only on a dedicated server. */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.METHOD})
    @Requires(condition = MinecraftDist.IsDedicatedServer.class)
    public @interface DedicatedServer {}

    /** Bean exists only in a development environment. */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.METHOD})
    @Requires(condition = MinecraftDist.IsDevelopment.class)
    public @interface Development {}

    /** Condition that never matches; useful for temporarily disabling a bean. */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.METHOD})
    @Requires(condition = MinecraftDist.Never.class)
    public @interface Never {}
}
