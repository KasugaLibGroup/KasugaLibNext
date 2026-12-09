package lib.kasuga.slp.graalpy;

import lib.kasuga.KasugaLib;
import lib.kasuga.KasugaLibStartupEvent;
import lib.kasuga.scripting.ScriptEngineRegistry;
import lib.kasuga.scripting.ScriptEngineType;
import lib.kasuga.scripting.fsm.FsmApiRegistration;
import lib.kasuga.scripting.module.BuiltinModuleRegistry;
import lib.kasuga.scripting.security.SecurityEngineFeatureType;
import lib.kasuga.scripting.timer.TimerModule;
import lib.kasuga.slp.graalpy.module.PyModuleResolver;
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
@Mod(KasugaLibGraalPy.MODID)
public class KasugaLibGraalPy {

    private static final Logger LOGGER = LoggerFactory.getLogger(KasugaLibGraalPy.class);

    public static ScriptEngineType<GraalPyScriptEngine> ENGINE_TYPE = null;
    public static final String MODID = "kasuga_lib_graalpy";

    /** Failures observed while proving the runtime works; surfaced as the engine type's loading issues. */
    public static final List<Throwable> ENGINE_RUNTIME_ISSUES = new ArrayList<>();


    public KasugaLibGraalPy(IEventBus modEventBus) {
        modEventBus.addListener(this::onKasugaLibStartup);

        try {
            GraalPyHome home = GraalPyHome.extractTo(nativeDirectory());
            try (Context context = home.openContext(builder -> {})) {
                int result = context.eval("python", "__import__('json').loads('2')").asInt();
                if (result != 2) throw new IllegalStateException("Unexpected GraalPy startup result: " + result);
            }
        } catch (IOException | RuntimeException | LinkageError | java.util.ServiceConfigurationError e) {
            LOGGER.error("[KasugaLibGraalPy] GraalPy runtime failed its smoke test; the python engine will be reported as unavailable.", e);
            ENGINE_RUNTIME_ISSUES.add(e);
        }

        libraryLoaded = true;
        checkRegistration();
    }

    private void onKasugaLibStartup(KasugaLibStartupEvent event) {
        checkRegistration();
    }

    private boolean isRegistered = false;
    private boolean libraryLoaded = false;

    private synchronized void checkRegistration() {
        if (isRegistered) return;
        if (!KasugaLib.isRunning() || !libraryLoaded) return;

        isRegistered = true;

        KasugaLib.getBean(BuiltinModuleRegistry.class).registerFactory(TimerModule.FACTORY);
        KasugaLib.getBean(BuiltinModuleRegistry.class).registerFactory(
                lib.kasuga.scripting.fsm.FsmAutoTickModule.FACTORY);

        ENGINE_TYPE = FsmApiRegistration.install(
                        ScriptEngineType.<GraalPyScriptEngine>builder(GraalPyScriptEngine::new)
                                .scriptType("python")
                                .resolver(new PyModuleResolver())
                                .addFeature(SecurityEngineFeatureType.INSTANCE))
                .build();

        ENGINE_TYPE.loadingIssues.addAll(ENGINE_RUNTIME_ISSUES);

        KasugaLib.getBean(ScriptEngineRegistry.class)
                .register(ResourceLocation.tryBuild(MODID, "python"), List.of("python"), ENGINE_TYPE, 0);

        LOGGER.info("[KasugaLibGraalPy] Registered the python engine as {} and {}.",
                ResourceLocation.tryBuild(MODID, "python"), "python");
    }

    /**
     * Where GraalPy's extracted native tree lives: {@code <game path>/native-libraries/graalpy},
     * mirroring the Javet backend's {@code native-libraries/javet}. Overridable with the
     * {@code kasuga.graalpy.home} system property, which is what the unit tests use to keep
     * extraction out of the game directory.
     */
    public static Path nativeDirectory() {
        String override = System.getProperty("kasuga.graalpy.home");
        if (override != null && !override.isBlank()) return Path.of(override);
        Path gamePath = FMLLoader.getGamePath();
        return (gamePath == null ? Path.of(System.getProperty("java.io.tmpdir"), "kasuga-graalpy") : gamePath)
                .resolve("native-libraries/graalpy");
    }
}
