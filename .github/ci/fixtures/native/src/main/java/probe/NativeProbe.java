package probe;
public final class NativeProbe {
    public static void main(String[] args) throws Exception {
        Class<?> api = Class.forName("cn.kycraft.lattice.rendering.models.uml.dynamic.physics.box3d.NativeBox3D");
        api.getMethod("requireAvailable").invoke(null);
        int world = (Integer) api.getMethod("createWorld", float.class, float.class, float.class,
                boolean.class, boolean.class).invoke(null, 0f, -9.81f, 0f, true, true);
        try {
            if (world == 0) throw new AssertionError("Invalid native world");
            api.getMethod("step", int.class, float.class, int.class).invoke(null, world, 1f / 60, 4);
            api.getMethod("contactCount", int.class).invoke(null, world);
        } finally {
            api.getMethod("destroyWorld", int.class).invoke(null, world);
        }
        System.out.println("PASS: final JAR JNI world created, stepped and destroyed");
    }
}
