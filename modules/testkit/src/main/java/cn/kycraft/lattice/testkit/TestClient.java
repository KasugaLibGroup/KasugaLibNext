package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;

import java.util.Objects;

/**
 * Client-side settings, resource reload, and optional shader controls for one test execution.
 * Operations run inside a test step using its time budget and required capabilities.
 */
public final class TestClient {
    private final TestContext context;
    private final TestSettings settings;
    private final TestResources resources;
    private final TestShaders shaders;

    TestClient(TestContext context, GameOperations operations) {
        this.context = Objects.requireNonNull(context);
        GameOperations bound = Objects.requireNonNull(operations);
        this.settings = new TestSettings(context, bound);
        this.resources = new TestResources(context, bound);
        this.shaders = new TestShaders(context, bound);
    }

    /**
     * Selects the managed game option operations, which require {@link TestCapability#CLIENT_SETTINGS}.
     *
     * @return game option facade for the current execution
     * @throws IllegalStateException if the execution has closed
     */
    public TestSettings settings() {
        context.ensureOpen();
        return settings;
    }

    /**
     * Selects the resource reload operations, which require {@link TestCapability#RESOURCE_RELOAD}.
     *
     * @return resource reload facade for the current execution
     * @throws IllegalStateException if the execution has closed
     */
    public TestResources resources() {
        context.ensureOpen();
        return resources;
    }

    /**
     * Selects Iris shader operations, which require {@link TestCapability#SHADERS}.
     *
     * @return shader facade for the current execution
     * @throws IllegalStateException if the execution has closed
     */
    public TestShaders shaders() {
        context.ensureOpen();
        return shaders;
    }
}
