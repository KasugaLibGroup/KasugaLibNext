package cn.kycraft.lattice.create.compat;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

/** Select the actual Create curve API before loading its classes; keep injection checks strict. */
public final class CreateMixinPlugin implements IMixinConfigPlugin {
    private enum CurveApi { ABSENT, LEGACY, MODERN }

    private final ResourceSource resources;
    private CurveApi curveApi;

    public CreateMixinPlugin() {
        this(name -> MixinService.getService().getResourceAsStream(name));
    }

    CreateMixinPlugin(ResourceSource resources) {
        this.resources = resources;
    }

    @FunctionalInterface
    interface ResourceSource {
        InputStream open(String name) throws IOException;
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        CurveApi api = curveApi();
        if (api == CurveApi.ABSENT) return false;
        if (mixinClassName.contains(".mixins.drive.")) {
            String resource = targetClassName.replace('.', '/') + ".class";
            try (InputStream input = resources.open(resource)) {
                return input != null;
            } catch (IOException error) {
                throw new IllegalStateException("Cannot inspect optional railway target " + targetClassName, error);
            }
        }
        if (mixinClassName.endsWith(".BezierConnectionMixin")) return api == CurveApi.LEGACY;
        if (mixinClassName.endsWith(".ModernBezierSegmentsMixin") || mixinClassName.endsWith(".ModernBezierGirdersMixin")) {
            return api == CurveApi.MODERN;
        }
        return true;
    }

    private CurveApi curveApi() {
        if (curveApi != null) return curveApi;
        // Mixin preparation runs before ModList is initialized. Probe bytecode
        // resources instead of loading Create classes or consulting runtime DI.
        try (InputStream input = resources.open("com/simibubi/create/content/trains/track/BezierConnection.class")) {
            if (input == null) {
                try (InputStream create = resources.open("com/simibubi/create/Create.class")) {
                    if (create != null) throw new IllegalStateException("Create BezierConnection is missing");
                }
                curveApi = CurveApi.ABSENT;
                return curveApi;
            }
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            curveApi = legacyCurve(node) ? CurveApi.LEGACY : CurveApi.MODERN;
            return curveApi;
        } catch (IOException error) {
            throw new IllegalStateException("Cannot inspect Create curve API", error);
        }
    }
    static boolean legacyCurve(ClassNode node) {
        for (var method : node.methods) if (method.name.equals("getBakedSegments")) {
            var result = Type.getReturnType(method.desc);
            if (result.getSort() == Type.ARRAY) return true;
            if (result.getSort() == Type.OBJECT && result.getInternalName().equals("com/simibubi/create/content/trains/track/BezierConnection$SegmentAngles")) return false;
        }
        throw new IllegalStateException("Unsupported Create BezierConnection API");
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
