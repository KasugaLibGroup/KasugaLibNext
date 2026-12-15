package cn.kycraft.lattice.test.registration.data_driven;

import cn.kycraft.lattice.registration.RegistryGroup;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaim;
import cn.kycraft.lattice.registration.data_driven.pipeline.RegistryClaimSnapshot;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RegistryClaimSnapshotTest {
    @Test
    void disabledRegistryGroupAndItsSubtreeDoNotReserveClaims() {
        RegistryGroup root = new RegistryGroup();
        RegistryGroup optional = new RegistryGroup().setParent(root);
        BlockReg<Block> hidden = new BlockReg<>(
                "hidden",
                ignored -> properties -> null
        ).setParent(optional);
        boolean[] enabled = {false};
        optional.dispatchWhen(() -> enabled[0]);

        assertEquals(Set.of(), RegistryClaimSnapshot.collect(root));

        enabled[0] = true;
        assertEquals(
                Set.of(new RegistryClaim.RegistryKey(
                        "minecraft:block",
                        ResourceLocation.fromNamespaceAndPath("minecraft", "hidden")
                )),
                RegistryClaimSnapshot.collect(root)
        );
    }
}
