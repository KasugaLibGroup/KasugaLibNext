package cn.kycraft.lattice.registration.stages;

import cn.kycraft.lattice.registration.CreativeTabContentRegistration;
import net.neoforged.neoforge.registries.NewRegistryEvent;

/**
 * Typed marker for one point in the NeoForge registration lifecycle.
 *
 * <p>Stages are compared by identity. A constant's generic argument determines the payload type
 * delivered through {@link cn.kycraft.lattice.registration.core.RegisterContext#onStage}.</p>
 *
 * @param <T> the event or context payload delivered at this stage
 */
public class RegistrationStage<T> {
    /** Client menu-screen binding stage for {@link cn.kycraft.lattice.registration.minecraft.menu.MenuReg} entries. */
    public static final RegistrationStage<MenuScreenBindingStage> MENU_SCREEN_BINDING = new RegistrationStage<>();
    /** NeoForge capability registration stage. */
    public static final RegistrationStage<CapabilityRegistration> REGISTER_CAPABILITIES = new RegistrationStage<CapabilityRegistration>();
    /** Creative-tab item population stage. */
    public static final RegistrationStage<CreativeTabContentRegistration> CREATIVE_TAB_CONTENT_REGISTRATION = new RegistrationStage<>();
    /** Main registry entry registration stage, dispatched for every registry key. */
    public static RegistrationStage<RegisterStageContext> REGISTER_EVENT = new RegistrationStage<>();

    /** Common setup stage reserved for post-registration wiring. */
    public static RegistrationStage<RegisterStageContext> COMMON_SETUP = new RegistrationStage<>();

    /** Client model-baking completion stage. */
    public static RegistrationStage<BakingCompleteStage> BAKING_COMPLETE = new RegistrationStage<>();

    /** Network payload registration stage. */
    public static RegistrationStage<PayloadRegistrationStage> PAYLOAD_REGISTRATION = new RegistrationStage<>();

    /** Creation stage for custom {@code net.minecraft.core.Registry} instances. */
    public static RegistrationStage<NewRegistryEvent> NEW_REGISTRY = new RegistrationStage<>();

    /** Client-only fluid extension registration stage. */
    public static RegistrationStage<FluidClientExtensionsStage> REGISTER_CLIENT_EXTENSIONS = new RegistrationStage<>();

    @Override
    public boolean equals(Object obj) {
        return super.equals(obj);
    }
}
