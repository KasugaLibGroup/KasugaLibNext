package test.lattice.modelling.demo.physics;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.models.mc.dynamic.physics.PhysicsCommands;
import net.minecraft.commands.Commands;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Development-only demo commands for deploying built-in test ragdolls.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class RagdollDemoCommands {

    public static final ResourceLocation DEFAULT_MODEL_RESOURCE = ResourceLocation
            .fromNamespaceAndPath("lattice", "models/pmx/test3.mmd.zip");
    public static final String DEFAULT_MODEL_NAME = "tda bunny miku 2.0.pmx";
    public static final ResourceLocation DEFAULT_CONFIG = ResourceLocation
            .fromNamespaceAndPath("lattice", "ragdolls/tda_bunny_miku.json");

    private RagdollDemoCommands() {}

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        // Register /lattice_ragdoll demo subcommand for development test convenience
        event.getDispatcher().register(Commands.literal("lattice_ragdoll")
                .then(Commands.literal("demo").executes(context ->
                        PhysicsCommands.deploy(context, DEFAULT_MODEL_RESOURCE, DEFAULT_MODEL_NAME, DEFAULT_CONFIG))));

        // Also register /lattice_demo ragdoll deploy
        event.getDispatcher().register(Commands.literal("lattice_demo")
                .then(Commands.literal("ragdoll")
                        .then(Commands.literal("deploy").executes(context ->
                                PhysicsCommands.deploy(context, DEFAULT_MODEL_RESOURCE, DEFAULT_MODEL_NAME, DEFAULT_CONFIG)))));
    }
}
