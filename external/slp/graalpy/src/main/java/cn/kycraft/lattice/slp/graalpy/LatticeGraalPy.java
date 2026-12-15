package cn.kycraft.lattice.slp.graalpy;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.LatticeStartupEvent;
import cn.kycraft.lattice.scripting.ScriptEngineRegistry;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.fsm.FsmApiRegistration;
import cn.kycraft.lattice.scripting.module.BuiltinModuleRegistry;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeatureType;
import cn.kycraft.lattice.scripting.timer.TimerModule;
import cn.kycraft.lattice.slp.graalpy.module.PyModuleResolver;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import org.graalvm.polyglot.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Registers and verifies the Python engine during NeoForge startup. */
@Mod(LatticeGraalPy.MODID)
public class LatticeGraalPy {

    private static final Logger LOGGER = LoggerFactory.getLogger(LatticeGraalPy.class);

    public static ScriptEngineType<GraalPyScriptEngine> ENGINE_TYPE = null;
    public static final String MODID = "lattice_graalpy";

    /** Failures observed while proving the runtime works; surfaced as the engine type's loading issues. */
    public static final List<Throwable> ENGINE_RUNTIME_ISSUES = new ArrayList<>();


    public LatticeGraalPy(IEventBus modEventBus) {
        modEventBus.addListener(this::onLatticeStartup);

        try {
            GraalPyHome home = GraalPyHome.extractTo(nativeDirectory());
            try (Context context = home.openContext(builder -> {})) {
                int result = context.eval("python", "__import__('json').loads('2')").asInt();
                if (result != 2) throw new IllegalStateException("Unexpected GraalPy startup result: " + result);
            }
        } catch (IOException | RuntimeException | LinkageError | java.util.ServiceConfigurationError e) {
            LOGGER.error("[LatticeGraalPy] GraalPy runtime failed its smoke test; the python engine will be reported as unavailable.", e);
            ENGINE_RUNTIME_ISSUES.add(e);
        }

        libraryLoaded = true;
        checkRegistration();
    }

    private void onLatticeStartup(LatticeStartupEvent event) {
        checkRegistration();
    }

    private boolean isRegistered = false;
    private boolean libraryLoaded = false;

    private synchronized void checkRegistration() {
        if (isRegistered) return;
        if (!Lattice.isRunning() || !libraryLoaded) return;

        isRegistered = true;

        Lattice.getBean(BuiltinModuleRegistry.class).registerFactory(TimerModule.FACTORY);
        Lattice.getBean(BuiltinModuleRegistry.class).registerFactory(
                cn.kycraft.lattice.scripting.fsm.FsmAutoTickModule.FACTORY);

        ENGINE_TYPE = FsmApiRegistration.install(
                        ScriptEngineType.<GraalPyScriptEngine>builder(GraalPyScriptEngine::new)
                                .scriptType("python")
                                .resolver(new PyModuleResolver())
                                .addFeature(SecurityEngineFeatureType.INSTANCE))
                .build();

        ENGINE_TYPE.loadingIssues.addAll(ENGINE_RUNTIME_ISSUES);

        Lattice.getBean(ScriptEngineRegistry.class)
                .register(ResourceLocation.tryBuild(MODID, "python"), List.of("python"), ENGINE_TYPE, 0);

        LOGGER.info("[LatticeGraalPy] Registered the python engine as {} and {}.",
                ResourceLocation.tryBuild(MODID, "python"), "python");
    }

    /**
     * Where GraalPy's extracted native tree lives: {@code <game path>/native-libraries/graalpy},
     * mirroring the Javet backend's {@code native-libraries/javet}. Overridable with the
     * {@code lattice.graalpy.home} system property, which is what the unit tests use to keep
     * extraction out of the game directory.
     */
    public static Path nativeDirectory() {
        String override = System.getProperty("lattice.graalpy.home");
        if (override != null && !override.isBlank()) return Path.of(override);
        Path gamePath = FMLLoader.getGamePath();
        return (gamePath == null ? Path.of(System.getProperty("java.io.tmpdir"), "lattice-graalpy") : gamePath)
                .resolve("native-libraries/graalpy");
    }
}
