package cn.kycraft.lattice.create.content.contraption;

import io.netty.handler.codec.DecoderException;
import cn.kycraft.lattice.Lattice;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record ContraptionLodPayload(ResourceLocation dimension, UUID entity,
                                   @Nullable Pose pose, @Nullable ContraptionLodMesh mesh) implements CustomPacketPayload {
    public static final Type<ContraptionLodPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "create/contraption_lod_full"));
    static final StreamCodec<FriendlyByteBuf, ContraptionLodPayload> CODEC =
            StreamCodec.ofMember((payload, buffer) -> payload.write(buffer, true), buffer -> read(buffer, true, 1));

    public record Pose(int entityId, Vec3 origin, float x, float y, float z, float w, int light) {
        public Quaternionf rotation() {
            return new Quaternionf(x, y, z, w);
        }
    }

    @Override public Type<ContraptionLodPayload> type() {
        return TYPE;
    }

    /** Previous channel, whose clients require a coarse body even when they support bogeys. */
    record Coarse(ContraptionLodPayload payload) implements CustomPacketPayload {
        static final Type<Coarse> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "create/contraption_lod_bogeys"));
        static final StreamCodec<FriendlyByteBuf, Coarse> CODEC = StreamCodec.ofMember(
                (coarse, buffer) -> coarse.payload.write(buffer, true),
                buffer -> new Coarse(read(buffer, true, 2)));

        @Override public Type<Coarse> type() {
            return TYPE;
        }
    }

    /** Original body-only channel for clients and servers that have not updated together. */
    record Legacy(ContraptionLodPayload payload) implements CustomPacketPayload {
        static final Type<Legacy> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "create/contraption_lod"));
        static final StreamCodec<FriendlyByteBuf, Legacy> CODEC = StreamCodec.ofMember(
                (legacy, buffer) -> legacy.payload.write(buffer, false),
                buffer -> new Legacy(read(buffer, false, 2)));

        @Override public Type<Legacy> type() {
            return TYPE;
        }
    }

    private void write(FriendlyByteBuf buffer, boolean includeBogeys) {
        buffer.writeResourceLocation(dimension);
        buffer.writeUUID(entity);
        buffer.writeBoolean(pose != null);
        if (pose == null) return;
        buffer.writeVarInt(pose.entityId());
        buffer.writeDouble(pose.origin().x).writeDouble(pose.origin().y).writeDouble(pose.origin().z);
        buffer.writeFloat(pose.x()).writeFloat(pose.y()).writeFloat(pose.z()).writeFloat(pose.w());
        buffer.writeVarInt(pose.light());
        buffer.writeBoolean(mesh != null);
        if (mesh == null) return;
        buffer.writeByte(mesh.scale());
        buffer.writeVarInt(mesh.cells().size());
        for (ContraptionLodMesh.Cell cell : mesh.cells()) {
            buffer.writeBlockPos(cell.position());
            buffer.writeVarInt(cell.state());
        }
        if (!includeBogeys) return;
        buffer.writeVarInt(mesh.bogeys().size());
        for (ContraptionLodMesh.Bogey bogey : mesh.bogeys()) {
            buffer.writeBlockPos(bogey.position());
            buffer.writeVarInt(bogey.state());
            buffer.writeResourceLocation(bogey.style());
        }
    }

    private static ContraptionLodPayload read(FriendlyByteBuf buffer, boolean includeBogeys, int minScale) {
        ResourceLocation dimension = buffer.readResourceLocation();
        UUID entity = buffer.readUUID();
        if (!buffer.readBoolean()) return new ContraptionLodPayload(dimension, entity, null, null);
        int id = buffer.readVarInt();
        Vec3 origin = new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        Pose pose = new Pose(id, origin, buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                buffer.readVarInt());
        float norm = pose.rotation().lengthSquared();
        if (!Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z)
                || !Float.isFinite(norm) || Math.abs(norm - 1f) > .01f) throw new DecoderException("Invalid contraption lod pose");
        if (!buffer.readBoolean()) return new ContraptionLodPayload(dimension, entity, pose, null);
        int scale = buffer.readUnsignedByte();
        int count = buffer.readVarInt();
        if (scale < minScale || scale > ContraptionLodMesh.MAX_SCALE || Integer.bitCount(scale) != 1
                || count < (includeBogeys ? 0 : 1) || count > ContraptionLodMesh.MAX_CELLS) {
            throw new DecoderException("Invalid contraption lod mesh size");
        }
        List<ContraptionLodMesh.Cell> cells = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            BlockPos position = buffer.readBlockPos();
            int state = buffer.readVarInt();
            validateBlock(position, state);
            cells.add(new ContraptionLodMesh.Cell(position, state));
        }
        if (!includeBogeys) return new ContraptionLodPayload(dimension, entity, pose, new ContraptionLodMesh(scale, cells));
        int bogeyCount = buffer.readVarInt();
        if (bogeyCount < 0 || bogeyCount > ContraptionLodMesh.MAX_BOGEYS || count + bogeyCount == 0) {
            throw new DecoderException("Invalid contraption lod bogey count");
        }
        List<ContraptionLodMesh.Bogey> bogeys = new ArrayList<>(bogeyCount);
        for (int index = 0; index < bogeyCount; index++) {
            BlockPos position = buffer.readBlockPos();
            int state = buffer.readVarInt();
            validateBlock(position, state);
            bogeys.add(new ContraptionLodMesh.Bogey(position, state, buffer.readResourceLocation()));
        }
        return new ContraptionLodPayload(dimension, entity, pose, new ContraptionLodMesh(scale, cells, bogeys));
    }

    private static void validateBlock(BlockPos position, int state) {
        if (state < 0 || Math.abs(position.getX()) > 2048 || Math.abs(position.getY()) > 2048
                || Math.abs(position.getZ()) > 2048) {
            throw new DecoderException("Invalid contraption lod block");
        }
    }
}
