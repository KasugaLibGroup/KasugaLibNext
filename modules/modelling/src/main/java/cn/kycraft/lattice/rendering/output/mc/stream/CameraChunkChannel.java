package cn.kycraft.lattice.rendering.output.mc.stream;

import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.registration.minecraft.payload.PayloadReg;
import cn.kycraft.lattice.registration.minecraft.payload.PayloadStage;

public final class CameraChunkChannel {
    public static final PayloadReg<CameraChunkRequest> REQUEST = new PayloadReg<>("camera/chunk_request", CameraChunkRequest.CODEC)
            .stage(PayloadStage.PLAY).version("1")
            .server(() -> (p, c) -> c.enqueueWork(() -> CameraChunkServer.request((net.minecraft.server.level.ServerPlayer) c.player(), p)))
            .setParent(LatticeApplication.REGISTRY);
    public static final PayloadReg<CameraChunkFragment> CHUNK = new PayloadReg<>("camera/chunk", CameraChunkFragment.CODEC)
            .stage(PayloadStage.PLAY).version("1")
            .client(() -> (p, c) -> c.enqueueWork(() -> CameraChunkClient.receive(p)))
            .setParent(LatticeApplication.REGISTRY);
    public static final PayloadReg<CameraEntityPayload> ENTITY = new PayloadReg<>("camera/entity", CameraEntityPayload.CODEC)
            .stage(PayloadStage.PLAY).version("1")
            .client(() -> (p, c) -> c.enqueueWork(() -> CameraChunkClient.receiveEntity(p)))
            .setParent(LatticeApplication.REGISTRY);
    private CameraChunkChannel() {}
}
