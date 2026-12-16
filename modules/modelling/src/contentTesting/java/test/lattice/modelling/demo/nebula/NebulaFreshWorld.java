package test.lattice.modelling.demo.nebula;

import cn.kycraft.lattice.Lattice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Uses an isolated fixture so changing dev mods cannot stall a hidden client on a legacy-save dialog. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class NebulaFreshWorld {
    private static final boolean ENABLED = Boolean.getBoolean("lattice.nebula.freshWorld");
    private static boolean requested;

    private NebulaFreshWorld() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || requested) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getOverlay() != null || !(minecraft.screen instanceof TitleScreen title)) return;
        requested = true;
        String world = "nebula-stage-" + Long.toString(System.currentTimeMillis(), 36);
        LevelSettings settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                true, new GameRules(), WorldDataConfiguration.DEFAULT);
        minecraft.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(1701, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), title);
    }
}
