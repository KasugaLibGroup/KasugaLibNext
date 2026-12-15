package cn.kycraft.lattice.test.registration.minecraft.block;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.LatticeRegistry;
import cn.kycraft.lattice.registration.Registry;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block.BlockRegModifiers;
import cn.kycraft.lattice.test.registration.minecraft.block_entity.TestBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

// With Neoforge's test server
@ExtendWith(EphemeralTestServerProvider.class)
public class BlockRegistryTest {
    public static Registry registry = LatticeRegistry.getRegistryOf(Lattice.MODID);
    public static BlockReg<TestBlock> TEST_BLOCK = BlockReg.of("test_block", TestBlock::new)
            .configure(BlockRegModifiers.BlockProperties.of("destroyTime", p -> { p.destroyTime(10); return p; }))
            .configure(BlockRegModifiers.BlockProperties.of("noOcclusion", p -> { p.noOcclusion(); return p; }))
            .withDefaultBlockItem("test_block")
            .setParent(registry);

    @Test()
    public void testBlockRegistry(MinecraftServer server) {
        assert TEST_BLOCK.getEntry() != null;
        assert server.registryAccess().registryOrThrow(Registries.ITEM).containsKey(ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "test_block"));
    }
}
