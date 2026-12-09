package lib.kasuga.uip.ldlib;

import lib.kasuga.scripting.game.ScriptMenus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(LdLibUiProvider.MOD_ID)
public final class LdLibUiProvider {
    public static final String MOD_ID = "kasuga_lib_ldlib2";

    public LdLibUiProvider(IEventBus bus) {
        LdScriptMenuProvider.register(bus);
        ScriptMenus.installProvider(new LdScriptMenuProvider());
    }
}
