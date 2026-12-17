package cn.kycraft.lattice.registration.minecraft.common;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.core.ResourceLocationModifiers;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Base registration for Minecraft/NeoForge registry entries created during {@code RegisterEvent}.
 *
 * <p>The public holder is available immediately as a {@link DeferredFillHolder}, which allows
 * children to capture a stable holder before the registry event fires. At
 * {@link RegistrationStage#REGISTER_EVENT} the id is resolved through inherited
 * {@link ResourceLocationModifiers}, the value is constructed, the holder is filled and the
 * entry is registered with the event.</p>
 *
 * @param <S> the concrete registration type
 * @param <R> the registry entry's base type
 * @param <T> the concrete registered type
 */
public abstract class MinecraftDeferRegistryReg<S extends Reg<S, T>, R, T extends R> extends Reg<S, T> {
    private static Logger LOGGER = LogUtils.getLogger();
    private final String name;
    private final ResourceKey<Registry<R>> entryKey;
    protected T value;

    protected Holder<R> holder = new DeferredFillHolder<>();
    private ResourceLocation resourceLocation;
    private final List<Consumer<? super T>> registeredCallbacks = new ArrayList<>();

    protected MinecraftDeferRegistryReg(String name, ResourceKey<Registry<R>> entryKey) {
        this.name = name;
        this.entryKey = entryKey;
    }

    /**
     * Resolves the id, constructs the entry and registers it when the matching registry event fires.
     */
    @Override
    public void register(RegisterContext<?> context) {
        context.onStage(RegistrationStage.REGISTER_EVENT, (ctx)-> {
            if (ctx.getRegistryKey() != entryKey) return;

            ResourceLocation id = resolveId();

            this.resourceLocation = id;

            LOGGER.info("Posting deferred registry entry: {} to {}", id, entryKey.location());
            value = this.createObject(id);
            Holder<R> localHolder = DeferredHolder.create(entryKey, id);
            if(this.holder instanceof DeferredFillHolder<R> dfh) {
                dfh.setValue(localHolder);
            }
            this.holder = localHolder;
            ctx.register(entryKey, id, ()->value);
            registeredCallbacks.forEach(callback -> callback.accept(value));
        });
    }

    /**
     * Runs {@code callback} immediately after the entry is constructed during registration.
     *
     * @param callback the action receiving the created value
     * @return this registration for chaining
     */
    public S onRegistered(Consumer<? super T> callback) {
        registeredCallbacks.add(callback);
        return self();
    }

    /**
     * Constructs the concrete object for the resolved id.
     *
     * @param id the final resource location
     * @return the constructed value
     */
    protected abstract T createObject(ResourceLocation id);

    /**
     * Returns the registered value.
     *
     * @throws IllegalStateException if registration has not completed yet
     */
    @Override
    public T getEntry() {
        if(this.value == null) {
            throw new IllegalStateException("Registry item not present:" + name);
        }
        return this.value;
    }

    /** Returns the authored registration name without its namespace. */
    public String getName() {
        return name;
    }

    /** Returns the holder, which becomes a real deferred holder after registration. */
    public Holder<R> getHolder() {
        return holder;
    }

    /** Returns the string form of the target registry key. */
    public String getRegistryKey() {
        return entryKey.location().toString();
    }

    /** Returns the resolved id after registration, or {@code null} before registration. */
    public ResourceLocation getResourceLocation() {
        return resourceLocation;
    }

    /** Resolves this entry's id through inherited namespace modifiers and id transforms. */
    public ResourceLocation resolveId() {
        ResourceLocation id = transform(
                ResourceLocationModifiers.ID,
                ResourceLocation.fromNamespaceAndPath("minecraft", name)
        );
        return applyProperties(ResourceLocation.class, id);
    }
}
