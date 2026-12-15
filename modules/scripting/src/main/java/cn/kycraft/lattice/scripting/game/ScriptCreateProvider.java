package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scene.SceneHost;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.UUID;

/** Optional server-side bridge implemented by integrations such as the Create module. */
public interface ScriptCreateProvider {
    Map<String, Object> train(MinecraftServer server, UUID id);
    Map<String, Object> trains(MinecraftServer server, int limit);
    boolean targetSpeed(MinecraftServer server, UUID id, double speed);
    boolean cancelNavigation(MinecraftServer server, UUID id);
    List<Map<String, Object>> stations(MinecraftServer server, UUID network, int limit);
    Double navigate(MinecraftServer server, UUID train, UUID station, double maxCost);
    void registerTrainDevice(ResourceLocation id, String initialData, int interval,
                             BiConsumer<MinecraftServer, Map<String, Object>> events);
    String getTrainDevice(MinecraftServer server, UUID train, ResourceLocation type);
    boolean setTrainDevice(MinecraftServer server, UUID train, ResourceLocation type, String data);
    Map<String, Object> trackNetworks(MinecraftServer server, int limit);
    @Nullable Map<String, Object> track(ServerLevel level, BlockPos pos, @Nullable Vec3 direction);
    boolean connectTrack(ServerLevel level, BlockPos from, BlockPos to, ServerPlayer player, boolean extend);
    boolean disconnectTrack(ServerLevel level, BlockPos from, BlockPos to, boolean drop);
    @Nullable Map<String, Object> station(ServerLevel level, BlockPos pos);
    boolean renameStation(ServerLevel level, BlockPos pos, String name);
    boolean stationAssemblyMode(ServerLevel level, BlockPos pos, boolean enabled, @Nullable ServerPlayer player);
    @Nullable UUID assembleTrain(ServerLevel level, BlockPos pos, ServerPlayer player);
    boolean disassembleTrain(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player);
    SceneHost contraptionHost(Entity entity);
}
