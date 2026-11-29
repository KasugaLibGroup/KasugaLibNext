package lib.kasuga.scripting;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import lib.kasuga.KasugaLib;
import lib.kasuga.core.resource.ScopedResourceManager;
import lib.kasuga.core.resource.ScopedResourceManagerConsumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;

@Context()
public class ScriptingSystem implements ScopedResourceManagerConsumer {

    HashMap<MinecraftServer, ScriptRuntime> serverRuntime = new HashMap<>();
    HashMap<ScopedResourceManager, ScriptRuntime> runtime = new HashMap<>();

    @Inject() @Named("forgeEventBus")
    IEventBus eventBus;

    @PostConstruct()
    void init() {
        eventBus.addListener(this::onServerTick);
        eventBus.addListener(this::onClientTick);
        eventBus.addListener(this::onBlockClick);
        eventBus.addListener(EventPriority.LOWEST, this::onItemUse);
        eventBus.addListener(this::onFall);
    }

    @Override
    public void onResourceManagerAdded(@Nullable MinecraftServer server, ScopedResourceManager resourceManager) {
        ScriptRuntime rt = new ScriptRuntime(server, resourceManager);
        KasugaLib.getContext().inject(rt);
        runtime.put(resourceManager, rt);
        resourceManager.addListener(rt);
        serverRuntime.put(server, rt);
    }

    @Override
    public void onResourceManagerRemoved(@Nullable MinecraftServer server, ScopedResourceManager resourceManager) {
        ScriptRuntime rt = runtime.remove(resourceManager);
        serverRuntime.remove(server);
        if (rt != null) {
            rt.close();
        }
    }

    public void onServerTick(ServerTickEvent.Pre event) {
        if(serverRuntime.containsKey(event.getServer()))
            serverRuntime.get(event.getServer()).tick();
    }

    public void onClientTick(ClientTickEvent.Pre event) {
        if(serverRuntime.containsKey(null))
            serverRuntime.get(null).tick();
    }

    private void onBlockClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        ScriptRuntime scriptRuntime = serverRuntime.get(player.serverLevel().getServer());
        if (scriptRuntime != null) scriptRuntime.recordBlockClick(player, event.getPos());
    }

    private void onItemUse(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        ScriptRuntime scriptRuntime = serverRuntime.get(player.serverLevel().getServer());
        if (scriptRuntime != null) scriptRuntime.recordItemUse(player, event.getItemStack());
    }

    private void onFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ScriptRuntime scriptRuntime = serverRuntime.get(player.serverLevel().getServer());
        if (scriptRuntime != null && scriptRuntime.preventsFallDamage(player)) event.setCanceled(true);
    }
}
