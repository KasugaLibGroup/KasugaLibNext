package cn.kycraft.lattice.testkit.internal;

import cn.kycraft.lattice.testkit.report.ReportModels;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.Pack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

import java.util.Comparator;
import java.util.List;

/** Captures game-owned environment values on the client thread before the runner starts. */
public final class RuntimeEnvironmentMetadata {
    private RuntimeEnvironmentMetadata() {}

    public static ReportModels.Environment capture(Minecraft client) {
        List<ReportModels.ModInfo> mods;
        try {
            mods = ModList.get().getMods().stream()
                    .map(RuntimeEnvironmentMetadata::modInfo)
                    .sorted(Comparator.comparing(ReportModels.ModInfo::id))
                    .toList();
        } catch (Throwable unavailable) {
            mods = List.of();
        }
        String neoforge = mods.stream().filter(mod -> mod.id().equals("neoforge"))
                .map(ReportModels.ModInfo::version).findFirst().orElse(null);
        List<ReportModels.PackInfo> packs = List.of();
        if (client != null) {
            try {
                packs = client.getResourcePackRepository().getSelectedPacks().stream()
                        .map(RuntimeEnvironmentMetadata::packInfo)
                        .sorted(Comparator.comparing(ReportModels.PackInfo::id))
                        .toList();
            } catch (Throwable unavailable) {
                packs = List.of();
            }
        }
        String minecraftVersion;
        try { minecraftVersion = SharedConstants.getCurrentVersion().getName(); }
        catch (Throwable unavailable) { minecraftVersion = "1.21.1"; }
        return new ReportModels.Environment(System.getProperty("os.name", "unknown"),
                System.getProperty("os.arch", "unknown"), System.getProperty("java.version", "unknown"),
                minecraftVersion, neoforge, mods, packs);
    }

    private static ReportModels.ModInfo modInfo(IModInfo mod) {
        return new ReportModels.ModInfo(mod.getModId(), mod.getVersion().toString(), null);
    }

    private static ReportModels.PackInfo packInfo(Pack pack) {
        // Minecraft resource-pack metadata has no standardized version or content digest field.
        return new ReportModels.PackInfo(pack.getId(), "unspecified", null);
    }
}
