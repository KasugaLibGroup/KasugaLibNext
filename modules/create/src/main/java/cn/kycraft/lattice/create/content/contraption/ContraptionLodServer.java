package cn.kycraft.lattice.create.content.contraption;

import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlockEntity;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.content.train.CarriageAccess;
import cn.kycraft.lattice.create.proxy.BogeyModels;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

final class ContraptionLodServer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_PER_PLAYER = 64;
    private static final int MAX_MESH_UPDATES_PER_TICK = 4;
    private static final int MESH_REFRESH_TICKS = 100;
    private static final Map<ServerLevel, World> WORLDS = new IdentityHashMap<>();

    private ContraptionLodServer() {}

    private static final class World {
        final Map<UUID, Tracked> entities = new HashMap<>();
        final Map<UUID, SavedCarriage> carriages = new HashMap<>();
        final Map<UUID, Map<UUID, Sent>> players = new HashMap<>();
    }

    private record Sent(ContraptionLodMesh mesh, ContraptionLodPayload.Pose pose) {}

    private enum Channel {
        FULL(ContraptionLodPayload.TYPE),
        COARSE(ContraptionLodPayload.Coarse.TYPE),
        LEGACY(ContraptionLodPayload.Legacy.TYPE);

        final CustomPacketPayload.Type<?> type;

        Channel(CustomPacketPayload.Type<?> type) {
            this.type = type;
        }

        void send(ServerPlayer player, ContraptionLodPayload payload) {
            PacketDistributor.sendToPlayer(player, switch (this) {
                case FULL -> payload;
                case COARSE -> new ContraptionLodPayload.Coarse(payload);
                case LEGACY -> new ContraptionLodPayload.Legacy(payload);
            });
        }

        static Channel forPlayer(ServerPlayer player) {
            for (Channel channel : values()) {
                if (NetworkRegistry.hasChannel(player.connection, channel.type.id())) return channel;
            }
            return null;
        }
    }

    private record Meshes(ContraptionLodMesh full, ContraptionLodMesh coarse) {
        Meshes(ContraptionLodMesh full) {
            this(full, full.coarse());
        }

        ContraptionLodMesh forChannel(Channel channel) {
            return channel == Channel.FULL ? full : coarse;
        }
    }

    private record View(UUID id, Vec3 position, Tracked live, SavedCarriage saved,
                        Carriage.DimensionalCarriageEntity placement) {}

    private static final class Tracked {
        final AbstractContraptionEntity entity;
        Contraption contraption;
        Meshes meshes;
        long refreshAt;
        long posedAt = Long.MIN_VALUE;
        ContraptionLodPayload.Pose pose;

        Tracked(AbstractContraptionEntity entity) { this.entity = entity; }

        void refresh(ServerLevel level) {
            long tick = level.getGameTime();
            Contraption current = entity.getContraption();
            if (contraption != current || tick >= refreshAt) {
                ContraptionLodMesh next = captureMesh(current);
                if (meshes == null || !next.equals(meshes.full())) meshes = new Meshes(next);
                contraption = current;
                refreshAt = tick + MESH_REFRESH_TICKS;
            }
            if (posedAt == tick) return;
            posedAt = tick;
            Vec3 origin = entity.toGlobalVector(Vec3.ZERO, 1f);
            Vec3 x = entity.toGlobalVector(new Vec3(1, 0, 0), 1f).subtract(origin);
            Vec3 y = entity.toGlobalVector(new Vec3(0, 1, 0), 1f).subtract(origin);
            Vec3 z = entity.toGlobalVector(new Vec3(0, 0, 1), 1f).subtract(origin);
            Matrix3f basis = new Matrix3f((float) x.x, (float) x.y, (float) x.z,
                    (float) y.x, (float) y.y, (float) y.z, (float) z.x, (float) z.y, (float) z.z);
            Quaternionf rotation = new Quaternionf().setFromNormalized(basis).normalize();
            pose = poseAt(level, entity.getId(), origin, rotation, entity.blockPosition());
        }
    }

    private static final class SavedCarriage {
        final CompoundTag entityTag;
        Meshes meshes;
        float initialYaw;

        SavedCarriage(CompoundTag entityTag) {
            this.entityTag = entityTag;
        }

        void load(ServerLevel level) {
            if (meshes != null) return;
            try {
                // Create's decoder also supports the block palette used by older saves.
                if (Contraption.fromNBT(level, entityTag.getCompound("Contraption"), false)
                        instanceof CarriageContraption carriage) {
                    initialYaw = carriage.getAssemblyDirection().getClockWise().toYRot();
                    meshes = new Meshes(captureMesh(carriage));
                    return;
                }
            } catch (RuntimeException exception) {
                LOGGER.warn("Could not load LOD for saved carriage {}", entityTag.getUUID("UUID"), exception);
            }
            meshes = new Meshes(new ContraptionLodMesh(2, List.of()));
        }

        ContraptionLodPayload.Pose pose(ServerLevel level, Carriage.DimensionalCarriageEntity placement) {
            Vec3 direction = placement.rotationAnchors.getFirst().subtract(placement.rotationAnchors.getSecond());
            // The same Y-Z-Y rotation and block-centre pivot as Create's oriented contraption.
            float yaw = (float) Mth.atan2(direction.z, direction.x) + Mth.PI;
            float pitch = (float) -Math.atan2(direction.y, Math.hypot(direction.x, direction.z));
            Quaternionf rotation = new Quaternionf().rotationY(-yaw).rotateZ(pitch)
                    .rotateY(initialYaw * Mth.DEG_TO_RAD);
            Vec3 origin = placement.positionAnchor.add(0, .5, 0).subtract(
                    new Vec3(rotation.transform(new Vector3f(.5f, .5f, .5f))));
            return poseAt(level, -1, origin, rotation, BlockPos.containing(placement.positionAnchor));
        }
    }

    private static ContraptionLodPayload.Pose poseAt(ServerLevel level, int id, Vec3 origin, Quaternionf rotation,
                                                     BlockPos pos) {
        int light = level.getBrightness(LightLayer.BLOCK, pos) << 4 | level.getBrightness(LightLayer.SKY, pos) << 20;
        return new ContraptionLodPayload.Pose(id, origin, rotation.x, rotation.y, rotation.z, rotation.w, light);
    }

    private static List<View> views(ServerLevel level, World world) {
        List<View> views = new ArrayList<>();
        for (Tracked tracked : world.entities.values()) {
            if (tracked.entity.isAlive() && tracked.entity.getContraption() != null) {
                views.add(new View(tracked.entity.getUUID(), tracked.entity.position(), tracked, null, null));
            }
        }
        Set<UUID> savedIds = new HashSet<>();
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train.invalid) continue;
            for (Carriage carriage : train.carriages) {
                Carriage.DimensionalCarriageEntity placement = carriage.getDimensionalIfPresent(level.dimension());
                if (placement == null || placement.positionAnchor == null || placement.pivot != null
                        || placement.rotationAnchors.either(Objects::isNull)) continue;
                CarriageContraptionEntity entity = placement.entity.get();
                if (entity != null && entity.isAlive()) continue;
                CompoundTag tag = ((CarriageAccess) carriage).lattice$getSavedEntity();
                if (!tag.hasUUID("UUID") || !tag.contains("Contraption")) continue;
                UUID id = tag.getUUID("UUID");
                savedIds.add(id);
                SavedCarriage saved = world.carriages.get(id);
                if (saved == null || saved.entityTag != tag) {
                    saved = new SavedCarriage(tag);
                    world.carriages.put(id, saved);
                }
                views.add(new View(id, placement.positionAnchor, null, saved, placement));
            }
        }
        world.carriages.keySet().retainAll(savedIds);
        return views;
    }

    private static ContraptionLodMesh captureMesh(Contraption contraption) {
        List<ContraptionLodMesh.Cell> blocks = new ArrayList<>(contraption.getBlocks().size());
        List<ContraptionLodMesh.Bogey> bogeys = new ArrayList<>();
        for (StructureBlockInfo block : contraption.getBlocks().values()) {
            if (block.state().isAir()) continue;
            int state = Block.getId(block.state());
            if (contraption instanceof CarriageContraption && bogeys.size() < ContraptionLodMesh.MAX_BOGEYS
                    && block.state().getBlock() instanceof AbstractBogeyBlock<?> bogey) {
                ResourceLocation style = modelStyle(block.nbt(), bogey);
                if (style != null) {
                    bogeys.add(new ContraptionLodMesh.Bogey(block.pos(), state, style));
                    continue;
                }
            }
            blocks.add(new ContraptionLodMesh.Cell(block.pos(), state));
        }
        bogeys.sort(Comparator.comparingLong(bogey -> bogey.position().asLong()));
        return ContraptionLodMesh.capture(blocks, bogeys);
    }

    private static ResourceLocation modelStyle(CompoundTag tag, AbstractBogeyBlock<?> bogey) {
        ResourceLocation size = bogey.getSize().id();
        ResourceLocation style = tag == null ? null
                : BogeyModels.styleIdOf(tag.getCompound(AbstractBogeyBlockEntity.BOGEY_DATA_KEY));
        if (BogeyModels.resolve(style, size) != null) return style;
        ResourceLocation defaultStyle = bogey.getDefaultStyle().id;
        return BogeyModels.resolve(defaultStyle, size) == null ? null : defaultStyle;
    }

    static void joined(ServerLevel level, Entity entity) {
        if (entity instanceof AbstractContraptionEntity contraption) {
            WORLDS.computeIfAbsent(level, ignored -> new World()).entities.put(entity.getUUID(), new Tracked(contraption));
        }
    }

    static void left(ServerLevel level, Entity entity) {
        World world = WORLDS.get(level);
        if (world == null || !(entity instanceof AbstractContraptionEntity)) return;
        Tracked tracked = world.entities.get(entity.getUUID());
        if (tracked != null && tracked.entity == entity) world.entities.remove(entity.getUUID());
    }

    static void forgetPlayer(ServerPlayer player) {
        for (World world : WORLDS.values()) world.players.remove(player.getUUID());
    }

    static void unload(ServerLevel level) {
        WORLDS.remove(level);
    }

    static void tick(ServerLevel level, boolean enabled) {
        World world = enabled && !level.players().isEmpty()
                ? WORLDS.computeIfAbsent(level, ignored -> new World())
                : WORLDS.get(level);
        if (world == null) return;
        world.entities.values().removeIf(tracked -> tracked.entity.isRemoved());
        if (!enabled || level.players().isEmpty()) world.carriages.clear();
        List<View> views = enabled && !level.players().isEmpty() ? views(level, world) : List.of();
        ResourceLocation dimension = level.dimension().location();
        for (ServerPlayer player : level.players()) {
            Channel channel = Channel.forPlayer(player);
            if (channel == null) continue;
            Map<UUID, Sent> sent = world.players.computeIfAbsent(player.getUUID(), ignored -> new HashMap<>());
            List<View> visible = new ArrayList<>();
            for (View view : views) {
                if (view.position().distanceToSqr(player.position()) <= ContraptionLod.RANGE * ContraptionLod.RANGE) {
                    visible.add(view);
                }
            }
            visible.sort(Comparator.comparingDouble(view -> view.position().distanceToSqr(player.position())));
            Set<UUID> remaining = new HashSet<>();
            int meshUpdates = 0;
            for (int index = 0; index < Math.min(MAX_PER_PLAYER, visible.size()); index++) {
                View candidate = visible.get(index);
                UUID uuid = candidate.id();
                Sent previous = sent.get(uuid);
                if (previous == null && meshUpdates == MAX_MESH_UPDATES_PER_TICK) continue;
                ContraptionLodMesh mesh;
                ContraptionLodPayload.Pose pose;
                if (candidate.live() != null) {
                    candidate.live().refresh(level);
                    mesh = candidate.live().meshes.forChannel(channel);
                    pose = candidate.live().pose;
                } else {
                    candidate.saved().load(level);
                    mesh = candidate.saved().meshes.forChannel(channel);
                    pose = candidate.saved().pose(level, candidate.placement());
                }
                if (mesh.cells().isEmpty() && (channel == Channel.LEGACY || mesh.bogeys().isEmpty())) continue;
                boolean meshChanged = previous == null || !previous.mesh().equals(mesh);
                if (meshChanged && meshUpdates == MAX_MESH_UPDATES_PER_TICK) {
                    if (previous != null) remaining.add(uuid);
                    continue;
                }
                remaining.add(uuid);
                if (!meshChanged && pose.equals(previous.pose())) continue;
                if (meshChanged) meshUpdates++;
                channel.send(player, new ContraptionLodPayload(dimension, uuid, pose,
                        meshChanged ? mesh : null));
                sent.put(uuid, new Sent(mesh, pose));
            }
            sent.keySet().removeIf(uuid -> {
                if (remaining.contains(uuid)) return false;
                channel.send(player, new ContraptionLodPayload(dimension, uuid, null, null));
                return true;
            });
        }
    }
}
