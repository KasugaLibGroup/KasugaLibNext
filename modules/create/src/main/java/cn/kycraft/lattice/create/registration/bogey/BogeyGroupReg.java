package cn.kycraft.lattice.create.registration.bogey;

import com.simibubi.create.AllBogeyStyles;
import com.simibubi.create.content.trains.bogey.BogeyStyle;
import cn.kycraft.lattice.create.registration.CreateRegistrationEvent;
import cn.kycraft.lattice.create.registration.CreateRegistrationStages;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.core.ResourceLocationModifiers;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Registration for a Create bogey style group.
 *
 * <p>A style owns a cycle group id, display metadata, particles, sound and a list of
 * {@link BogeySizeReg} / {@link BogeyBlockReg} / renderer triples. Validation runs before any
 * commit so duplicate sizes, unregistered dependencies and mismatched block sizes fail with a
 * precise error.</p>
 */
public final class BogeyGroupReg extends Reg<BogeyGroupReg, BogeyStyle> {
    private final String name;
    private final String cycleGroup;
    private final List<SizeDescriptor> sizes = new ArrayList<>();
    private Component displayName;
    private Supplier<SoundEvent> soundEvent;
    private ParticleOptions contactParticle;
    private ParticleOptions smokeParticle;
    private CompoundTag defaultData;
    private BogeyStyle delegate;
    private Consumer<BogeyStyle> onCommitted = style -> {
    };

    /** Creates a style registration for {@code name} within {@code cycleGroup}. */
    public BogeyGroupReg(String name, String cycleGroup) {
        this.name = Objects.requireNonNull(name, "name");
        this.cycleGroup = Objects.requireNonNull(cycleGroup, "cycleGroup");
    }

    /** Sets the displayed style name. */
    public BogeyGroupReg displayName(Component displayName) {
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        return this;
    }

    /** Sets the translation key used as the displayed style name. */
    public BogeyGroupReg translationKey(String translationKey) {
        return displayName(Component.translatable(translationKey));
    }

    /** Sets the sound played by this bogey style. */
    public BogeyGroupReg sound(Supplier<SoundEvent> soundEvent) {
        this.soundEvent = Objects.requireNonNull(soundEvent, "soundEvent");
        return this;
    }

    /** Sets the contact particle emitted by this style. */
    public BogeyGroupReg contactParticle(ParticleOptions contactParticle) {
        this.contactParticle = Objects.requireNonNull(contactParticle, "contactParticle");
        return this;
    }

    /** Sets the smoke particle emitted by this style. */
    public BogeyGroupReg smokeParticle(ParticleOptions smokeParticle) {
        this.smokeParticle = Objects.requireNonNull(smokeParticle, "smokeParticle");
        return this;
    }

    /** Sets the default serialized data attached to new bogeys of this style. */
    public BogeyGroupReg defaultData(CompoundTag defaultData) {
        this.defaultData = Objects.requireNonNull(defaultData, "defaultData").copy();
        return this;
    }

    /** Adds a size, block and renderer triple to this style. */
    public BogeyGroupReg bogey(
            BogeySizeReg size,
            BogeyBlockReg<?> block,
            BogeyRendererHandle rendererHandle
    ) {
        sizes.add(new SizeDescriptor(
                Objects.requireNonNull(size, "size"),
                Objects.requireNonNull(block, "block"),
                Objects.requireNonNull(rendererHandle, "rendererHandle")
        ));
        return this;
    }

    /**
     * Runs once, after this style has been committed to {@code AllBogeyStyles}.
     *
     * <p>The style id and its sizes only exist at that point, so any work that needs the real
     * {@link BogeyStyle} (model mappings for an external render pipeline, metadata, diagnostics)
     * must be registered here rather than in the caller's {@code register} method.
     *
     * @param callback the action to run with the committed style
     * @return this registration, for chaining
     */
    public BogeyGroupReg onCommitted(Consumer<BogeyStyle> callback) {
        this.onCommitted = Objects.requireNonNull(callback, "callback");
        return this;
    }

    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(CreateRegistrationStages.PREPARE, event -> {
            ResourceLocation id = resolveId(name);
            ResourceLocation cycleId = resolveId(cycleGroup);
            event.submit(
                    CreateRegistrationEvent.Phase.BOGEY_STYLE,
                    id,
                    this,
                    () -> validate(event, id),
                    () -> commit(event, id, cycleId)
            );
        });
    }

    private void validate(CreateRegistrationEvent event, ResourceLocation id) {
        if (delegate != null) {
            throw new IllegalStateException("Bogey style already committed: " + id);
        }
        if (sizes.isEmpty()) {
            throw new IllegalStateException("Bogey style has no sizes: " + id);
        }
        if (AllBogeyStyles.BOGEY_STYLES.containsKey(id)) {
            throw new IllegalStateException("Bogey style ID is already registered: " + id);
        }
        HashSet<ResourceLocation> configuredSizes = new HashSet<>();
        for (SizeDescriptor descriptor : sizes) {
            ResourceLocation sizeId = descriptor.size().resolveId();
            if (!configuredSizes.add(sizeId)) {
                throw new IllegalStateException("Bogey style " + id + " configures size twice: " + sizeId);
            }
            if (!descriptor.size().isCommitted()
                    && !event.contains(CreateRegistrationEvent.Phase.BOGEY_SIZE, sizeId, descriptor.size())) {
                throw new IllegalStateException("Bogey style " + id + " refers to an unregistered size: " + sizeId);
            }
            if (descriptor.block().getSizeReg() != descriptor.size()) {
                throw new IllegalStateException("Bogey style " + id + " binds a block to the wrong size");
            }
            ResourceLocation blockId = descriptor.block().resolveId();
            if (!descriptor.block().isRegistered()
                    && !event.contains(CreateRegistrationEvent.Phase.BOGEY_BLOCK, blockId, descriptor.block())) {
                throw new IllegalStateException("Bogey style " + id + " refers to an unregistered block: " + blockId);
            }
            event.clientBridge().validateBogeyRenderer(descriptor.rendererHandle());
        }
    }

    private void commit(CreateRegistrationEvent event, ResourceLocation id, ResourceLocation cycleId) {
        BogeyStyle.Builder builder = new BogeyStyle.Builder(id, cycleId);
        if (displayName != null) {
            builder.displayName(displayName);
        }
        if (soundEvent != null) {
            builder.soundEvent(soundEvent);
        }
        if (contactParticle != null) {
            builder.contactParticle(contactParticle);
        }
        if (smokeParticle != null) {
            builder.smokeParticle(smokeParticle);
        }
        if (defaultData != null) {
            builder.defaultData(defaultData.copy());
        }
        for (SizeDescriptor descriptor : sizes) {
            event.clientBridge().addBogeySize(
                    builder,
                    descriptor.size().getEntry(),
                    descriptor.block()::getEntry,
                    descriptor.rendererHandle()
            );
        }

        BogeyStyle style = builder.build();
        BogeyMetadataIndex.put(style, new BogeyMetadataIndex.StyleMetadata(id, cycleId));
        delegate = style;
        onCommitted.accept(style);
    }

    private ResourceLocation resolveId(String path) {
        ResourceLocation id = transform(
                ResourceLocationModifiers.ID,
                ResourceLocation.withDefaultNamespace(path)
        );
        return applyProperties(ResourceLocation.class, id);
    }

    @Override
    public BogeyStyle getEntry() {
        if (delegate == null) {
            throw new IllegalStateException("Bogey style has not been committed: " + name);
        }
        return delegate;
    }

    private record SizeDescriptor(
            BogeySizeReg size,
            BogeyBlockReg<?> block,
            BogeyRendererHandle rendererHandle
    ) {
    }
}
