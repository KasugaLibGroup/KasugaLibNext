package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ClientFacadeTest {

    private static TestContext context(Set<TestCapability> capabilities) {
        TestContext context = new TestContext("client-facade", ExecutionEnvironment.HEADLESS_CLIENT,
                capabilities, capabilities, ignored -> {}, (key, value) -> {}, ignored -> {}, Optional.empty(), 7L);
        context.enterStep("step", 40, 0);
        return context;
    }

    private static GameOperations operations(List<String> calls, AtomicInteger mipmap, ShaderState shaders) {
        return (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(), new Class<?>[]{GameOperations.class},
                (proxy, method, args) -> {
                    calls.add(method.getName());
                    return switch (method.getName()) {
                        case "environment" -> ExecutionEnvironment.HEADLESS_CLIENT;
                        case "mipmapLevels" -> mipmap.get();
                        case "setMipmapLevels" -> { mipmap.set((Integer) args[0]); yield null; }
                        case "shaderState" -> shaders;
                        case "setShadersEnabled" -> null;
                        default -> null;
                    };
                });
    }

    @Test
    void settingsRequireCapabilityAndRestoreTheOriginalMipmap() {
        List<String> calls = new ArrayList<>();
        AtomicInteger mipmap = new AtomicInteger(4);
        TestContext context = context(Set.of(TestCapability.CLIENT_SETTINGS));
        try {
            TestClient client = new TestClient(context, operations(calls, mipmap, ShaderState.unavailable()));
            client.settings().setMipmapLevelsAndReload(2);
        } catch (TestFailure expected) {
            assertEquals("CAPABILITY_NOT_AVAILABLE", expected.getMessage().split(":")[0]);
        } finally {
            context.closeContext();
        }

        calls.clear();
        mipmap.set(4);
        TestContext allowed = context(Set.of(TestCapability.CLIENT_SETTINGS, TestCapability.RESOURCE_RELOAD));
        try {
            TestClient client = new TestClient(allowed, operations(calls, mipmap, ShaderState.unavailable()));
            assertEquals(4, client.settings().mipmapLevels());
            assertThrows(IllegalArgumentException.class, () -> client.settings().setMipmapLevels(9));
            client.settings().setMipmapLevelsAndReload(1);
            assertEquals(1, mipmap.get());
            assertEquals(List.of("mipmapLevels", "setMipmapLevels", "reloadResources"), calls);
            client.settings().restore();
            assertEquals(4, mipmap.get());
        } finally {
            allowed.closeContext();
        }
    }

    @Test
    void reloadBudgetIsCappedByTheStepBudget() {
        List<String> calls = new ArrayList<>();
        List<Integer> budgets = new ArrayList<>();
        GameOperations operations = (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(), new Class<?>[]{GameOperations.class},
                (proxy, method, args) -> {
                    calls.add(method.getName());
                    if (method.getName().equals("reloadResources")) budgets.add((Integer) args[0]);
                    return method.getName().equals("environment") ? ExecutionEnvironment.HEADLESS_CLIENT : null;
                });
        TestContext context = context(Set.of(TestCapability.RESOURCE_RELOAD));
        try {
            TestResources resources = new TestClient(context, operations).resources();
            resources.reloadAndWait(100);
            resources.reloadAndWait();
            assertEquals(List.of(40, 40), budgets);
            assertThrows(IllegalArgumentException.class, () -> resources.reloadAndWait(0));
        } finally {
            context.closeContext();
        }
    }

    @Test
    void unavailableShadersReportStateAndRejectToggleClearly() {
        List<String> calls = new ArrayList<>();
        AtomicInteger mipmap = new AtomicInteger(4);
        TestContext context = context(Set.of(TestCapability.SHADERS));
        try {
            TestShaders shaders = new TestClient(context, operations(calls, mipmap, ShaderState.unavailable())).shaders();
            ShaderState state = shaders.state();
            assertFalse(state.available());
            assertFalse(state.enabled());
            assertNull(state.packName());
            TestFailure failure = assertThrows(TestFailure.class, () -> shaders.setEnabled(true));
            assertTrue(failure.getMessage().startsWith("SHADERS_UNAVAILABLE"));
        } finally {
            context.closeContext();
        }
    }

    @Test
    void shaderToggleTracksAndRestoresOriginalValue() {
        List<String> calls = new ArrayList<>();
        AtomicInteger mipmap = new AtomicInteger(4);
        List<Boolean> enabledCalls = new ArrayList<>();
        TestContext context = context(Set.of(TestCapability.SHADERS));
        try {
            GameOperations operations = (GameOperations) Proxy.newProxyInstance(GameOperations.class.getClassLoader(), new Class<?>[]{GameOperations.class},
                    (proxy, method, args) -> {
                        calls.add(method.getName());
                        return switch (method.getName()) {
                            case "environment" -> ExecutionEnvironment.HEADLESS_CLIENT;
                            case "shaderState" -> new ShaderState(true, false, "off");
                            case "setShadersEnabled" -> { enabledCalls.add((Boolean) args[0]); yield null; }
                            default -> null;
                        };
                    });
            TestShaders shaders = new TestClient(context, operations).shaders();
            shaders.setEnabled(true);
            shaders.restore();
            assertEquals(List.of(true, false), enabledCalls);
        } finally {
            context.closeContext();
        }
    }
}
