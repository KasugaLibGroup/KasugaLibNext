package cn.kycraft.lattice.uip.ldlib;

import cn.kycraft.lattice.scripting.game.ScriptMenus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(LdLibUiProvider.MOD_ID)
public final class LdLibUiProvider {
    public static final String MOD_ID = "lattice_ldlib2";

    public LdLibUiProvider(IEventBus bus) {
        LdScriptMenuProvider.register(bus);
        ScriptMenus.installProvider(new LdScriptMenuProvider());
    }
}
