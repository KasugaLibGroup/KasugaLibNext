package cn.kycraft.lattice.uip.compose;

import cn.kycraft.lattice.uip.ldlib.LdScriptMenuProvider;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(ComposeUiProvider.MOD_ID)
public final class ComposeUiProvider {
    public static final String MOD_ID = "lattice_ldlib_compose";

    public ComposeUiProvider(IEventBus bus) {
        LdScriptMenuProvider.installComposition(bus, ScriptComposeMenu::build);
    }
}
