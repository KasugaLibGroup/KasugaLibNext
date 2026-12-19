package cn.kycraft.lattice.create.mixins;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackNode;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceProvider;
import cn.kycraft.lattice.create.content.train.device.sync.TrainDeviceSyncManager;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import cn.kycraft.lattice.create.content.train.sync.CarriageExtraBogeySync;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.Lazy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

@Mixin(value = GlobalRailwayManager.class, remap = false)
public class GlobalRailwayManagerMixin {

    @Unique private static Lazy<RailwayManager> railwayManager =
            Lazy.of(() -> Lattice.getBean(RailwayManager.class));


    @Shadow public Map<UUID, TrackGraph> trackNetworks;

    @Shadow public Map<UUID, Train> trains;

    /**
     * Re-sends extra-bogey data for existing trains when a player joins. Trains assembled while the
     * player was online are covered by {@code StationBlockEntityMixin}; this pass handles trains
     * loaded from disk. {@code TAIL} ensures the track graph and {@code AddTrainPacket}s were
     * written first, and play-phase payloads arrive in write order, so the client already knows the
     * trains.
     */
    @Inject(method = "playerLogin", at = @At("TAIL"))
    public void onPlayerLogin(Player player, CallbackInfo ci) {
        if (!(player instanceof ServerPlayer serverPlayer))
            return;
        for (Train train : trains.values())
            CarriageExtraBogeySync.send(serverPlayer, train);
    }

    @Inject(method = "loadTrackData", at = @At("TAIL"))
    public void onLoadTrackData(MinecraftServer server, CallbackInfo ci){
        railwayManager.get().load(server);
        railwayManager.get().getData().syncExtraData(Create.RAILWAYS.trackNetworks.keySet());
        trackNetworks.forEach(((uuid, graph) -> {
            HashSet<TrackEdge> edges = new HashSet<>();
            for (Map<TrackNode, TrackEdge> value : ((TrackGraphAccessor) graph).getConnectionsByNode().values()) {
                for (TrackEdge edge : value.values()) {
                    edges.add(edge);
                }
            }
            railwayManager.get().getData().withGraph(graph).syncWithExternal(edges);
        }));
    }

    @Inject(method = "putGraph", at = @At("TAIL"))
    public void onPutGraph(TrackGraph graph, CallbackInfo ci){
        railwayManager.get().getData().createExtraData(graph.id);
    }

    @Inject(method = "removeGraph", at = @At("TAIL"))
    public void onRemoveGraph(TrackGraph graph, CallbackInfo ci){
        railwayManager.get().getData().removeExtraData(graph.id);
    }

    @Inject(method = "tick", at=@At("HEAD"))
    public void onTick(Level level, CallbackInfo ci){
        if(level.dimension() != Level.OVERWORLD)
            return;
        railwayManager.get().getData().onEarlyGlobalTick(level);
    }

    // Each graph has propagated boundary changes before tickTrains starts.
    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/trains/GlobalRailwayManager;tickTrains(Lnet/minecraft/world/level/Level;)V"))
    private void lattice$collectPhysicalContacts(Level level, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel)
            NeoForge.EVENT_BUS.post(new PhysicalRailContactsEvent(serverLevel.getServer()));
    }

    /** 设备状态同步：订阅扫描 + 脏标记 flush，只在服务端 level tick 里跑。 */
    @Inject(method = "tick", at=@At("HEAD"), require = 0)
    public void onTickDevices(Level level, CallbackInfo ci){
        if(level.isClientSide)
            return;
        TrainDeviceSyncManager.get().tick(level);
    }

    /** 列车注册（组装/读档完成）：只置编组脏标记，重映射推到下一 tick。 */
    @Inject(method = "addTrain", at=@At("TAIL"), require = 0)
    public void onAddTrain(Train train, CallbackInfo ci){
        if(!(train instanceof TrainDeviceProvider provider))
            return;
        TrainDeviceManager manager = provider.lattice$getDeviceManager();
        if(manager != null)
            manager.markConsistDirty();
    }

    /** 列车注销（拆解/重定位替换）：通知客户端清掉镜像。 */
    @Inject(method = "removeTrain", at=@At("TAIL"), require = 0)
    public void onRemoveTrain(UUID trainId, CallbackInfo ci){
        if ((Object) this == Create.RAILWAYS) TrainDeviceSyncManager.get().clearTrain(trainId);
    }
}
