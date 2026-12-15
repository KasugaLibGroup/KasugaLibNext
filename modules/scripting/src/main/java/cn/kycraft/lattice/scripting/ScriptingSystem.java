package cn.kycraft.lattice.scripting;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.core.resource.ScopedResourceManager;
import cn.kycraft.lattice.core.resource.ScopedResourceManagerConsumer;
import cn.kycraft.lattice.scripting.game.ScriptGameEventBridge;
import cn.kycraft.lattice.scripting.game.ScriptGameRuntime;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Context()
public class ScriptingSystem implements ScopedResourceManagerConsumer {

    private final Map<MinecraftServer, ScriptRuntime> serverRuntime = new ConcurrentHashMap<>();
    private final Map<ScopedResourceManager, ScriptRuntime> runtime = new ConcurrentHashMap<>();
    private volatile ScriptRuntime clientRuntime;

    @Inject() @Named("forgeEventBus")
    IEventBus eventBus;

    @PostConstruct()
    void init() {
        eventBus.addListener(this::onServerTick);
        eventBus.addListener(EventPriority.LOWEST, this::onServerTickEnd);
        eventBus.addListener(this::onServerStarted);
        eventBus.addListener(EventPriority.HIGHEST, this::onServerStopping);
        eventBus.addListener(EventPriority.LOWEST, this::onServerStopped);
        eventBus.addListener(this::onClientTick);
        eventBus.addListener(this::onBlockClick);
        eventBus.addListener(EventPriority.LOWEST, this::onItemUse);
        eventBus.addListener(this::onFall);
        new ScriptGameEventBridge(this).register(eventBus);
    }

    private void onServerStarted(ServerStartedEvent event) {
        ScriptRuntime runtime = serverRuntime.get(event.getServer());
        if (runtime != null) runtime.serverStarted(event.getServer().getTickCount());
    }

    @Override
    public void onResourceManagerAdded(@Nullable MinecraftServer server, ScopedResourceManager resourceManager) {
        ScriptRuntime rt = new ScriptRuntime(server, resourceManager);
        Lattice.getContext().inject(rt);
        runtime.put(resourceManager, rt);
        resourceManager.addListener(rt);
        if (server == null) clientRuntime = rt;
        else serverRuntime.put(server, rt);
    }

    @Override
    public void onResourceManagerRemoved(@Nullable MinecraftServer server, ScopedResourceManager resourceManager) {
        ScriptRuntime rt = runtime.remove(resourceManager);
        if (rt != null && server != null && rt.isStopping()) return;
        if (server == null) {
            if (clientRuntime == rt) clientRuntime = null;
        } else if (rt != null) {
            serverRuntime.remove(server, rt);
        }
        if (rt != null) {
            rt.close();
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        ScriptRuntime rt = serverRuntime.get(event.getServer());
        if (rt != null) rt.beginServerStop();
    }

    private void onServerStopped(ServerStoppedEvent event) {
        ScriptRuntime rt = serverRuntime.remove(event.getServer());
        if (rt != null) rt.finishServerStop();
    }

    public void onServerTick(ServerTickEvent.Pre event) {
        ScriptRuntime scriptRuntime = serverRuntime.get(event.getServer());
        if (scriptRuntime != null) scriptRuntime.tick();
    }

    private void onServerTickEnd(ServerTickEvent.Post event) {
        ScriptGameRuntime gameRuntime = gameRuntime(event.getServer());
        if (gameRuntime != null) gameRuntime.finishServerTick();
    }

    public void onClientTick(ClientTickEvent.Pre event) {
        ScriptRuntime scriptRuntime = clientRuntime;
        if (scriptRuntime != null) scriptRuntime.tick();
    }

    @Nullable
    public ScriptGameRuntime gameRuntime(@Nullable MinecraftServer server) {
        ScriptRuntime scriptRuntime = server == null ? clientRuntime : serverRuntime.get(server);
        return scriptRuntime == null ? null : scriptRuntime.gameRuntime();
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
