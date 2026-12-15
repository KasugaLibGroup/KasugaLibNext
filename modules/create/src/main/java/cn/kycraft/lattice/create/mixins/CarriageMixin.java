package cn.kycraft.lattice.create.mixins;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import cn.kycraft.lattice.create.CreateConfig;
import cn.kycraft.lattice.create.content.train.CarriageAccess;
import cn.kycraft.lattice.create.content.train.event.CarriageLoadEvent;
import cn.kycraft.lattice.create.content.train.event.CarriageSaveEvent;
import cn.kycraft.lattice.create.content.train.event.ModifyCarriagePostureEvent;
import net.createmod.catnip.animation.LerpedFloat;
import net.createmod.catnip.math.AngleHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Stores and persists the extra interior bogeys of a multi-bogey carriage.
 *
 * <p>{@link #ksg$redundantBogeys} and {@link #ksg$redundantBogeyPositions} are index-aligned and
 * filled during station assembly. {@code write} appends them as {@code LatticeRedundantBogeys}: a
 * list of {@code {BogeyData, Position}} tuples where {@code BogeyData} is a full
 * {@code CarriageBogey#write} tag (type, travelling points, orientation and style data), so
 * {@code read} can rebuild each bogey exactly with the same graph and dimension palette as the
 * vanilla bogey entries. This NBT path is only used on world save/load; client sync goes through
 * {@code CarriageExtraBogeySync}.
 */
@Mixin(value = Carriage.class, remap = false)
public class CarriageMixin implements CarriageAccess {

    @Shadow
    CompoundTag serialisedEntity;

    @Override
    public CompoundTag lattice$getSavedEntity() {
        return serialisedEntity;
    }

    /*
     * These fields deliberately have no initialisers: Mixin merges field initialisers into the
     * target constructor by line-number range, and a multi-line initialiser added here made it
     * drop the earlier ones (the lists stayed null after construction). The lazy accessors below
     * are independent of initialiser merging.
     */

    /** Interior bogeys in track order; index-aligned with {@link #ksg$redundantBogeyPositions}. */
    @Unique
    private List<CarriageBogey> ksg$redundantBogeys;

    /** Carriage-local positions of {@link #ksg$redundantBogeys}; same index means same bogey. */
    @Unique
    private List<BlockPos> ksg$redundantBogeyPositions;

    /**
     * Server-authoritative vertical offset. A plain value: the server updates it once per tick and
     * never interpolates. Lives on the carriage rather than the entity so every per-dimension
     * entity of the carriage shares it and it survives world saves.
     */
    @Unique
    private float ksg$yOffset;

    /**
     * Client-side smoothed offset. Null until the first sync on the client; it eases towards the
     * last synced server value instead of snapping to it.
     */
    @Unique
    private LerpedFloat ksg$clientYOffset;

    /** Units per tick the client offset may move towards the synced value. */
    @Unique
    private static final float KSG_Y_OFFSET_CHASE_SPEED = 0.5f;

    @Unique
    private List<CarriageBogey> ksg$redundantBogeys() {
        if (ksg$redundantBogeys == null)
            ksg$redundantBogeys = new ArrayList<>();
        return ksg$redundantBogeys;
    }

    @Unique
    private List<BlockPos> ksg$redundantBogeyPositions() {
        if (ksg$redundantBogeyPositions == null)
            ksg$redundantBogeyPositions = new ArrayList<>();
        return ksg$redundantBogeyPositions;
    }

    @Unique
    private LerpedFloat ksg$clientYOffset() {
        if (ksg$clientYOffset == null) {
            ksg$clientYOffset = LerpedFloat.linear();
            ksg$clientYOffset.startWithValue(ksg$yOffset);
        }
        return ksg$clientYOffset;
    }

    @Override
    public void lattice$addRedundantBogeys(Collection<CarriageBogey> bogeys) {
        ksg$redundantBogeys().addAll(bogeys);
    }

    @Override
    public List<CarriageBogey> lattice$getRedundantBogeys() {
        return ksg$redundantBogeys();
    }

    @Override
    public void lattice$addRedundantBogeyPositions(Collection<BlockPos> positions) {
        ksg$redundantBogeyPositions().addAll(positions);
    }

    @Override
    public List<BlockPos> lattice$getRedundantBogeyPositions() {
        return ksg$redundantBogeyPositions();
    }

    @Override
    public float lattice$getYOffset() {
        return ksg$clientYOffset == null ? ksg$yOffset : ksg$clientYOffset.getValue();
    }

    @Override
    public float lattice$getInterpolatedYOffset(float partialTicks) {
        return ksg$clientYOffset == null ? ksg$yOffset : ksg$clientYOffset.getValue(partialTicks);
    }

    @Override
    public void lattice$restoreYOffset(float value) {
        double max = CreateConfig.maxCarriageYOffset();
        ksg$yOffset = (float) Mth.clamp(value, -max, max);
        if (ksg$clientYOffset != null)
            ksg$clientYOffset.startWithValue(ksg$yOffset);
    }

    @Override
    public void lattice$applySyncedYOffset(float value) {
        ksg$clientYOffset().chase(value, KSG_Y_OFFSET_CHASE_SPEED, LerpedFloat.Chaser.LINEAR);
    }

    @Override
    public void lattice$tickYOffsetInterpolation() {
        if (ksg$clientYOffset != null)
            ksg$clientYOffset.tickChaser();
    }

    /**
     * Recomputes the carriage's vertical offset once per server tick; the entity mirrors it into
     * its synced data elsewhere. The value comes from {@link ModifyCarriagePostureEvent}: listeners
     * set the posture, and the result is clamped to {@code maxCarriageYOffset} before use. The
     * client copy is driven by the sync instead, so this deliberately ignores the client-side runs
     * of {@code manageEntities}. When the config switch is off the value is forced to 0, which
     * makes every consumer below a no-op on both sides.
     */
    @Inject(method = "manageEntities", at = @At("TAIL"))
    private void lattice$tickYOffset(Level level, CallbackInfo ci) {
        if (level.isClientSide())
            return;
        if (!CreateConfig.isCarriageYOffestEnabled()) {
            ksg$yOffset = 0;
            return;
        }

        ModifyCarriagePostureEvent event =
                new ModifyCarriagePostureEvent(level, (Carriage) (Object) this);
        NeoForge.EVENT_BUS.post(event);
        double max = CreateConfig.maxCarriageYOffset();
        ksg$yOffset = (float) Mth.clamp(event.getYOffset(), -max, max);
    }

    /**
     * Server-side derail guard. The interior bogeys' curve offset is clamped to
     * {@code maxBogeyOffset} for rendering; when the track between the two real bogeys would need
     * more than that, the carriage can no longer follow the rails and the train derails.
     *
     * <p>The required offset peaks in the middle of the chord, so evaluating the sagitta at the
     * midpoint covers every interior bogey regardless of where it sits. The end headings are taken
     * from the bogeys' own travelling points, exactly like vanilla {@code updateAngles} derives
     * them; the client-side yaw {@code LerpedFloat}s are not populated on the server.
     */
    @Inject(method = "manageEntities", at = @At("TAIL"))
    private void lattice$checkBogeyOffsetOverflow(Level level, CallbackInfo ci) {
        if (level.isClientSide())
            return;
        if (!CreateConfig.isMultiBogeyCarriageEnabled() || !CreateConfig.derailedOnBogeyOffsetEnabled())
            return;
        if (ksg$redundantBogeys().isEmpty())
            return;

        Carriage carriage = (Carriage) (Object) this;
        Train train = carriage.train;
        if (train == null || train.derailed)
            return;
        TrackGraph graph = train.graph;
        CarriageBogey trailing = carriage.bogeys.getSecond();
        if (graph == null || trailing == null)
            return;

        CarriageBogey leading = carriage.bogeys.getFirst();
        TravellingPoint leadingFront = leading.leading();
        TravellingPoint leadingRear = leading.trailing();
        TravellingPoint trailingFront = trailing.leading();
        TravellingPoint trailingRear = trailing.trailing();
        if (leadingFront.edge == null || leadingRear.edge == null
                || trailingFront.edge == null || trailingRear.edge == null)
            return;

        double yawDelta = Mth.wrapDegrees(lattice$trackYaw(graph, leadingFront, leadingRear)
                - lattice$trackYaw(graph, trailingFront, trailingRear));
        if (Math.abs(yawDelta) < 1.0e-3)
            return;

        double halfAngle = Math.toRadians(Math.abs(yawDelta)) / 2;
        double spacing = Math.max(1, carriage.bogeySpacing);
        double radius = spacing / (2 * Math.sin(halfAngle));
        double sagitta = radius * (1 - Math.cos(halfAngle));
        if (sagitta <= CreateConfig.maxBogeyOffset())
            return;

        // Same procedure as Create's high-stress derailment.
        train.speed = 0;
        train.navigation.cancelNavigation();
        train.runtime.tick(level);
        train.derailed = true;
        train.status.highStress();
    }

    /** Yaw of a real bogey, in the same convention vanilla {@code updateAngles} stores it in. */
    @Unique
    private static double lattice$trackYaw(TrackGraph graph, TravellingPoint front, TravellingPoint rear) {
        Vec3 frontPos = front.getPosition(graph);
        Vec3 rearPos = rear.getPosition(graph);
        double diffX = frontPos.x - rearPos.x;
        double diffZ = frontPos.z - rearPos.z;
        return -(AngleHelper.deg(Math.atan2(diffZ, diffX)) + 90);
    }

    @Inject(method = "write", at = @At("RETURN"))
    private void lattice$write(DimensionPalette dimensions, HolderLookup.Provider registries,
                                             CallbackInfoReturnable<CompoundTag> cir) {
        NeoForge.EVENT_BUS.post(new CarriageSaveEvent((Carriage) (Object) this, dimensions, registries, cir.getReturnValue()));
    }

    @Inject(method = "read", at = @At("RETURN"))
    private static void lattice$read(CompoundTag tag, HolderLookup.Provider registries,
                                                   TrackGraph graph, DimensionPalette dimensions,
                                                   CallbackInfoReturnable<Carriage> cir) {
        NeoForge.EVENT_BUS.post(new CarriageLoadEvent(cir.getReturnValue(), registries, tag, dimensions, graph));
    }
}
