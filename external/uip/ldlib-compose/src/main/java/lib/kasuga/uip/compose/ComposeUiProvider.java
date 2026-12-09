package lib.kasuga.uip.compose;

import lib.kasuga.uip.ldlib.LdScriptMenuProvider;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(ComposeUiProvider.MOD_ID)
public final class ComposeUiProvider {
    public static final String MOD_ID = "kasuga_lib_ldlib_compose";

    public ComposeUiProvider(IEventBus bus) {
        LdScriptMenuProvider.installComposition(bus, ScriptComposeMenu::build);
    }
}
