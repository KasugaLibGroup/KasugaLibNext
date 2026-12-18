package cn.kycraft.lattice.create.content.train.device.sync;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** The client has lost the baseline for one subscribed device. */
public record TrainDeviceResyncRequest(UUID trainId, ResourceLocation systemId) implements CustomPacketPayload {
    public static final Type<TrainDeviceResyncRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("lattice", "train_device_resync"));
    public static final StreamCodec<FriendlyByteBuf, TrainDeviceResyncRequest> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, TrainDeviceResyncRequest::trainId,
            ResourceLocation.STREAM_CODEC, TrainDeviceResyncRequest::systemId,
            TrainDeviceResyncRequest::new);

    public static void handle(TrainDeviceResyncRequest request, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            context.enqueueWork(() -> TrainDeviceSyncManager.get().requestFull(player, request));
        }
    }

    @Override
    public Type<TrainDeviceResyncRequest> type() {
        return TYPE;
    }
}
