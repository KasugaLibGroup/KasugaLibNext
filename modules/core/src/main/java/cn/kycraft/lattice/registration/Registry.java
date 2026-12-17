package cn.kycraft.lattice.registration;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.registration.core.RegisterContextRegistry;
import cn.kycraft.lattice.registration.core.ResourceLocationModifiers;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.IEventBus;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Root registration tree for one mod.
 *
 * <p>A registry installs the mod-id namespace modifier, attaches itself to the common and/or
 * client registration dispatch pipelines and owns a small class-keyed attachment map that lets
 * subsystems share per-mod state without introducing global statics.</p>
 */
public final class Registry extends RegistryGroup {

    private final String modId;
    private final Map<Class<?>, Object> attachments = new ConcurrentHashMap<>();

    /**
     * Creates a root registry for {@code modId}.
     *
     * @param modId the owning mod's id
     */
    public Registry(String modId){
        this.modId = modId;
        this.configure(ResourceLocationModifiers.withNamespace(modId));
    }

    /**
     * Returns the mod id that owns this registry.
     *
     * @return the mod id
     */
    public String getModId() {
        return modId;
    }

    /**
     * Returns a typed attachment, creating it once with {@code factory} if absent.
     *
     * @param type the attachment key
     * @param factory the lazy factory used on the first access
     * @param <T> the attachment type
     * @return the attached instance
     */
    public <T> T getOrCreateAttachment(Class<T> type, Supplier<? extends T> factory) {
        return type.cast(attachments.computeIfAbsent(type, ignored -> factory.get()));
    }

    /**
     * Looks up an optional attachment without creating it.
     *
     * @param type the attachment key
     * @param <T> the attachment type
     * @return the attached value, if present
     */
    public <T> Optional<T> getAttachment(Class<T> type) {
        return Optional.ofNullable(type.cast(attachments.get(type)));
    }

    /**
     * Stores or replaces an attachment for this registry.
     *
     * @param type the attachment key
     * @param value the value to store
     * @param <T> the attachment type
     */
    public <T> void setAttachment(Class<T> type, T value) {
        attachments.put(type, type.cast(value));
    }

    /**
     * Removes an attachment.
     *
     * @param type the attachment key to remove
     */
    public void removeAttachment(Class<?> type) {
        attachments.remove(type);
    }

    /**
     * Registers this tree on the common registration pipeline once Lattice is running.
     *
     * @param modEventBus the mod event bus
     */
    public void register(IEventBus modEventBus) {
        Lattice.afterRunning(modEventBus, ()->{
            Lattice.getBean(RegisterContextRegistry.class).configure(RegisterContextRegistry.Side.COMMON, this, modEventBus);
        });
    }

    /**
     * Registers this tree on the client-only pipeline once Lattice is running.
     *
     * <p>Call this only on the physical client; annotate the caller with {@code @OnlyIn(Dist.CLIENT)}
     * or guard it with {@code FMLEnvironment.dist == Dist.CLIENT}.</p>
     *
     * @param modEventBus the mod event bus
     */
    @OnlyIn(Dist.CLIENT)
    public void registerClient(IEventBus modEventBus) {
        Lattice.afterRunning(modEventBus, ()-> {
            Lattice.getBean(RegisterContextRegistry.class).configure(RegisterContextRegistry.Side.CLIENT, this, modEventBus);
        });
    }
}
