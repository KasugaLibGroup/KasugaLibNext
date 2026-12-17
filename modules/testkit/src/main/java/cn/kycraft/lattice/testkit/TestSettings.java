package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;

import java.util.Objects;

/** Managed reads/writes of client game options; never exposes Minecraft objects to tests. */
public final class TestSettings {
    private final TestContext context;
    private final GameOperations operations;
    private Integer originalMipmap;

    TestSettings(TestContext context, GameOperations operations) {
        this.context = Objects.requireNonNull(context);
        this.operations = Objects.requireNonNull(operations);
    }

    private int budget(TestCapability... capabilities) {
        context.capabilityGuard().require(capabilities);
        context.ensureOpen();
        if (context.currentStepId() == null) {
            throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        }
        return context.currentStepTimeoutTicks();
    }

    /** Reads the current mipmap level (0..4). */
    @RequiresCapability(TestCapability.CLIENT_SETTINGS)
    public int mipmapLevels() {
        int budgetTicks = budget(TestCapability.CLIENT_SETTINGS);
        int levels = operations.mipmapLevels(budgetTicks);
        if (originalMipmap == null) originalMipmap = levels;
        return levels;
    }

    /**
     * Sets and saves the mipmap level (0..4). Minecraft does not reload resources on its own
     * after a direct option change; call {@link #setMipmapLevelsAndReload(int)} or
     * {@link TestResources#reloadAndWait()} explicitly.
     */
    @RequiresCapability(TestCapability.CLIENT_SETTINGS)
    public void setMipmapLevels(int levels) {
        requireMipmapRange(levels);
        int budgetTicks = budget(TestCapability.CLIENT_SETTINGS);
        if (originalMipmap == null) originalMipmap = operations.mipmapLevels(budgetTicks);
        operations.setMipmapLevels(levels, budgetTicks);
    }

    /** Sets the mipmap level and triggers a resource reload, then waits for it to finish. */
    @RequiresCapability({TestCapability.CLIENT_SETTINGS, TestCapability.RESOURCE_RELOAD})
    public void setMipmapLevelsAndReload(int levels) {
        requireMipmapRange(levels);
        int budgetTicks = budget(TestCapability.CLIENT_SETTINGS, TestCapability.RESOURCE_RELOAD);
        if (originalMipmap == null) originalMipmap = operations.mipmapLevels(budgetTicks);
        operations.setMipmapLevels(levels, budgetTicks);
        operations.reloadResources(budgetTicks);
    }

    /**
     * Restores the mipmap level captured on first access or change. Does not reload resources;
     * test runs use an isolated game directory, so this is for in-run isolation only.
     */
    @RequiresCapability(TestCapability.CLIENT_SETTINGS)
    public void restore() {
        if (originalMipmap == null) return;
        int budgetTicks = budget(TestCapability.CLIENT_SETTINGS);
        int target = originalMipmap;
        originalMipmap = null;
        operations.setMipmapLevels(target, budgetTicks);
    }

    private static void requireMipmapRange(int levels) {
        if (levels < 0 || levels > 4) {
            throw new IllegalArgumentException("mipmap levels must be 0..4, was " + levels);
        }
    }
}
