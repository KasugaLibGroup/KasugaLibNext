package cn.kycraft.lattice.slp.javet;

import com.caoccao.javet.interop.V8Host;
import com.caoccao.javet.interop.V8Runtime;
import com.caoccao.javet.interop.loader.JavetLibLoader;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.LatticeStartupEvent;
import cn.kycraft.lattice.scripting.ScriptEngineRegistry;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.fsm.FsmApiRegistration;
import cn.kycraft.lattice.scripting.fsm.FsmAutoTickModule;
import cn.kycraft.lattice.scripting.module.BuiltinModuleRegistry;
import cn.kycraft.lattice.scripting.security.SecurityEngineFeatureType;
import cn.kycraft.lattice.scripting.timer.TimerModule;
import cn.kycraft.lattice.slp.javet.downloader.JavetDownloader;
import cn.kycraft.lattice.slp.javet.module.JsModuleResolver;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

@Mod(LatticeJavet.MODID)
public class LatticeJavet {

    public static ScriptEngineType<JavetScriptEngine> ENGINE_TYPE = null;
    public static final String MODID = "lattice_javet";

    public static final List<Throwable> ENGINE_RUNTIME_ISSUES = new ArrayList<>();

    protected static JavetDownloader javetDownloader = new JavetDownloader();
    public LatticeJavet(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(this::onLatticeStartup);

        JavetLibLoader.setLibLoadingListener(javetDownloader);

        try{
            if(!V8Host.getV8Instance().isLibraryLoaded()) {
                V8Host.getV8Instance().loadLibrary();
            }
            try(V8Runtime v8Runtime = V8Host.getV8Instance().createV8Runtime()) {
                v8Runtime.getExecutor("1 + 1").executeVoid();
            }
        } catch (Exception e) {
            e.printStackTrace();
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
        if(isRegistered)
            return;

        if(!Lattice.isRunning() || !libraryLoaded)
            return;

        isRegistered = true;

        Lattice.getBean(BuiltinModuleRegistry.class).registerFactory(TimerModule.FACTORY);
        Lattice.getBean(BuiltinModuleRegistry.class).registerFactory(FsmAutoTickModule.FACTORY);

        ENGINE_TYPE = FsmApiRegistration.install(
                ScriptEngineType.<JavetScriptEngine>builder(
                                JavetScriptEngine::new
                        ).scriptType("javascript")
                        .resolver(new JsModuleResolver())
                        .addFeature(SecurityEngineFeatureType.INSTANCE)
                        .addGlobalApi("ScriptingTestApi", ScriptingTestApi::new))
                .build();

        ENGINE_TYPE.loadingIssues.addAll(ENGINE_RUNTIME_ISSUES);

        Lattice.getBean(ScriptEngineRegistry.class)
                .register(ResourceLocation.tryBuild(MODID, "javet"), List.of("javascript"), ENGINE_TYPE, 0);
    }
}
