package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;

import java.util.Objects;

/** Client-side settings, resource reload, and optional shader controls for one test. */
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

    /** Returns the managed game option operations. Requires {@link TestCapability#CLIENT_SETTINGS}. */
    public TestSettings settings() {
        context.ensureOpen();
        return settings;
    }

    /** Returns the resource reload operations. Requires {@link TestCapability#RESOURCE_RELOAD}. */
    public TestResources resources() {
        context.ensureOpen();
        return resources;
    }

    /** Returns the optional Iris shader operations. Requires {@link TestCapability#SHADERS}. */
    public TestShaders shaders() {
        context.ensureOpen();
        return shaders;
    }
}
