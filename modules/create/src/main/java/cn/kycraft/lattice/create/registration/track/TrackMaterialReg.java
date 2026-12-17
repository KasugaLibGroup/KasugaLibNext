package cn.kycraft.lattice.create.registration.track;

import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackMaterialFactory;
import cn.kycraft.lattice.create.registration.CreateRegistrationEvent;
import cn.kycraft.lattice.create.registration.CreateRegistrationStages;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.core.ResourceLocationModifiers;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Registration for a Create {@link TrackMaterial}.
 *
 * <p>Configures the display name, particle, track type, sleeper and rail ingredients, model
 * descriptors and rail offset before the material is committed to Create's material registry.
 * Validation and commit run through the ordered Create registration pass.</p>
 */
public final class TrackMaterialReg extends Reg<TrackMaterialReg, TrackMaterial> {
    private final String name;
    private String langName;
    private Supplier<? extends TrackBlock> blockSupplier;
    private ResourceLocation particle;
    private TrackMaterial.TrackType trackType = TrackMaterial.TrackType.STANDARD;
    private ItemLike[] sleepers;
    private ItemLike[] rails;
    private boolean replaceable;
    private TrackModelDescriptor models = TrackModelDescriptor.defaultModels();
    private UnaryOperator<Vec3> railOffset = vector -> vector.scale(.965f);
    private TrackMaterial delegate;

    /** Creates a material registration with {@code name} as both path and display key. */
    public TrackMaterialReg(String name) {
        this.name = Objects.requireNonNull(name, "name");
        this.langName = name;
    }

    /** Sets the translation key used as the material's display name. */
    public TrackMaterialReg lang(String langName) {
        this.langName = Objects.requireNonNull(langName, "langName");
        return this;
    }

    /** Binds the block supplier that will use this material. */
    public TrackMaterialReg block(Supplier<? extends TrackBlock> blockSupplier) {
        this.blockSupplier = Objects.requireNonNull(blockSupplier, "blockSupplier");
        return this;
    }

    /** Binds a registered track block that uses this material. */
    public TrackMaterialReg block(TrackReg<?> track) {
        return block(track::getEntry);
    }

    /** Sets the particle resource emitted by the track. */
    public TrackMaterialReg particle(ResourceLocation particle) {
        this.particle = Objects.requireNonNull(particle, "particle");
        return this;
    }

    /** Sets a built-in Create track type. */
    public TrackMaterialReg trackType(TrackMaterial.TrackType trackType) {
        this.trackType = Objects.requireNonNull(trackType, "trackType");
        return this;
    }

    /** Sets a custom track type and block factory. */
    public TrackMaterialReg trackType(
            ResourceLocation id,
            TrackMaterial.TrackType.TrackBlockFactory factory
    ) {
        return trackType(new TrackMaterial.TrackType(id, factory));
    }

    /** Sets the sleeper ingredient stack displays used by the track model. */
    public TrackMaterialReg sleeper(ItemLike... sleepers) {
        this.sleepers = sleepers.clone();
        return this;
    }

    /** Sets the rail ingredient stack displays used by the track model. */
    public TrackMaterialReg rails(ItemLike... rails) {
        this.rails = rails.clone();
        return this;
    }

    /** Marks whether this material can replace the default material. */
    public TrackMaterialReg replaceable(boolean replaceable) {
        this.replaceable = replaceable;
        return this;
    }

    /** Restores the default Create track model set. */
    public TrackMaterialReg defaultModels() {
        this.models = TrackModelDescriptor.defaultModels();
        return this;
    }

    /** Uses the standard Create track model set. */
    public TrackMaterialReg standardModels() {
        this.models = TrackModelDescriptor.standardModels();
        return this;
    }

    /** Sets explicit tie and left/right segment models. */
    public TrackMaterialReg customModels(
            ResourceLocation tie,
            ResourceLocation leftSegment,
            ResourceLocation rightSegment
    ) {
        this.models = TrackModelDescriptor.custom(tie, leftSegment, rightSegment);
        return this;
    }

    /** Scales the rail model offset by {@code halfDistance}. */
    public TrackMaterialReg simpleTrackModelOffset(float halfDistance) {
        this.railOffset = vector -> vector.scale(halfDistance);
        return this;
    }

    /** Applies a custom rail-offset transform. */
    public TrackMaterialReg trackModelOffset(UnaryOperator<Vec3> railOffset) {
        this.railOffset = Objects.requireNonNull(railOffset, "railOffset");
        return this;
    }

    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(CreateRegistrationStages.PREPARE, event -> {
            ResourceLocation id = resolveId();
            event.submit(
                    CreateRegistrationEvent.Phase.TRACK_MATERIAL,
                    id,
                    this,
                    () -> validate(id),
                    () -> commit(event, id)
            );
        });
    }

    private void validate(ResourceLocation id) {
        if (delegate != null) {
            throw new IllegalStateException("Track material already committed: " + id);
        }
        if (blockSupplier == null) {
            throw new IllegalStateException("Track material " + id + " has no track block supplier");
        }
        if (particle == null) {
            throw new IllegalStateException("Track material " + id + " has no particle texture");
        }
        if (TrackMaterial.ALL.containsKey(id)) {
            throw new IllegalStateException("Track material ID is already registered: " + id);
        }
    }

    private void commit(CreateRegistrationEvent event, ResourceLocation id) {
        TrackMaterialFactory factory = TrackMaterialFactory.make(id)
                .lang(langName)
                .block(() -> () -> blockSupplier.get())
                .particle(particle)
                .trackType(trackType);
        if (sleepers != null) {
            factory.sleeper(sleepers);
        }
        if (rails != null) {
            factory.rails(rails);
        }
        event.clientBridge().configureTrackModels(factory, models);

        TrackMaterial material = factory.build();
        TrackMaterialMetadata metadata = new TrackMaterialMetadata(id, replaceable, railOffset);
        TrackMaterialMetadataIndex.put(material, metadata);
        delegate = material;
        event.clientBridge().trackMaterialCommitted(material, models);
    }

    private ResourceLocation resolveId() {
        ResourceLocation id = transform(
                ResourceLocationModifiers.ID,
                ResourceLocation.withDefaultNamespace(name)
        );
        return applyProperties(ResourceLocation.class, id);
    }

    @Override
    public TrackMaterial getEntry() {
        if (delegate == null) {
            throw new IllegalStateException("Track material has not been committed: " + name);
        }
        return delegate;
    }

    public String getName() {
        return name;
    }
}
