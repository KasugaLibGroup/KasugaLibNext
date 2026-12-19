package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.ShaderState;
import cn.kycraft.lattice.testkit.TestFailure;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Optional Iris adapter. Iris is a runtime-only dependency of test runs
 * ({@code -PlatticeRendererMods=true}), so every call goes through reflection and absence is
 * reported as an explicit unavailable state instead of a class-loading failure.
 */
public final class IrisSettingsBridge {
    private static final String API = "net.irisshaders.iris.api.v0.IrisApi";
    private static final String IRIS = "net.irisshaders.iris.Iris";

    private IrisSettingsBridge() {}

    public static boolean available() {
        return apiClass() != null;
    }

    public static ShaderState state() {
        Class<?> api = apiClass();
        if (api == null) return ShaderState.unavailable();
        boolean enabled = shadersEnabled(api);
        return new ShaderState(true, enabled, shaderPackName());
    }

    public static void setShadersEnabled(boolean enabled) {
        Class<?> api = apiClass();
        if (api == null) throw unavailable();
        try {
            Object instance = api.getMethod("getInstance").invoke(null);
            Object config = api.getMethod("getConfig").invoke(instance);
            config.getClass().getMethod("setShadersEnabledAndApply", boolean.class).invoke(config, enabled);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            throw new TestFailure("SHADERS_TOGGLE_FAILED: " + cause);
        } catch (ReflectiveOperationException failure) {
            throw new TestFailure("SHADERS_API_FAILED: " + failure);
        }
    }

    private static boolean shadersEnabled(Class<?> api) {
        try {
            Object instance = api.getMethod("getInstance").invoke(null);
            Object config = api.getMethod("getConfig").invoke(instance);
            Method areShadersEnabled = config.getClass().getMethod("areShadersEnabled");
            return (Boolean) areShadersEnabled.invoke(config);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            throw new TestFailure("SHADERS_API_FAILED: " + cause);
        } catch (ReflectiveOperationException failure) {
            throw new TestFailure("SHADERS_API_FAILED: " + failure);
        }
    }

    private static String shaderPackName() {
        try {
            Class<?> iris = Class.forName(IRIS, false, IrisSettingsBridge.class.getClassLoader());
            Object name = iris.getMethod("getCurrentPackName").invoke(null);
            return name instanceof String text ? text : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Class<?> apiClass() {
        try {
            return Class.forName(API, false, IrisSettingsBridge.class.getClassLoader());
        } catch (Throwable absent) {
            return null;
        }
    }

    private static TestFailure unavailable() {
        return new TestFailure("SHADERS_UNAVAILABLE: Iris is not loaded in this test runtime; "
                + "run with -PlatticeRendererMods=true and Iris/Sodium on the test runtime classpath");
    }
}
