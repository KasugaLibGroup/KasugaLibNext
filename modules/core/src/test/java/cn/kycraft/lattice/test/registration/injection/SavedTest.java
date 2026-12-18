package cn.kycraft.lattice.test.registration.injection;

import jakarta.inject.Inject;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.inject.auto_configure.Saved;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;


@ExtendWith(EphemeralTestServerProvider.class)
public class SavedTest {

    @Test()
    public void mySavedData(MinecraftServer server) {
        Saved<MySavedData> data = Lattice.getBean(SavedTestModule.class).getMyData();
    }
}
