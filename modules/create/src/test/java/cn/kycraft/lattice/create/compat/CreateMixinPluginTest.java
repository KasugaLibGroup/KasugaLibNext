package cn.kycraft.lattice.create.compat;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.*;

class CreateMixinPluginTest {
    @Test void missingCreateSkipsEveryCreateMixinIncludingVanillaTargets() {
        var plugin = new CreateMixinPlugin(name -> null);
        assertFalse(plugin.shouldApplyMixin("com.simibubi.create.content.trains.track.BezierConnection",
                "cn.kycraft.lattice.create.mixins.client.BezierConnectionMixin"));
        assertFalse(plugin.shouldApplyMixin("net.minecraft.world.entity.Entity",
                "cn.kycraft.lattice.create.mixins.EntityMixin"));
        assertFalse(plugin.shouldApplyMixin("com.simibubi.create.content.trains.entity.Carriage",
                "cn.kycraft.lattice.create.mixins.CarriageMixin"));
        assertFalse(plugin.shouldApplyMixin("com.simibubi.create.content.trains.track.BezierConnection",
                "cn.kycraft.lattice.create.mixins.client.ModernBezierSegmentsMixin"));
    }

    @Test void installedCreateKeepsBothCurveLayoutsAndGeneralMixinsEnabled() {
        for (boolean legacy : new boolean[] {true, false}) {
            byte[] curve = curveClass(legacy
                    ? "()[Lcom/simibubi/create/content/trains/track/BezierConnection$SegmentAngles;"
                    : "()Lcom/simibubi/create/content/trains/track/BezierConnection$SegmentAngles;");
            var plugin = new CreateMixinPlugin(name -> new ByteArrayInputStream(
                    name.endsWith("/Create.class") ? new byte[] {1} : curve));
            assertEquals(legacy, plugin.shouldApplyMixin("curve", "client.BezierConnectionMixin"));
            assertEquals(!legacy, plugin.shouldApplyMixin("curve", "client.ModernBezierSegmentsMixin"));
            assertEquals(!legacy, plugin.shouldApplyMixin("curve", "client.ModernBezierGirdersMixin"));
            assertTrue(plugin.shouldApplyMixin("entity", "EntityMixin"));
        }
    }

    @Test void installedCreateWithMissingOrUnsupportedCurveApiStillFailsClearly() {
        var missing = new CreateMixinPlugin(name -> name.endsWith("/Create.class")
                ? new ByteArrayInputStream(new byte[] {1}) : null);
        assertThrows(IllegalStateException.class,
                () -> missing.shouldApplyMixin("curve", "client.BezierConnectionMixin"));
        byte[] unsupported = curveClass("()I");
        var broken = new CreateMixinPlugin(name -> new ByteArrayInputStream(
                name.endsWith("/Create.class") ? new byte[] {1} : unsupported));
        assertThrows(IllegalStateException.class,
                () -> broken.shouldApplyMixin("curve", "client.BezierConnectionMixin"));
    }

    @Test void optionalRailwayMixinsRequireTheirTargetClasses() {
        byte[] curve = curveClass("()[Lcom/simibubi/create/content/trains/track/BezierConnection$SegmentAngles;");
        String target = "example.railway.Train";
        String mixin = "cn.kycraft.lattice.create.mixins.drive.LoconauticsDriverMixin";
        var missing = new CreateMixinPlugin(name -> name.endsWith("/BezierConnection.class")
                ? new ByteArrayInputStream(curve) : null);
        assertFalse(missing.shouldApplyMixin(target, mixin));
        var installed = new CreateMixinPlugin(name -> name.endsWith("/BezierConnection.class")
                ? new ByteArrayInputStream(curve)
                : name.equals("example/railway/Train.class") ? new ByteArrayInputStream(new byte[] {1}) : null);
        assertTrue(installed.shouldApplyMixin(target, mixin));
        var noCreate = new CreateMixinPlugin(name -> name.equals("example/railway/Train.class")
                ? new ByteArrayInputStream(new byte[] {1}) : null);
        assertFalse(noCreate.shouldApplyMixin(target, mixin));
    }

    @Test void optionalRailwayResourceFailuresRemainVisible() {
        byte[] curve = curveClass("()[Lcom/simibubi/create/content/trains/track/BezierConnection$SegmentAngles;");
        var plugin = new CreateMixinPlugin(name -> {
            if (name.endsWith("/BezierConnection.class")) return new ByteArrayInputStream(curve);
            throw new java.io.IOException("test resource failure");
        });
        assertThrows(IllegalStateException.class, () -> plugin.shouldApplyMixin("example.Train",
                "cn.kycraft.lattice.create.mixins.drive.LoconauticsDriverMixin"));
    }

    private static byte[] curveClass(String descriptor) {
        var writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                "com/simibubi/create/content/trains/track/BezierConnection", null, "java/lang/Object", null);
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                "getBakedSegments", descriptor, null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test void selectsBothSupportedCurveLayoutsWithoutDisablingTheRailOffset() {
        var node = new ClassNode();
        node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "getBakedSegments",
                "()[Lcom/simibubi/create/content/trains/track/BezierConnection$SegmentAngles;", null, null));
        assertTrue(CreateMixinPlugin.legacyCurve(node));
        node.methods.getFirst().desc = "()Lcom/simibubi/create/content/trains/track/BezierConnection$SegmentAngles;";
        assertFalse(CreateMixinPlugin.legacyCurve(node));
    }
    @Test void unknownLayoutsFailExplicitlyInsteadOfSilentlyLosingCustomGauge() {
        assertThrows(IllegalStateException.class, () -> CreateMixinPlugin.legacyCurve(new ClassNode()));
    }
}
