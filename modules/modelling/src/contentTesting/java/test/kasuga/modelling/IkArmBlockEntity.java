package test.kasuga.modelling;

import com.mojang.logging.LogUtils;
import lib.kasuga.rendering.models.mc.dynamic.ClientBlockModelLifetime;
import lib.kasuga.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import lib.kasuga.rendering.models.uml.dynamic.ModelInstance;
import lib.kasuga.rendering.models.uml.dynamic.SkeletonInstance;
import lib.kasuga.rendering.models.uml.dynamic.ik.IkSolveResult;
import lib.kasuga.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;


/**
 * Client-side IK arm host. The model is bound through {@link FsmAnimatedModel} (no state machine: the
 * block state is the only input). Every client tick it mirrors {@code pose}/{@code ik} into the IK
 * runtime as a persistent target, evaluates the pose, and announces the solve result to the player
 * one tick after a click.
 */
public class IkArmBlockEntity extends BlockEntity {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final BlockEntityTicker<IkArmBlockEntity> CLIENT_TICKER =
            (level, pos, state, be) -> {
                if (level.isClientSide() && ClientBlockModelLifetime.isLoadedHost(be, level)) {
                    be.clientTick(level, state);
                }
            };

    private final FsmAnimatedModel animated;
    private final String chain;

    private int lastPose = -1;
    private boolean lastIk;
    private boolean initialized;
    private int notifyDelay;
    private boolean warnedEnable;
    private boolean warnedTarget;
    private boolean lastEnableOk = true;
    private boolean lastTargetOk = true;

    public IkArmBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state,
                            @Nullable ResourceLocation model, String chain) {
        super(type, pos, state);
        this.chain = chain == null || chain.isBlank() ? "arm" : chain;
        this.animated = new FsmAnimatedModel(this, pos.asLong(), this::rootTransform,
                null, model, null, null, null);
    }

    private Transform rootTransform() {
        return new Transform()
                .translate(worldPosition.getX() + 0.5f, worldPosition.getY(), worldPosition.getZ() + 0.5f);
    }

    private void clientTick(Level level, BlockState state) {
        animated.tick(level, worldPosition);
        ModelInstance instance = animated.clientModel();
        if (instance == null) return;

        int poseIndex = state.getValue(IkArmBlock.POSE);
        boolean ikOn = state.getValue(IkArmBlock.IK);
        float originX = worldPosition.getX() + 0.5f;
        float originY = worldPosition.getY();
        float originZ = worldPosition.getZ() + 0.5f;

        SkeletonInstance skeleton = instance.getSkeletonInstance();
        lastEnableOk = skeleton.setIkEnabled(chain, ikOn);
        if (!lastEnableOk && !warnedEnable) {
            warnedEnable = true;
            LOGGER.warn("[ik_arm_demo] chain '{}' rejected setIkEnabled at {}", chain, worldPosition);
        }
        lastTargetOk = true;
        if (ikOn) {
            IkArmPoses.Pose pose = IkArmPoses.POSES.get(Math.max(0, Math.min(poseIndex, IkArmBlock.POSE_COUNT - 1)));
            lastTargetOk = skeleton.setIkTarget(chain, pose.targetAt(originX, originY, originZ));
            if (!lastTargetOk && !warnedTarget) {
                warnedTarget = true;
                LOGGER.warn("[ik_arm_demo] chain '{}' rejected IK target at {}", chain, worldPosition);
            }
        }
        skeleton.evaluatePoseTarget();

        if (initialized && (poseIndex != lastPose || ikOn != lastIk)) {
            notifyDelay = 2;
        }
        lastPose = poseIndex;
        lastIk = ikOn;
        initialized = true;

        if (notifyDelay > 0 && --notifyDelay == 0) {
            announce(poseIndex, ikOn, skeleton.ikResults().get(chain));
        }
    }

    private void announce(int poseIndex, boolean ikOn, @Nullable IkSolveResult result) {
        IkArmClientFeedback.announce(chain, poseIndex, ikOn, lastEnableOk, lastTargetOk, result);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) ClientBlockModelLifetime.watch(this, level, animated::onChunkUnloaded);
        animated.onLoad(level);
    }

    @Override
    public void onChunkUnloaded() {
        ClientBlockModelLifetime.forget(this, level);
        animated.onChunkUnloaded(level);
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        ClientBlockModelLifetime.forget(this, level);
        animated.onRemoved(level);
        super.setRemoved();
    }

    /** Exposed for tests/diagnostics: last tick's chain enable acceptance. */
    public boolean lastEnableAccepted() {
        return lastEnableOk;
    }

    /** Exposed for tests/diagnostics: last tick's target acceptance. */
    public boolean lastTargetAccepted() {
        return lastTargetOk;
    }

    /** Exposed for tests/diagnostics: the chain id this entity drives. */
    public String chainId() {
        return chain;
    }
}
