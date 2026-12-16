package test.lattice.modelling;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.rendering.models.mc.dynamic.ClientBlockModelLifetime;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.StateMachine;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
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
 * IK arm host. The model and its data-driven state machine are bound through {@link FsmAnimatedModel}.
 * The server drives the authoritative machine from the block's {@code pose} property: adjacent changes fire
 * the {@code next} trigger (1 s linear cross-fade of the {@code arm_goal} bone), non-adjacent jumps align
 * silently. The client puppet receives sync and publishes the interpolated FSM pose to the model, where the
 * BONE IK target ({@code arm_goal}) follows it every frame.
 */
public class IkArmBlockEntity extends BlockEntity {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String LAYER_ID = "arm";

    public static final BlockEntityTicker<IkArmBlockEntity> TICKER =
            (level, pos, state, be) -> {
                if (!level.isClientSide()) {
                    be.serverTick(level, state);
                } else if (ClientBlockModelLifetime.isLoadedHost(be, level)) {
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
    private boolean lastEnableOk = true;
    private boolean lastTargetOk = true;
    @Nullable
    private StateMachine<?> lastMachine;

    public IkArmBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state,
                            @Nullable ResourceLocation model, String chain, @Nullable Id stateMachineId) {
        super(type, pos, state);
        this.chain = chain == null || chain.isBlank() ? "arm" : chain;
        this.animated = new FsmAnimatedModel(this, pos.asLong(), this::rootTransform,
                stateMachineId, model, null, null, null);
    }

    private Transform rootTransform() {
        return new Transform()
                .translate(worldPosition.getX() + 0.5f, worldPosition.getY(), worldPosition.getZ() + 0.5f);
    }

    private static String stateIdFor(int poseIndex) {
        return "p" + Math.max(0, Math.min(poseIndex, IkArmBlock.POSE_COUNT - 1));
    }

    @Nullable
    private static String nextStateId(@Nullable String activeId) {
        if (activeId == null || !activeId.startsWith("p")) {
            return null;
        }
        int index;
        try {
            index = Integer.parseInt(activeId.substring(1));
        } catch (NumberFormatException ignored) {
            return null;
        }
        if (index < 0 || index >= IkArmBlock.POSE_COUNT) {
            return null;
        }
        return stateIdFor((index + 1) % IkArmBlock.POSE_COUNT);
    }

    private void serverTick(Level level, BlockState state) {
        StateMachine<?> machine = animated.machine(level);
        if (machine != null) {
            String targetStateId = stateIdFor(state.getValue(IkArmBlock.POSE));
            if (machine != lastMachine) {
                lastMachine = machine;
                if (!targetStateId.equals(machine.activeStateId(LAYER_ID))) {
                    machine.goTo(LAYER_ID, targetStateId);
                }
            } else if (machine.activeTransition(LAYER_ID) == null) {
                String active = machine.activeStateId(LAYER_ID);
                if (!targetStateId.equals(active)) {
                    if (targetStateId.equals(nextStateId(active))) {
                        machine.trigger(IkArmDemoFactories.NEXT);
                    } else {
                        machine.goTo(LAYER_ID, targetStateId);
                    }
                }
            }
        }
        animated.tick(level, worldPosition);
    }

    private void clientTick(Level level, BlockState state) {
        animated.tick(level, worldPosition);
        ModelInstance instance = animated.clientModel();
        if (instance == null) return;

        int poseIndex = state.getValue(IkArmBlock.POSE);
        boolean ikOn = state.getValue(IkArmBlock.IK);

        SkeletonInstance skeleton = instance.getSkeletonInstance();
        lastEnableOk = skeleton.setIkEnabled(chain, ikOn);
        if (!lastEnableOk && !warnedEnable) {
            warnedEnable = true;
            LOGGER.warn("[ik_arm_demo] chain '{}' rejected setIkEnabled at {}", chain, worldPosition);
        }
        // The IK target comes from the model's BONE target (arm_goal), whose pose is driven by the FSM.
        lastTargetOk = true;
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

    /** Exposed for tests/diagnostics: last tick's target acceptance (BONE target never rejects). */
    public boolean lastTargetAccepted() {
        return lastTargetOk;
    }

    /** Exposed for tests/diagnostics: the chain id this entity drives. */
    public String chainId() {
        return chain;
    }
}
