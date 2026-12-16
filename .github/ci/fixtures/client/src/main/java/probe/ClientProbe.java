package probe;
import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL11;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
@Mod(value = "lattice_ci_probe", dist = Dist.CLIENT)
public final class ClientProbe {
    private boolean completed;
    public ClientProbe() { NeoForge.EVENT_BUS.addListener(this::afterFrame); }
    private void afterFrame(RenderFrameEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (completed || !(mc.screen instanceof TitleScreen)) return;
        completed = true;
        String compat = System.getProperty("lattice.ci.compat");
        try {
            boolean create = compat.contains("create"), iris = compat.contains("iris");
            if (ModList.get().isLoaded("create") != create || ModList.get().isLoaded("iris") != iris)
                throw new AssertionError("Unexpected optional mod set");
            Class<?> lib = Class.forName("cn.kycraft.lattice.Lattice");
            if (!(Boolean) lib.getMethod("isRunning").invoke(null)) throw new AssertionError("Lattice context not running");
            if (create) {
                Class<?> registration = Class.forName("cn.kycraft.lattice.create.client.CreateClientEvents");
                if (lib.getMethod("getBean", Class.class).invoke(null, registration) == null)
                    throw new AssertionError("Create adapter bean was not activated");
            }
            Class<?> irisCompat = Class.forName("cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat");
            if ((Boolean) irisCompat.getMethod("isIrisPresent").invoke(null) != iris)
                throw new AssertionError("Iris compatibility presence differs");
            if (iris) {
                var field = irisCompat.getDeclaredField("adapter");
                field.setAccessible(true);
                if (field.get(null) == null) throw new AssertionError("Iris adapter was not activated");
            }
            Path result = Path.of(System.getProperty("lattice.ci.result"));
            Files.createDirectories(result.getParent());
            Files.writeString(result, new Gson().toJson(Map.of("success", true, "compat", compat,
                    "renderer", GL11.glGetString(GL11.GL_RENDERER), "gl", GL11.glGetString(GL11.GL_VERSION))));
            System.out.println("LATTICE_CI_STARTUP_SUCCESS " + compat);
            mc.stop();
        } catch (Throwable error) {
            error.printStackTrace();
            mc.stop(); // Absence of successful result makes the supervising node fail.
        }
    }
}
